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
import static com.mvohm.quadruple.Quadruple.EXPONENT_OF_MAX_VALUE;
import static com.mvohm.quadruple.Quadruple.EXP_0D;
import static com.mvohm.quadruple.Quadruple.HIGH_BIT;
import static com.mvohm.quadruple.Quadruple.LOG2_10;
import static com.mvohm.quadruple.Quadruple.LOWER_32_BITS;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;
import java.nio.ByteOrder;

/**
 * Implementation of the conversions to and from {@code BigDecimal} and IEEE-754 quadruple,
 * and of the conversion of subnormal {@code double} values.
 */
final class Conversions {

  private Conversions() {}

  /** Just for convenience: 0x0000_0000_0000_7FFFL */
  private static final long LOWER_15_BITS     = 0x0000_0000_0000_7FFFL;
  /** Just for convenience: 0x0000_FFFF_FFFF_FFFFL */
  private static final long LOWER_48_BITS     = 0x0000_FFFF_FFFF_FFFFL;

  private static final int  IEEE754_EXPONENT_BIAS         = 16383; // 0x3FFF;
  private static final int  IEEE754_MAX_EXPONENT          = IEEE754_EXPONENT_BIAS;
  private static final int  IEEE754_MIN_NORMAL_EXPONENT   = -16382; // 0xFFFF_C002
  private static final int  IEEE754_MIN_EXPONENT          = IEEE754_MIN_NORMAL_EXPONENT - 112; //

  private static final long IEEE754_MINUS_ZERO_LEAD       = 0x8000_0000_0000_0000L;
  private static final long IEEE754_NAN_LEAD              = 0x7FFF_8000_0000_0000L;
  private static final long IEEE754_MINUS_INFINITY_LEAD   = 0xFFFF_0000_0000_0000L;
  private static final long IEEE754_INFINITY_LEAD         = 0x7FFF_0000_0000_0000L;
  private static final long IEEE754_EXPONENT_MASK         = 0x7FFF_0000_0000_0000L;

  /**
   * Implements {@link Quadruple#assign(BigDecimal)}.
   * @param q the instance to operate on
   * @param value the value to assign
   * @return {@code q} with the new value
   */
  static Quadruple assign(Quadruple q, BigDecimal value) {
    if (value.signum() == 0) return q.assignZero();
    q.negative = value.signum() < 0;

    BigInteger unscaled = value.unscaledValue().abs();  // U, value = U * 10^k
    final long k = -(long)value.scale();
    final long bits = unscaled.bitLength();             // b, 2^(b-1) <= U < 2^b

    final double log2 = bits + k * LOG2_10;             // log2(value) is in [log2 - 1, log2)
    if (log2 - 1 - RANGE_MARGIN >= EXPONENT_OF_MAX_VALUE - EXPONENT_BIAS + 1)  // >= 2^(max. exponent + 1), surely
      return q.assignInfinity(false);
    if (log2 + RANGE_MARGIN <= -(long)EXPONENT_BIAS - 128)  // <= MIN_VALUE / 2 = 2^(-bias - 128), surely
      return q.assignZero(false);
    if (Math.abs(k) >= MAX_TABLE_POWER)                 // Possible only for U with hundreds of millions of digits
      return assign(q, value.round(MC_TO_REDUCE));      // The error of the truncation is negligible, see below

    final int n = (int)Math.min(MAX_MANT_WORDS, (bits + 63) >>> 6);
    final long[] mant = mantissaOf(unscaled, bits, n);  // W, U ~= W * 2^(b - 64 * n)
    final long[] power = new long[WidePowersOfTen.ENTRY_SIZE - 1];
    final long powerExp = wideTenToPower(k, power);     // 10^k ~= M * 2^(p - 511)
    final long[] product = new long[n + POWER_WORDS];   // R = W * M', M' = the higher POWER_WORDS words of M, exactly
    UnsignedOps.multiplyFull(mant, 0, n, power, 0, POWER_WORDS, product);
    // value ~= R * 2^s, s = (b - 64 * n) + (p - (64 * POWER_WORDS - 1)), since 10^k ~= M' * 2^(p - (64 * POWER_WORDS - 1));
    // W >= 2^(64 * n - 1) and M' >= 2^(64 * POWER_WORDS - 1), so the highest bit of R is
    final long topBit = 64 * (n + POWER_WORDS) - 2 + (product[product.length - 1] < 0 ? 1 : 0); // t
    long exponent = topBit + (bits - 64 * n) + (powerExp - (64 * POWER_WORDS - 1)) + EXPONENT_BIAS;  // e = t + s + bias

    long lowBit = topBit - 128;                         // L, the lowest bit of the mantissa
    if (exponent > EXPONENT_OF_MAX_VALUE)
      return q.assignInfinity(false);
    if (exponent <= 0) {                                // Subnormal: the mantissa is shifted right by 1 - e
      lowBit += 1 - exponent;
      if (lowBit > topBit + 1)                          // < MIN_VALUE / 4
        return q.assignZero(false);
      exponent = 0;
    }

    long mantLo = bitsOf(product, lowBit);
    long mantHi = bitsOf(product, lowBit + 64);         // For a normal value, the bit t (the implicit unity) is not included
    if (roundsUpHalfUp(bitsOf(product, lowBit - 64), bitsOf(product, lowBit - 128), bitsOf(product, lowBit - 192))
        && ++mantLo == 0 && ++mantHi == 0)
      exponent++;                                       // 1.11..1 -> 10.00..0, or the greatest subnormal -> MIN_NORMAL
    if (exponent > EXPONENT_OF_MAX_VALUE)
      return q.assignInfinity(false);

    q.exponent = (int)exponent;
    q.mantHi = mantHi;
    q.mantLo = mantLo;
    return q;
  } // static Quadruple assign(Quadruple q, BigDecimal value) {

  /*
   * assign(BigDecimal): the value U * 10^k is computed as R * 2^s, where R = W * M (exactly),
   * W is the higher bits of U (at most MAX_MANT_WORDS words, the rest are truncated),
   * and M is the mantissa of 10^k from WidePowersOfTen.
   *
   * Error: the truncation of U to MAX_MANT_WORDS words gives a relative error less than 2^-319 (downwards),
   * the power of ten, being a product of at most 7 entries, each rounded to the nearest 512-bit value,
   * with each product truncated to 512 bits, has a relative error less than 2^-507, and its truncation
   * to POWER_WORDS words adds less than 2^-383. So the error of the result is less than 2^-318 * 2^129 = 2^-189
   * of its ulp (the mantissa has 129 bits; a subnormal one has less, and the error in its ulps is even smaller).
   * The truncation of the digits of U beyond MC_TO_REDUCE (if any) adds a relative error less than 10^-119 = 2^-395.
   * The javadoc requires rounding up for the values at the midpoint between two adjacent Quadruple values
   * and above it, and rounding down for the values below the midpoint by more than 1e-40 ulp (~2^-133),
   * so the computed value gets rounded up if the discarded part is >= 1/2 - 2^-160 ulp.
   */

  /** The margin for the rough estimate of the binary logarithm of the value */
  private static final int RANGE_MARGIN = 3;
  /** The limit of the powers of ten in WidePowersOfTen: {@code |k| < 3 * 2^28} */
  private static final long MAX_TABLE_POWER = 3L << 28;
  /** For the values with |k| >= MAX_TABLE_POWER: the unscaled value is truncated to 120 digits */
  private static final MathContext MC_TO_REDUCE = new MathContext(120, RoundingMode.DOWN);
  /** The maximum number of words of U used (the lower bits are truncated) */
  private static final int MAX_MANT_WORDS = 5;
  /** The number of the higher words of the mantissa of the power of ten used */
  private static final int POWER_WORDS = 6;
  /** Reads 8 bytes of a byte array as a big-endian long */
  private static final VarHandle BIG_ENDIAN_LONGS = MethodHandles.byteArrayViewVarHandle(long[].class, ByteOrder.BIG_ENDIAN);
  /** The lowest word of 1/2 - 2^-160 as a 192-bit binary fraction (the higher two words are 0x7FF..F and 0xFF..F) */
  private static final long ROUNDING_THRESHOLD_WORD_0 = 0xFFFF_FFFF_0000_0000L;

  /**
   * Returns the higher bits of {@code unscaled}, normalized: {@code n} words, most significant first,
   * with the highest bit set, so that {@code unscaled ~= result * 2^(bits - 64 * n)} (the lower bits are truncated)
   * @param unscaled a positive value
   * @param bits the bit length of {@code unscaled}
   * @param n {@code min(MAX_MANT_WORDS, ceil(bits / 64))}
   */
  private static long[] mantissaOf(BigInteger unscaled, long bits, int n) {
    final long[] mant = new long[n];
    if (bits < 64) {
      mant[0] = unscaled.longValue() << (64 - bits);
      return mant;
    }
    if (bits > 64 * (MAX_MANT_WORDS + 1)) {             // Leave the higher MAX_MANT_WORDS + 1 words
      unscaled = unscaled.shiftRight((int)(bits - 64 * (MAX_MANT_WORDS + 1)));
      bits = 64 * (MAX_MANT_WORDS + 1);
    }
    final byte[] bytes = unscaled.toByteArray();        // Big-endian, may have a leading zero byte
    final int m = (int)((bits + 63) >>> 6);             // The number of words, n or n + 1
    final long[] words = new long[m + 1];               // Most significant first, padded with a zero word
    int end = bytes.length;
    for (int w = m - 1; w > 0; w--) {                   // All but the highest one, 8 bytes each, from the end
      end -= 8;
      words[w] = (long)BIG_ENDIAN_LONGS.get(bytes, end);
    }
    final int topBytes = (int)((bits + 7) >>> 3) - 8 * (m - 1);  // The significant bytes of the highest word, 1..8
    final long top = end >= 8 ? (long)BIG_ENDIAN_LONGS.get(bytes, end - 8)  // The highest word is in bytes[0..end)
                              : (long)BIG_ENDIAN_LONGS.get(bytes, 0) >>> (64 - 8 * end);  // bytes.length >= 8, since bits >= 64
    words[0] = top & -1L >>> (64 - 8 * topBytes);       // Without the sign byte, if any
    final int shift = Long.numberOfLeadingZeros(words[0]);  // To normalize
    for (int w = 0; w < n; w++)
      mant[w] = shift == 0 ? words[w] : words[w] << shift | words[w + 1] >>> (64 - shift);
    return mant;
  } // private static long[] mantissaOf(BigInteger unscaled, long bits, int n) {

  /**
   * Decides the rounding half-up by the discarded part, which is {@code >= 1/2 - 2^-160} for the rounding up
   * @param fract2 the higher word of the discarded part (a binary fraction)
   * @param fract1 the next word
   * @param fract0 the next word
   * @return {@code true} if the mantissa is to be incremented
   */
  private static boolean roundsUpHalfUp(long fract2, long fract1, long fract0) {
    return fract2 < 0                                   // >= 1/2
        || fract2 == Long.MAX_VALUE && fract1 == -1L && Long.compareUnsigned(fract0, ROUNDING_THRESHOLD_WORD_0) >= 0;
  } // private static boolean roundsUpHalfUp(long fract2, long fract1, long fract0) {

  /**
   * Implements {@link Quadruple#bigDecimalValue()}.
   * @param q the instance to operate on
   * @return a {@code BigDecimal} holding the value of {@code q}
   */
  static BigDecimal bigDecimalValue(Quadruple q) {
    checkNaNInfinity(q);                                // Throws exception if the value is not convertible
    if (q.isZero()) return BigDecimal.ZERO;

    final long[] mant = new long[4];                    // Only the higher 3 words are used, the 4th one is 0
    final long exp2 = Formatter.normalizedMantissa(q, mant);  // x = mant * 2^(exp2 - 255)
    long exp10 = Math.multiplyHigh(exp2, Formatter.LOG10_2_FIXED);  // c = floor(exp2 * log10(2))

    final long[] product = new long[PRODUCT_WORDS];
    final long[] digits = new long[DIGIT_WORDS];
    long fractBits = scaleByPowerOfTen(mant, exp2, BD_DIGITS - 1 - exp10, product);  // G = x * 10^(99 - c)
    integerPart(product, fractBits, digits);
    if (compare(digits, TEN_TO_100) >= 0) {             // G >= 10^100, so x >= 10^(c + 1): 100 digits need 10^(98 - c)
      exp10++;
      fractBits = scaleByPowerOfTen(mant, exp2, BD_DIGITS - 1 - exp10, product);
      integerPart(product, fractBits, digits);
    }

    if (roundsUp(bitsOf(product, fractBits - 64), bitsOf(product, fractBits - 128), digits[0]))
      increment(digits);                                // May become 10^100, that's OK: it's 1 followed by zeros
    final long scale = BD_DIGITS - 1 - exp10 - stripZeros(digits);  // x ~= digits * 10^-scale
    return toBigDecimal(q.negative, digits, (int)scale);
  } // static BigDecimal bigDecimalValue(Quadruple q) {

  /*
   * bigDecimalValue(): for x = M * 2^e, with c = floor(e * log10(2)) (exact, see Formatter.LOG10_2_FIXED),
   * the decimal exponent of x is either c or c + 1. G = x * 10^(99 - c) is computed using WidePowersOfTen:
   * if its integer part is less than 10^100, it is the 100 digits of the result, otherwise G is recomputed
   * with c + 1. The fractional part of G decides the rounding.
   *
   * Error: the power of ten is a product of at most 7 entries of the table, each rounded to the nearest 512-bit value,
   * with each product truncated to 512 bits, and the product M * 10^k is computed exactly,
   * so the relative error of G is less than 16 * 2^-511, and since G < 2^337, the absolute error is less than 2^-170.
   * The javadoc allows either rounding for the values closer than 1e-20 to the midpoint between two 100-digit decimals,
   * and requires the exact midpoints to be rounded to even. So the values within NEAR_HALF = 2^-72 (2e-22) of a midpoint
   * are treated as midpoints and rounded to even, the rest are rounded to the nearest, and the error can't affect either.
   */

  /** The number of significant digits of the result of bigDecimalValue() */
  private static final int BD_DIGITS = 100;
  /** The number of words of the product {@code M * 10^k}: 3 words of the mantissa and 8 words of the power of ten */
  private static final int PRODUCT_WORDS = 11;
  /** The number of words of the integer part of G, {@code < 2 * 10^100 < 2^337} */
  private static final int DIGIT_WORDS = 6;
  /** 10^100, least significant word first */
  private static final long[] TEN_TO_100 = wordsOf(BigInteger.TEN.pow(BD_DIGITS), DIGIT_WORDS);

  /** The levels of {@link WidePowersOfTen}: the shift of the bit field of {@code |k|} that indexes the level */
  private static final int[] LEVEL_SHIFTS = {0, 8, 12, 16, 20, 24, 28};
  /** The levels of {@link WidePowersOfTen}: the mask of the bit field of {@code |k|} that indexes the level */
  private static final int[] LEVEL_MASKS  = {0xFF, 0xF, 0xF, 0xF, 0xF, 0xF, 0x3};
  /** The levels of {@link WidePowersOfTen}: the index of the first entry of the level */
  private static final int[] LEVEL_STARTS = {0, 256, 272, 288, 304, 320, 336};

  private static long[] wordsOf(BigInteger value, int count) {
    final long[] words = new long[count];
    for (int i = 0; i < count; i++)
      words[i] = value.shiftRight(64 * i).longValue();
    return words;
  } // private static long[] wordsOf(BigInteger value, int count) {

  /**
   * Multiplies {@code x = mant * 2^(exp2 - 255)} by {@code 10^k} and puts the product into {@code product}
   * (least significant word first), as a fixed-point number with the returned number of fractional bits
   * @param mant the normalized mantissa, the higher 3 words are used
   * @param exp2 the binary exponent of x
   * @param k the power of ten, {@code |k| < 3 * 2^28}
   * @param product a buffer of {@link #PRODUCT_WORDS} words for the result
   * @return the number of fractional bits in the product, so that {@code x * 10^k ~= product * 2^-result}
   */
  private static long scaleByPowerOfTen(long[] mant, long exp2, long k, long[] product) {
    final long[] power = new long[WidePowersOfTen.ENTRY_SIZE - 1];
    final long powerExp = wideTenToPower(k, power);     // 10^k ~= power * 2^(powerExp - 511)
    UnsignedOps.multiplyFull(mant, 0, 3, power, 0, power.length, product);  // mant[0..2] = mant * 2^-64
    return (255 - 64) + 511 - exp2 - powerExp;
  } // private static long scaleByPowerOfTen(long[] mant, long exp2, long k, long[] product) {

  /**
   * Finds {@code 10^k} as a product of at most 7 entries of {@link WidePowersOfTen}
   * @param k the power of ten, {@code |k| < 3 * 2^28}
   * @param power a buffer of 8 longs to hold the normalized 512-bit mantissa of the result
   * @return the binary exponent of the result: {@code 10^k ~= power * 2^(exp - 511)}
   */
  private static long wideTenToPower(long k, long[] power) {
    final long[] table = k >= 0 ? WidePowersOfTen.POS_POWERS_OF_10 : WidePowersOfTen.NEG_POWERS_OF_10;
    final long absK = Math.abs(k);
    power[0] = HIGH_BIT;                                // 1.0, for k == 0
    for (int w = 1; w < power.length; w++)
      power[w] = 0;
    long exp = 0;
    boolean first = true;
    for (int level = 0; level < LEVEL_SHIFTS.length; level++) {
      final int i = (int)(absK >>> LEVEL_SHIFTS[level]) & LEVEL_MASKS[level];
      if (i == 0) continue;                             // 10^0, nothing to multiply by
      final int idx = (LEVEL_STARTS[level] + i) * WidePowersOfTen.ENTRY_SIZE;  // The entry: exponent, 8 words of mantissa
      if (first) {                                      // The first non-trivial entry
        System.arraycopy(table, idx + 1, power, 0, power.length);
        exp = table[idx];
        first = false;
      } else {
        exp += table[idx] + UnsignedOps.multiply512(power, 0, table, idx + 1, power);
      }
    }
    return exp;
  } // private static long wideTenToPower(long k, long[] power) {

  /** Puts the integer part of the fixed-point {@code product} with {@code fractBits} fractional bits into {@code digits} */
  private static void integerPart(long[] product, long fractBits, long[] digits) {
    for (int i = 0; i < digits.length; i++)
      digits[i] = bitsOf(product, fractBits + 64 * i);
  } // private static void integerPart(long[] product, long fractBits, long[] digits) {

  /**
   * Returns 64 bits of the value in {@code words} (least significant word first, padded with zeros above),
   * starting from the given bit
   * @param lowBit the number of the lowest bit to return, {@code >= 0}
   */
  private static long bitsOf(long[] words, long lowBit) {
    final int wordIdx = (int)(lowBit >>> 6), shift = (int)lowBit & 63;
    final long lower = wordIdx < words.length ? words[wordIdx] : 0;
    if (shift == 0) return lower;
    final long upper = wordIdx + 1 < words.length ? words[wordIdx + 1] : 0;
    return lower >>> shift | upper << (64 - shift);
  } // private static long bitsOf(long[] words, long lowBit) {

  /** Compares two unsigned multi-word values of the same length, least significant word first */
  private static int compare(long[] a, long[] b) {
    for (int i = a.length - 1; i >= 0; i--)
      if (a[i] != b[i])
        return Long.compareUnsigned(a[i], b[i]);
    return 0;
  } // private static int compare(long[] a, long[] b) {

  /** The higher 8 bits of the second word of a fraction within NEAR_HALF = 2^-72 above 1/2 */
  private static final long NEAR_HALF_ABOVE = 0;
  /** The higher 8 bits of the second word of a fraction within NEAR_HALF = 2^-72 below 1/2 */
  private static final long NEAR_HALF_BELOW = 0xFF;

  /**
   * Decides the rounding half-even of the integer part of G by its fractional part
   * @param fract1 the higher word of the fractional part
   * @param fract0 the next word of the fractional part
   * @param lowestWord the least significant word of the integer part
   * @return {@code true} if the integer part is to be incremented
   */
  private static boolean roundsUp(long fract1, long fract0, long lowestWord) {
    final boolean nearHalf = fract1 == HIGH_BIT && fract0 >>> 56 == NEAR_HALF_ABOVE
                          || fract1 == ~HIGH_BIT && fract0 >>> 56 == NEAR_HALF_BELOW;
    return nearHalf ? (lowestWord & 1) != 0             // A midpoint, round to even
                    : fract1 < 0;                       // >= 1/2
  } // private static boolean roundsUp(long fract1, long fract0, long lowestWord) {

  /** Adds 1 to the multi-word value, least significant word first */
  private static void increment(long[] words) {
    for (int i = 0; i < words.length && ++words[i] == 0; i++);
  } // private static void increment(long[] words) {

  private static final int TEN_TO_9 = 1_000_000_000;

  /**
   * Removes the trailing decimal zeros of the non-zero multi-word value (least significant word first)
   * @return the number of the removed zeros
   */
  private static int stripZeros(long[] words) {
    int count = 0;
    while ((words[0] & 0x1FF) == 0 && remainder(words, TEN_TO_9) == 0) {  // 10^9 = 2^9 * 5^9
      divide(words, TEN_TO_9);
      count += 9;
    }
    while ((words[0] & 1) == 0 && remainder(words, 10) == 0) {
      divide(words, 10);
      count++;
    }
    return count;
  } // private static int stripZeros(long[] words) {

  /** The remainder of the division of the multi-word value (least significant word first) by {@code divisor < 2^31} */
  private static long remainder(long[] words, int divisor) {
    long r = 0;
    for (int i = words.length - 1; i >= 0; i--) {       // By 32-bit halves, so that r * 2^32 + half < 2^63
      r = (r << 32 | words[i] >>> 32) % divisor;
      r = (r << 32 | words[i] & LOWER_32_BITS) % divisor;
    }
    return r;
  } // private static long remainder(long[] words, int divisor) {

  /** Divides the multi-word value (least significant word first) by {@code divisor < 2^31}, discarding the remainder */
  private static void divide(long[] words, int divisor) {
    long r = 0;
    for (int i = words.length - 1; i >= 0; i--) {
      final long hi = r << 32 | words[i] >>> 32;
      final long qHi = hi / divisor;
      r = hi - qHi * divisor;
      final long lo = r << 32 | words[i] & LOWER_32_BITS;
      final long qLo = lo / divisor;
      r = lo - qLo * divisor;
      words[i] = qHi << 32 | qLo;
    }
  } // private static void divide(long[] words, int divisor) {

  /** Builds a {@code BigDecimal} with the given unscaled value (non-negative, least significant word first) and scale */
  private static BigDecimal toBigDecimal(boolean negative, long[] words, int scale) {
    int len = words.length;
    while (len > 1 && words[len - 1] == 0) len--;
    if (len == 1 && words[0] >= 0)                      // Fits in a long
      return BigDecimal.valueOf(negative ? -words[0] : words[0], scale);
    final byte[] bytes = new byte[8 * len];             // Big-endian
    for (int i = 0; i < len; i++) {
      final long w = words[len - 1 - i];
      for (int b = 0; b < 8; b++)
        bytes[8 * i + b] = (byte)(w >>> (56 - 8 * b));
    }
    return new BigDecimal(new BigInteger(negative ? -1 : 1, bytes), scale);
  } // private static BigDecimal toBigDecimal(boolean negative, long[] words, int scale) {

  /**
   * Implements {@link Quadruple#toIeee754Longs()}.
   * @param q the instance to operate on
   * @return the 128 bits of the nearest IEEE-754 quadruple value
   */
  static long[] toIeee754Longs(Quadruple q) {
    final long[] result = new long[2];
    if (q.exponent == EXPONENT_OF_INFINITY) {       // NaN or Infinity;
      result[0] = (q.mantHi != 0 || q.mantLo != 0 )? IEEE754_NAN_LEAD :
                                            q.negative ?
                                                IEEE754_MINUS_INFINITY_LEAD :
                                                IEEE754_INFINITY_LEAD;
      return result;
    }

    final int unbiasedExponent = q.unbiasedExponent();
    if (unbiasedExponent > IEEE754_MAX_EXPONENT) {
      result[0] = q.negative ?  IEEE754_MINUS_INFINITY_LEAD :
                              IEEE754_INFINITY_LEAD;
      return result;
    } else if (unbiasedExponent < IEEE754_MIN_EXPONENT - 1) {  // less than a half of the min subnormal: 0
      if (q.negative)
        result[0] = IEEE754_MINUS_ZERO_LEAD;
      return result;
    } else if (unbiasedExponent >= IEEE754_MIN_NORMAL_EXPONENT) {
      return makeNormal_IEEELongs(q, result);
    } else {
      return makeSubnormal_IEEELongs(q, result);
    }
  } // static long[] toIeee754Longs(Quadruple q) {

  /**
   * Implements {@link Quadruple#assignIeee754(long[])}.
   * @param q the instance to operate on
   * @param value the value to assign
   * @return {@code q} with the new value
   */
  static Quadruple assignIeee754(Quadruple q, long[] value) {
    if (value.length != 2)
      throw new IllegalArgumentException("the length of the input array must be 2, not " + value.length);

    q.negative = value[0] < 0;
    final int ieeeExponent = (int)((value[0] & IEEE754_EXPONENT_MASK) >>> 48);

    if (ieeeExponent == LOWER_15_BITS) {                                  // NaN or Infinity
      if (((value[0] & LOWER_48_BITS) | value[1]) != 0)                   // Significand is not 0: NaN
        return q.assignNaN();
      return q.assignInfinity(false);
    }

    if (ieeeExponent == 0) {                        // 0 or subnormal
      if (((value[0] & LOWER_48_BITS) | value[1]) == 0)                   // Significand is 0: 0 or -0
        return q.assignZero(false);
    }

    q.mantHi = value[0] & LOWER_48_BITS; q.mantLo = value[1];
    final int expDiff = EXPONENT_BIAS - IEEE754_EXPONENT_BIAS;
    if (ieeeExponent == 0) {                                              // Subnormal
      int shift = Long.numberOfLeadingZeros(q.mantHi) + 1;
      if (shift < 64) {                                                   // There are significant bits in the high word
        q.mantHi = q.mantHi << shift | q.mantLo >>> (64 - shift);
        q.mantLo <<= shift;
        q.exponent = expDiff + 17 - shift;
      } else if (shift == 64) {
        q.mantHi = q.mantLo;
        q.mantLo = 0;
        q.exponent = expDiff  + 17 - shift;
      } else {
        shift = Long.numberOfLeadingZeros(q.mantLo) + 1;
        q.mantHi = shift == 64? 0: q.mantLo << shift;                     // shift == 64 means it's smallest subnormal
        q.mantLo = 0;
        q.exponent = expDiff  + 17 - shift - 64;
      }
    } else {                                                              // normal
      q.mantHi = q.mantHi << 16 | q.mantLo >>> (48);
      q.mantLo <<= 16;
      q.exponent = ieeeExponent + expDiff;
    }
    return q;
  } // static Quadruple assignIeee754(Quadruple q, long[] value) {

  // Used by assign(double)

  /** Gets a subnormal double value as long (as {@code Double#doubleToLongBits(double)} returns,
   * but without sign bit) and sets the {@code exponent and mantHi} fields of {@code q} so that
   * the resulting value is equal to the original double value. {@code mantLo} field is expected to be cleared already.
   * @param q the instance to operate on
   * @param  doubleAsLong the original subnormal double value as long, with cleared sign bit
   * @return {@code q}, with exponent and mantHi set appropriately
   */
  static Quadruple makeQuadOfSubnormDoubleAsLong(Quadruple q, long doubleAsLong) {
    final int numOfZeros = Long.numberOfLeadingZeros(doubleAsLong); // sign is cleared, exponent is 0 -- so it's the number of zeros to the left of the most significant bit
    q.exponent = EXPONENT_BIAS - EXP_0D - (numOfZeros - 12);         // bias - position of MSB relative to implied high bit in normal double
    q.mantHi = numOfZeros < 63?                                   // msb to the normal position (to the left from the highest bit);
        doubleAsLong << numOfZeros + 1 :                          // for Double.MIN_VALUE (numOfZeros == 63) d << 64 would do nothing,
        0;                                                        // and its mantissa is 0 (only the implicit unity)
    return q;
  } // static Quadruple makeQuadOfSubnormDoubleAsLong(Quadruple q, long doubleAsLong) {

  // Used by bigDecimalValue()

  /**
   * Throws a {@code NumberFormatException} with an appropriate message
   * if we attempt to get a {@code BigDecimal} value of {@code NaN} or {@code Infinity}
   * @param q the instance to operate on
   */
  private static void checkNaNInfinity(Quadruple q) {
    if (q.exponent == EXPONENT_OF_INFINITY) {
      throw new NumberFormatException("Can't convert "
                  + (((q.mantHi | q.mantLo) != 0)? "NaN" :
                       q.negative? "NEGATIVE_INFINITY" : "POSITIVE_INFINITY")
                  + " to BigDecimal");
    }
  } // private static void checkNaNInfinity(Quadruple q) {

  /**
   * Converts the value of {@code this} instance to the value of the nearest IEEE-754
   * quadruple-precision number, represented as an array of two {@code long}s,
   * containing the 128 bits of the IEEE-754 quadruple, in the big-endian order,
   * for the case when the value of {@code q} falls in the range of normal IEEE-754 quadruple values.
   * @param q the instance to operate on
   * @param result -- the array of 2 longs that is to be filled with the 128 bits of the resulting IEEE-754 quadruple
   * @return the same input array filled with the bits of the resulting IEEE-754 quadruple
   */
  private static long[] makeNormal_IEEELongs(Quadruple q, long[] result) {
    int unbiasedExponent = q.unbiasedExponent();
    final long carry = (q.mantLo >>> 15) & 1L;            // The shifted-out bit
    long ieeeMantLo = (q.mantLo >>> 16) | (q.mantHi << 48); // Low-order 64 bits of the mantissa of IEEE-754 Quadruple
    long ieeeMantHi = q.mantHi >>> 16;                    // High-order 48 bits

    ieeeMantLo += carry;
    if (carry != 0 && ieeeMantLo == 0) {                  // Propagate carry
      if (++ieeeMantHi == 0x0001_0000_0000_0000L) {       // Mantissa overflow, need to adjust exponent
        unbiasedExponent++;
        ieeeMantHi  &= 0xFFFF_FFFF_FFFFL;                 // Clear this bit
      }
    }

    if (unbiasedExponent > IEEE754_MAX_EXPONENT) {        // Overflow, return infinity
      result[0] = q.negative ?  IEEE754_MINUS_INFINITY_LEAD :
                              IEEE754_INFINITY_LEAD;
      return result;
    }

    // Mantissa:
    result[1] = ieeeMantLo;
    result[0] = ieeeMantHi;
    // Exponent:
    final long biasedExponent = unbiasedExponent + IEEE754_EXPONENT_BIAS;
    result[0] |= biasedExponent << 48;                    // To high-order 16 bits (the highest remains 0)
    // Sign:
    if (q.negative)
      result[0] |= IEEE754_MINUS_ZERO_LEAD;               // sign bit

    return result;
  } // private static long[] makeNormal_IEEELongs(Quadruple q, long[] result) {

  /**
   * Converts the value of {@code this} instance to the value of the nearest IEEE-754
   * quadruple-precision number, represented as an array of two {@code long}s,
   * containing the 128 bits of the IEEE-754 quadruple, in the big-endian order,
   * for the case when the value of {@code q} falls in the range of subnormal IEEE-754 quadruple values.
   * @param q the instance to operate on
   * @param result -- the array of 2 longs that is to be filled with the 128 bits of the resulting IEEE-754 quadruple
   * @return the same input array filled with the bits of the resulting IEEE-754 quadruple
   */
  private static long[] makeSubnormal_IEEELongs(Quadruple q, long[] result) {
    final int unbiasedExponent = q.unbiasedExponent();
    long ieeeMantLo = (q.mantLo >>> 16) | (q.mantHi << 48); // Low-order 64 bits of the mantissa of IEEE-754 Quadruple
    // High-order 48 bits + implicit lead bit which is getting explicit for subnormals:
    long ieeeMantHi = (q.mantHi >>> 16) | 0x0001_0000_0000_0000L;

    final int shift =  IEEE754_MIN_NORMAL_EXPONENT - unbiasedExponent;
    final long shiftedOutBit = shift > 64?  (ieeeMantHi >>> (shift - 65)) & 1L:
                                            (ieeeMantLo >>> (shift - 1)) & 1L;
    if (shift >= 64) {
      ieeeMantLo = ieeeMantHi >>> (shift - 64);
      ieeeMantHi = 0;
    } else {
      ieeeMantLo = (ieeeMantLo >>> shift) | (ieeeMantHi << 64 - shift);
      ieeeMantHi = ieeeMantHi >>> shift;
    }
    ieeeMantLo += shiftedOutBit;
    if (shiftedOutBit != 0 && ieeeMantLo == 0)
      ieeeMantHi++;                           // If carry propagates to bit 0x0001_000.., it becomes the exponent, and that's all right
                                              // A subnormal becomes min normal
    result[1] = ieeeMantLo;
    result[0] = ieeeMantHi;                   //
    // Sign:
    if (q.negative)
      result[0] |= IEEE754_MINUS_ZERO_LEAD;           // sign bit

    return result;
  } // private static long[] makeSubnormal_IEEELongs(Quadruple q, long[] result) {


  /**
   * Splits the {@code long} items of the given array into bytes and returns
   * an array of bytes containing the bits of the original longs, in the big-endian order.
   * The most significant bit of {@code longs[0]} becomes the MSB of result[0], etc.
   * @param longs an array of longs to be split
   * @return an array of resulting bytes
   */
  static byte[] splitToBytes(long[] longs) {
    final byte[] bytes = new byte[longs.length * 8];
    for (int i = 0; i < longs.length; i++) {
      long currentLong = longs[i];
      for (int j = 7; j >= 0; j--) {
        bytes[i * 8 + j] = (byte) currentLong;
        currentLong >>>= 8;
      }
    }
    return bytes;
  } // static byte[] splitToBytes(long[] longs) {

  /**
   * Merges the {@code byte} items of the given array into longs, 8 bytes per each long, and returns
   * an array of longs containing the bits of the original bytes, in the big-endian order.
   * The most significant bit of {@code bytes[0]} becomes the MSB of result[0], etc.
   * @param bytes an array of bytes to be merged
   * @return an array of resulting longs
   */
  static long[] mergeBytesToLongs(byte[] bytes) {
    final long[] longs = new long[bytes.length / 8];
    for (int i = 0; i < longs.length; i++) {
      for (int j = 0; j < 8; j++) {
        longs[i] = (longs[i] << 8) | (bytes[i * 8 + j]) & 0xFFL;
      }
    }
    return longs;
  } // static long[] mergeBytesToLongs(byte[] bytes) {

}
