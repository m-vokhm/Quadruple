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

import static com.mvohm.quadruple.Quadruple.EXPONENT_BIAS;
import static com.mvohm.quadruple.WideInt.*;

/**
 * Correctly rounded roots for {@link QuadMath}: {@code hypot(x, y)} and {@code cbrt(x)}.
 * <p>
 * Both take the root {@code t} of an exact integer {@code N} (the radicand), scaled so that the result is
 * {@code t / 2} rounded half away from zero to an integer; the midpoints between adjacent results are then
 * the odd integers. The root is first estimated with the arithmetic of {@code Quadruple} (it's within 1 ulp
 * of the result), and then the odd number {@code M} such that {@code (M - 2)^k <= N < M^k} is found by comparing
 * the exact squares (cubes) of the odd numbers near the estimate with {@code N}; the result is {@code (M - 1) / 2}.
 * Usually it takes two squares (cubes).
 * <p>
 * The multi-word integers are arrays of {@code long}, least significant word first.
 */
final class Roots {

  private Roots() {}

  /**
   * If the exponents of x and y differ by more than this, hypot(x, y) == |x| (for |x| > |y|):
   * it's less than |x| * (1 + 2^-130), i.e. less than a half of the ulp above |x|
   */
  private static final int HYPOT_SHORTCUT_DISTANCE = 70;

  /* ***********************************************************************************
   ****** hypot ************************************************************************
   *********************************************************************************** */

  /**
   * Assigns {@code sqrt(x^2 + y^2)}, correctly rounded, to {@code result}, which may be the same instance as an argument
   * @return {@code result}
   */
  static Quadruple hypot(Quadruple result, Quadruple x, Quadruple y) {
    if (x.isInfinite() || y.isInfinite())                     // Even if the other one is NaN, as in Math.hypot()
      return assign(result, false, INFINITY_EXPONENT, 0, 0);
    if (x.isNaN() || y.isNaN())
      return result.assignNaN();
    if (y.isZero()) return abs(result, x);                    // Including hypot(0, 0) = +0
    if (x.isZero()) return abs(result, y);

    final long[] sx = new long[3], sy = new long[3];          // The significands with the implied unity, 129 bits
    long px = unpack(x, sx), py = unpack(y, sy);              // The exponents of their LSBs
    Quadruple greater = x;
    if (px < py) {
      final long p = px; px = py; py = p;
      final long[] s = new long[3]; System.arraycopy(sx, 0, s, 0, 3); System.arraycopy(sy, 0, sx, 0, 3); System.arraycopy(s, 0, sy, 0, 3);
      greater = y;
    }
    if (px - py > HYPOT_SHORTCUT_DISTANCE)
      return abs(result, greater);

    // N = sx^2 * 2^(2 (px - py)) + sy^2, at most 258 + 140 + 1 bits; x^2 + y^2 = N * 2^(2 py)
    final long[] n = shifted(multiply(sx, sx), 2 * (px - py), 7);
    addTo(n, multiply(sy, sy));
    final long top = py + (bitLength(n) - 1) / 2;             // The exponent of the top bit of the root
    if (top + EXPONENT_BIAS >= INFINITY_EXPONENT)
      return assign(result, false, INFINITY_EXPONENT, 0, 0);
    final long lsb = Math.max(top - 128, MIN_LSB_EXPONENT);   // The exponent of the LSB of the result

    // Q = floor(sqrt(x^2 + y^2) / 2^(lsb - 1)) = floor(sqrt(N * 2^(2 py - 2 lsb + 2))), up to 130 bits;
    // a right shift by an even number of bits doesn't change the integer root of the shifted value
    final long[] radicand = shifted(n, 2 * (py - lsb + 1), 5);
    final long[] estimate = integerPart(Quadruple.sqrt(toQuadruple(radicand)));
    return round(result, false, roundedRoot(estimate, radicand, 2), lsb - 1);     // Even: not rounded
  } // static Quadruple hypot(Quadruple result, Quadruple x, Quadruple y) {

  /* ***********************************************************************************
   ****** cbrt *************************************************************************
   *********************************************************************************** */

  /**
   * Assigns the cube root of {@code x}, correctly rounded, to {@code result}, which may be the same instance as {@code x}
   * @return {@code result}
   */
  static Quadruple cbrt(Quadruple result, Quadruple x) {
    if (x.isNaN() || x.isInfinite() || x.isZero())
      return result.assign(x);

    final long[] s = new long[3];
    final long e = unpack(x, s) + 128;                        // The exponent of the top bit of |x|
    final int r = (int)Math.floorMod(e, 3);
    final long k = Math.floorDiv(e, 3);                       // |x| = m * 2^(3k), m = s * 2^(r - 128) in [1, 8)
    final Quadruple m = new Quadruple(false, (int)(EXPONENT_BIAS + r), s[1], s[0]);

    // Q = floor(cbrt(m) * 2^129) = floor(cbrt(s * 2^(259 + r))), 130 bits
    final long[] radicand = shifted(s, 259 + r, 7);
    final long[] estimate = integerPart(approximateCubeRoot(m).multiply(scale129()));
    return round(result, x.negative, roundedRoot(estimate, radicand, 3), k - 129); // Even: not rounded
  } // static Quadruple cbrt(Quadruple result, Quadruple x) {

  /** @return an approximation of {@code cbrt(m)}, accurate to a few ulps: two Newton steps from {@code Math.cbrt()} */
  private static Quadruple approximateCubeRoot(Quadruple m) {
    Quadruple y = new Quadruple(Math.cbrt(m.doubleValue()));
    for (int i = 0; i < 2; i++)                               // y = (2y + m / y^2) / 3
      y = new Quadruple(y).multiply(2).add(new Quadruple(m).divide(new Quadruple(y).multiply(y))).divide(3);
    return y;
  }

  /** @return {@code 2^129} */
  private static Quadruple scale129() {
    return new Quadruple(false, (int)(EXPONENT_BIAS + 129), 0, 0);
  }

  /* ***********************************************************************************
   ****** Common ***********************************************************************
   *********************************************************************************** */

  /**
   * Finds the odd {@code M} such that {@code (M - 2)^k <= radicand < M^k}, starting from the odd number nearest
   * to the estimate of the root
   * @return {@code M - 1} (3 words), i.e. twice the root rounded half away from zero
   */
  private static long[] roundedRoot(long[] estimate, long[] radicand, int k) {
    final long[] m = estimate;
    m[0] |= 1;
    while (compare(power(m, k), radicand) <= 0)               // Now radicand < m^k
      add(m, 2);
    while (!lessThan2(m)) {                                   // Find the greatest odd number below with no more power
      add(m, -2);
      if (compare(power(m, k), radicand) <= 0) {
        add(m, 2);
        break;
      }
    }
    return add(m, -1);
  } // private static long[] roundedRoot(long[] estimate, long[] radicand, int k) {

  private static long[] power(long[] x, int k) {
    final long[] square = multiply(x, x);
    return k == 2 ? square : multiply(square, x);
  }

  /** Adds a small signed value to {@code x} (modulo 2^192) */
  private static long[] add(long[] x, int value) {
    final long lo = x[0];
    x[0] += value;
    if (value > 0 && Long.compareUnsigned(x[0], lo) < 0)
      for (int j = 1; j < x.length && ++x[j] == 0; j++);
    else if (value < 0 && Long.compareUnsigned(x[0], lo) > 0)
      for (int j = 1; j < x.length && x[j]-- == 0; j++);
    return x;
  }

  private static boolean lessThan2(long[] x) {
    for (int j = 1; j < x.length; j++)
      if (x[j] != 0) return false;
    return Long.compareUnsigned(x[0], 2) < 0;
  }

  private static Quadruple abs(Quadruple result, Quadruple x) {
    return assign(result, false, x.exponent & 0xFFFF_FFFFL, x.mantHi, x.mantLo);
  }

  /** @return the value of {@code r} (non-zero, up to 2^31 bits), truncated to 129 significant bits */
  private static Quadruple toQuadruple(long[] r) {
    final int bits = bitLength(r);
    return new Quadruple(false, (int)(EXPONENT_BIAS + bits - 1), bitsAt(r, bits - 65L), bitsAt(r, bits - 129L));
  }

  /** @return {@code floor(a)}, 3 words, for a positive normal {@code a < 2^192} */
  private static long[] integerPart(Quadruple a) {
    final long exponent = (a.exponent & 0xFFFF_FFFFL) - EXPONENT_BIAS;
    final long[] significand = {a.mantLo, a.mantHi, 1};
    final long[] result = new long[3];
    for (int j = 0; j < 3; j++)
      result[j] = bitsAt(significand, 64L * j + 128 - exponent);
    return result;
  }

}
