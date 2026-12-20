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
import static com.mvohm.quadruple.Quadruple.EXPONENT_OF_INFINITY;
import static com.mvohm.quadruple.UnsignedOps.multiplyFull;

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
  /** The exponent of the LSB of subnormal values */
  private static final long MIN_LSB_EXPONENT  = 1L - EXPONENT_BIAS - 128;
  /** The biased exponent of infinity, as an unsigned value */
  private static final long INFINITY_EXPONENT = EXPONENT_OF_INFINITY & 0xFFFF_FFFFL;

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

    // The significands with the implied unity, most significant word first, and the exponents of their LSBs
    final long[] sa = new long[3], sb = new long[3];
    final long pa = unpack(a, sa), pb = unpack(b, sb);
    final long[] product = new long[6];                       // Least significant word first, 257 or 258 bits
    multiplyFull(sa, 0, 3, sb, 0, 3, product);
    final long productLsb = pa + pb;
    final long productTop = productLsb + 256 + (product[4] >>> 1);

    final boolean cIsZero = c.isZero();
    final long[] sc = new long[3];
    final long cLsb = cIsZero ? 0 : unpack(c, sc);
    final long[] cWords = {sc[2], sc[1], sc[0]};              // Least significant word first
    final long cTop = cLsb + 128;

    final long windowLsb = (cIsZero ? productTop : Math.max(productTop, cTop)) - TOP_POSITION;
    final long[] sum = place(product, 5, productLsb - windowLsb);
    boolean negative = productNegative;
    if (!cIsZero) {
      final long[] addend = place(cWords, 3, cLsb - windowLsb);
      if (c.negative == productNegative)
        add(sum, addend);
      else if (subtract(sum, addend)) {                       // |c| > |a * b|
        negate(sum);
        negative = !negative;
      }
    }

    final int top = topBit(sum);
    if (top < 0)                                              // Exact cancellation: +0, as for subtraction
      return assign(result, false, 0, 0, 0);
    return round(result, negative, sum, windowLsb, windowLsb + top);
  } // static Quadruple fma(Quadruple result, Quadruple a, Quadruple b, Quadruple c) {

  /**
   * Rounds the value {@code sum * 2^windowLsb}, whose top bit has the exponent {@code topExponent},
   * to the nearest Quadruple value, ties away from zero, and assigns it to {@code result}
   */
  private static Quadruple round(Quadruple result, boolean negative, long[] sum, long windowLsb, long topExponent) {
    if (topExponent + EXPONENT_BIAS >= INFINITY_EXPONENT)
      return assign(result, negative, INFINITY_EXPONENT, 0, 0);
    long lsbExponent = Math.max(topExponent - 128, MIN_LSB_EXPONENT);
    final long k = lsbExponent - windowLsb;                   // The position of the LSB of the result in the window
    long lo = bitsAt(sum, WINDOW_WORDS, k), hi = bitsAt(sum, WINDOW_WORDS, k + 64);
    long unity = bitsAt(sum, WINDOW_WORDS, k + 128) & 1;      // 1 for normal results, 0 for subnormal ones
    if ((bitsAt(sum, WINDOW_WORDS, k - 1) & 1) != 0           // Round up
        && ++lo == 0 && ++hi == 0 && ++unity == 2) {          // The significand overflowed
      unity = 1;
      lsbExponent++;
    }
    if (unity == 0)                                           // Subnormal, possibly zero
      return assign(result, negative, 0, hi, lo);
    final long exponent = lsbExponent + 128 + EXPONENT_BIAS;
    if (exponent >= INFINITY_EXPONENT)
      return assign(result, negative, INFINITY_EXPONENT, 0, 0);
    return assign(result, negative, exponent, hi, lo);
  } // private static Quadruple round(Quadruple result, boolean negative, long[] sum, long windowLsb, long topExponent) {

  private static Quadruple assign(Quadruple q, boolean negative, long exponent, long mantHi, long mantLo) {
    q.negative = negative;
    q.exponent = (int)exponent;
    q.mantHi = mantHi;
    q.mantLo = mantLo;
    return q;
  }

  /**
   * Puts the significand of a finite non-zero value with the implied unity into {@code significand},
   * most significant word first (the first word is 1), normalizing subnormal values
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
    significand[0] = 1;
    significand[1] = hi;
    significand[2] = lo;
    return exponent - EXPONENT_BIAS - 128;
  } // private static long unpack(Quadruple q, long[] significand) {

  /**
   * Places an unsigned value of {@code n} words (least significant first) into a new window,
   * with its LSB at the position {@code shift}. If {@code shift < 0}, the bits below the window are replaced with
   * the sticky bit at the position 0.
   */
  private static long[] place(long[] words, int n, long shift) {
    final long[] window = new long[WINDOW_WORDS];
    for (int j = 0; j < WINDOW_WORDS; j++)
      window[j] = bitsAt(words, n, 64L * j - shift);
    if (shift < 0 && lowBitsAreNotZero(words, n, -shift))
      window[0] |= 1;
    return window;
  } // private static long[] place(long[] words, int n, long shift) {

  /** @return the 64 bits of the value of {@code n} words (least significant first) starting at the position {@code pos} */
  private static long bitsAt(long[] words, int n, long pos) {
    if (pos >= 64L * n || pos <= -64)
      return 0;
    if (pos < 0)
      return words[0] << -pos;
    final int i = (int)(pos >>> 6), s = (int)(pos & 63);
    long bits = words[i] >>> s;
    if (s != 0 && i + 1 < n)
      bits |= words[i + 1] << 64 - s;
    return bits;
  } // private static long bitsAt(long[] words, int n, long pos) {

  /** @return true if any of the lower {@code count} bits of the value of {@code n} words is not zero */
  private static boolean lowBitsAreNotZero(long[] words, int n, long count) {
    final int full = (int)Math.min(count >>> 6, n);
    for (int i = 0; i < full; i++)
      if (words[i] != 0) return true;
    final int rest = (int)(count & 63);
    return full < n && rest != 0 && (words[full] & (1L << rest) - 1) != 0;
  }

  private static void add(long[] x, long[] y) {
    long carry = 0;
    for (int j = 0; j < WINDOW_WORDS; j++) {
      final long s = x[j] + y[j] + carry;
      carry = Long.compareUnsigned(s, x[j]) < 0 || carry != 0 && s == x[j] ? 1 : 0;
      x[j] = s;
    }
  }

  /** Subtracts {@code y} from {@code x}; @return true if {@code y > x} (there's a borrow out of the window) */
  private static boolean subtract(long[] x, long[] y) {
    long borrow = 0;
    for (int j = 0; j < WINDOW_WORDS; j++) {
      final long d = x[j] - y[j] - borrow;
      borrow = Long.compareUnsigned(x[j], y[j]) < 0 || borrow != 0 && x[j] == y[j] ? 1 : 0;
      x[j] = d;
    }
    return borrow != 0;
  }

  private static void negate(long[] x) {
    long carry = 1;
    for (int j = 0; j < WINDOW_WORDS; j++) {
      x[j] = ~x[j] + carry;
      carry = carry != 0 && x[j] == 0 ? 1 : 0;
    }
  }

  /** @return the position of the highest set bit, or -1 if the value is 0 */
  private static int topBit(long[] x) {
    for (int j = WINDOW_WORDS - 1; j >= 0; j--)
      if (x[j] != 0)
        return 64 * j + 63 - Long.numberOfLeadingZeros(x[j]);
    return -1;
  }

}
