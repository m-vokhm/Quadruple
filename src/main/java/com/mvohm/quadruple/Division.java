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

import static com.mvohm.quadruple.Buffers.unpack_To5x32;
import static com.mvohm.quadruple.MantissaOps.exponentWouldExceedBounds;
import static com.mvohm.quadruple.MantissaOps.makeSubnormal;
import static com.mvohm.quadruple.MantissaOps.normalizeMantissa;
import static com.mvohm.quadruple.Quadruple.EXPONENT_OF_ONE;
import static com.mvohm.quadruple.Quadruple.LOWER_32_BITS;
import static com.mvohm.quadruple.Quadruple.ONE;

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

  /**
   * Divides {@code q} by the given {@code Quadruple} divisor, ignoring their signs
   * <br>Uses static arrays
   * <b><i>BUFFER_5x32_A_INT, BUFFER_5x32_B, BUFFER_10x32_A_INT, BUFFER_10x32_B</i></b>
   * 20.10.17 10:26:36 A new version with probable doubling of the dividend and
   * simplified estimation of the quotient digit and simplified estimation of the necessity of rounding up the result
   * @param q the instance to operate on
   * @param divisor the divisor to divide {@code q} by
   * <br>Covered
   */
  private static Quadruple divideUnsigned(Quadruple q, Quadruple divisor) {
    if (divisor.compareMagnitudeTo(ONE) == 0)       // x / 1 = x;
      return q;
    if (q.compareMagnitudeTo(divisor) == 0)         // x / x = 1;
      return q.assignOne(false);

    long quotientExponent = Integer.toUnsignedLong(q.exponent) // Preliminarily evaluate the exponent of the quotient (may get adjusted)
                          - Integer.toUnsignedLong(divisor.exponent) + EXPONENT_OF_ONE;

    if (exponentWouldExceedBounds(q, quotientExponent, 0, 1)) // exp < -128 || exp > EXPONENT_OF_MAX_VALUE + 1, Assigns respective values if exp exceeds bounds
      return q;

    boolean needToDivide = true;
    final int[] divisorBuff = Quadruple.threadLocalBuffers.get().BUFFER_5x32_A_INT;
    if (q.exponent != 0 & divisor.exponent != 0) {  // both are normal
      if (q.mantHi == divisor.mantHi && q.mantLo == divisor.mantLo) { // Mantissas are equal, result. mantissa = 1
        q.mantHi = q.mantLo = 0;                    // will return 2 ^ (exp1 - exp2)
        needToDivide = false;                       // Mark that actual division not needed
      } else {                                      // Mantissas differ, division may be needed
        if (divisor.mantHi == 0 && divisor.mantLo == 0) // Divisor == 2^n, mantissa remains unchanged
          needToDivide = false;                     // Mark that actual division not needed
        else                                        // divisor != 2^n
          unpack_To5x32(divisor.mantHi, divisor.mantLo, divisorBuff);  // divisor as an array of long containing the unpacked mantissa
      }
    } else {                                        // At least one is subnormal
      quotientExponent = normalizeAndUnpackSubnormals(q, quotientExponent, divisor, divisorBuff);
    }

    if (needToDivide)
      quotientExponent = doDivide(q, quotientExponent, divisorBuff); // *** Proper division

    if (exponentWouldExceedBounds(q, quotientExponent, 0, 0)) // exp < -128 || exp > EXPONENT_OF_MAX_VALUE, Assigns respective values if exp exceeds bounds
      return q;

    if (quotientExponent <= 0)
      quotientExponent = makeSubnormal(q, quotientExponent);

    q.exponent = (int)quotientExponent;
    return q;
  } // private static Quadruple divideUnsigned(Quadruple q, Quadruple divisor) {

  /**
   * Normalizes the operands and unpacks the divisor:<br>
   * normalizes the mantissa of {@code q} as needed, if it's subnormal;
   * unpacks the mantissa of the divisor into divisorBuff and normalizes the unpacked value if the divisor is subnormal
   * (the divisor itself remains unchanged);
   * adjusts appropriately the quotientExponent.
   * @param q the instance to operate on
   * @param quotientExponent preliminary evaluated exponent of the divisor, gets corrected and returned
   * @param divisor  the divisor to unpack and normalize as needed
   * @param divisorBuff the buffer to unpack the divisor into
   * @return the exponent of the quotient, adjusted accordingly to the normalization results
   * <br>Covered
   */
  private static long normalizeAndUnpackSubnormals(Quadruple q, long quotientExponent, Quadruple divisor, int[] divisorBuff) {
    if (q.exponent == 0)                         // Dividend is subnormal
      quotientExponent -= normalizeMantissa(q);

    if (divisor.exponent == 0) {                // Divisor is subnormal
      quotientExponent += normalizeAndUnpackDivisor(divisor, divisorBuff);  // normalize and unpack
    } else                                       // Divisor is normal
      unpack_To5x32(divisor.mantHi, divisor.mantLo, divisorBuff); // just unpack
    return quotientExponent;
  } // private static long normalizeAndUnpackSubnormals(Quadruple q, long quotientExponent, Quadruple divisor, int[] divisorBuff) {

  /**
   * Unpacks the mantissa of the given divisor into the given buffer and normalizes it,
   * so that the buffer contains the MSB in the LSB of buffer[0]
   * and up to 127 bits in the lower halves of buffer[1] -- buffer[4]
   * @param divisor a subnormal Quadruple whose mantissa is to be unpacked and normalizes
   * @param buffer a buffer of at least 5 longs to unpack the mantissa to
   * @return the number of bits the mantissa is shifted by, minus one (e.g. 0 for MIN_NORMAL / 2)
   * to use as an exponent correction
   * <br>Covered
   */
  private static long normalizeAndUnpackDivisor(Quadruple divisor, int[] buffer) {
    long mantHi = divisor.mantHi, mantLo = divisor.mantLo;
    int shift = Long.numberOfLeadingZeros(mantHi); // the highest 1 will be the implied unity -- shift-out it
    if (shift == 64)
      shift += Long.numberOfLeadingZeros(mantLo);
    final long result = shift; shift++;

    if (shift <= 64) {
      mantHi = (mantHi << shift) + (mantLo >>> 64 - shift);
      mantLo <<= shift;
    } else {
      if (shift == 128) {
        mantHi = 0;
      } else {
        mantHi = mantLo << shift - 64;
      }
      mantLo = 0;
    }

    unpack_To5x32(mantHi, mantLo, buffer);
    return result; // exp correction = shift value - 1, it's 0 for MIN_NORMAL / 2
  } // private static long normalizeAndUnpackDivisor(Quadruple divisor, int[] buffer) {

  /** Divides preliminarily normalized mantissa of {@code q} by the mantissa of the divisor
   * given as an unpacked value in {@code divisor}.
   * @param q the instance to operate on
   * @param quotientExponent a preliminarily evaluated exponent of the quotient, may get adjusted
   * @param divisor unpacked divisor (integer part (implicit unity) in divisor[0],
   *    128 bits of the fractional part in the lower halves of divisor[1] -- divisor[4])
   * @return (possibly adjusted) exponent of the quotient
   */
  private static long doDivide(Quadruple q, long quotientExponent, final int[] divisor) {
    final int[] dividend = Quadruple.threadLocalBuffers.get().BUFFER_10x32_A_INT; // Will hold dividend with integer part in buff[1] and mantissa in buff[2] -- buff[5]
    quotientExponent = unpackMantissaTo(q, quotientExponent, divisor, dividend);
    divideBuffers(q, dividend, divisor, quotientExponent); // proper division
    return quotientExponent;
  } // private static long doDivide(Quadruple q, long quotientExponent, final int[] divisor) {

  /**
   * Unpacks the mantissa of {@code q} into {@code dividend}.
   * If the mantissa of {@code q} is less than the divisor, multiplies it by 2 and decrements the {@code quotientExponent}
   * @param q the instance to operate on
   * @param quotientExponent a preliminary evaluated exponent of the quotient being computed
   * @param divisor a buffer (5 longs) containing unpacked divisor,
   *   integer 1 in divisor[0], 4 x 32 bits of the mantissa in in divisor[1..4]
   * @param dividend a buffer (10 longs) to unpack the mantissa to,
   *   integer 1 (or up to 3 in case of doubling) in dividend[1], 4 x 32 bits of the mantissa in in dividend[2..5]
   * @return (possibly decremented) exponent of the quotient
   */
  private static long unpackMantissaTo(Quadruple q, long quotientExponent, final int[] divisor, final int[] dividend) {
    // The mantissa of q is normalized, the normalized mantissa of the divisor is in divisorBuff
    if (compareMantissaWith(q, divisor) < 0) {
      unpackDoubledMantissaToBuff_10x32(q, dividend);
      quotientExponent--;
    } else
      unpackMantissaToBuff_10x32(q, dividend);
    return quotientExponent;
  } // private static long unpackMantissaTo(Quadruple q, long quotientExponent, final int[] divisor, final int[] dividend) {

  /**
   * Compares the mantissa of {@code q} with the unpacked mantissa of another Quadruple value.
   * Returns
   * <li>a positive value if the mantissa of {@code q} is greater,
   * <li>zero if the mantissas are equal,
   * <li>a negative value if the mantissa of {@code q} is less than the mantissa of the other Quadruple.
   * <br><br>
   * @param q the instance to operate on
   * @param divisor a buffer (5 longs) containing an unpacked value of the mantissa of the other operand,
   *   integer 1 in divisor[1], 4 x 32 bits of the mantissa in in divisor[1..4]
   * @return a positive value if the mantissa of {@code q} is greater, zero if the mantissas are equal,
   *   or a negative value if the mantissa of {@code q} is less than the mantissa of the other Quadruple.
   */
  private static int compareMantissaWith(Quadruple q, int[] divisor) {
    final int cmp = Long.compareUnsigned(q.mantHi, ((long)divisor[1] << 32) | (divisor[2] & LOWER_32_BITS));
    return cmp == 0? Long.compareUnsigned(q.mantLo, ((long)divisor[3] << 32) | (divisor[4] & LOWER_32_BITS)) : cmp;
  } // private static int compareMantissaWith(Quadruple q, int[] divisor) {

  /**
   * Unpacks the mantissa of {@code q} into the given buffer and multiplies it by 2 (shifts left),
   * integer part (may be up to 3) in buffer[1], fractional part in buffer[2] -- buffer[5]
   * @param q the instance to operate on
   * @param buffer a buffer to unpack the mantissa, at least 6 longs
   * <br>Covered
   */
  private static void unpackDoubledMantissaToBuff_10x32(Quadruple q, int[] buffer) {
//    Arrays.fill(buffer, 0); // Manual filling a little faster
    buffer[0] = 0;
    buffer[1] = (int)(2 + (q.mantHi >>> 63));
    buffer[2] = (int)(q.mantHi >>> 31 & LOWER_32_BITS);
    buffer[3] = (int)( ((q.mantHi << 1) + (q.mantLo >>> 63)) & LOWER_32_BITS);
    buffer[4] = (int)(q.mantLo >>> 31 & LOWER_32_BITS);
    buffer[5] = (int)(q.mantLo << 1 & LOWER_32_BITS);
    for (int i = 6; i < 10; i++)
      buffer[i] = 0;
  } // private static void unpackDoubledMantissaToBuff_10x32(Quadruple q, int[] buffer) {

  /**
   * Unpacks the mantissa of {@code q} into the given buffer,
   * integer part (implicit unity) in buffer[1], fractional part in lower halves of buffer[2] -- buffer[5]
   * @param q the instance to operate on
   * @param buffer a buffer to unpack the mantissa, at least 6 longs
   * <br>Covered
   */
  private static void unpackMantissaToBuff_10x32(Quadruple q, int[] buffer) {
//    Arrays.fill(buffer, 0); // Manual filling a little faster
    buffer[0] = 0;
    buffer[1] = 1;
    buffer[2] = (int)(q.mantHi >>> 32);
    buffer[3] = (int)(q.mantHi & LOWER_32_BITS);
    buffer[4] = (int)(q.mantLo >>> 32);
    buffer[5] = (int)(q.mantLo & LOWER_32_BITS);
    for (int i = 6; i < 10; i++)
      buffer[i] = 0;
  } // private static void unpackMantissaToBuff_10x32(Quadruple q, int[] buffer) {

  /**
   * Divides the dividend given as an unpacked buffer {@code dividendBuff} by the divisor
   * held in the unpacked form in the {@code divisorBuff} and packs the result
   * into the fields {@code mantHi, mantLo} of {@code q}. Rounds the result as needed.
   * <br>Uses static arrays
   * <b><i>BUFFER_5x32_B_INT</i></b>
   * @param q the instance to operate on
   * @param dividend a buffer of 10 longs containing unpacked mantissa of the dividend (integer 1 (or up to 3 in case of doubling) in dividend[1],
   *    the fractional part of the mantissa in the lower halves of dividend[2] -- dividend[5])
   * @param divisor a buffer of 5 longs containing unpacked mantissa of the divisor (integer part (implicit unity) in divisor[0],
   *    the fractional part of the mantissa in the lower halves of divisor[1] -- divisor[4])
   * @param quotientExponent preliminary evaluated exponent of the quotient, may get adjusted
   * @return (perhaps adjusted) exponent of the quotient
   * <br>Covered
   */
  private static void divideBuffers(Quadruple q, int[] dividend, int[] divisor, long quotientExponent) {
    final int[] quotientBuff = Quadruple.threadLocalBuffers.get().BUFFER_5x32_B_INT; // Will be used to hold unpacked quotient

    final long nextBit = divideArrays(dividend, divisor, quotientBuff);

    packMantissaFromWords_1to4(q, quotientBuff);            // Pack unpacked quotient into the mantissa fields of q

    if (quotientExponent > 0           // Not rounding for subnormals, since the rounding will be done by makeSubnormal()
        && nextBit  != 0               // if remainder >= (LSB_of_the_quotient * 0.5)
        && ++q.mantLo == 0)            // and mantLo was FFFF_FFFF_FFFF_FFFF, now became 0
      ++q.mantHi;                      // carry to the higher word
  } // private static void divideBuffers(Quadruple q, int[] dividend, int[] divisor, long quotientExponent) {

  /**
   * Divides an unpacked value held in the 10 ints of the {@code dividend}
   * by the value held in the 5 ints of the {@code divisor}
   * and fills 5 ints of the {@code quotient} with the quotient value.
   * All values are unpacked 129-bit values, containing integer parts
   * (implicit unities, always 1) in LSB of buff[0] (buff[1] for dividend)
   * and 128 bits of the fractional part in lower halves of buff[1] -- buff[4] (buff[2] -- buff[5] for dividend).
   * It uses the principle of the standard long division algorithm, with the difference
   * that instead of one decimal digit of the quotient at each step, the next 32 bits are calculated.
   * @param dividend an unpacked value of the mantissa of the dividend (10 x 32 bits: 0, 1, dd1, dd2, dd3, dd4, 0, 0, 0, 0)
   * @param divisor an unpacked value of the mantissa of the divisor (5 x 32 bits: 1, dr1, dr2, dr3, dr4)
   * @param quotient a buffer that gets filled with the mantissa of the quotient
   * @return the next bit of the quotient (half the LSB), to be used for rounding the result
   * <br>Covered
   */
  private static long divideArrays(int[] dividend, int[] divisor, int[] quotient) {
    final int[] remainder = dividend;            // will contain remainder after each iteration
//    Arrays.fill(quotient, 0);

    final long divisorHigh = ((long)divisor[0] << 32) | (divisor[1] & LOWER_32_BITS);   // The most significant word of the divisor
    int offset = 0;                               // the index of the quotient word being computed
    quotient[offset++] = 1;                       // the integer part aka the implicit unity of the quotient is always 1
    subtractDivisor(divisor, remainder);          // Subtract divisor multiplied by 1 from the remainder

    // Compute the quotient by portions by 32 bits per iterations
//    if (!isEmpty(remainder)) {
      do {
        final long remainderHigh = ((long)remainder[offset + 1] << 32) | (remainder[offset + 2] & LOWER_32_BITS); // The most significant 64 bits of the remainder

        long quotientWord = (remainder[offset] == 0)?
            // Wow! They use dynamically allocated BigIntegers for this, with their dynamically allocated MutableBigIntegers and int[] !!!
            // Long.divideUnsigned(remainderHigh, divisorHigh):
            divideUnsignedLongs(remainderHigh, divisorHigh):
            divide65bits(remainder[offset], remainderHigh, divisorHigh);

        if (quotientWord == 0x1_0000_0000L)
          quotientWord--;

        if (quotientWord != 0) {    // Multiply divisor by quotientWord and subtract the product from the remainder, adjust quotientWord
//          final int diff = multipyAndSubtract(divisor, quotientWord, offset, remainder);
//          if (remainder[offset + 1] < 0) {           // The quotiendWord occurred to be too great
          if (multipyAndSubtract(divisor, quotientWord, offset, remainder) < 0) {
            quotientWord--;                               // decrease it
            addDivisorBack(divisor, remainder, offset);   // Add divisor * 1 back
          }
        }

        quotient[offset++] = (int)quotientWord;          // The next word of the quotient
      } while (offset <= 4 /* && !isEmpty(remainder) */ );    // TODO here - не ходить по всему, а проверять только ту часть, которая м.б. != 0
//    } // (!isEmpty(remainder)) {

    if (greaterThanHalfOfDivisor_3(remainder, divisor, offset))
      return 1;

    return 0;

  } // private static long divideArrays(int[] dividend, int[] divisor, int[] quotient) {

  /**
   * Subtracts the divisor from the dividend to obtain the remainder for the first iteration
   * @param divisor unpacked mantissa of the divisor, 1 + 4 x 32 bits, implicit integer 1 in divisor[0]
   * @param remainder unpacked mantissa of the dividend, 2 + 8 x 32 bits, implicit integer 1 in divisor[1]
   */
  private static void subtractDivisor(int[] divisor, int[] remainder) {
    long carry = 0;
    for (int i = 5; i >= 1; i--) {
      final long difference = (remainder[i] & LOWER_32_BITS) - (divisor[i - 1] & LOWER_32_BITS) + carry;;
      remainder[i] = (int)difference;
      carry = difference >> 32;
    }
  } // private static void subtractDivisor(int[] divisor, int[] remainder) {

  private static long divideUnsignedLongs(long dividend, long divisor) {
    final long dividendHi = dividend >>> 16;
    final long remainder = (dividendHi % divisor << 16) | (dividend & 0xFFFFL);
    return (dividendHi / divisor << 16) | (remainder / divisor);
  } // private static long divideUnsignedLongs(long dividend, long divisor) {

  /**
   * Divides a dividend, consisting of more than 64 bits (and less than 81 bits),
   * by the given divisor, that may contain up to 33 bits.
   * @param dividendHi the most significant 64 bits of the dividend
   * @param dividendLo the least significant 64 bits of the dividend
   * @param divisor the divisor
   * @return the quotient
   */
  private static long divide65bits(long dividendHi, long dividendLo, long divisor) {
    dividendHi = dividendHi << 48 | dividendLo >>> 16;  // 16 bits of dividendHi and 48 bits of dividendLo
    final long quotientHi = dividendHi / divisor;                  // The most significant 32 bits of the quotient
    final long remainder = ((dividendHi % divisor) << 16) | (dividendLo & 0xFFFF);
    final long quotientLo = remainder / divisor;                        // The least significant 16 bits of the quotient

    return quotientHi << 16 | quotientLo;
  } // private static long divide65bits(long dividendHi, long dividendLo, long divisor) {

  /**
   * Multiplies the divisor by a newly found word of quotient,
   * taking into account the position of the word in the quotient ({@code offset} is the index
   * of the given word in the array that contains the quotient being calculated),
   * and subtracts the product from the remainder, to prepare the remainder for the next iteration
   * <br>Uses static arrays
   * <b><i>BUFFER_10x32_B</i></b>
   * @param divisor unpacked mantissa of the divisor, 1 + 4 x 32 bits, implicit integer 1 in divisor[0]
   * @param quotientWord a newly found word (32 bits) of the quotient being computed
   * @param offset the position (index) of the given {@code quotientWord} in the future quotient,
   *    defines the position of the product, that is subtracted from the remainder, relative to the latter
   * @param remainder the remainder to subtract the product from
   */
  private static int multipyAndSubtract(int[] divisor, long quotientWord, int offset, int[] remainder) {
    offset += 5;
    long carry = 0;

    long difference = 0;
    for (int i = 4; i >= 0; i--) {
      final long product = quotientWord * (divisor[i] & LOWER_32_BITS) + carry;
      difference = remainder[offset] - product;
      remainder[offset--] = (int)difference;
      carry = product >>> 32;
      if ( (difference & LOWER_32_BITS) > ( ~(int)product & LOWER_32_BITS) )
         carry++;
    }
    return (int)difference;
  } // private static int multipyAndSubtract(int[] divisor, long quotientWord, int offset, int[] remainder) {

  /**
   * Adds the divisor, shifted by offset words, back to remainder, to correct the remainder in case when
   * preliminarily estimated word of quotient occurred to be too great
   * @param divisor unpacked mantissa of the divisor, 1 + 4 x 32 bits, implicit integer 1 in divisor[0]
   * @param remainder unpacked mantissa of the dividend, 2 + 8 x 32 bits, implicit integer 1 in divisor[1]
   * @param offset
   */
  private static void addDivisorBack(int[] divisor, int[] remainder, int offset) {
    offset += 5;                          // Index in reminder remainder
    long carry = 0;

    for (int idx = 4; idx >= 0; idx--) {  // Index in the divisor
      final long sum = (remainder[offset] & LOWER_32_BITS) + (divisor[idx] & LOWER_32_BITS) + carry;
      remainder[offset--] = (int)sum;
      carry = sum >>> 32;
    }
  } // private static void addDivisorBack(int[] divisor, int[] remainder, int offset) {

  private static boolean greaterThanHalfOfDivisor_3(int[] remainder, int[] divisor, int offset) {
    for (int idx = 0; idx < 4; idx++) {
//      final int cmp = Integer.compareUnsigned(
//            (remainder[offset] << 1) + (remainder[++offset] >>> 31),      // Doubled remainder
//            divisor[idx]                                                              // Greater than divisor
//          );
      final int cmp = Integer.compare( // 21.06.14 18:10:02 Экономим на спичках
          (remainder[offset] << 1) + (remainder[++offset] >>> 31) + Integer.MIN_VALUE,      // Doubled remainder
          divisor[idx] + Integer.MIN_VALUE                                                             // Greater than divisor
        );
      if (cmp > 0)
        return true;
      if (cmp < 0)
        return false;
    }
    final int cmp = Integer.compareUnsigned(
        (remainder[offset] << 1),      // Doubled remainder
        divisor[4]                                                              // Greater than divisor
      );
    return (cmp >= 0);
  } // private static boolean greaterThanHalfOfDivisor_3(int[] remainder, int[] divisor, int offset) {

  /**
   * Packs the unpacked value from words 1..4 of the given buffer into the mantissa of {@code q}
   * @param q the instance to operate on
   * @param buffer the buffer of at least 5 longs, containing an unpacked value of the mantissa
   * (the integer part (implicit unity) in buffer[0], the 128 bits of fractional part in the lower halves of buffer[1] -- buffer[4]
   * <br>Covered
   */
  private static void packMantissaFromWords_1to4(Quadruple q, int[] buffer) {
    q.mantLo = (buffer[4] & LOWER_32_BITS) | ((long)buffer[3] << 32);
    q.mantHi = (buffer[2] & LOWER_32_BITS) | ((long)buffer[1] << 32);
  } // private static void packMantissaFromWords_1to4(Quadruple q, int[] buffer) {

}
