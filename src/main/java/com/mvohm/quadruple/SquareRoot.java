/*

 Copyright 2021 M.Vokhmentsev

 Licensed under the Apache License, Version 2.0 (the "License");
 you may not use this file except in compliance with the License.
 You may obtain a copy of the License at

     http://www.apache.org/licenses/LICENSE-2.0

 Unless required by applicable law or agreed to in writing, software
 distributed under the License is distributed on an "AS IS" BASIS,
 WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 See the License for the specific language governing permissions and
 limitations under the License.

*/

package com.mvohm.quadruple;

import static com.mvohm.quadruple.MantissaOps.normalizeMantissa;
import static com.mvohm.quadruple.Quadruple.EXPONENT_BIAS;
import static com.mvohm.quadruple.Quadruple.LOWER_32_BITS;
import static com.mvohm.quadruple.UnsignedOps.borrow;
import static com.mvohm.quadruple.UnsignedOps.branchlessCarryOfSmall;
import static com.mvohm.quadruple.UnsignedOps.carry;

/**
 * Implementation of the square root.
 * The methods operate on the fields of the instance {@code q}, which holds the argument and receives the result.
 */
final class SquareRoot {

  private SquareRoot() {}

  /**
   * Implements {@link Quadruple#sqrt()}: replaces the value of {@code q} with its square root.
   * @param q the instance to operate on
   * @return {@code q} with the new value
   */
  static Quadruple sqrt(Quadruple q) {
    if (q.isNaN() || q.isZero()) return q;              // sqrt(NaN) = NaN, sqrt(-0) = -0, like Math.sqrt()
    if (q.negative) return q.assignNaN();
    if (q.isInfinite()) return q;

    long absExp = (q.exponent & LOWER_32_BITS) - EXPONENT_BIAS; // unbiased exponent
    if (q.exponent == 0)                                // subnormal
      absExp  -= normalizeMantissa(q);                  // It returns 0 for MIN_NORMAL / 2, 1 for MIN_NORMAL / 4... no additional correction is needed
    final int odd = (int)absExp & 1;                    // 1 for an odd exponent, otherwise 0
    long exponent = (absExp >> 1) + EXPONENT_BIAS;      // the exponent of the root, floor(absExp / 2)

    // T = floor(sqrt(A)), A = M * 2^130 (M * 2^131 for an odd exponent), M = 2^128 + mantHi:mantLo;
    // T is within [2^129, 2^130), it contains the 129 bits of the root and one more bit for the rounding.
    // Three approximations from below, T1 = t * 2^77, T2 = T1 + u * 2^28, T3 = T2 + d = T.
    // The remainders R = A - T^2 are small, so they can be computed modulo a power of 2. Only those bits of them are computed
    // that are needed for the estimate of the next increment. Whatever is unpredictable is computed without branching

    // T1 from Math.sqrt() of the 53 higher bits of the argument, decreased so as to be less than sqrt(A) for sure
    final long mHi = q.mantHi, mLo = q.mantLo;
    final double arg = Double.longBitsToDouble(BITS_OF_DOUBLE_ONE + ((long)odd << 52) | mHi >>> 12);
    final long t = (long)(Math.sqrt(arg) * 0x1p52) - T1_MARGIN;  // 2^52 - 6 < t < 2^53; 2 * 2^77 < sqrt(A) - T1 <= 6 * 2^77
    final double reciprocal = 0x1p52 / t;               // 2^52 / t, to estimate the increments as R / 2T

    // R1 / 2^130 = A / 2^130 - t^2 * 2^24, 2^78 <= R1 / 2^130 < 2^81
    final long aHi = mHi << odd | mLo >>> 1 >>> 63 - odd, aLo = mLo << odd; // A / 2^130 modulo 2^128
    final long tt = t * t;
    final long r1 = aLo - (tt << 24);                   // bits 0..63 of R1 / 2^130
    final long r1High = (aHi << 46 | aLo >>> 18) - (tt << 6); // bits 18..81 of it; no borrow, since the lower bits of t^2 * 2^24 are zeros

    // T2 = T1 + u * 2^28, u * 2^28 = R1 / 2T1 (Heron's step, a little greater than sqrt(A) - T1), decreased
    final long u = (long)(r1High * reciprocal * 0x1p-10) - T2_MARGIN;
    // R2 / 2^56 = R1 / 2^130 * 2^74 - t * u * 2^50 - u^2, R2 / 2^56 < 2^107;
    // bits 44..107 of it, perhaps greater by 1, since the borrow from the lower bits is ignored
    final long r2High = (r1 << 30) - (t * u << 6) - (Math.multiplyHigh(u, u) << 20 | u * u >>> 44);

    // T3 = T2 + d, d = floor(sqrt(A) - T2), sqrt(A) - T2 = R2 / 2T2 with an error less than 2^-15
    final double increment = r2High * reciprocal * 0x1p-30;
    long d = (long)increment;
    final double fraction = increment - d;
    if (fraction < INCREMENT_TOLERANCE || fraction > 1 - INCREMENT_TOLERANCE) // Too close to an integer to be sure. Rare, about 1/500,
      d = exactIncrement(t, u, (long)(increment - DIGIT_BIAS), r1);             // unless the argument is an exact square

    // T3 = t * 2^77 + u * 2^28 + d = t2:t1:t0
    final long uLo = u << 28, tLo = t << 13;
    final long t0 = uLo + d;
    final long t1 = tLo + ((u >>> 36) + branchlessCarryOfSmall(uLo, t0));
    final long t2 = (t >>> 51) + branchlessCarryOfSmall(tLo, t1);

    final long roundingBit = t0 & 1;
    final long mantLo = (t0 >>> 1 | t1 << 63) + roundingBit; // T >>> 1, the implied unity (bit 129 of T) dropped
    long mantHi = t1 >>> 1 | t2 << 63;
    if (mantLo == 0 && roundingBit != 0 && ++mantHi == 0)  // Round up
      exponent++;           // 21.01.08 18:04:02: Actually, this branch can never be executed,
                            // since derivative of sqrt(x) at point x = 4 equals 1/4
                            // and is less than 1/4 if x < 4, so
                            // sqrt(-1, -1, EXP_0Q + 1) is a little more than (-1, -1, EXP_0Q),
                            // but less than (-1, -1, EXP_0Q) + 0.5 LSB, so gets rounded down to (-1, -1, EXP_0Q)
                            // (0xFFFF_FFFF_FFFF_FFFFL, 0xFFFF_FFFF_FFFF_FFFFL, and no carry to the position of the implicit unity).
                            // Nevertheless let it remain as a safety net
    q.mantHi = mantHi;
    q.mantLo = mantLo;
    q.exponent = (int)exponent;
    return q;
  } // static Quadruple sqrt(Quadruple q) {

  /**
   * Finds the exact value of the last increment, {@code floor(sqrt(A) - T2)}, by computing the exact remainder
   * @param t the first approximation, {@code T1 = t * 2^77}
   * @param u the second increment, {@code T2 = T1 + u * 2^28}
   * @param d the estimate of the last increment, {@code T3 = T2 + d}, equal to the exact value or less than it by 1
   * @param r1 the lower 64 bits of {@code (A - T1^2) / 2^130}
   * @return the exact value of the increment, {@code d} or {@code d + 1}
   */
  private static long exactIncrement(long t, long u, long d, long r1) {
    // R2 / 2^56 = R1 / 2^130 * 2^74 - t * u * 2^50 - u^2, R2 / 2^56 < 2^107
    long r2Hi = r1 << 10, r2Lo = 0;
    long pLo = t * u, pHi = Math.multiplyHigh(t, u);
    pHi = pHi << 50 | pLo >>> 14; pLo <<= 50;
    long s = r2Lo - pLo; r2Hi = r2Hi - pHi - borrow(r2Lo, pLo, s); r2Lo = s;
    pLo = u * u; pHi = Math.multiplyHigh(u, u);
    s = r2Lo - pLo; r2Hi = r2Hi - pHi - borrow(r2Lo, pLo, s); r2Lo = s;

    // R3 = R2 / 2^56 * 2^56 - t * d * 2^78 - u * d * 2^29 - d^2, 0 <= R3 < 2^133
    long r3Lo = r2Lo << 56, r3Mid = r2Hi << 56 | r2Lo >>> 8, r3Hi = r2Hi >>> 8;
    pLo = t * d; pHi = Math.multiplyHigh(t, d);
    long p0 = 0, p1 = pLo << 14, p2 = pHi << 14 | pLo >>> 50;          // P = t * d * 2^78
    pLo = u * d; pHi = Math.multiplyHigh(u, d);
    long x0 = pLo << 29, x1 = pHi << 29 | pLo >>> 35, x2 = pHi >>> 35;  //   + u * d * 2^29
    s = p0 + x0; long carry = carry(p0, x0, s); p0 = s;
    s = p1 + x1; p2 += x2 + carry(p1, x1, s); p1 = s;
    s = p1 + carry; p2 += carry(p1, carry, s); p1 = s;
    pLo = d * d; pHi = Math.multiplyHigh(d, d);                        //   + d^2
    s = p0 + pLo; carry = carry(p0, pLo, s); p0 = s;
    s = p1 + pHi; p2 += carry(p1, pHi, s); p1 = s;
    s = p1 + carry; p2 += carry(p1, carry, s); p1 = s;
    s = r3Lo - p0; long borrow = borrow(r3Lo, p0, s); r3Lo = s;         // R3 = R - P
    s = r3Mid - p1; x1 = s - borrow; borrow = borrow(r3Mid, p1, s) + borrow(s, borrow, x1); r3Mid = x1;
    r3Hi = r3Hi - p2 - borrow;

    // T3 = t * 2^77 + u * 2^28 + d = t2:t1:t0
    long t0 = u << 28, t1 = t << 13, t2 = t >>> 51;
    s = t1 + (u >>> 36); t2 += carry(t1, u >>> 36, s); t1 = s;
    s = t0 + d; carry = carry(t0, d, s); t0 = s;
    s = t1 + carry; t2 += carry(t1, carry, s); t1 = s;

    // If R3 >= 2 * T3 + 1, then T3 + 1 <= sqrt(A), T3 is less than floor(sqrt(A)) by 1
    x0 = t0 << 1 | 1; x1 = t1 << 1 | t0 >>> 63; x2 = t2 << 1 | t1 >>> 63;
    s = r3Lo - x0; borrow = borrow(r3Lo, x0, s);
    s = r3Mid - x1; borrow = borrow(r3Mid, x1, s) + borrow(s, borrow, s - borrow);
    return r3Hi - x2 - borrow >= 0? d + 1 : d;
  } // private static long exactIncrement(long t, long u, long d, long r1) {

  /** Subtracted from {@code floor(sqrt(arg) * 2^52)}, whose error is not more than 2, so that {@code T1 < sqrt(A)} */
  private static final long T1_MARGIN = 3;
  /** Subtracted from the estimate of {@code (sqrt(A) - T1) / 2^28}, which may exceed the exact value
   * by up to 2.25 because of Heron's step and by up to 2.4 because of the rounding errors, so that {@code T2 < sqrt(A)} */
  private static final long T2_MARGIN = 6;
  /** Subtracted from the estimate of {@code sqrt(A) - T2} (whose error is less than 2^-15) so that {@code T3 <= sqrt(A)},
   * when the exact increment has to be found */
  private static final double DIGIT_BIAS = 1.0 / 32;
  /** If the estimate of {@code sqrt(A) - T2} is farther than this from an integer, its integer part is certainly exact,
   * since the error of the estimate is less than 2^-15 */
  private static final double INCREMENT_TOLERANCE = 0x1p-10;
  /** The bits of 1.0 as a {@code double} */
  private static final long BITS_OF_DOUBLE_ONE = 0x3FF0_0000_0000_0000L;

}
