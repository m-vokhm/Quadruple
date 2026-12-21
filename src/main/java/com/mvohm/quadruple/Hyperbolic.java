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

import static com.mvohm.quadruple.Exponentials.EXP_LIMIT;
import static com.mvohm.quadruple.Quadruple.EXPONENT_BIAS;
import static com.mvohm.quadruple.WideInt.*;

/**
 * The hyperbolic functions and their inverses for {@link QuadMath}, through the wide versions of {@code exp}, {@code expm1},
 * {@code log} and {@code log1p}, without the cancellation of significant bits:
 * <ul>
 *   <li>{@code sinh|x| = (E + E/(E + 1)) / 2}, {@code E = expm1|x|};</li>
 *   <li>{@code cosh|x| = (e + 1/e) / 2}, {@code e = exp|x|};</li>
 *   <li>for {@code |x| > 200}, {@code e^-|x|} is negligible, and {@code sinh|x| = cosh|x| = exp|x| / 2};</li>
 *   <li>{@code tanh|x| = E / (E + 2)}, {@code E = expm1(2|x|)}; for {@code |x| > 100}, it rounds to 1;</li>
 *   <li>{@code asinh y = log1p(y + y^2 / (1 + sqrt(1 + y^2)))} for {@code y < 1/2},
 *       {@code log(y + sqrt(y^2 + 1))} otherwise;</li>
 *   <li>{@code acosh x = log1p(d + sqrt(d (2 + d)))}, {@code d = x - 1} (exact), for {@code x < 2},
 *       {@code log(x + sqrt(x^2 - 1))} otherwise;</li>
 *   <li>{@code atanh y = log1p(2y / (1 - y)) / 2}, {@code 1 - y} is exact.</li>
 * </ul>
 * The odd functions are computed for {@code |x|}, and the sign of {@code x} is given to the result.
 */
final class Hyperbolic {

  private Hyperbolic() {}

  static final int SINH = 0, COSH = 1, TANH = 2, ASINH = 3, ACOSH = 4, ATANH = 5;

  /** For greater {@code |x|}, {@code e^-|x|} is negligible in {@code sinh} and {@code cosh} (less than {@code 2^-577} relative) */
  private static final double LARGE = 200;
  /** For greater {@code |x|}, {@code tanh x} rounds to {@code ±1}: {@code 1 - tanh|x| < 2e^-200} */
  private static final double TANH_ONE_LIMIT = 100;
  private static final Wide ONE = new Wide(false, new long[] {1}, 0);

  /** Assigns the function of {@code x} to {@code result}, which may be the same instance as {@code x} */
  static Quadruple compute(Quadruple result, Quadruple x, int function) {
    if (x.isNaN())
      return result.assignNaN();
    final double d = Math.abs(x.doubleValue());
    final int toOne = compareToOne(x);
    switch (function) {
      case SINH:
        if (x.isZero() || x.isInfinite() || d > EXP_LIMIT)
          return x.isZero() ? result.assign(x) : assign(result, x.negative, INFINITY_EXPONENT, 0, 0);
        break;
      case COSH:
        if (x.isZero())
          return assign(result, false, EXPONENT_BIAS, 0, 0);
        if (x.isInfinite() || d > EXP_LIMIT)
          return assign(result, false, INFINITY_EXPONENT, 0, 0);
        break;
      case TANH:
        if (x.isZero())
          return result.assign(x);
        if (x.isInfinite() || d > TANH_ONE_LIMIT)
          return assign(result, x.negative, EXPONENT_BIAS, 0, 0);
        break;
      case ASINH:
        if (x.isZero() || x.isInfinite())
          return result.assign(x);
        break;
      case ACOSH:
        if (x.negative || toOne < 0)
          return result.assignNaN();
        if (toOne == 0)
          return assign(result, false, 0, 0, 0);
        if (x.isInfinite())
          return result.assign(x);
        break;
      default:                                                // ATANH
        if (toOne > 0)
          return result.assignNaN();
        if (toOne == 0)
          return assign(result, x.negative, INFINITY_EXPONENT, 0, 0);
        if (x.isZero())
          return result.assign(x);
    }
    return wide(x, function).roundTo(result);
  } // static Quadruple compute(Quadruple result, Quadruple x, int function) {

  /** @return the function of {@code x} before the rounding, for {@code x} not handled by {@link #compute} as a special case */
  static Wide wide(Quadruple x, int function) {
    final long[] s = new long[3];
    final long p = unpack(x, s);
    final Wide a = new Wide(false, s, p);                     // |x|
    final Quadruple ax = x.abs();
    final boolean large = Math.abs(x.doubleValue()) > LARGE;
    final Wide r = switch (function) {
      case SINH  -> sinh(ax, large);
      case COSH  -> cosh(ax, large);
      case TANH  -> Math.abs(x.doubleValue()) > TANH_ONE_LIMIT ? ONE : tanh(ax);
      case ASINH -> asinh(a, s, p, Math.abs(x.doubleValue()) >= 0.5);
      case ACOSH -> acosh(a, s, p, x.doubleValue() < 2);
      default    -> atanh(s, p);
    };
    return new Wide(x.negative && function != COSH, r.words(), r.lsbExponent());
  }

  private static Wide sinh(Quadruple ax, boolean large) {
    final Wide e = Exponentials.expm1Wide(ax);
    if (large)                                                // expm1Wide gives exp(x) here
      return half(e);
    final Wide q = divide(e, plus(e, 1), false);              // E / (E + 1)
    return half(addPositive(e, q, false));
  }

  private static Wide cosh(Quadruple ax, boolean large) {
    final Wide e = Exponentials.expWide(ax);
    if (large)
      return half(e);
    return half(addPositive(e, divide(ONE, e, false), false));
  }

  private static Wide tanh(Quadruple ax) {
    final Wide e = Exponentials.expm1Wide(Quadruple.add(ax, ax));
    return divide(e, plus(e, 2), false);                      // E / (E + 2)
  }

  private static Wide asinh(Wide y, long[] s, long p, boolean notSmall) {
    final Wide y2 = new Wide(false, multiply(s, s), 2 * p);
    final Wide root = sqrt(addPositive(y2, ONE, false));      // sqrt(1 + y^2)
    if (notSmall)
      return Logarithms.logWide(addPositive(y, root, false));
    final Wide t = addPositive(y, divide(y2, addPositive(ONE, root, false), false), false);
    return Logarithms.log1pWide(t);
  }

  private static Wide acosh(Wide x, long[] s, long p, boolean small) {
    if (small) {                                              // 1 < x < 2, d = x - 1 exact
      final long[] d = shifted(s, p + 128, 3);                // x with 128 fractional bits, exact for x >= 1
      d[2]--;
      final long[] twoPlusD = d.clone();
      twoPlusD[2] += 2;
      final Wide root = sqrt(new Wide(false, multiply(d, twoPlusD), -256));
      return Logarithms.log1pWide(addPositive(new Wide(false, d, -128), root, false));
    }
    final Wide x2 = new Wide(false, multiply(s, s), 2 * p);
    return Logarithms.logWide(addPositive(x, sqrt(addPositive(x2, ONE, true)), false));
  }

  private static Wide atanh(long[] s, long p) {
    final long[] y = shifted(s, p + 256, 5);                 // |y| with 256 fractional bits, exact for |y| >= 2^-128
    final long[] oneMinus = {0, 0, 0, 0, 1};
    subtractFrom(oneMinus, y);
    final Wide t = divide(new Wide(false, s, p + 1), new Wide(false, oneMinus, -256), false);   // 2y / (1 - y)
    return half(Logarithms.log1pWide(t));
  }

  /** @return {@code e + n} for a positive {@code e < 2^300}, with 320 fractional bits */
  private static Wide plus(Wide e, int n) {
    final long[] result = shifted(e.words(), e.lsbExponent() + 320, 10);
    addTo(result, new long[] {0, 0, 0, 0, 0, n});
    return new Wide(false, result, -320);
  }

  private static Wide half(Wide v) {
    return new Wide(v.negative(), v.words(), v.lsbExponent() - 1);
  }

  /** @return the sign of {@code |x| - 1} */
  private static int compareToOne(Quadruple x) {
    final long exponent = (x.exponent & 0xFFFF_FFFFL) - EXPONENT_BIAS;
    if (exponent != 0)
      return Long.signum(exponent);
    return (x.mantHi | x.mantLo) != 0 ? 1 : 0;
  }

}
