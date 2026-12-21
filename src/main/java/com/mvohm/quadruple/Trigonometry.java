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

import static com.mvohm.quadruple.ExpTables.FIRST_FACTORIAL;
import static com.mvohm.quadruple.ExpTables.INVERSE_FACTORIALS;
import static com.mvohm.quadruple.Quadruple.EXPONENT_BIAS;
import static com.mvohm.quadruple.TrigTables.*;
import static com.mvohm.quadruple.WideInt.*;

/**
 * The trigonometric functions for {@link QuadMath}.
 * <p>
 * <b>Argument reduction</b> ({@link #reduce(Quadruple)}): {@code x = k pi/2 + r}, {@code |r| <= pi/4}, by the
 * Payne-Hanek method. For {@code |x| = s * 2^p}, {@code s < 2^129}, {@code x * 2/pi} modulo 4 is computed as the product
 * of {@code s} and a window of 512 bits of {@code 2/pi} ({@code TrigTables.TWO_OVER_PI}), starting from the bit
 * of the weight {@code 2^(p - 510)}: the higher bits only add multiples of 4 to the product, the lower ones,
 * less than {@code 2^-381}. The product has 510 fractional bits; the two bits above them give {@code k} modulo 4.
 * Since {@code |r| >= 2^-140.05} for any {@code x < 2^1024} (see {@code ReductionWorstCases} in the tests),
 * the relative error of {@code r} is less than {@code 2^-238}.
 * <p>
 * <b>sin and cos of the reduced argument</b> ({@code |r| <= pi/4}): for {@code |r| < 1/256},
 * {@code sin r = r (1 - r^2 S(r^2))} with the relative precision of {@code r}, {@code cos r = 1 - r^2 C(r^2)},
 * {@code S(u) = sum((-u)^k / (2k+3)!)}, {@code C(u) = sum((-u)^k / (2k+2)!)}. Otherwise {@code |r| = c + s},
 * {@code c = j/128} from a table, {@code |s| <= 1/256}, and {@code sin|r| = sin c cos s + cos c sin s},
 * {@code cos|r| = cos c cos s - sin c sin s}, with fixed-point numbers with 192 fractional bits; here
 * {@code sin|r| > 2^-8}, so that the error of the tables, less than {@code 2^-192}, is less than {@code 2^-56} ulp.
 * In both cases {@code u = r^2} or {@code s^2} is less than {@code 2^-16}, and the series are equally short.
 * {@code sin x} and {@code cos x} are {@code ±sin r} or {@code ±cos r}, depending on {@code k};
 * {@code tan x} is {@code sin r / cos r} or {@code -cos r / sin r}, the reciprocal is computed by Newton's method.
 */
final class Trigonometry {

  private Trigonometry() {}

  /** The functions */
  static final int SIN = 0, COS = 1, TAN = 2;
  private static final String[] NAMES = {"sin", "cos", "tan"};

  /** For the arguments with greater unbiased exponents, {@code |x| >= 2^1024}, the result is NaN */
  private static final long MAX_REDUCIBLE_EXPONENT = 1023;
  /** For the arguments with greater unbiased exponents, {@code |x| >= 2^128}, the checked versions throw an exception */
  private static final long MAX_MEANINGFUL_EXPONENT = 127;
  /** Below this {@code |r|}, {@code sin r} is computed by its series, with the relative precision of {@code r} */
  private static final double SERIES_LIMIT = 1.0 / 256;
  /**
   * The last factorials of the series S and C: for {@code u < 2^-16}, the omitted terms are less than {@code 2^-200}
   * relative to {@code sin r} or {@code sin s}, and {@code 2^-196} in {@code cos r} or {@code cos s} (where the absolute error
   * matters: {@code cos r > 0.7}, {@code cos s} is multiplied by {@code sin c})
   */
  private static final int LAST_SINE_FACTORIAL = 17, LAST_COSINE_FACTORIAL = 16;
  /**
   * The steps of Horner's scheme for the terms {@code k >= NARROW_STEP} (the sums starting from {@code u^k/n!})
   * are computed with 128 fractional bits: the error of the sum of the step {@code k} is multiplied by
   * {@code u^(k+1) < 2^-80} in the result, so that the errors less than {@code 2^-127} become less than {@code 2^-207}
   */
  private static final int NARROW_STEP = 4;

  /** Arguments less than this by magnitude ({@code < pi/4}) are not reduced */
  private static final double REDUCTION_THRESHOLD = 0.78;
  /** The number of words of the window of {@code 2/pi} */
  private static final int WINDOW_WORDS = 8;
  /** The number of fractional bits of {@code x * 2/pi} computed with the window */
  private static final int FRACTION_BITS = 64 * WINDOW_WORDS - 2;
  /** The weight of the least significant bit of {@code TWO_OVER_PI} is {@code 2^-TABLE_BITS} */
  private static final int TABLE_BITS = 64 * TWO_OVER_PI.length;

  /**
   * The reduced argument: {@code x = k pi/2 + r}
   * @param quadrant {@code k} modulo 4, 0..3
   * @param r {@code r} before the rounding, {@code |r| <= ~pi/4}
   */
  record Reduced(int quadrant, Wide r) {}

  /**
   * Assigns {@code sin(x)}, {@code cos(x)} or {@code tan(x)} to {@code result}, which may be the same instance as {@code x}
   * @param checked if true, throws an {@code ArithmeticException} for {@code |x| >= 2^128}
   * @return {@code result}
   */
  static Quadruple compute(Quadruple result, Quadruple x, int function, boolean checked) {
    if (x.isNaN() || x.isInfinite())
      return result.assignNaN();
    if (x.isZero())
      return function == COS ? assign(result, false, EXPONENT_BIAS, 0, 0) : result.assign(x);
    final long exponent = (x.exponent & 0xFFFF_FFFFL) - EXPONENT_BIAS;     // Very negative for subnormal values
    if (checked && exponent > MAX_MEANINGFUL_EXPONENT)
      throw new ArithmeticException(NAMES[function] + "(" + x + "): the argument is too large, its ulp is greater than pi/4,"
                                    + " so the result is meaningless");
    if (exponent > MAX_REDUCIBLE_EXPONENT)
      return result.assignNaN();
    return wide(x, function).roundTo(result);
  } // static Quadruple compute(Quadruple result, Quadruple x, int function, boolean checked) {

  /** @return {@code sin(x)}, {@code cos(x)} or {@code tan(x)} before the rounding, for a finite non-zero {@code |x| < 2^1024} */
  static Wide wide(Quadruple x, int function) {
    final Reduced reduced = reduce(x);
    final Wide r = reduced.r();
    final int quadrant = reduced.quadrant();
    if (function == TAN) {                                    // sin r / cos r or -cos r / sin r
      final Wide[] sinCos = sinCos(r, true, true);            // sin|r|, cos|r|, positive
      final boolean even = (quadrant & 1) == 0;
      return divide(even ? sinCos[0] : sinCos[1], even ? sinCos[1] : sinCos[0], r.negative() == even);
    }
    final int q = function == COS ? quadrant + 1 & 3 : quadrant;          // cos x = sin(x + pi/2)
    final boolean negative = (q & 2) != 0;                    // sin x = sin r, cos r, -sin r, -cos r
    if ((q & 1) == 0) {
      final Wide sin = sinCos(r, true, false)[0];
      return new Wide(negative != r.negative(), sin.words(), sin.lsbExponent());
    }
    final Wide cos = sinCos(r, false, true)[1];
    return new Wide(negative, cos.words(), cos.lsbExponent());
  } // static Wide wide(Quadruple x, int function) {

  /**
   * @return {@code sin|r|} (if {@code needSin}, otherwise null) and {@code cos|r|} (if {@code needCos}, otherwise null)
   * before the rounding, positive, for {@code |r| <= ~pi/4}
   */
  private static Wide[] sinCos(Wide r, boolean needSin, boolean needCos) {
    final long[] rFixed = shifted(r.words(), r.lsbExponent() + 192, 3);   // |r| with 192 fractional bits, truncated
    Wide sin = null, cos = null;
    if (rFixed[2] >>> 56 == 0) {                              // |r| < 2^-8: the series
      final long[] u = multiplyFractions(rFixed, rFixed);
      if (needSin) {
        final int top = bitLength(r.words()) - 1;
        final long[] significand = shifted(r.words(), 191 - top, 3);       // The upper 192 bits of |r|
        sin = new Wide(false, multiply(significand, oneMinus(u, series(u, 3, LAST_SINE_FACTORIAL))),
                       r.lsbExponent() + top - 191 - 192);
      }
      if (needCos)
        cos = new Wide(false, oneMinus(u, series(u, 2, LAST_COSINE_FACTORIAL)), -192);
      return new Wide[] {sin, cos};
    }
    final int j = (int)(((rFixed[2] >>> 56) + 1) >>> 1);     // round(|r| * 128), 1..101
    final long[] s = rFixed.clone();                          // s = |r| - j/128
    final boolean sNegative = subtractFrom(s, new long[] {0, 0, (long)j << 57});
    if (sNegative)
      negate(s);
    final long[] u = multiplyFractions(s, s);
    final long[] cosS = oneMinus(u, series(u, 2, LAST_COSINE_FACTORIAL));    // 4 words
    final long[] sinS = upper(multiply(s, oneMinus(u, series(u, 3, LAST_SINE_FACTORIAL))), 3, 4);
    final long[] sinC = words(SINES, 3 * j, 3), cosC = words(COSINES, 4 * j, 4);
    if (needSin) {                                            // sin c cos s +- cos c sin s
      final long[] sinR = upper(multiply(sinC, cosS), 3, 4);
      final long[] cosCSinS = upper(multiply(cosC, sinS), 3, 4);
      if (sNegative)
        subtractFrom(sinR, cosCSinS);
      else
        addTo(sinR, cosCSinS);
      sin = new Wide(false, sinR, -192);
    }
    if (needCos) {                                            // cos c cos s -+ sin c sin s
      final long[] cosR = upper(multiply(cosC, cosS), 3, 4);
      final long[] sinCSinS = upper(multiply(sinC, sinS), 3, 4);
      if (sNegative)
        addTo(cosR, sinCSinS);
      else
        subtractFrom(cosR, sinCSinS);
      cos = new Wide(false, cosR, -192);
    }
    return new Wide[] {sin, cos};
  } // private static Wide[] sinCos(Wide r, boolean needSin, boolean needCos) {

  /**
   * @return {@code sum((-u)^k / n!)}, {@code n = first, first + 2, ..., last}, {@code k = (n - first)/2},
   * 192 fractional bits, by Horner's scheme, for {@code u < 2^-16}, {@code last >= first + 2 * NARROW_STEP};
   * the steps {@code k >= NARROW_STEP} with 128 fractional bits; all partial sums are positive
   */
  private static long[] series(long[] u, int first, int last) {
    final long[] u2 = {u[1], u[2]};                           // u with 128 fractional bits, truncated
    long[] narrow = inverseFactorial2(last);
    int n = last - 2;
    for (; n >= first + 2 * NARROW_STEP; n -= 2) {           // The steps k >= NARROW_STEP with 128 fractional bits
      final long[] term = multiplyFractions(u2, narrow);
      narrow = inverseFactorial2(n);
      subtractFrom(narrow, term);
    }
    long[] sum = {0, narrow[0], narrow[1]};
    for (; n >= first; n -= 2) {                             // The steps k < NARROW_STEP with 192 fractional bits
      final long[] term = multiplyFractions(u, sum);
      sum = inverseFactorial(n);
      subtractFrom(sum, term);
    }
    return sum;
  }

  /** @return {@code 1 - u * series}, 4 words with 192 fractional bits */
  static long[] oneMinus(long[] u, long[] series) {
    final long[] result = {0, 0, 0, 1};
    subtractFrom(result, multiplyFractions(u, series));
    return result;
  }

  private static long[] inverseFactorial(int n) {
    return words(INVERSE_FACTORIALS, 3 * (n - FIRST_FACTORIAL), 3);
  }

  /** @return {@code 1/n!} with 128 fractional bits, truncated */
  private static long[] inverseFactorial2(int n) {
    final int i = 3 * (n - FIRST_FACTORIAL);
    return new long[] {INVERSE_FACTORIALS[i + 1], INVERSE_FACTORIALS[i + 2]};
  }

  /** @return {@code count} words of the product from {@code offset} (the product shifted right by {@code 64 * offset} bits) */
  private static long[] upper(long[] product, int offset, int count) {
    return words(product, offset, count);
  }

  /** @return {@code k} modulo 4 and {@code r} such that {@code x = k pi/2 + r}, for a finite {@code |x| < 2^1024} */
  static Reduced reduce(Quadruple x) {
    final long[] s = new long[3];
    final long p = unpack(x, s);                              // |x| = s * 2^p
    if (Math.abs(x.doubleValue()) < REDUCTION_THRESHOLD)
      return new Reduced(0, new Wide(x.negative, s, p));

    // The window: the bits start .. start + 511 of TWO_OVER_PI (counted from its least significant bit);
    // in the product with s, the bit start has the weight 2^(start - TABLE_BITS + p) = 2^-FRACTION_BITS
    final long start = TABLE_BITS - FRACTION_BITS - p;
    final long[] window = shifted(TWO_OVER_PI, -start, WINDOW_WORDS);
    final long[] product = multiply(s, window);               // x * 2/pi = product * 2^-FRACTION_BITS, modulo 4
    final long[] fraction = words(product, 0, WINDOW_WORDS);
    int quadrant = (int)(fraction[WINDOW_WORDS - 1] >>> 62);  // The bits 510 and 511
    fraction[WINDOW_WORDS - 1] &= -1L >>> 2;
    boolean negative = false;
    if ((fraction[WINDOW_WORDS - 1] >>> 61) != 0) {           // fraction >= 1/2: the next k, r < 0
      quadrant = quadrant + 1 & 3;
      negate(fraction);                                       // 2^512 - f, modulo 2^510: 2^510 - f
      fraction[WINDOW_WORDS - 1] &= -1L >>> 2;
      negative = true;
    }
    final int top = bitLength(fraction) - 1;                  // fraction > 2^-141 * 2^510
    final long[] head = shifted(fraction, 255 - top, 4);      // The upper 256 bits, truncated
    final long[] r = multiply(head, PI_OVER_2);               // pi/2 has 256 fractional bits
    final long lsb = top - 255 - FRACTION_BITS - 256;
    if (x.negative)
      return new Reduced(-quadrant & 3, new Wide(!negative, r, lsb));
    return new Reduced(quadrant, new Wide(negative, r, lsb));
  } // static Reduced reduce(Quadruple x) {

}
