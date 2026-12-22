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

import static com.mvohm.quadruple.ExpTables.LN2_BY_256;
import static com.mvohm.quadruple.ExpTables.LN2_BY_256_WIDE;
import static com.mvohm.quadruple.LogTables.*;
import static com.mvohm.quadruple.Quadruple.EXPONENT_BIAS;
import static com.mvohm.quadruple.WideInt.*;


/**
 * The logarithmic functions for {@link QuadMath}: {@code log(x)}, {@code log2(x)}, {@code log10(x)} and
 * {@code log1p(x) = log(1 + x)}.
 * <p>
 * {@code x = 2^e * m}, {@code 1 <= m < 2}.
 * <p>
 * For {@code x} close to 1, {@code |x - 1| < 1/128} ({@code e = 0}, or {@code e = -1} with {@code m} close to 2,
 * which is turned into {@code m/2}), {@code t = x - 1} is exact, and {@code log(x) = t * (1 - t * S(t))},
 * {@code S(t) = sum((-t)^(i-2) / i)}, {@code i = 2..28}, keeps the relative precision.
 * <p>
 * Otherwise, {@code m = c * (1 + t)}, where {@code c = 1 + j/256} is the nearest to {@code m} ({@code j = 256}
 * is turned into {@code e + 1}, {@code m/2} and {@code j = 0}), and {@code t = (m - c) / c}, {@code |t| <= 1/512}.
 * Then {@code log(x) = e ln(2) + ln(c) + log1p(t)}, where {@code ln(c)} is taken from a table,
 * {@code log1p(t) = t - t^2 * S(t)} with {@code i = 2..22}; the sum is a fixed-point number with 192 fractional bits,
 * and its absolute value is at least {@code ~2^-7}.
 * <p>
 * {@code log2(x)} and {@code log10(x)} are {@code log(x)} multiplied by {@code 1/ln(2)} and {@code 1/ln(10)}.
 * {@code log1p(x)} for {@code |x| < 1/128} is {@code x * (1 - x * S(x))}; otherwise {@code 1 + x} is computed exactly
 * (or {@code x} is taken, if 1 is negligible), and its logarithm is found as described above.
 * <p>
 * The relative error before the rounding is less than about {@code 2^-183}, i.e. less than {@code 2^-54} ulp of the result.
 * <p>
 * For {@code pow}, the same is done with 256 fractional bits ({@link #logWide256(Quadruple)}), with longer series
 * and 256-bit tables.
 */
final class Logarithms {

  private Logarithms() {}

  /** The bases of the logarithms */
  static final int NATURAL = 0, BINARY = 1, DECIMAL = 2;

  /** {@code log1p(x)} is computed by its series for {@code |x|} less than this */
  static final double LOG1P_SERIES_LIMIT = 1.0 / 128;
  /** The last term of {@code S(t)} for {@code |t| < 1/128}: {@code t^27/28 < 2^-193} */
  private static final int NEAR_ONE_SERIES_LAST = 28;
  /** The last term of {@code S(t)} for {@code |t| <= 1/512}, when the absolute error matters: {@code t^22/23 < 2^-202} */
  private static final int SERIES_LAST = 22;
  /** The same for 256 fractional bits: {@code t^37/38 < 2^-264} */
  private static final int NEAR_ONE_SERIES_LAST_WIDE = 38;
  /** The same for 256 fractional bits: {@code t^30/31 < 2^-274} */
  private static final int SERIES_LAST_WIDE = 30;
  /**
   * The steps of Horner's scheme for {@code S(t)} from the term {@code 1/n} with this and greater {@code n}, for
   * {@code |t| < 1/128}, are computed with 128 fractional bits: their errors, less than {@code 2^-127}, are multiplied
   * by {@code t^(n-1) < 2^-77} relative to the result
   */
  private static final int NEAR_ONE_SERIES_NARROW = 12;
  /** The same for {@code |t| <= 1/512}: the absolute errors are multiplied by {@code t^n < 2^-81}, the result is greater than {@code 2^-8} */
  private static final int SERIES_NARROW = 9;
  /**
   * The same for 256 fractional bits, the steps with 3 words (the errors less than {@code 2^-191}) and with 2 words
   * (less than {@code 2^-127}): for {@code |t| < 1/128}, the errors are multiplied by {@code t^(n-1)}, less than
   * {@code 2^-77} and {@code 2^-140} relative to the result
   */
  private static final int NEAR_ONE_SERIES_THREE_WORDS_WIDE = 12, NEAR_ONE_SERIES_TWO_WORDS_WIDE = 21;
  /** The same for {@code |t| <= 1/512}: the absolute errors are multiplied by {@code t^n}, less than {@code 2^-81} and {@code 2^-153} */
  private static final int SERIES_THREE_WORDS_WIDE = 9, SERIES_TWO_WORDS_WIDE = 17;
  /** For {@code x} with greater exponents of the LSB, {@code log1p(x) == log(x)}: {@code 1/x < 2^-428} is negligible */
  private static final long LOG1P_NEGLIGIBLE_ONE_EXPONENT = 300;

  /**
   * Assigns the logarithm of {@code x} to the given base to {@code result}, which may be the same instance as {@code x}
   * @return {@code result}
   */
  static Quadruple log(Quadruple result, Quadruple x, int base) {
    if (x.isNaN() || x.negative && !x.isZero())
      return result.assignNaN();
    if (x.isZero())
      return assign(result, true, INFINITY_EXPONENT, 0, 0);
    if (x.isInfinite())
      return assign(result, false, INFINITY_EXPONENT, 0, 0);
    return logWide(x, base).roundTo(result);
  }

  /**
   * Assigns {@code log(1 + x)} to {@code result}, which may be the same instance as {@code x}
   * @return {@code result}
   */
  static Quadruple log1p(Quadruple result, Quadruple x) {
    if (x.isNaN())
      return result.assignNaN();
    if (x.isInfinite())
      return x.negative ? result.assignNaN() : assign(result, false, INFINITY_EXPONENT, 0, 0);
    if (x.isZero())
      return result.assign(x);
    if (x.negative) {
      final long exponent = x.exponent & 0xFFFF_FFFFL;
      if (exponent > EXPONENT_BIAS || exponent == EXPONENT_BIAS && (x.mantHi | x.mantLo) != 0)
        return result.assignNaN();                            // x < -1
      if (exponent == EXPONENT_BIAS)
        return assign(result, true, INFINITY_EXPONENT, 0, 0); // x == -1
    }
    return log1pWide(x).roundTo(result);
  } // static Quadruple log1p(Quadruple result, Quadruple x) {

  /**
   * @return the natural logarithm of a finite positive {@code x} with 256 fractional bits (for {@code x} close to 1,
   * with the relative precision of 256 bits), for {@code pow}
   */
  static Wide logWide256(Quadruple x) {
    final long[] s = new long[3];
    final long p = unpack(x, s);
    return logWide(p + 128, new long[] {0, 0, s[0], s[1], 1}, 4);
  }

  /** @return the logarithm of a finite positive {@code x} to the given base, before the rounding */
  static Wide logWide(Quadruple x, int base) {
    final long[] s = new long[3];
    final long p = unpack(x, s);
    final Wide log = logWide(p + 128, new long[] {0, s[0], s[1], 1}, 3);
    return switch (base) {
      case BINARY  -> new Wide(log.negative(), multiply(log.words(), INV_LN2), log.lsbExponent() - 256);
      case DECIMAL -> new Wide(log.negative(), multiply(log.words(), INV_LN10), log.lsbExponent() - 256);
      default      -> log;
    };
  }

  /** @return {@code log(1 + x)} before the rounding, for a finite non-zero {@code x > -1} */
  static Wide log1pWide(Quadruple x) {
    final long[] s = new long[3];
    final long p = unpack(x, s);
    if (Math.abs(x.doubleValue()) < LOG1P_SERIES_LIMIT) {     // x * (1 - x * S(x))
      final long[] t = shifted(s, p + 192, 3);                // |x| with 192 fractional bits
      final long[] ts = oneMinusTS(t, x.negative, NEAR_ONE_SERIES_LAST, WideInt.NO_NARROW_STEPS, NEAR_ONE_SERIES_NARROW);
      return new Wide(x.negative, multiply(s, ts), p - 192);
    }
    if (p > LOG1P_NEGLIGIBLE_ONE_EXPONENT)                    // x > 2^428, 1 is negligible
      return logWide(x, NATURAL);
    final long lsb = Math.min(p, 0);                          // 1 + x = y * 2^lsb exactly, lsb >= -137
    long[] y = shifted(s, p - lsb, 8);                        // Up to 429 bits
    final long[] one = shifted(new long[] {1}, -lsb, 8);
    if (x.negative) {                                         // 1 - |x|, |x| < 1
      subtractFrom(one, y);
      y = one;
    } else
      addTo(y, one);
    final int top = bitLength(y) - 1;
    return logWide(lsb + top, shifted(y, 192 - top, 4), 3);   // m with 192 fractional bits, truncated
  } // static Wide log1pWide(Quadruple x) {

  /**
   * @return {@code log(x)} for a positive {@code x} given as a {@code Wide} (its sign is ignored), with 192 fractional bits;
   * {@code x} is truncated to 193 bits
   */
  static Wide logWide(Wide x) {
    final int top = bitLength(x.words()) - 1;
    return logWide(x.lsbExponent() + top, shifted(x.words(), 192 - top, 4), 3);
  }

  /**
   * @return {@code log(1 + x)} for a positive {@code x} given as a {@code Wide} (its sign is ignored); for {@code x < 1/128},
   * with the relative precision of {@code x}, otherwise with 192 fractional bits
   */
  static Wide log1pWide(Wide x) {
    final long[] t = shifted(x.words(), x.lsbExponent() + 192, 4);   // x with 192 fractional bits, truncated
    if (t[3] == 0 && t[2] >>> 57 == 0) {                      // x < 1/128: x * (1 - x * S(x))
      final int top = bitLength(x.words()) - 1;
      final long[] significand = shifted(x.words(), 191 - top, 3);     // The upper 192 bits of x
      return new Wide(false, multiply(significand, oneMinusTS(WideInt.words(t, 0, 3), false, NEAR_ONE_SERIES_LAST,
                                                                 WideInt.NO_NARROW_STEPS, NEAR_ONE_SERIES_NARROW)),
                      x.lsbExponent() + top - 191 - 192);
    }
    return logWide(addPositive(x, new Wide(false, new long[] {1}, 0), false));
  }

  /**
   * @return {@code log(2^e * m)} before the rounding, with {@code 64 * w} fractional bits
   * (its relative precision is that for {@code x} close to 1)
   * @param m {@code w + 1} words, {@code 1 <= m < 2} with {@code 64 * w} fractional bits
   * @param w 3 or 4, the number of fractional words
   */
  private static Wide logWide(long e, long[] m, int w) {
    if (e == -1 && m[w - 1] >>> 58 == 0x3F) {                 // m >= 2 - 1/64: x = m/2 >= 1 - 1/128
      m = shifted(m, -1, w + 1);
      e = 0;
    }
    if (e == 0 && (m[w] == 0 || m[w - 1] >>> 57 == 0)) {      // 1 - 1/128 <= x < 1 + 1/128: t * (1 - t * S(t)), t exact
      final long[] d = m.clone();
      final boolean tNegative = subtractFrom(d, one(w));
      if (tNegative)
        negate(d);
      final long[] t = WideInt.words(d, 0, w);
      final int lastTerm = w == 3 ? NEAR_ONE_SERIES_LAST : NEAR_ONE_SERIES_LAST_WIDE;
      final long[] ts = w == 3 ? oneMinusTS(t, tNegative, lastTerm, WideInt.NO_NARROW_STEPS, NEAR_ONE_SERIES_NARROW)
                               : oneMinusTS(t, tNegative, lastTerm, NEAR_ONE_SERIES_THREE_WORDS_WIDE, NEAR_ONE_SERIES_TWO_WORDS_WIDE);
      return new Wide(tNegative, multiply(t, ts), -128 * w);
    }

    int j = (int)(((m[w - 1] >>> 55) + 1) >>> 1);             // round((m - 1) * 256)
    if (j == 256) {                                           // m close to 2: 2^(e+1) * m/2
      m = shifted(m, -1, w + 1);
      e++;
      j = 0;
    }
    final long[] d = m.clone();                               // m - c, c = 1 + j/256
    final long[] c = one(w);
    c[w - 1] = (long)j << 56;
    final boolean tNegative = subtractFrom(d, c);
    if (tNegative)
      negate(d);
    long[] t = WideInt.words(d, 0, w);                        // |m - c| <= 1/512
    if (j != 0)
      t = divide(shifted(t, 8, w), 256 + j);                  // |t| = |m - c| / c

    // e ln(2) + ln(c) + log1p(t), two's complement with 64 * w fractional bits
    final long[] sum = shifted(multiply(new long[] {Math.abs(e)}, w == 3 ? LN2_BY_256 : LN2_BY_256_WIDE), -56, w + 2);
    if (e < 0)
      negate(sum);
    addTo(sum, WideInt.words(w == 3 ? LOGARITHMS : LOGARITHMS_WIDE, w * j, w));
    final int lastTerm = w == 3 ? SERIES_LAST : SERIES_LAST_WIDE;
    final long[] ts = w == 3 ? oneMinusTS(t, tNegative, lastTerm, WideInt.NO_NARROW_STEPS, SERIES_NARROW)
                             : oneMinusTS(t, tNegative, lastTerm, SERIES_THREE_WORDS_WIDE, SERIES_TWO_WORDS_WIDE);
    final long[] log1p = multiply(t, ts);        // 128 * w fractional bits, < 2^-8
    final long[] log1pFraction = upperHalf(log1p, w);
    if (tNegative) subtractFrom(sum, log1pFraction);
    else           addTo(sum, log1pFraction);
    final boolean negative = sum[w + 1] < 0;
    if (negative)
      negate(sum);
    return new Wide(negative, sum, -64 * w);
  } // private static Wide logWide(long e, long[] m, int w) {

  /** @return 1 with {@code 64 * w} fractional bits, {@code w + 1} words */
  private static long[] one(int w) {
    final long[] one = new long[w + 1];
    one[w] = 1;
    return one;
  }

  /** @return {@code 1 - t * S(t)}, {@code w + 1} words with {@code 64 * w} fractional bits, for {@code |t| < 1/128}, {@code w = t.length} */
  private static long[] oneMinusTS(long[] t, boolean tNegative, int lastTerm, int threeWordsFrom, int twoWordsFrom) {
    final int w = t.length;
    final long[] ts = upperHalf(multiply(t, series(t, !tNegative, lastTerm, threeWordsFrom, twoWordsFrom)), w);
    final long[] factor = one(w);
    if (tNegative) addTo(factor, ts);
    else           subtractFrom(factor, ts);
    return factor;
  }

  /**
   * @return {@code S = 1/2 + r/3 + r^2/4 + ... + r^(lastTerm - 2)/lastTerm}, with {@code 64 * r.length} fractional bits,
   * for {@code |r| < 1/128} (here {@code r = -t}), by Horner's scheme, the steps from {@code 1/threeWordsFrom} with 3 words
   * (for 4-word {@code r}), from {@code 1/twoWordsFrom} with 2 words; all partial sums are positive
   */
  private static long[] series(long[] r, boolean negative, int lastTerm, int threeWordsFrom, int twoWordsFrom) {
    return WideInt.series(r, r.length == 3 ? INVERSES : INVERSES_WIDE, FIRST_INVERSE,
                          FIRST_INVERSE, lastTerm, 1, negative, threeWordsFrom, twoWordsFrom);
  }

  /** @return words {@code w..2w-1} of the product (the fractional product truncated to {@code w} words) */
  private static long[] upperHalf(long[] product, int w) {
    return WideInt.words(product, w, w);
  }

  /** @return {@code floor(x / divisor)} for {@code 0 < divisor < 2^31} */
  private static long[] divide(long[] x, int divisor) {
    final long[] quotient = new long[x.length];
    long remainder = 0;
    for (int j = x.length - 1; j >= 0; j--) {                 // By 32-bit halves
      long current = remainder << 32 | x[j] >>> 32;
      final long high = current / divisor;
      remainder = current % divisor;
      current = remainder << 32 | x[j] & 0xFFFF_FFFFL;
      quotient[j] = high << 32 | current / divisor;
      remainder = current % divisor;
    }
    return quotient;
  }

}
