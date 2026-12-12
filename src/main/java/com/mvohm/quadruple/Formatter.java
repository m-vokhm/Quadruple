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

import static com.mvohm.quadruple.Quadruple.EXPONENT_BIAS;
import static com.mvohm.quadruple.Quadruple.EXPONENT_OF_INFINITY;
import static com.mvohm.quadruple.Quadruple.HIGH_BIT;

/**
 * Implementation of {@code toString()} and {@code toHexString()}.
 */
final class Formatter {

  private Formatter() {}

  /** The number of significant digits in the result of toString() */
  private static final int SIGNIFICANT_DIGITS = 40;

  /** The number of decimal digits that are found at once */
  private static final int DIGITS_PER_CHUNK = 18;

  /**
   * {@code log10(2) * 2^64}, rounded down, to find {@code floor(e * log10(2))} as the higher 64 bits
   * of the product {@code e * LOG10_2_FIXED}. For all the binary exponents of {@code Quadruple}
   * (including the subnormal ones), the result is exact (checked by exhaustive search;
   * the closest to an integer is {@code e * log10(2)} for {@code e = ±1923400330}, at 1.2e-11 from it,
   * which is beyond the precision of a {@code double} computation).
   */
  static final long LOG10_2_FIXED = 0x4d10_4d42_7de7_fbccL;

  /** Powers of ten that fit in a long, 10^0 .. 10^18 */
  private static final long[] LONG_POWERS_OF_10 = {
    1L, 10L, 100L, 1_000L, 10_000L, 100_000L, 1_000_000L, 10_000_000L, 100_000_000L, 1_000_000_000L,
    10_000_000_000L, 100_000_000_000L, 1_000_000_000_000L, 10_000_000_000_000L, 100_000_000_000_000L,
    1_000_000_000_000_000L, 10_000_000_000_000_000L, 100_000_000_000_000_000L, 1_000_000_000_000_000_000L,
  };

  /**
   * The threshold for rounding up: the fraction after the last digit, as a 256-bit binary fraction,
   * is compared with {@code 1/2 - 2^-100}, so that exact halves (that are computed with an error
   * of about 2^-117 of the unit of the last digit, in either direction) get rounded up.
   * The value is the lower bits of the second word of the threshold (its first word is {@code Long.MAX_VALUE}).
   */
  private static final long ROUNDING_THRESHOLD_WORD_1 = -(1L << 28);

  /** The maximum length of the result: sign, 40 digits, point, 'e', sign of the exponent, 9 digits of the exponent */
  private static final int MAX_LENGTH = 1 + SIGNIFICANT_DIGITS + 1 + 2 + 9;

  /**
   * Implements {@link Quadruple#toString()}: returns a decimal string representation of the value of {@code q}:
   * 40 significant digits, rounded half-up, in the form {@code [-]d.ddd...de(+|-)nn}.
   * <p>
   * For a value {@code v = M * 2^e} (with a mantissa {@code 1 <= M < 2}), the decimal exponent is
   * either {@code c = floor(e * log10(2))} or {@code c + 1}. {@code G = v * 10^-c}, computed with 256-bit
   * precision using {@link PowersOfTen}, is in the range {@code [1, 20)}: its integer part gives the first one or two
   * digits (and decides between {@code c} and {@code c + 1}), its fractional part gives the rest of the digits,
   * 18 digits at a time, by multiplying it by {@code 10^18}.
   * @param q the instance to operate on
   * @return the string representation of the value
   */
  static String toString(Quadruple q) {

    if (q.exponent == EXPONENT_OF_INFINITY)                          // infinity or NaN
      return ((q.mantHi | q.mantLo) != 0)? "NaN" : (q.negative)? "-Infinity" : "Infinity";

    if ((q.exponent | q.mantHi | q.mantLo) == 0)                    // 0.0 / -0.0
      return q.negative? "-0.0" : "0.0";

    final long[] mant = new long[4];                                 // The mantissa, 256 bits, normalized
    final long exp2 = normalizedMantissa(q, mant);                   // v = mant * 2^(exp2 - 255)
    final long exp10 = Math.multiplyHigh(exp2, LOG10_2_FIXED);       // c = floor(exp2 * log10(2))

    final long[] power = new long[4];
    final long powerExp = powerOfTen(-exp10, power);                 // 10^-c = power * 2^(powerExp - 255)
    final long gExp = exp2 + powerExp + UnsignedOps.multiply256(mant, 0, power, 0, mant); // G = mant * 2^(gExp - 255)

    final char[] chars = new char[MAX_LENGTH];
    int pos = 0;
    if (q.negative) chars[pos++] = '-';
    // The digits are put starting from pos + 1, to move the first one to pos and put the point after it at the end.
    // G >= 1 mathematically, but for v = 10^c it may be computed as 0.99..9 (gExp == -1): then the digits are 099..9,
    // and the rounding makes them 100..0
    final int intPart = gExp < 0 ? 0 : (int)(mant[0] >>> (63 - gExp));  // 0..19, gExp is -1..4
    int digitPos = pos + 1;
    long decimalExp = exp10;
    if (intPart >= 10) {                                             // Two digits before the point, the exponent is c + 1
      chars[digitPos++] = '1';
      chars[digitPos++] = (char)('0' + intPart - 10);
      decimalExp++;
    } else {
      chars[digitPos++] = (char)('0' + intPart);
    }

    if (gExp >= 0)
      shiftLeft(mant, (int)gExp + 1);                                // The fractional part of G, 256 bits
    final int lastDigitPos = pos + SIGNIFICANT_DIGITS;               // Fill up to the 40th digit
    while (digitPos <= lastDigitPos) {
      final int count = Math.min(DIGITS_PER_CHUNK, lastDigitPos + 1 - digitPos);
      putDigits(chars, digitPos, count, multiplyFraction(mant, LONG_POWERS_OF_10[count]));
      digitPos += count;
    }

    if (mant[0] < 0 || mant[0] == Long.MAX_VALUE && Long.compareUnsigned(mant[1], ROUNDING_THRESHOLD_WORD_1) >= 0)
      decimalExp += addCarry(chars, pos + 1, lastDigitPos);          // Round up; 9.99..9 -> 1.00..0 needs exponent + 1

    chars[pos] = chars[pos + 1];                                     // The first digit
    chars[pos + 1] = '.';
    pos = lastDigitPos + 1;
    chars[pos++] = 'e';
    chars[pos++] = decimalExp < 0 ? '-' : '+';
    pos = putExponent(chars, pos, Math.abs(decimalExp));
    return new String(chars, 0, pos);
  } // static String toString(Quadruple q) {

  /**
   * Puts the mantissa of the given value, normalized (with the highest bit set), into the 4 words of {@code mant}
   * and returns the binary exponent of the value (unbiased), so that the value is {@code mant * 2^(exp - 255)}
   * @param q a finite non-zero value, normal or subnormal
   * @param mant a buffer of 4 longs for the mantissa
   * @return the unbiased binary exponent of the value
   */
  static long normalizedMantissa(Quadruple q, long[] mant) {
    long mantHi = q.mantHi, mantLo = q.mantLo;
    if (q.exponent != 0) {                                           // Normal: 1.mantissa * 2^(exponent - bias)
      mant[0] = HIGH_BIT | mantHi >>> 1;
      mant[1] = mantHi << 63 | mantLo >>> 1;
      mant[2] = mantLo << 63;
      mant[3] = 0;
      return (q.exponent & 0xFFFF_FFFFL) - EXPONENT_BIAS;
    }
    // Subnormal: 0.mantissa * 2^(1 - bias), mantissa != 0
    final int lz = mantHi != 0 ? Long.numberOfLeadingZeros(mantHi) : 64 + Long.numberOfLeadingZeros(mantLo);
    if (lz >= 64) {
      mantHi = mantLo << (lz - 64);
      mantLo = 0;
    } else if (lz > 0) {
      mantHi = mantHi << lz | mantLo >>> (64 - lz);
      mantLo <<= lz;
    }
    mant[0] = mantHi;
    mant[1] = mantLo;
    mant[2] = mant[3] = 0;
    return -(long)EXPONENT_BIAS - lz;
  } // private static long normalizedMantissa(Quadruple q, long[] mant) {

  /**
   * Finds {@code 10^k} as a product of at most 4 entries of {@link PowersOfTen},
   * for {@code |k| = a * 2^24 + b * 2^16 + c * 2^8 + d}
   * @param k the power of ten, {@code |k| < 39 * 2^24}
   * @param power a buffer of 4 longs to hold the normalized 256-bit mantissa of the result
   * @return the binary exponent of the result: {@code 10^k ~= power * 2^(exp - 255)}
   */
  private static long powerOfTen(long k, long[] power) {
    final long[] table = k >= 0 ? PowersOfTen.POS_POWERS_OF_10 : PowersOfTen.NEG_POWERS_OF_10;
    final long absK = Math.abs(k);
    power[0] = HIGH_BIT;                                             // 1.0, for k == 0
    power[1] = power[2] = power[3] = 0;
    long exp = 0;
    boolean first = true;
    for (int level = 0; level < 4; level++) {
      final int i = (int)(absK >>> (8 * level)) & 0xFF;
      if (i == 0) continue;                                          // 10^0, nothing to multiply by
      final int idx = (256 * level + i) * PowersOfTen.ENTRY_SIZE;    // The entry: exponent, 4 words of mantissa
      if (first) {                                                   // The first non-trivial entry
        System.arraycopy(table, idx + 1, power, 0, 4);
        exp = table[idx];
        first = false;
      } else {
        exp += table[idx] + UnsignedOps.multiply256(power, 0, table, idx + 1, power);
      }
    }
    return exp;
  } // private static long powerOfTen(long k, long[] power) {

  /**
   * Shifts the 256-bit value in the buffer to the left by the given number of bits, discarding the higher bits
   * @param buffer the value, 4 words
   * @param shift the number of bits, 1..63
   */
  private static void shiftLeft(long[] buffer, int shift) {
    buffer[0] = buffer[0] << shift | buffer[1] >>> (64 - shift);
    buffer[1] = buffer[1] << shift | buffer[2] >>> (64 - shift);
    buffer[2] = buffer[2] << shift | buffer[3] >>> (64 - shift);
    buffer[3] = buffer[3] << shift;
  } // private static void shiftLeft(long[] buffer, int shift) {

  /**
   * Multiplies a 256-bit binary fraction (in {@code [0, 1)}) by the given factor,
   * leaves the fractional part of the product in the buffer and returns its integer part
   * @param fraction the fraction, 4 words
   * @param factor a positive factor, {@code <= 10^18}
   * @return the integer part of the product, {@code < factor}
   */
  private static long multiplyFraction(long[] fraction, long factor) {
    long lo, hi, sum, carry;
    lo = fraction[3] * factor;
    carry = UnsignedOps.unsignedMultiplyHigh(fraction[3], factor);
    fraction[3] = lo;
    for (int i = 2; i >= 0; i--) {
      lo = fraction[i] * factor;
      hi = UnsignedOps.unsignedMultiplyHigh(fraction[i], factor);
      sum = lo + carry;
      fraction[i] = sum;
      carry = hi + UnsignedOps.carry(lo, carry, sum);
    }
    return carry;
  } // private static long multiplyFraction(long[] fraction, long factor) {

  /** Puts {@code count} decimal digits of {@code value} (with leading zeros) into {@code chars}, starting from {@code pos} */
  private static void putDigits(char[] chars, int pos, int count, long value) {
    for (int i = pos + count - 1; i >= pos; i--) {
      chars[i] = (char)('0' + value % 10);
      value /= 10;
    }
  } // private static void putDigits(char[] chars, int pos, int count, long value) {

  /**
   * Adds one to the decimal number made of the digits in {@code chars[from..to]}, propagating carry as needed
   * @return 1 if all the digits were 9s and the result became 100..00 (with the same number of digits), 0 otherwise
   */
  private static int addCarry(char[] chars, int from, int to) {
    for (int i = to; i >= from; i--) {                // starting with the lowest digit
      if (chars[i] != '9') {
        chars[i]++;
        return 0;
      }
      chars[i] = '0';                                 // 9 turns to 0, carry goes to the next higher digit
    }
    chars[from] = '1';                                // 99..99 -> 100..00
    return 1;
  } // private static int addCarry(char[] chars, int from, int to) {

  /** Puts the decimal digits of the exponent, at least two, into {@code chars} starting from {@code pos}, returns the position after them */
  private static int putExponent(char[] chars, int pos, long exp) {
    int count = 2;
    for (long p = 100; p <= exp; p *= 10)
      count++;
    putDigits(chars, pos, count, exp);
    return pos + count;
  } // private static int putExponent(char[] chars, int pos, long exp) {

  /** The length of the result of {@link #hexString}: the sign, 2 * 19 chars of the mantissa, 9 chars of the exponent, " ", " e" */
  private static final int HEX_STRING_LENGTH = 1 + 19 + 1 + 19 + 2 + 9;

  /**
   * Returns a String representing the given Quadruple as a sequence of hexadecimal records of its fields,
   * formatted as {@code (+/-)hex(mantHi) hex(mantLo) ehex(exponent)},
   * e.g. for -1.5 it will be {@code "-8000_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff"}.
   * Such strings are parsed back by {@link StringParser}.
   * @param q the Quadruple instance to format
   * @return the string with the contents of the fields
   */
  static String hexString(Quadruple q) {
    final char[] chars = new char[HEX_STRING_LENGTH];
    chars[0] = q.negative ? '-' : '+';
    int pos = putHex(chars, 1, q.mantHi, 16);
    chars[pos++] = ' ';
    pos = putHex(chars, pos, q.mantLo, 16);
    chars[pos++] = ' ';
    chars[pos++] = 'e';
    putHex(chars, pos, q.exponent, 8);
    return new String(chars);
  } // static String hexString(Quadruple q) {

  /**
   * Puts the given number of the lowest hexadecimal digits of the value into {@code chars}, starting from {@code pos},
   * with {@code '_'} between the groups of 4 digits
   * @return the position after the last digit
   */
  private static int putHex(char[] chars, int pos, long value, int digits) {
    for (int i = digits - 1; i >= 0; i--) {
      chars[pos++] = Character.forDigit((int)(value >>> (4 * i)) & 0xF, 16);
      if (i != 0 && (i & 3) == 0)
        chars[pos++] = '_';
    }
    return pos;
  } // private static int putHex(char[] chars, int pos, long value, int digits) {

}
