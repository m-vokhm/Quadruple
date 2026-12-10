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

import static com.mvohm.quadruple.MantissaOps.exponentWouldExceedBounds;
import static com.mvohm.quadruple.MantissaOps.makeSubnormal;
import static com.mvohm.quadruple.Quadruple.EXPONENT_OF_ONE;
import static com.mvohm.quadruple.UnsignedOps.carry;

/**
 * Implementation of division.
 * The methods operate on the fields of the instance {@code q}, which holds the dividend and receives the result.
 */
final class Division {

  private Division() {}

  /**
   * Implements {@link Quadruple#divide(Quadruple)}: divides {@code q} by the divisor; {@code q} receives the result.
   * @param q the instance to operate on
   * @param divisor the value to divide by; not changed (unless it is the same instance as {@code q})
   * @return {@code q} with the new value
   */
  static Quadruple divide(Quadruple q, Quadruple divisor) {
    if (q.isNaN() || divisor.isNaN()) return q.assignNaN(); // NaN / whatever = NaN;

    if (q.isInfinite()) {
      if (divisor.isInfinite()) return q.assignNaN();   // Inf / Inf = NaN
      return q.assignInfinity(divisor.negative);        // Inf / x = Inf, Inf / -x = -Inf...
    }

    if (q.isZero()) {
      if (divisor.isZero()) return q.assignNaN();       // 0 / 0 = NaN
      return q.assignZero(divisor.negative);            // 0 / x = 0, 0 / -x = -0, etc.
    }

    // This is a normal number, not a zero, not an infinity, and divisor != NaN
    if (divisor.isInfinite())
      return q.assignZero(divisor.negative);            // x / Inf = 0, x / -Inf = -0

    if (divisor.isZero() )
      return q.assignInfinity(divisor.negative);        // x / 0 = Inf, x / -0 = -Inf

    // Both are regular numbers, do divide
    divideUnsigned(q, divisor);                         // ignores signs

    q.negative ^= divisor.negative;                     // x  / -y = -(x / y)
    return q;
  } // static Quadruple divide(Quadruple q, Quadruple divisor) {

  /** The number of bits of the quotient computed at each step of {@link #divideMantissas} */
  private static final int DIGIT_BITS = 43;
  /** Subtracted from the estimate of each digit so that it never exceeds the exact value (whose error is less than 0.01) */
  private static final double DIGIT_BIAS = 1.0 / 32;
  /** The bits of 1.0 as a {@code double} */
  private static final long BITS_OF_DOUBLE_ONE = 0x3FF0_0000_0000_0000L;

  /**
   * Divides {@code q} by the given {@code Quadruple} divisor, ignoring their signs
   * @param q the instance to operate on
   * @param divisor the divisor to divide {@code q} by
   * @return {@code q} with the new value
   */
  private static Quadruple divideUnsigned(Quadruple q, Quadruple divisor) {
    long quotientExponent = Integer.toUnsignedLong(q.exponent) // Preliminarily evaluate the exponent of the quotient (may get adjusted)
                          - Integer.toUnsignedLong(divisor.exponent) + EXPONENT_OF_ONE;

    if (exponentWouldExceedBounds(q, quotientExponent, 0, 1)) // exp < -128 || exp > EXPONENT_OF_MAX_VALUE + 1, Assigns respective values if exp exceeds bounds
      return q;

    long aHi = q.mantHi, aLo = q.mantLo, bHi = divisor.mantHi, bLo = divisor.mantLo;
    if (q.exponent == 0) {                          // Dividend is subnormal, normalize it
      final int lz = numberOfLeadingZeros(aHi, aLo);
      quotientExponent -= lz;
      final long hi = shiftedLeftHi(aHi, aLo, lz + 1);
      aLo = shiftedLeftLo(aLo, lz + 1); aHi = hi;
    }
    if (divisor.exponent == 0) {                    // Divisor is subnormal, normalize it
      final int lz = numberOfLeadingZeros(bHi, bLo);
      quotientExponent += lz;
      final long hi = shiftedLeftHi(bHi, bLo, lz + 1);
      bLo = shiftedLeftLo(bLo, lz + 1); bHi = hi;
    }

    if (aHi == bHi && aLo == bLo) {                 // Mantissas are equal, the mantissa of the quotient is 1
      q.mantHi = q.mantLo = 0;
    } else if (bHi == 0 && bLo == 0) {              // Divisor == 2^n, the mantissa remains unchanged
      q.mantHi = aHi; q.mantLo = aLo;
    } else {
      quotientExponent = divideMantissas(q, aHi, aLo, bHi, bLo, quotientExponent); // *** Proper division
    }

    if (exponentWouldExceedBounds(q, quotientExponent, 0, 0)) // exp < -128 || exp > EXPONENT_OF_MAX_VALUE, Assigns respective values if exp exceeds bounds
      return q;

    if (quotientExponent <= 0)
      quotientExponent = makeSubnormal(q, quotientExponent);

    q.exponent = (int)quotientExponent;
    return q;
  } // private static Quadruple divideUnsigned(Quadruple q, Quadruple divisor) {

  /**
   * Divides the normalized mantissa of the dividend, {@code A = 2^128 + aHi:aLo}, by that of the divisor,
   * {@code B = 2^128 + bHi:bLo}, and puts the fractional part of the quotient into the mantissa of {@code q}.
   * If {@code A < B}, the dividend is doubled and the exponent is decremented, so that {@code 1 <= A / B < 2}.
   * <br>Computes {@code T = floor(A * 2^129 / B)}, i.e. the 129 bits of the quotient and one more bit for the rounding,
   * as three 43-bit digits, like in long division. Each digit is estimated by multiplying the higher bits
   * of the remainder by the reciprocal of the divisor, computed once as a {@code double}. The error of the estimate
   * is less than 0.01, and the estimate is decreased by {@link #DIGIT_BIAS} and truncated, so that the digit
   * is never greater than the exact one and is less than it at most by 1; the remainder then stays
   * within {@code [0, 1.05 * B)}. At last, if the remainder is not less than {@code B}, {@code T} is incremented,
   * which makes it exact.
   * <br>The quotient is rounded half-up (by the lowest bit of {@code T}) only if it is normal ({@code quotientExponent > 0});
   * a subnormal quotient gets rounded by {@code makeSubnormal()} at the position of its lowest bit.
   * @param q the instance that receives the mantissa of the quotient
   * @param aHi the higher 64 bits of the fractional part of the dividend
   * @param aLo the lower 64 bits of the fractional part of the dividend
   * @param bHi the higher 64 bits of the fractional part of the divisor
   * @param bLo the lower 64 bits of the fractional part of the divisor
   * @param quotientExponent the preliminary evaluated exponent of the quotient
   * @return the exponent of the quotient, perhaps adjusted
   */
  private static long divideMantissas(Quadruple q, long aHi, long aLo, long bHi, long bLo, long quotientExponent) {
    long r2 = 1, r1 = aHi, r0 = aLo;            // The remainder R = r2:r1:r0, initially A
    if (Long.compareUnsigned(aHi, bHi) < 0 || aHi == bHi && Long.compareUnsigned(aLo, bLo) < 0) {
      r2 = 2 + (aHi >>> 63); r1 = aHi << 1 | aLo >>> 63; r0 = aLo << 1;   // A < B, double it
      quotientExponent--;
    }
    // The reciprocal of B / 2^128, from its 53 highest bits, multiplied by 2^-18 (see digit())
    final double reciprocal = 0x1p-18 / Double.longBitsToDouble(BITS_OF_DOUBLE_ONE | bHi >>> 12);

    // Three steps of R = R * 2^43 - d * B, d = floor(R * 2^43 / B)
    final long d1 = digit(r2, r1, reciprocal);
    long t = r0 << DIGIT_BITS;
    r2 = r2 << DIGIT_BITS | r1 >>> 64 - DIGIT_BITS; r1 = r1 << DIGIT_BITS | r0 >>> 64 - DIGIT_BITS; r0 = t;
    long p0 = d1 * bLo, p1 = multiplyHighByDigit(d1, bLo), s = d1 * bHi;    // P = d * B
    t = p1 + s;
    long p2 = multiplyHighByDigit(d1, bHi) + d1 + carry(p1, s, t); p1 = t;
    t = r0 - p0; long borrow = borrow(r0, p0, t); r0 = t;                  // R = R - P
    s = r1 - p1; t = s - borrow; borrow = borrow(r1, p1, s) + borrow(s, borrow, t); r1 = t;
    r2 = r2 - p2 - borrow;

    final long d2 = digit(r2, r1, reciprocal);
    t = r0 << DIGIT_BITS;
    r2 = r2 << DIGIT_BITS | r1 >>> 64 - DIGIT_BITS; r1 = r1 << DIGIT_BITS | r0 >>> 64 - DIGIT_BITS; r0 = t;
    p0 = d2 * bLo; p1 = multiplyHighByDigit(d2, bLo); s = d2 * bHi;
    t = p1 + s;
    p2 = multiplyHighByDigit(d2, bHi) + d2 + carry(p1, s, t); p1 = t;
    t = r0 - p0; borrow = borrow(r0, p0, t); r0 = t;
    s = r1 - p1; t = s - borrow; borrow = borrow(r1, p1, s) + borrow(s, borrow, t); r1 = t;
    r2 = r2 - p2 - borrow;

    final long d3 = digit(r2, r1, reciprocal);
    t = r0 << DIGIT_BITS;
    r2 = r2 << DIGIT_BITS | r1 >>> 64 - DIGIT_BITS; r1 = r1 << DIGIT_BITS | r0 >>> 64 - DIGIT_BITS; r0 = t;
    p0 = d3 * bLo; p1 = multiplyHighByDigit(d3, bLo); s = d3 * bHi;
    t = p1 + s;
    p2 = multiplyHighByDigit(d3, bHi) + d3 + carry(p1, s, t); p1 = t;
    t = r0 - p0; borrow = borrow(r0, p0, t); r0 = t;
    s = r1 - p1; t = s - borrow; borrow = borrow(r1, p1, s) + borrow(s, borrow, t); r1 = t;
    r2 = r2 - p2 - borrow;

    // T = d1 * 2^86 + d2 * 2^43 + d3 = t2:t1:t0
    long t0 = d2 << DIGIT_BITS, t1 = d1 << 2 * DIGIT_BITS - 64, t2 = d1 >>> 128 - 2 * DIGIT_BITS;
    s = d2 >>> 64 - DIGIT_BITS;
    t = t1 + s; t2 += carry(t1, s, t); t1 = t;
    t = t0 + d3; long c = carry(t0, d3, t); t0 = t;
    t = t1 + c; t2 += carry(t1, c, t); t1 = t;

    if (r2 > 1 || r2 == 1 && (Long.compareUnsigned(r1, bHi) > 0 || r1 == bHi && Long.compareUnsigned(r0, bLo) >= 0))
      if (++t0 == 0 && ++t1 == 0) t2++;         // R >= B, T is less than the exact value by 1

    long mantLo = t0 >>> 1 | t1 << 63, mantHi = t1 >>> 1 | t2 << 63; // T >>> 1, the implied unity (bit 129 of T) dropped
    if (quotientExponent > 0 && (t0 & 1) != 0   // Not rounding for subnormals, since the rounding will be done by makeSubnormal()
        && ++mantLo == 0 && ++mantHi == 0)
      quotientExponent++;                       // The mantissa has overflowed and became 2.0
    q.mantHi = mantHi;
    q.mantLo = mantLo;
    return quotientExponent;
  } // private static long divideMantissas(Quadruple q, long aHi, long aLo, long bHi, long bLo, long quotientExponent) {

  /**
   * Estimates the next digit of the quotient, {@code floor(R * 2^43 / B)},
   * where {@code R < 2^130} is the remainder; the result is never greater than the exact value and less than it at most by 1
   * @param r2 the highest word of the remainder (bits 128..191)
   * @param r1 the middle word of the remainder (bits 64..127)
   * @param reciprocal {@code 2^110 / B}
   * @return the estimate of the digit
   */
  private static long digit(long r2, long r1, double reciprocal) {
    final long highBits = r2 << 61 | r1 >>> 3;  // bits 67..130 of the remainder
    return (long)(highBits * reciprocal - DIGIT_BIAS); // highBits * 2^67 * 2^43 / 2^128 / (B / 2^128)
  } // private static long digit(long r2, long r1, double reciprocal) {

  /**
   * Returns the higher 64 bits of the unsigned 128-bit product of a digit of the quotient and an unsigned 64-bit value.
   * Since the digit is never negative (it is less than {@code 2^45}), only one of the two corrections
   * of {@code UnsignedOps.unsignedMultiplyHigh()} is needed.
   * @param digit a digit of the quotient, {@code 0 <= digit < 2^63}
   * @param x an unsigned 64-bit value
   */
  private static long multiplyHighByDigit(long digit, long x) {
    return Math.multiplyHigh(digit, x) + (x >> 63 & digit);
  } // private static long multiplyHighByDigit(long digit, long x) {

  /**
   * Returns the borrow (0 or 1) out of the unsigned subtraction {@code difference = x - y}
   * @param x the minuend
   * @param y the subtrahend
   * @param difference {@code x - y}
   */
  private static long borrow(long x, long y, long difference) {
    return Long.compareUnsigned(x, y) < 0? 1 : 0;
  } // private static long borrow(long x, long y, long difference) {

  /**
   * Returns the number of the leading zeros of a 128-bit value
   * @param hi the higher 64 bits of the value
   * @param lo the lower 64 bits of the value
   */
  private static int numberOfLeadingZeros(long hi, long lo) {
    return hi != 0? Long.numberOfLeadingZeros(hi) : 64 + Long.numberOfLeadingZeros(lo);
  } // private static int numberOfLeadingZeros(long hi, long lo) {

  /**
   * Returns the higher 64 bits of a 128-bit value {@code hi:lo} shifted left by {@code shift} bits (1..128)
   */
  private static long shiftedLeftHi(long hi, long lo, int shift) {
    return shift >= 64? (shift == 128? 0 : lo << shift - 64) : hi << shift | lo >>> 64 - shift;
  } // private static long shiftedLeftHi(long hi, long lo, int shift) {

  /**
   * Returns the lower 64 bits of a 128-bit value {@code hi:lo} shifted left by {@code shift} bits (1..128)
   */
  private static long shiftedLeftLo(long lo, int shift) {
    return shift >= 64? 0 : lo << shift;
  } // private static long shiftedLeftLo(long lo, int shift) {

}
