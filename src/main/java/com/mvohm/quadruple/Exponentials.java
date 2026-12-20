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

  /** A value before the final rounding: {@code |words| * 2^lsbExponent} with the given sign */
  record Wide(boolean negative, long[] words, long lsbExponent) {
    Quadruple roundTo(Quadruple result) {
      return round(result, negative, words, lsbExponent);
    }
  }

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
    final long n = Math.round(x.doubleValue() * SCALED_INVERSE_LN2);
    final long k = n >> 8;
    final int j = (int)(n & 255);
    final long[] r = new long[3];
    final boolean rNegative = reduce(x, n, r);
    final long[] q = expm1OfSmall(r, rNegative, EXP_SERIES_LAST);
    final long[] e = {0, 0, 0, 1};                            // exp(r) = 1 + q
    if (rNegative) subtractFrom(e, q);
    else           addTo(e, q);
    final long[] t = {POWERS_OF_TWO[3 * j], POWERS_OF_TWO[3 * j + 1], POWERS_OF_TWO[3 * j + 2], 1};
    return new Wide(false, multiply(t, e), k - 384);          // 2^k * 2^(j/256) * exp(r), 384 fractional bits
  } // static Wide expWide(Quadruple x) {

  /** @return {@code exp(x) - 1} before the rounding, for a finite non-zero {@code EXPM1_MINUS_ONE_LIMIT <= x <= EXP_LIMIT} */
  static Wide expm1Wide(Quadruple x) {
    if (Math.abs(x.doubleValue()) < EXPM1_SERIES_LIMIT) {     // x * (1 + x * S(x))
      final long[] s = new long[3];
      final long p = unpack(x, s);
      final long[] r = shifted(s, p + 192, 3);                // |x| with 192 fractional bits
      final long[] xs = multiplyFractions(r, series(r, x.negative, LAST_FACTORIAL));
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
   * Computes {@code r = x - n * ln(2)/256}
   * @param r receives {@code |r|} with 192 fractional bits (truncated)
   * @return true if {@code r} is negative
   */
  private static boolean reduce(Quadruple x, long n, long[] r) {
    final long[] s = new long[3];
    final long p = unpack(x, s);
    final long[] difference = shifted(s, p + 256, 5);         // |x| with 256 fractional bits, |x| < 2^31
    final long[] product = multiply(new long[] {Math.abs(n)}, LN2_BY_256);   // |n| * ln(2)/256, the same scale
    boolean negative = x.negative;                            // n has the sign of x, or is 0
    if (subtractFrom(difference, product)) {
      negate(difference);
      negative = !negative;
    }
    r[0] = difference[1];
    r[1] = difference[2];
    r[2] = difference[3];
    return negative;
  } // private static boolean reduce(Quadruple x, long n, long[] r) {

  /**
   * @return {@code |exp(r) - 1| = |r + r^2 * S(r)|}, 192 fractional bits, for {@code |r| < 1/16}
   * (it has the sign of {@code r})
   */
  private static long[] expm1OfSmall(long[] r, boolean negative, int lastTerm) {
    final long[] q = multiplyFractions(multiplyFractions(r, r), series(r, negative, lastTerm));
    final long[] result = r.clone();
    if (negative) subtractFrom(result, q);                    // |r| - r^2 S(r) > 0
    else          addTo(result, q);
    return result;
  }

  /**
   * @return {@code S(r) = 1/2! + r/3! + r^2/4! + ... + r^(lastTerm-2)/lastTerm!}, 192 fractional bits,
   * for {@code |r| < 1/16}, by Horner's scheme; all partial sums are positive
   */
  private static long[] series(long[] r, boolean negative, int lastTerm) {
    long[] sum = inverseFactorial(lastTerm);
    for (int i = lastTerm - 1; i >= FIRST_FACTORIAL; i--) {
      final long[] term = multiplyFractions(r, sum);
      sum = inverseFactorial(i);
      if (negative) subtractFrom(sum, term);
      else          addTo(sum, term);
    }
    return sum;
  }

  /** @return a new array with {@code 1/n!}, 192 fractional bits */
  private static long[] inverseFactorial(int n) {
    final int i = 3 * (n - FIRST_FACTORIAL);
    return new long[] {INVERSE_FACTORIALS[i], INVERSE_FACTORIALS[i + 1], INVERSE_FACTORIALS[i + 2]};
  }

  /** @return {@code a * b} (truncated) for 192-bit fractions */
  private static long[] multiplyFractions(long[] a, long[] b) {
    final long[] product = multiply(a, b);
    return new long[] {product[3], product[4], product[5]};
  }

}
