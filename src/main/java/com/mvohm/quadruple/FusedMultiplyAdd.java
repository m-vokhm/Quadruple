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

import static com.mvohm.quadruple.WideInt.*;

/**
 * The fused multiply-add operation {@code a * b + c} with a single rounding, for {@link QuadMath#fma(Quadruple, Quadruple, Quadruple)}.
 * <p>
 * The exact product of the significands (up to 258 bits) and the significand of {@code c} are placed into a 512-bit
 * window, so that the top bit of the greater of them is at the position 510; the bits of the lesser one that get below
 * the window (it only happens if it's at least 2^253 times less than the greater one, so the sum can't lose more than one
 * leading bit) are replaced with a single "sticky" bit at the position 0. The sum is then exact, as far as the rounding
 * is concerned, and gets rounded to the nearest, ties away from zero, the same way for normal and subnormal results.
 */
final class FusedMultiplyAdd {

  private FusedMultiplyAdd() {}

  /** The size of the window, in 64-bit words, least significant word first */
  private static final int WINDOW_WORDS       = 8;
  /** The position of the top bit of the greater addend in the window; the bit above it is left for a carry */
  private static final int TOP_POSITION       = 510;

  /**
   * Assigns {@code a * b + c}, computed with a single rounding, to {@code result}, which may be the same instance
   * as any of the operands
   * @return {@code result}
   */
  static Quadruple fma(Quadruple result, Quadruple a, Quadruple b, Quadruple c) {
    if (a.isNaN() || b.isNaN() || c.isNaN())
      return result.assignNaN();
    final boolean productNegative = a.negative ^ b.negative;
    if (a.isInfinite() || b.isInfinite()) {
      if (a.isZero() || b.isZero() || c.isInfinite() && c.negative != productNegative)
        return result.assignNaN();                            // Infinity * 0, or Infinity - Infinity
      return assign(result, productNegative, INFINITY_EXPONENT, 0, 0);
    }
    if (c.isInfinite())
      return result.assign(c);
    if (a.isZero() || b.isZero()) {                           // The product is an exact zero
      if (c.isZero())                                         // -0 only if both are -0, as for addition
        return assign(result, productNegative && c.negative, 0, 0, 0);
      return result.assign(c);
    }

    // The significands with the implied unity and the exponents of their LSBs
    final long[] sa = new long[3], sb = new long[3];
    final long pa = unpack(a, sa), pb = unpack(b, sb);
    final long[] product = multiply(sa, sb);                  // 257 or 258 bits
    final long productLsb = pa + pb;
    final long productTop = productLsb + bitLength(product) - 1;

    final boolean cIsZero = c.isZero();
    final long[] sc = new long[3];
    final long cLsb = cIsZero ? 0 : unpack(c, sc);
    final long cTop = cLsb + 128;

    final long windowLsb = (cIsZero ? productTop : Math.max(productTop, cTop)) - TOP_POSITION;
    final long[] sum = place(product, productLsb - windowLsb);
    boolean negative = productNegative;
    if (!cIsZero) {
      final long[] addend = place(sc, cLsb - windowLsb);
      if (c.negative == productNegative)
        addTo(sum, addend);
      else if (subtractFrom(sum, addend)) {                   // |c| > |a * b|
        negate(sum);
        negative = !negative;
      }
    }

    if (bitLength(sum) == 0)                                  // Exact cancellation: +0, as for subtraction
      return assign(result, false, 0, 0, 0);
    return round(result, negative, sum, windowLsb);
  } // static Quadruple fma(Quadruple result, Quadruple a, Quadruple b, Quadruple c) {

  /**
   * Places a value into a new window, with its LSB at the position {@code shift}. If {@code shift < 0},
   * the bits below the window are replaced with the sticky bit at the position 0.
   */
  private static long[] place(long[] words, long shift) {
    final long[] window = shifted(words, shift, WINDOW_WORDS);
    if (shift < 0 && lowBitsAreNotZero(words, -shift))
      window[0] |= 1;
    return window;
  }

}
