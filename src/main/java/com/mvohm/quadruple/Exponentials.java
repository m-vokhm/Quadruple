/*

 Copyright 2026 M.Vokhmentsev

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

import static com.mvohm.quadruple.ExpTables.*;
import static com.mvohm.quadruple.Quadruple.EXPONENT_BIAS;
import static com.mvohm.quadruple.WideInt.*;


/**
 * The exponential functions for {@link QuadMath}: {@code exp(x)} and {@code expm1(x) = exp(x) - 1}.
 * <p>
 * {@code x = n * ln(2)/256 + r}, where {@code n = 256k + j} is the integer nearest to {@code x * 256/ln(2)}
 * and {@code |r| <= ~ln(2)/512 < 2^-8}; {@code r} is computed with 256 fractional bits ({@code |n| < 2^40})
 * and then truncated to 192. {@code exp(x) = 2^k * 2^(j/256) * exp(r)}, where {@code 2^(j/256)} is taken from a table
 * and {@code exp(r) = 1 + r + r^2 * S(r)}, {@code S(r) = sum(r^(i-2) / i!)}, {@code i = 2..15}, is computed with
 * fixed-point numbers with 192 fractional bits. The product is rounded once.
 * <p>
 * {@code expm1(x)} for {@code |x| < 1/16} is {@code x * (1 + x * S(x))} with {@code i = 2..27}, to keep the relative
 * precision for small {@code x}; otherwise it's {@code exp(x) - 1}, the subtraction being exact
 * (or skipped, if 1 is below the precision of {@code exp(x)}).
 * <p>
 * The relative error before the rounding is about {@code 2^-186}, i.e. less than {@code 2^-57} ulp of the result.
 */
final class Exponentials {

  private Exponentials() {}

  /** {@code exp(x)} overflows for {@code x > ~1.4885e9} and underflows to zero for {@code x < ~-1.4885e9} */
  static final double EXP_LIMIT = 1.5e9;
  /** {@code expm1(x)} rounds to {@code -1} for {@code x} less than this ({@code exp(x) < 2^-144}) */
  static final double EXPM1_MINUS_ONE_LIMIT = -100;
  /** {@code expm1(x)} is computed by its series for {@code |x|} less than this */
  static final double EXPM1_SERIES_LIMIT = 0.0625;
  /** {@code 256/ln(2)}; the precision of double is enough to find {@code n} */
  private static final double SCALED_INVERSE_LN2 = 256 / Math.log(2);
  /** The last term of {@code S(r)} for {@code |r| <= ~ln(2)/512 < 2^-9.5}: the first omitted term, {@code r^16/16!}, is less than {@code 2^-196} */
  private static final int EXP_SERIES_LAST = 15;
  /** The same for 256 fractional bits: {@code r^21/21! < 2^-265} */
  private static final int EXP_SERIES_LAST_WIDE = 20;
  /**
   * The steps of Horner's scheme for {@code S(r)} from the term {@code 1/n!} with this and greater {@code n} are computed
   * with 128 fractional bits: their errors, less than {@code 2^-127}, are multiplied by {@code r^n < 2^-76} in the result
   */
  private static final int EXP_SERIES_NARROW = 8;
  /** The same for {@code expm1(x)}, {@code |x| < 1/16}: the errors are multiplied by {@code x^(n-1) < 2^-76} relative to the result */
  private static final int EXPM1_SERIES_NARROW = 20;
  /**
   * The same for 256 fractional bits ({@code EXP_SERIES_LAST_WIDE}): the steps from {@code 1/n!} with this and greater
   * {@code n} are computed with 3 words, their errors, less than {@code 2^-191}, are multiplied by {@code r^n < 2^-76};
   * then with 2 words, the errors less than {@code 2^-127} are multiplied by {@code r^n < 2^-142}
   */
  private static final int EXP_SERIES_THREE_WORDS_WIDE = 8, EXP_SERIES_TWO_WORDS_WIDE = 15;
  /** {@code expm1(x) = 2^k * ... - 1} for greater {@code k} is computed without subtracting 1, which is below the precision */
  private static final int EXPM1_MAX_K_WITH_ONE = 200;

  /**
   * Assigns {@code exp(x)} to {@code result}, which may be the same instance as {@code x}
   * @return {@code result}
   */
  static Quadruple exp(Quadruple result, Quadruple x) {
    if (x.isNaN())
      return result.assignNaN();
    if (x.isInfinite())
      return x.negative ? assign(result, false, 0, 0, 0) : assign(result, false, INFINITY_EXPONENT, 0, 0);
    if (x.isZero())
      return assign(result, false, EXPONENT_BIAS, 0, 0);
    final double d = x.doubleValue();
    if (d > EXP_LIMIT)
      return assign(result, false, INFINITY_EXPONENT, 0, 0);
    if (d < -EXP_LIMIT)
      return assign(result, false, 0, 0, 0);
    return expWide(x).roundTo(result);
  } // static Quadruple exp(Quadruple result, Quadruple x) {

  /**
   * Assigns {@code exp(x) - 1} to {@code result}, which may be the same instance as {@code x}
   * @return {@code result}
   */
  static Quadruple expm1(Quadruple result, Quadruple x) {
    if (x.isNaN())
      return result.assignNaN();
    if (x.isInfinite())
      return x.negative ? assign(result, true, EXPONENT_BIAS, 0, 0) : assign(result, false, INFINITY_EXPONENT, 0, 0);
    if (x.isZero())
      return result.assign(x);
    final double d = x.doubleValue();
    if (d > EXP_LIMIT)
      return assign(result, false, INFINITY_EXPONENT, 0, 0);
    if (d < EXPM1_MINUS_ONE_LIMIT)
      return assign(result, true, EXPONENT_BIAS, 0, 0);
    return expm1Wide(x).roundTo(result);
  } // static Quadruple expm1(Quadruple result, Quadruple x) {

  /** @return {@code exp(x)} before the rounding, for a finite non-zero {@code |x| <= EXP_LIMIT} */
  static Wide expWide(Quadruple x) {
    final long[] s = new long[3];
    final long p = unpack(x, s);
    final long[] z = shifted(s, p + 256, 5);                  // |x| with 256 fractional bits, |x| < 2^31
    return expWide(x.negative, z, Math.round(x.doubleValue() * SCALED_INVERSE_LN2), 3);
  }

  /**
   * @return {@code exp(z)} before the rounding, with 512 fractional bits (the relative error is about {@code 2^-250}),
   * for {@code pow}
   * @param z {@code |z| < EXP_LIMIT} with 320 fractional bits, 6 words; it's overwritten
   */
  static Wide expWide320(boolean negative, long[] z) {
    double d = z[5] + (z[4] >>> 11) * 0x1p-53;
    if (negative) d = -d;
    return expWide(negative, z, Math.round(d * SCALED_INVERSE_LN2), 4);
  }

  /**
   * @return {@code exp(z) = 2^k * 2^(j/256) * exp(r)}, where {@code n = 256 k + j} and {@code r = z - n ln(2) / 256},
   * before the rounding, with {@code 128 * w} fractional bits
   * @param z {@code |z|}, {@code w + 2} words with {@code 64 * (w + 1)} fractional bits; it's overwritten
   * @param n {@code round(z * 256 / ln(2))}, maybe with an error of 1
   * @param w 3 or 4, the number of fractional words of the computation
   */
  private static Wide expWide(boolean zNegative, long[] z, long n, int w) {
    final long k = n >> 8;
    final int j = (int)(n & 255);
    final boolean rNegative = reduce(zNegative, z, n, w);
    final long[] r = WideInt.words(z, 1, w);                  // |r| with 64 * w fractional bits (truncated)
    final long[] q = w == 3 ? expm1OfSmall(r, rNegative, EXP_SERIES_LAST, WideInt.NO_NARROW_STEPS, EXP_SERIES_NARROW)
                            : expm1OfSmall(r, rNegative, EXP_SERIES_LAST_WIDE, EXP_SERIES_THREE_WORDS_WIDE, EXP_SERIES_TWO_WORDS_WIDE);
    final long[] e = w == 3 ? new long[] {0, 0, 0, 1} : new long[] {0, 0, 0, 0, 1};    // exp(r) = 1 + q
    if (rNegative) subtractFrom(e, q);
    else           addTo(e, q);
    final int i = w * j;
    final long[] t = w == 3                                   // 2^(j/256)
        ? new long[] {POWERS_OF_TWO[i], POWERS_OF_TWO[i + 1], POWERS_OF_TWO[i + 2], 1}
        : new long[] {POWERS_OF_TWO_WIDE[i], POWERS_OF_TWO_WIDE[i + 1], POWERS_OF_TWO_WIDE[i + 2], POWERS_OF_TWO_WIDE[i + 3], 1};
    return new Wide(false, multiply(t, e), k - 128 * w);      // 2^k * 2^(j/256) * exp(r)
  } // private static Wide expWide(boolean zNegative, long[] z, long n, int w) {

  /** @return {@code exp(x) - 1} before the rounding, for a finite non-zero {@code EXPM1_MINUS_ONE_LIMIT <= x <= EXP_LIMIT} */
  static Wide expm1Wide(Quadruple x) {
    if (Math.abs(x.doubleValue()) < EXPM1_SERIES_LIMIT) {     // x * (1 + x * S(x))
      final long[] s = new long[3];
      final long p = unpack(x, s);
      final long[] r = shifted(s, p + 192, 3);                // |x| with 192 fractional bits
      final long[] xs = multiplyFractions(r, series(r, x.negative, LAST_FACTORIAL, WideInt.NO_NARROW_STEPS, EXPM1_SERIES_NARROW));
      final long[] factor = {0, 0, 0, 1};
      if (x.negative) subtractFrom(factor, xs);
      else            addTo(factor, xs);
      return new Wide(x.negative, multiply(s, factor), p - 192);
    }
    final Wide e = expWide(x);                                // e^x = words * 2^(k - 384)
    final long k = e.lsbExponent() + 384;
    if (k > EXPM1_MAX_K_WITH_ONE)
      return e;
    final long m = Math.min(k, 0);                            // k >= -145 here
    final long[] difference = shifted(e.words(), k - m, 10);  // e^x * 2^(384 - m), up to 586 bits
    final long[] one = new long[10];                          // 2^(384 - m)
    one[(int)((384 - m) >>> 6)] = 1L << ((384 - m) & 63);
    final boolean negative = subtractFrom(difference, one);
    if (negative)
      negate(difference);
    return new Wide(negative, difference, m - 384);
  } // static Wide expm1Wide(Quadruple x) {

  /**
   * Replaces {@code |z|} with {@code |r|}, {@code r = z - n * ln(2)/256}
   * @param z {@code |z|} with {@code 64 * (w + 1)} fractional bits; receives {@code |r|}
   * @return true if {@code r} is negative
   */
  private static boolean reduce(boolean zNegative, long[] z, long n, int w) {
    final long[] product = multiply(new long[] {Math.abs(n)}, w == 3 ? LN2_BY_256 : LN2_BY_256_WIDE);   // The same scale
    boolean negative = zNegative;                             // n has the sign of z, or is 0
    if (subtractFrom(z, product)) {
      negate(z);
      negative = !negative;
    }
    return negative;
  } // private static boolean reduce(boolean zNegative, long[] z, long n, int w) {

  /**
   * @return {@code |exp(r) - 1| = |r + r^2 * S(r)|}, with {@code 64 * r.length} fractional bits, for {@code |r| < 1/16}
   * (it has the sign of {@code r})
   */
  private static long[] expm1OfSmall(long[] r, boolean negative, int lastTerm, int threeWordsFrom, int twoWordsFrom) {
    final long[] q = multiplyFractions(multiplyFractions(r, r), series(r, negative, lastTerm, threeWordsFrom, twoWordsFrom));
    final long[] result = r.clone();
    if (negative) subtractFrom(result, q);                    // |r| - r^2 S(r) > 0
    else          addTo(result, q);
    return result;
  }

  /**
   * @return {@code S(r) = 1/2! + r/3! + r^2/4! + ... + r^(lastTerm-2)/lastTerm!}, with {@code 64 * r.length} fractional bits,
   * for {@code |r| < 1/16}, by Horner's scheme, the steps from {@code 1/threeWordsFrom!} with 3 words (for 4-word {@code r}),
   * from {@code 1/twoWordsFrom!} with 2 words; all partial sums are positive
   */
  private static long[] series(long[] r, boolean negative, int lastTerm, int threeWordsFrom, int twoWordsFrom) {
    return WideInt.series(r, r.length == 3 ? INVERSE_FACTORIALS : INVERSE_FACTORIALS_WIDE, FIRST_FACTORIAL,
                          FIRST_FACTORIAL, lastTerm, 1, negative, threeWordsFrom, twoWordsFrom);
  }

  /** @return {@code a * b} (truncated) for fractions of the same length */
  private static long[] multiplyFractions(long[] a, long[] b) {
    return WideInt.words(multiply(a, b), a.length, a.length);
  }

}
