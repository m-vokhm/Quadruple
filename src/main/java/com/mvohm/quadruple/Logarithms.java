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
 */
final class Logarithms {

  private Logarithms() {}

  /** The bases of the logarithms */
  static final int NATURAL = 0, BINARY = 1, DECIMAL = 2;

  /** {@code log1p(x)} is computed by its series for {@code |x|} less than this */
  static final double LOG1P_SERIES_LIMIT = 1.0 / 128;
  /** The last term of {@code S(t)} for {@code |t| < 1/128}: {@code t^27/28 < 2^-193} */
  private static final int NEAR_ONE_SERIES_LAST = LAST_INVERSE;
  /** The last term of {@code S(t)} for {@code |t| <= 1/512}, when the absolute error matters: {@code t^22/23 < 2^-202} */
  private static final int SERIES_LAST = 22;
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

  /** @return the logarithm of a finite positive {@code x} to the given base, before the rounding */
  static Wide logWide(Quadruple x, int base) {
    final long[] s = new long[3];
    final long p = unpack(x, s);
    final Wide log = logWide(p + 128, new long[] {0, s[0], s[1], 1});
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
      return new Wide(x.negative, multiply(s, oneMinusTS(t, x.negative, NEAR_ONE_SERIES_LAST)), p - 192);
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
    return logWide(lsb + top, shifted(y, 192 - top, 4));      // m with 192 fractional bits, truncated
  } // static Wide log1pWide(Quadruple x) {

  /**
   * @return {@code log(2^e * m)} before the rounding
   * @param m 4 words, {@code 1 <= m < 2} with 192 fractional bits
   */
  private static Wide logWide(long e, long[] m) {
    if (e == -1 && m[2] >>> 58 == 0x3F) {                     // m >= 2 - 1/64: x = m/2 >= 1 - 1/128
      m = shifted(m, -1, 4);
      e = 0;
    }
    if (e == 0 && (m[3] == 0 || m[2] >>> 57 == 0)) {          // 1 - 1/128 <= x < 1 + 1/128: t * (1 - t * S(t)), t exact
      final long[] d = m.clone();
      final boolean tNegative = subtractFrom(d, new long[] {0, 0, 0, 1});
      if (tNegative)
        negate(d);
      final long[] t = {d[0], d[1], d[2]};
      return new Wide(tNegative, multiply(t, oneMinusTS(t, tNegative, NEAR_ONE_SERIES_LAST)), -384);
    }

    int j = (int)(((m[2] >>> 55) + 1) >>> 1);                 // round((m - 1) * 256)
    if (j == 256) {                                           // m close to 2: 2^(e+1) * m/2
      m = shifted(m, -1, 4);
      e++;
      j = 0;
    }
    final long[] d = m.clone();                               // m - c, c = 1 + j/256
    final boolean tNegative = subtractFrom(d, new long[] {0, 0, (long)j << 56, 1});
    if (tNegative)
      negate(d);
    long[] t = {d[0], d[1], d[2]};                            // |m - c| <= 1/512
    if (j != 0)
      t = divide(shifted(t, 8, 3), 256 + j);                  // |t| = |m - c| / c

    // e ln(2) + ln(c) + log1p(t), two's complement with 192 fractional bits
    final long[] sum = shifted(multiply(new long[] {Math.abs(e)}, LN2_BY_256), -56, 5);
    if (e < 0)
      negate(sum);
    final int i = 3 * j;
    addTo(sum, new long[] {LOGARITHMS[i], LOGARITHMS[i + 1], LOGARITHMS[i + 2]});
    final long[] log1p = multiply(t, oneMinusTS(t, tNegative, SERIES_LAST));    // 384 fractional bits, < 2^-8
    final long[] log1pFraction = {log1p[3], log1p[4], log1p[5]};
    if (tNegative) subtractFrom(sum, log1pFraction);
    else           addTo(sum, log1pFraction);
    final boolean negative = sum[4] < 0;
    if (negative)
      negate(sum);
    return new Wide(negative, sum, -192);
  } // private static Wide logWide(long e, long[] m) {

  /** @return {@code 1 - t * S(t)}, 4 words with 192 fractional bits, for {@code |t| < 1/128} */
  private static long[] oneMinusTS(long[] t, boolean tNegative, int lastTerm) {
    final long[] product = multiply(t, series(t, !tNegative, lastTerm));
    final long[] ts = {product[3], product[4], product[5]};
    final long[] factor = {0, 0, 0, 1};
    if (tNegative) addTo(factor, ts);
    else           subtractFrom(factor, ts);
    return factor;
  }

  /**
   * @return {@code S = 1/2 + r/3 + r^2/4 + ... + r^(lastTerm - 2)/lastTerm}, 192 fractional bits,
   * for {@code |r| < 1/128} (here {@code r = -t}), by Horner's scheme; all partial sums are positive
   */
  private static long[] series(long[] r, boolean negative, int lastTerm) {
    long[] sum = inverse(lastTerm);
    for (int i = lastTerm - 1; i >= FIRST_INVERSE; i--) {
      final long[] product = multiply(r, sum);
      final long[] term = {product[3], product[4], product[5]};
      sum = inverse(i);
      if (negative) subtractFrom(sum, term);
      else          addTo(sum, term);
    }
    return sum;
  }

  private static long[] inverse(int i) {
    final int k = 3 * (i - FIRST_INVERSE);
    return new long[] {INVERSES[k], INVERSES[k + 1], INVERSES[k + 2]};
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
