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
import static com.mvohm.quadruple.UnsignedOps.branchlessBorrow;
import static com.mvohm.quadruple.UnsignedOps.branchlessBorrowOfSmall;
import static com.mvohm.quadruple.UnsignedOps.branchlessCarryOfSmall;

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
  private static final int DIGIT_BITS = 44;
  /** Subtracted from the estimate of each digit so that it never exceeds the exact value (whose error is less than 0.02) */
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

    if (bHi == 0 && bLo == 0) {              // Divisor == 2^n, the mantissa remains unchanged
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
   * <br>Computes {@code T = floor(A * 2^132 / B)}, which has 132 or 133 bits, i.e. the 129 bits of the quotient
   * and a few more bits, the highest of which is used for the rounding. {@code T} is computed as three 44-bit digits,
   * like in long division: {@code d = floor(R * 2^44 / B); R = R * 2^44 - d * B}, where the remainder {@code R}
   * is initially {@code A}.
   * <br>{@code R} and {@code B} are kept multiplied by {@code 2^61}, so that the highest words {@code r2, b2} of their
   * 192-bit values contain their 62 highest bits. Each digit is estimated from the highest word alone, by multiplying it by the
   * reciprocal of the divisor, computed once as a {@code double}. The estimation doesn't wait for the borrow from the lower words
   * (it uses {@code high}, which may exceed {@code r2} by at most 2, this changes the estimate by less than 2^-15),
   * so the borrow is computed in parallel with it. This matters because each digit depends on the previous one.
   * <br>The relative error of the estimate is less than {@code 2.5 * 2^-52}, the digit is less than {@code 2^45},
   * so the absolute error is less than 0.02. The estimate is decreased by {@link #DIGIT_BIAS} and truncated, so that the digit
   * is never greater than the exact one and is less than it at most by 1; the remainder then stays
   * within {@code [0, 1.06 * B)}. The next digit may thus slightly exceed {@code 2^44}, the carry gets propagated
   * when the digits are put together. At last, if the remainder is not less than {@code B}, {@code T} is incremented,
   * which makes it exact.
   * <br>The carries, the borrows and the normalization are computed without branching, since they are unpredictable,
   * see {@link UnsignedOps#branchlessCarry}.
   * <br>The quotient is rounded half-up (by the highest bit that doesn't fit in the mantissa) only if it is normal
   * ({@code quotientExponent > 0}); a subnormal quotient gets rounded by {@code makeSubnormal()} at the position of its lowest bit.
   * @param q the instance that receives the mantissa of the quotient
   * @param aHi the higher 64 bits of the fractional part of the dividend
   * @param aLo the lower 64 bits of the fractional part of the dividend
   * @param bHi the higher 64 bits of the fractional part of the divisor
   * @param bLo the lower 64 bits of the fractional part of the divisor
   * @param quotientExponent the preliminary evaluated exponent of the quotient
   * @return the exponent of the quotient, perhaps adjusted
   */
  private static long divideMantissas(Quadruple q, long aHi, long aLo, long bHi, long bLo, long quotientExponent) {
    // 2^44 / (B * 2^61 / 2^128), from the 53 highest bits of B. The estimate of the digit is r2 * reciprocal
    final double reciprocal = 0x1p-17 / Double.longBitsToDouble(BITS_OF_DOUBLE_ONE | bHi >>> 12);

    // B * 2^61 = b2:b1:(b0 << 61), R = A * 2^61 = r2:r1:r0; only the 3 highest bits of r0 may be non-zero
    final long b2 = 1L << 61 | bHi >>> 3, b1 = bHi << 61 | bLo >>> 3, b0 = bLo & 7;
    long r2 = 1L << 61 | aHi >>> 3, r1 = aHi << 61 | aLo >>> 3, r0 = aLo << 61;
    long high = r2;                             // r2 without the borrow from the lower words
    long x, y, p, t;

    // Three steps of R = R * 2^44 - d * B, d = floor(R * 2^44 / B).
    // t is the product of d and the three lowest bits of B, (t + 7) / 8 is its part subtracted from r1, with the borrow from r0
    final long d1 = (long)(high * reciprocal - DIGIT_BIAS);
    x = r1 << DIGIT_BITS | r0 >>> 64 - DIGIT_BITS; p = d1 * b1; t = d1 * b0; y = x - p;
    high = (r2 << DIGIT_BITS | r1 >>> 64 - DIGIT_BITS) - d1 * b2 - multiplyHighByDigit(d1, b1);
    r0 = -t << 61; r1 = y - (t + 7 >>> 3);
    r2 = high - branchlessBorrow(x, p, y) - branchlessBorrowOfSmall(y, r1);

    // The second digit
    final long d2 = (long)(high * reciprocal - DIGIT_BIAS);
    x = r1 << DIGIT_BITS | r0 >>> 64 - DIGIT_BITS; p = d2 * b1; t = d2 * b0; y = x - p;
    high = (r2 << DIGIT_BITS | r1 >>> 64 - DIGIT_BITS) - d2 * b2 - multiplyHighByDigit(d2, b1);
    r0 = -t << 61; r1 = y - (t + 7 >>> 3);
    r2 = high - branchlessBorrow(x, p, y) - branchlessBorrowOfSmall(y, r1);

    // The third digit
    final long d3 = (long)(high * reciprocal - DIGIT_BIAS);
    x = r1 << DIGIT_BITS | r0 >>> 64 - DIGIT_BITS; p = d3 * b1; t = d3 * b0; y = x - p;
    high = (r2 << DIGIT_BITS | r1 >>> 64 - DIGIT_BITS) - d3 * b2 - multiplyHighByDigit(d3, b1);
    r0 = -t << 61; r1 = y - (t + 7 >>> 3);
    r2 = high - branchlessBorrow(x, p, y) - branchlessBorrowOfSmall(y, r1);

    // T = d1 * 2^88 + d2 * 2^44 + d3 = t2:t1:t0
    x = d2 << DIGIT_BITS;
    long t0 = x + d3;
    final long carry = branchlessCarryOfSmall(x, t0);
    x = d1 << 2 * DIGIT_BITS - 64;
    long t1 = x + (d2 >>> 64 - DIGIT_BITS) + carry;       // The sum of the last two is less than 2^26
    long t2 = (d1 >>> 128 - 2 * DIGIT_BITS) + branchlessCarryOfSmall(x, t1);

    if (r2 >= b2 && (r2 > b2 || Long.compareUnsigned(r1, b1) > 0 || r1 == b1 && Long.compareUnsigned(r0, b0 << 61) >= 0))
      if (++t0 == 0 && ++t1 == 0) t2++;         // R >= B, T is less than the exact value by 1. The probability is about 1/32

    final int integerPart = (int)(t2 >>> 4);    // T / 2^132: 1 if A >= B, otherwise 0, then the quotient has to be doubled
    quotientExponent += integerPart - 1;
    final int shift = 3 + integerPart;          // The distance between the LSBs of T and of the mantissa
    final long roundingBit = quotientExponent > 0? t0 >>> shift - 1 & 1 : 0; // Not rounding subnormals, makeSubnormal() will do it
    long mantHi = t1 >>> shift | t2 << 64 - shift; // the highest bit of T gets dropped, it's the implied unity
    final long mantLo = (t0 >>> shift | t1 << 64 - shift) + roundingBit;
    if (mantLo == 0 && roundingBit != 0 && ++mantHi == 0)
      quotientExponent++;                       // The mantissa has overflowed and became 2.0
    q.mantHi = mantHi;
    q.mantLo = mantLo;
    return quotientExponent;
  } // private static long divideMantissas(Quadruple q, long aHi, long aLo, long bHi, long bLo, long quotientExponent) {

  /**
   * Returns the higher 64 bits of the unsigned 128-bit product of a digit of the quotient and an unsigned 64-bit value.
   * Since the digit is never negative (it is less than {@code 2^45}), only one of the two corrections
   * of {@code UnsignedOps.unsignedMultiplyHigh()} is needed.
   * @param digit a digit of the quotient, {@code 0 <= digit < 2^63}
   * @param x an unsigned 64-bit value
   */
  private static long multiplyHighByDigit(long digit, long x) {
    return MultiplyHigh.multiplyHighByNonNegative(digit, x);
  } // private static long multiplyHighByDigit(long digit, long x) {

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
