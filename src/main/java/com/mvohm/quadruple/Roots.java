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

import static com.mvohm.quadruple.FusedMultiplyAdd.bitsAt;
import static com.mvohm.quadruple.Quadruple.EXPONENT_BIAS;
import static com.mvohm.quadruple.Quadruple.EXPONENT_OF_INFINITY;
import static com.mvohm.quadruple.UnsignedOps.unsignedMultiplyHigh;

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

  /** The exponent of the LSB of subnormal values */
  private static final long MIN_LSB_EXPONENT  = 1L - EXPONENT_BIAS - 128;
  /** The biased exponent of infinity, as an unsigned value */
  private static final long INFINITY_EXPONENT = EXPONENT_OF_INFINITY & 0xFFFF_FFFFL;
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
    return assignRoot(result, false, roundedRoot(estimate, radicand, 2), lsb);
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
    return assignRoot(result, x.negative, roundedRoot(estimate, radicand, 3), k - 128);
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

  /**
   * Assigns {@code (twiceRoot / 2) * 2^lsb}, normal or subnormal, to {@code result}
   * @param twiceRoot twice the rounded root, an even number not greater than {@code 2^130}
   */
  private static Quadruple assignRoot(Quadruple result, boolean negative, long[] twiceRoot, long lsb) {
    final long[] q = twiceRoot;
    final long lo = q[0] >>> 1 | q[1] << 63, hi = q[1] >>> 1 | q[2] << 63;
    long unity = q[2] >>> 1;
    if (unity == 2) {                                         // The result is 2^129 (lo == hi == 0): one bit more
      unity = 1;
      lsb++;
    }
    if (unity == 0)                                           // Subnormal
      return assign(result, negative, 0, hi, lo);
    final long exponent = lsb + 128 + EXPONENT_BIAS;
    if (exponent >= INFINITY_EXPONENT)
      return assign(result, negative, INFINITY_EXPONENT, 0, 0);
    return assign(result, negative, exponent, hi, lo);
  } // private static Quadruple assignRoot(Quadruple result, boolean negative, long[] twiceRoot, long lsb) {

  private static Quadruple assign(Quadruple q, boolean negative, long exponent, long mantHi, long mantLo) {
    q.negative = negative;
    q.exponent = (int)exponent;
    q.mantHi = mantHi;
    q.mantLo = mantLo;
    return q;
  }

  private static Quadruple abs(Quadruple result, Quadruple x) {
    return assign(result, false, x.exponent & 0xFFFF_FFFFL, x.mantHi, x.mantLo);
  }

  /**
   * Puts the 129-bit significand of a finite non-zero value with the implied unity into {@code significand}
   * (least significant word first), normalizing subnormal values
   * @return the exponent of the LSB of the significand
   */
  private static long unpack(Quadruple q, long[] significand) {
    long exponent = q.exponent & 0xFFFF_FFFFL, hi = q.mantHi, lo = q.mantLo;
    if (exponent == 0) {                                      // Subnormal: shift the leading 1 to the implied position
      final int zeros = hi != 0 ? Long.numberOfLeadingZeros(hi) : 64 + Long.numberOfLeadingZeros(lo);
      final int shift = zeros + 1;                            // 1..128
      if (shift >= 128)      { hi = 0;                          lo = 0; }
      else if (shift >= 64)  { hi = lo << shift - 64;           lo = 0; }
      else                   { hi = hi << shift | lo >>> 64 - shift; lo <<= shift; }
      exponent = -zeros;
    }
    significand[0] = lo;
    significand[1] = hi;
    significand[2] = 1;
    return exponent - EXPONENT_BIAS - 128;
  } // private static long unpack(Quadruple q, long[] significand) {

  /** @return the value of {@code r} (non-zero, up to 2^31 bits), truncated to 129 significant bits */
  private static Quadruple toQuadruple(long[] r) {
    final int bits = bitLength(r);
    return new Quadruple(false, (int)(EXPONENT_BIAS + bits - 1), bitsAt(r, r.length, bits - 65L), bitsAt(r, r.length, bits - 129L));
  }

  /** @return {@code floor(a)}, 3 words, for a positive normal {@code a < 2^192} */
  private static long[] integerPart(Quadruple a) {
    final long exponent = (a.exponent & 0xFFFF_FFFFL) - EXPONENT_BIAS;
    final long[] significand = {a.mantLo, a.mantHi, 1};
    final long[] result = new long[3];
    for (int j = 0; j < 3; j++)
      result[j] = bitsAt(significand, 3, 64L * j + 128 - exponent);
    return result;
  }

  /** @return {@code value * 2^shift} ({@code floor} of it, if {@code shift < 0}) in {@code length} words */
  private static long[] shifted(long[] value, long shift, int length) {
    final long[] result = new long[length];
    for (int j = 0; j < length; j++)
      result[j] = bitsAt(value, value.length, 64L * j - shift);
    return result;
  }

  /** @return the full product */
  private static long[] multiply(long[] a, long[] b) {
    final long[] product = new long[a.length + b.length];
    for (int i = 0; i < a.length; i++) {
      long carry = 0;
      for (int j = 0; j < b.length; j++) {
        long hi = unsignedMultiplyHigh(a[i], b[j]);
        final long lo = a[i] * b[j];
        final long s = lo + carry;           if (Long.compareUnsigned(s, lo) < 0) hi++;
        final long t = s + product[i + j];   if (Long.compareUnsigned(t, s) < 0) hi++;
        product[i + j] = t;
        carry = hi;
      }
      product[i + b.length] = carry;
    }
    return product;
  } // private static long[] multiply(long[] a, long[] b) {

  /** Adds {@code y} to {@code x}, which must be long enough to hold the sum */
  private static void addTo(long[] x, long[] y) {
    long carry = 0;
    for (int j = 0; j < x.length; j++) {
      final long yj = j < y.length ? y[j] : 0;
      final long s = x[j] + yj + carry;
      carry = Long.compareUnsigned(s, x[j]) < 0 || carry != 0 && s == x[j] ? 1 : 0;
      x[j] = s;
    }
  }

  /** Compares two unsigned values of any lengths */
  private static int compare(long[] x, long[] y) {
    for (int j = Math.max(x.length, y.length) - 1; j >= 0; j--) {
      final long xj = j < x.length ? x[j] : 0, yj = j < y.length ? y[j] : 0;
      if (xj != yj)
        return Long.compareUnsigned(xj, yj);
    }
    return 0;
  }

  private static int bitLength(long[] x) {
    for (int j = x.length - 1; j >= 0; j--)
      if (x[j] != 0)
        return 64 * j + 64 - Long.numberOfLeadingZeros(x[j]);
    return 0;
  }

}
