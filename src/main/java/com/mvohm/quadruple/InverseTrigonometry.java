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

import static com.mvohm.quadruple.LogTables.FIRST_INVERSE;
import static com.mvohm.quadruple.LogTables.INVERSES;
import static com.mvohm.quadruple.Quadruple.EXPONENT_BIAS;
import static com.mvohm.quadruple.TrigTables.*;
import static com.mvohm.quadruple.Trigonometry.oneMinus;
import static com.mvohm.quadruple.WideInt.*;

/**
 * The inverse trigonometric functions for {@link QuadMath}. All of them are computed as {@code atan2(y, x)}:
 * {@code atan x = atan2(x, 1)}, {@code asin x = atan2(x, sqrt(1 - x^2))}, {@code acos x = atan2(sqrt(1 - x^2), x)},
 * where {@code 1 - x^2 = (1 - |x|)(1 + |x|)} is computed exactly.
 * <p>
 * {@code atan2(y, x) = k pi/2 ± atan(t)}, {@code t = min(|x|, |y|) / max(|x|, |y|) <= 1}, with the wide division.
 * {@code atan t} for {@code t < 1/64} is {@code t (1 - t^2 A(t^2))}, {@code A(u) = sum((-u)^k / (2k + 3))},
 * with the relative precision of {@code t}; otherwise {@code atan t = atan c + atan s}, {@code c = j/128} from a table,
 * {@code s = (t - c) / (1 + t c)}, {@code |s| <= 1/256}, with 192 fractional bits; here {@code atan t > 2^-6},
 * so the error of the table, less than {@code 2^-192}, is less than {@code 2^-58} ulp.
 */
final class InverseTrigonometry {

  private InverseTrigonometry() {}

  /** The functions of one argument */
  static final int ATAN = 0, ASIN = 1, ACOS = 2;

  /**
   * The last denominators of the series {@code A(u)}: the omitted terms are less than {@code 2^-209} relative to the result
   * for {@code u < 2^-12}, and {@code 2^-214} for {@code u <= 2^-16} (where the result is greater than {@code 2^-6})
   */
  private static final int LAST_SMALL_DENOMINATOR = 33, LAST_TABLE_DENOMINATOR = 25;
  /**
   * The steps of Horner's scheme for {@code A(u)} from the term {@code 1/n} with this and greater {@code n} are computed
   * with 128 fractional bits: their errors, less than {@code 2^-127}, are multiplied by {@code u^((n-1)/2)}, less than
   * {@code 2^-84} for {@code u < 2^-12} and {@code 2^-80} for {@code u <= 2^-16}
   */
  private static final int SMALL_NARROW = 15, TABLE_NARROW = 11;
  private static final Wide ONE = new Wide(false, new long[] {1}, 0);

  /** Assigns {@code atan(x)}, {@code asin(x)} or {@code acos(x)} to {@code result} (may be the same instance as {@code x}) */
  static Quadruple compute(Quadruple result, Quadruple x, int function) {
    if (x.isNaN())
      return result.assignNaN();
    if (function == ATAN) {
      if (x.isInfinite())
        return quarterPis(2, x.negative).roundTo(result);
      if (x.isZero())
        return result.assign(x);
    } else {
      final long exponent = (x.exponent & 0xFFFF_FFFFL) - EXPONENT_BIAS;
      if (exponent > 0 || exponent == 0 && (x.mantHi | x.mantLo) != 0)    // |x| > 1, including infinities
        return result.assignNaN();
      if (exponent == 0)                                      // |x| = 1
        return function == ASIN ? quarterPis(2, x.negative).roundTo(result)
                                : x.negative ? quarterPis(4, false).roundTo(result) : assign(result, false, 0, 0, 0);
      if (x.isZero())
        return function == ASIN ? result.assign(x) : quarterPis(2, false).roundTo(result);
    }
    return wide(x, function).roundTo(result);
  } // static Quadruple compute(Quadruple result, Quadruple x, int function) {

  /** Assigns {@code atan2(y, x)} to {@code result} (may be the same instance as {@code y} or {@code x}), like {@code Math.atan2} */
  static Quadruple atan2(Quadruple result, Quadruple y, Quadruple x) {
    if (y.isNaN() || x.isNaN())
      return result.assignNaN();
    if (y.isZero())                                           // ±0 or ±pi, by the sign of x (-0 counts as negative)
      return x.negative ? quarterPis(4, y.negative).roundTo(result) : assign(result, y.negative, 0, 0, 0);
    if (x.isZero())
      return quarterPis(2, y.negative).roundTo(result);
    if (y.isInfinite())                                       // ±pi/2, or ±pi/4 and ±3pi/4 for infinite x
      return quarterPis(!x.isInfinite() ? 2 : x.negative ? 3 : 1, y.negative).roundTo(result);
    if (x.isInfinite())
      return x.negative ? quarterPis(4, y.negative).roundTo(result) : assign(result, y.negative, 0, 0, 0);
    return wide(y, x).roundTo(result);
  } // static Quadruple atan2(Quadruple result, Quadruple y, Quadruple x) {

  /** @return {@code atan(x)}, {@code asin(x)} or {@code acos(x)} before the rounding, for a finite non-zero {@code x}, {@code |x| < 1} for asin and acos */
  static Wide wide(Quadruple x, int function) {
    final long[] s = new long[3];
    final long p = unpack(x, s);
    final Wide a = new Wide(false, s, p);
    if (function == ATAN)
      return atan2(x.negative, a, false, ONE);
    if (function == ASIN)
      return atan2(x.negative, a, false, complement(s, p));
    return atan2(false, complement(s, p), x.negative, a);
  }

  /** @return {@code atan2(y, x)} before the rounding, for finite non-zero {@code x} and {@code y} */
  static Wide wide(Quadruple y, Quadruple x) {
    final long[] sy = new long[3], sx = new long[3];
    final long py = unpack(y, sy), px = unpack(x, sx);
    return atan2(y.negative, new Wide(false, sy, py), x.negative, new Wide(false, sx, px));
  }

  /** @return {@code sqrt(1 - x^2) = sqrt((1 - |x|)(1 + |x|))}, {@code |x| = s * 2^p < 1} */
  private static Wide complement(long[] s, long p) {
    final long[] x = shifted(s, p + 256, 5);                 // |x| with 256 fractional bits, exact for |x| >= 2^-128
    final long[] oneMinus = {0, 0, 0, 0, 1}, onePlus = {0, 0, 0, 0, 1};
    subtractFrom(oneMinus, x);
    addTo(onePlus, x);
    return sqrt(new Wide(false, multiply(oneMinus, onePlus), -512));
  }

  /** @return {@code atan2(y, x)} for positive magnitudes {@code y} and {@code x} with the given signs */
  private static Wide atan2(boolean yNegative, Wide y, boolean xNegative, Wide x) {
    final boolean steep = compareMagnitudes(y, x) > 0;      // |y| > |x|: atan2 = pi/2 - atan(|x| / |y|)
    final Wide a = atan(steep ? quotient(x, y) : quotient(y, x));
    int halfPis = steep ? 1 : 0;
    boolean subtract = steep;
    if (xNegative) {                                          // pi - (k pi/2 ± a)
      halfPis = 2 - halfPis;
      subtract = !subtract;
    }
    if (halfPis == 0)
      return new Wide(yNegative, a.words(), a.lsbExponent());
    final long[] result = multiply(PI_OVER_2, new long[] {halfPis});   // 256 fractional bits
    final long[] fixed = shifted(a.words(), a.lsbExponent() + 256, 6);
    if (subtract)
      subtractFrom(result, fixed);
    else
      addTo(result, fixed);
    return new Wide(yNegative, result, -256);
  } // private static Wide atan2(boolean yNegative, Wide y, boolean xNegative, Wide x) {

  /** @return {@code atan t} for a positive {@code t <= ~1} */
  private static Wide atan(Wide t) {
    final long[] tFixed = shifted(t.words(), t.lsbExponent() + 192, 4);   // t with 192 fractional bits, truncated
    if (tFixed[3] == 0 && tFixed[2] >>> 58 == 0) {           // t < 2^-6: the series, with the relative precision of t
      final long[] t3 = words(tFixed, 0, 3);
      final long[] u = multiplyFractions(t3, t3);
      final int top = bitLength(t.words()) - 1;
      final long[] significand = shifted(t.words(), 191 - top, 3);     // The upper 192 bits of t
      return new Wide(false, multiply(significand, oneMinus(u, series(u, LAST_SMALL_DENOMINATOR, SMALL_NARROW))),
                      t.lsbExponent() + top - 191 - 192);
    }
    final int j = (int)Math.min(((tFixed[3] << 8 | tFixed[2] >>> 56) + 1) >>> 1, LAST_ARCTANGENT);  // round(128 t), 2..128
    final long[] c = {0, 0, (long)j << 57, j >>> 7};          // j/128
    final long[] result = words(ARCTANGENTS, 3 * j, 3);      // atan c
    final long[] numerator = tFixed.clone();                  // |t - c|
    final boolean sNegative = subtractFrom(numerator, c);
    if (sNegative)
      negate(numerator);
    if (bitLength(numerator) == 0)
      return new Wide(false, result, -192);
    final long[] denominator = multiply(tFixed, c);           // 1 + t c, 384 fractional bits
    addTo(denominator, new long[] {0, 0, 0, 0, 0, 0, 1});
    final Wide s = divide(new Wide(false, numerator, -192), new Wide(false, denominator, -384), false);
    final long[] sFixed = shifted(s.words(), s.lsbExponent() + 192, 3);
    final long[] u = multiplyFractions(sFixed, sFixed);
    final long[] atanS = words(multiply(sFixed, oneMinus(u, series(u, LAST_TABLE_DENOMINATOR, TABLE_NARROW))), 3, 3);
    if (sNegative)
      subtractFrom(result, atanS);
    else
      addTo(result, atanS);
    return new Wide(false, result, -192);
  } // private static Wide atan(Wide t) {

  /**
   * @return {@code A(u) = sum((-u)^k / (2k + 3))}, {@code 2k + 3 <= last}, 192 fractional bits, by Horner's scheme,
   * the steps from {@code 1/narrowFrom} with 128 fractional bits
   */
  private static long[] series(long[] u, int last, int narrowFrom) {
    return WideInt.series(u, INVERSES, FIRST_INVERSE, 3, last, 2, true, narrowFrom);
  }

  /** @return {@code a / b}, or {@code a} if {@code b} is {@link #ONE} */
  private static Wide quotient(Wide a, Wide b) {
    return b == ONE ? a : divide(a, b, false);
  }

  /** Compares positive values; values equal in their upper 256 bits are considered equal */
  private static int compareMagnitudes(Wide a, Wide b) {
    final int topA = bitLength(a.words()) - 1, topB = bitLength(b.words()) - 1;
    final int byExponent = Long.compare(a.lsbExponent() + topA, b.lsbExponent() + topB);
    if (byExponent != 0)
      return byExponent;
    return compare(shifted(a.words(), 255 - topA, 4), shifted(b.words(), 255 - topB, 4));
  }

  /** @return {@code n pi/4} with the given sign, 257 fractional bits */
  private static Wide quarterPis(int n, boolean negative) {
    return new Wide(negative, multiply(PI_OVER_2, new long[] {n}), -257);
  }

}
