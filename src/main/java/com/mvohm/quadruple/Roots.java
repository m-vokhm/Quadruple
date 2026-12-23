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
import static com.mvohm.quadruple.UnsignedOps.branchlessCarry;
import static com.mvohm.quadruple.UnsignedOps.branchlessCarryOfSmall;
import static com.mvohm.quadruple.UnsignedOps.unsignedMultiplyHigh;
import static com.mvohm.quadruple.WideInt.*;

/**
 * Correctly rounded roots for {@link QuadMath}: {@code hypot(x, y)} and {@code cbrt(x)}.
 * <p>
 * Both take the root {@code t} of an exact integer {@code N} (the radicand), scaled so that the result is
 * {@code t / 2} rounded half away from zero to an integer; the midpoints between adjacent results are then
 * the odd integers. The root is first estimated with the arithmetic of {@code Quadruple} (it's within a few ulps
 * of the result), and then the odd number {@code M} such that {@code (M - 2)^k <= N < M^k} is found by comparing
 * the exact squares (cubes) of the odd numbers near the estimate with {@code N}; the result is {@code (M - 1) / 2}.
 * Only one square (cube) is computed, for the odd number nearest to the estimate; those of its neighbors are found
 * by adding the differences between them.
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
    if (px >= MIN_LSB_EXPONENT)                               // The greater one is normal, so is the result
      return hypotOfNormal(result, sx, sy, px, py);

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
    final long[] estimate = integerPart(Quadruple.sqrt(toQuadruple(radicand)), 0);
    return round(result, false, roundedRoot(estimate, radicand, 2), lsb - 1);     // Even: not rounded
  } // static Quadruple hypot(Quadruple result, Quadruple x, Quadruple y) {

  /**
   * {@code hypot} for a normal greater argument, the same as above, with the radicand computed directly, without {@code N}:
   * for {@code d = px - py}, the top bit of the root is {@code top = px + 128} or {@code px + 129}, {@code lsb = top - 128},
   * and the radicand is {@code R = floor(N / 4^(d - 1)) = 4 sx^2 + floor(4 sy^2 / 4^d)} (exactly, since the first term
   * is an integer), or {@code floor(R / 4)}, if {@code R} has 261 bits (then {@code top = px + 129}).
   */
  private static Quadruple hypotOfNormal(Quadruple result, long[] sx, long[] sy, long px, long py) {
    final long[] radicand = quadrupledSquare(sx);
    final long[] lesser = shifted(quadrupledSquare(sy), -2 * (px - py), 5);
    long s, carry;                                            // radicand += lesser, without branches on the carries
    s = radicand[0] + lesser[0];                   carry = branchlessCarry(radicand[0], lesser[0], s);  radicand[0] = s;
    for (int j = 1; j < 5; j++) {
      final long t = radicand[j] + lesser[j];
      s = t + carry;
      carry = branchlessCarry(radicand[j], lesser[j], t) | branchlessCarryOfSmall(t, s);
      radicand[j] = s;
    }
    long top = px + 128;
    if (radicand[4] >>> 4 != 0) {                             // 261 bits: R / 4
      for (int j = 0; j < 4; j++)
        radicand[j] = radicand[j] >>> 2 | radicand[j + 1] << 62;
      radicand[4] >>>= 2;
      top++;
    }
    if (top + EXPONENT_BIAS >= INFINITY_EXPONENT)
      return assign(result, false, INFINITY_EXPONENT, 0, 0);
    final long[] estimate = integerPart(Quadruple.sqrt(toQuadruple(radicand)), 0);
    return round(result, false, roundedRoot(estimate, radicand, 2), top - 129);  // Even: not rounded
  } // private static Quadruple hypotOfNormal(Quadruple result, long[] sx, long[] sy, long px, long py) {

  /**
   * @return {@code 4 s^2}, 5 words, for a 129-bit significand {@code s = 2^128 + X}, {@code X = s[1] * 2^64 + s[0]}:
   * {@code s^2 = 2^256 + 2^129 X + X^2}, computed without branches on the carries
   */
  private static long[] quadrupledSquare(long[] s) {
    final long lo = s[0], hi = s[1];
    final long l0 = lo * lo, l1 = unsignedMultiplyHigh(lo, lo);
    final long m0 = lo * hi, m1 = unsignedMultiplyHigh(lo, hi);   // 2 lo hi, at the word 1
    final long h0 = hi * hi, h1 = unsignedMultiplyHigh(hi, hi);
    final long a1 = m0 << 1, a2 = m1 << 1 | m0 >>> 63, a3 = m1 >>> 63;
    final long b2 = lo << 1, b3 = hi << 1 | lo >>> 63, b4 = hi >>> 63;   // 2^129 X, at the word 2
    long t, u, carry;
    final long w1 = l1 + a1;
    carry = branchlessCarry(l1, a1, w1);
    t = h0 + a2;   u = t + b2;   final long w2 = u + carry;
    carry = branchlessCarry(h0, a2, t) + branchlessCarry(t, b2, u) + branchlessCarryOfSmall(u, w2);
    t = h1 + a3;   u = t + b3;   final long w3 = u + carry;   // h1 < 2^64 - 1, so h1 + a3 doesn't overflow
    carry = branchlessCarry(t, b3, u) + branchlessCarryOfSmall(u, w3);
    final long w4 = 1 + b4 + carry;
    return new long[] {l0 << 2, w1 << 2 | l0 >>> 62, w2 << 2 | w1 >>> 62, w3 << 2 | w2 >>> 62, w4 << 2 | w3 >>> 62};
  } // private static long[] quadrupledSquare(long[] s) {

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
    final long[] estimate = integerPart(approximateCubeRoot(m), 129);
    return round(result, x.negative, roundedRoot(estimate, radicand, 3), k - 129); // Even: not rounded
  } // static Quadruple cbrt(Quadruple result, Quadruple x) {

  /**
   * @return an approximation of {@code cbrt(m)}, accurate to a few ulps: a step of Halley's method from {@code Math.cbrt()},
   * {@code y (y^3 + 2m) / (2y^3 + m)}, which triples the number of correct bits (53 to about 159, more than
   * the arithmetic of {@code Quadruple} keeps)
   */
  private static Quadruple approximateCubeRoot(Quadruple m) {
    final Quadruple y = new Quadruple(Math.cbrt(m.doubleValue()));
    final Quadruple cube = new Quadruple(y).multiply(y).multiply(y);
    final Quadruple numerator = new Quadruple(m).multiply(2).add(cube);
    final Quadruple denominator = cube.multiply(2).add(m);
    return y.multiply(numerator).divide(denominator);
  }

  /* ***********************************************************************************
   ****** Common ***********************************************************************
   *********************************************************************************** */

  /**
   * Finds the odd {@code M} such that {@code (M - 2)^k <= radicand < M^k}. For the odd {@code M0} nearest to the estimate
   * of the root, {@code D = radicand - M0^k} is computed exactly; then the root is {@code M0 + delta},
   * {@code delta = D / (k M0^(k-1))} with a relative error less than {@code 2^-48} (computed with {@code double};
   * the next term of the series, about {@code delta^2 / M0}, is negligible for {@code M0 > 2^64}), and {@code M}
   * is the odd number next above it. If {@code delta} is too close to an even number, where the choice could depend
   * on the error, {@code M} is found by comparing the exact squares (cubes) of the odd numbers near {@code M0}.
   * @return {@code M - 1} (3 words), i.e. twice the root rounded half away from zero
   */
  private static long[] roundedRoot(long[] estimate, long[] radicand, int k) {
    final long[] m = estimate;
    m[0] |= 1;
    if (bitLength(m) > 64) {
      final long[] square = multiply(m, m);
      final long[] d = shifted(radicand, 0, radicand.length + 1);   // Signed
      subtractFrom(d, k == 2 ? square : multiply(square, m));
      final double delta = signedValue(d) / (k == 2 ? 2 * value(m) : 3 * value(square));
      final double half = Math.floor(delta / 2), fraction = delta / 2 - half;   // M = M0 + 2 (half + 1)
      if (Math.abs(half) < 0x1p20 && fraction > SAFE_FRACTION && fraction < 1 - SAFE_FRACTION)
        return add(m, 2 * (int)half + 1);
    }
    return exactRoundedRoot(m, radicand, k);
  } // private static long[] roundedRoot(long[] estimate, long[] radicand, int k) {

  /** The least distance of {@code delta / 2} from an integer, where the error of {@code delta} can't change the result */
  private static final double SAFE_FRACTION = 0x1p-40;

  /**
   * Finds the odd {@code M} such that {@code (M - 2)^k <= radicand < M^k} by comparing the exact squares (cubes)
   * of the odd numbers near {@code m}, which must be odd
   * @return {@code M - 1} (3 words)
   */
  private static long[] exactRoundedRoot(long[] m, long[] radicand, int k) {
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
  } // private static long[] exactRoundedRoot(long[] m, long[] radicand, int k) {

  private static long[] power(long[] x, int k) {
    final long[] square = multiply(x, x);
    return k == 2 ? square : multiply(square, x);
  }

  /** @return the value of a non-negative {@code x}, approximately (with a relative error less than {@code 2^-52}) */
  private static double value(long[] x) {
    final int bits = bitLength(x);
    return Math.scalb((double)(bitsAt(x, bits - 64L) >>> 1), bits - 63);
  }

  /** @return the value of {@code x} as a signed (two's complement) number, approximately; changes a negative {@code x} */
  private static double signedValue(long[] x) {
    if (x[x.length - 1] >= 0)
      return value(x);
    negate(x);
    return -value(x);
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

  /** @return {@code floor(a * 2^scale)}, 3 words, for a positive normal {@code a * 2^scale < 2^192} */
  private static long[] integerPart(Quadruple a, int scale) {
    final long exponent = (a.exponent & 0xFFFF_FFFFL) - EXPONENT_BIAS + scale;
    final long[] significand = {a.mantLo, a.mantHi, 1};
    final long[] result = new long[3];
    for (int j = 0; j < 3; j++)
      result[j] = bitsAt(significand, 64L * j + 128 - exponent);
    return result;
  }

}
