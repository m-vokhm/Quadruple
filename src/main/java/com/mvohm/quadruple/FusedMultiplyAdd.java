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

import static com.mvohm.quadruple.UnsignedOps.branchlessBorrow;
import static com.mvohm.quadruple.UnsignedOps.branchlessBorrowOfSmall;
import static com.mvohm.quadruple.UnsignedOps.branchlessCarry;
import static com.mvohm.quadruple.UnsignedOps.branchlessCarryOfSmall;
import static com.mvohm.quadruple.UnsignedOps.unsignedMultiplyHigh;
import static com.mvohm.quadruple.WideInt.*;

/**
 * The fused multiply-add operation {@code a * b + c} with a single rounding, for {@link QuadMath#fma(Quadruple, Quadruple, Quadruple)}.
 * <p>
 * The exact product of the significands (257 or 258 bits) and the significand of {@code c} are placed into a 320-bit
 * window, so that the top bit of the greater of them is at the position 317; the greater one always fits in the window
 * entirely. The bits of the lesser one that get below the window (it only happens if it's at least 2^59 times less
 * than the greater one, so the sum can't lose more than one leading bit) are replaced with a single "sticky" bit
 * at the position 0. The sum is then exact, as far as the rounding is concerned, and gets rounded to the nearest,
 * ties away from zero, the same way for normal and subnormal results.
 * <p>
 * The product and the greater addend are computed in local variables, without branches on the (unpredictable) carries.
 */
final class FusedMultiplyAdd {

  private FusedMultiplyAdd() {}

  /** The size of the window, in 64-bit words, least significant word first */
  private static final int WINDOW_WORDS       = 5;
  /** The position of the top bit of the greater addend in the window; the bits above it are left for a carry */
  private static final int TOP_POSITION       = 317;
  /** The shift of the significand of {@code c} (129 bits) that puts its top bit at {@code TOP_POSITION} */
  private static final int C_SHIFT            = TOP_POSITION - 128;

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

    // The significands are 2^128 + A, 2^128 + B, 2^128 + C, A = aHi * 2^64 + aLo etc.
    final long[] sa = significand(a), sb = significand(b);
    final long aHi = sa[1], aLo = sa[0], bHi = sb[1], bLo = sb[0];
    final long productLsb = sa[2] + sb[2];                    // The exponent of the LSB of the product

    // The product (2^128 + A)(2^128 + B) = 2^256 + 2^128 (A + B) + A B, 5 words p0..p4, p4 is 1..3.
    // A B, words p0, p1, q2, q3:
    long lo, hi, s, t, carry;
    final long p0 = aLo * bLo;
    final long h00 = unsignedMultiplyHigh(aLo, bLo);
    lo = aLo * bHi;   hi = unsignedMultiplyHigh(aLo, bHi);
    s = h00 + lo;     long w2 = hi + branchlessCarry(h00, lo, s);           // hi < 2^64 - 1, no overflow
    lo = aHi * bLo;   hi = unsignedMultiplyHigh(aHi, bLo);
    final long p1 = s + lo;
    carry = branchlessCarry(s, lo, p1);
    t = w2 + hi;      long w3 = branchlessCarry(w2, hi, t);
    w2 = t + carry;   w3 |= branchlessCarryOfSmall(t, w2);
    lo = aHi * bHi;   hi = unsignedMultiplyHigh(aHi, bHi);
    final long q2 = w2 + lo;
    final long q3 = hi + w3 + branchlessCarry(w2, lo, q2);   // A B < 2^256, no overflow
    // + 2^128 (A + B) + 2^256:
    final long sum0 = aLo + bLo;
    s = aHi + bHi;    final long sum1 = s + branchlessCarry(aLo, bLo, sum0);
    final long sumCarry = branchlessCarry(aHi, bHi, s) | branchlessCarryOfSmall(s, sum1);
    final long p2 = q2 + sum0;
    s = q3 + sum1;    final long p3 = s + branchlessCarry(q2, sum0, p2);
    final long p4 = 1 + sumCarry + (branchlessCarry(q3, sum1, s) | branchlessCarryOfSmall(s, p3));
    final long productTop = productLsb + 256 + (p4 >>> 1);    // The exponent of the top bit of the product

    // The greater addend, placed into the window (words g0..g4), and the lesser one (an array, or null if c is 0)
    final boolean cIsZero = c.isZero();
    final long[] sc = cIsZero ? null : significand(c);
    final long cLsb = cIsZero ? 0 : sc[2];
    final boolean productIsGreater = cIsZero || productTop >= cLsb + 128;
    final long windowLsb = (productIsGreater ? productTop : cLsb + 128) - TOP_POSITION;
    final long g0, g1, g2, g3, g4;
    final long[] lesser;
    final boolean negative;
    if (productIsGreater) {
      final int shift = (int)(productLsb - windowLsb);        // 60 or 61
      g0 = p0 << shift;
      g1 = p1 << shift | p0 >>> -shift;
      g2 = p2 << shift | p1 >>> -shift;
      g3 = p3 << shift | p2 >>> -shift;
      g4 = p4 << shift | p3 >>> -shift;
      lesser = cIsZero ? null : place(new long[] {sc[0], sc[1], 1}, cLsb - windowLsb);
      negative = productNegative;
    } else {                                                  // c << C_SHIFT, C_SHIFT = 128 + 61
      g0 = 0;
      g1 = 0;
      g2 = sc[0] << C_SHIFT - 128;
      g3 = sc[1] << C_SHIFT - 128 | sc[0] >>> 192 - C_SHIFT;
      g4 = 1L << C_SHIFT - 128 | sc[1] >>> 192 - C_SHIFT;
      lesser = place(new long[] {p0, p1, p2, p3, p4}, productLsb - windowLsb);
      negative = c.negative;
    }

    final long[] sum;
    if (lesser == null)
      sum = new long[] {g0, g1, g2, g3, g4};
    else if (c.negative == productNegative)
      sum = add(g0, g1, g2, g3, g4, lesser);
    else
      return subtract(result, negative, g0, g1, g2, g3, g4, lesser, windowLsb);
    return round(result, negative, sum, windowLsb);
  } // static Quadruple fma(Quadruple result, Quadruple a, Quadruple b, Quadruple c) {

  /**
   * @return the significand of a finite non-zero value without the implied unity, normalized if the value is subnormal,
   * and the exponent of its LSB: {@code {lower word, upper word, exponent}}
   */
  private static long[] significand(Quadruple q) {
    final long[] s = new long[3];
    s[2] = unpack(q, s);                                      // Puts the unity into s[2], replaced by the exponent
    return s;
  }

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

  /** @return {@code g + l}, 5 words (it fits: the top bit of {@code g} is at {@code TOP_POSITION}) */
  private static long[] add(long g0, long g1, long g2, long g3, long g4, long[] l) {
    long s, carry;
    final long s0 = g0 + l[0];
    carry = branchlessCarry(g0, l[0], s0);
    s = g1 + l[1];   final long s1 = s + carry;   carry = branchlessCarry(g1, l[1], s) | branchlessCarryOfSmall(s, s1);
    s = g2 + l[2];   final long s2 = s + carry;   carry = branchlessCarry(g2, l[2], s) | branchlessCarryOfSmall(s, s2);
    s = g3 + l[3];   final long s3 = s + carry;   carry = branchlessCarry(g3, l[3], s) | branchlessCarryOfSmall(s, s3);
    final long s4 = g4 + l[4] + carry;
    return new long[] {s0, s1, s2, s3, s4};
  }

  /**
   * Assigns {@code g - l} (or {@code l - g} with the opposite sign, if {@code l > g}), rounded, to {@code result};
   * an exact zero becomes +0, as for subtraction
   * @return {@code result}
   */
  private static Quadruple subtract(Quadruple result, boolean negative,
                                    long g0, long g1, long g2, long g3, long g4, long[] l, long windowLsb) {
    long d, borrow;
    long d0 = g0 - l[0];
    borrow = branchlessBorrow(g0, l[0], d0);
    d = g1 - l[1];   long d1 = d - borrow;   borrow = branchlessBorrow(g1, l[1], d) | branchlessBorrowOfSmall(d, d1);
    d = g2 - l[2];   long d2 = d - borrow;   borrow = branchlessBorrow(g2, l[2], d) | branchlessBorrowOfSmall(d, d2);
    d = g3 - l[3];   long d3 = d - borrow;   borrow = branchlessBorrow(g3, l[3], d) | branchlessBorrowOfSmall(d, d3);
    long d4 = g4 - l[4] - borrow;
    if (d4 < 0) {                                             // l > g (only if their top bits are close)
      final long[] difference = {d0, d1, d2, d3, d4};
      negate(difference);
      return round(result, !negative, difference, windowLsb);
    }
    if ((d0 | d1 | d2 | d3 | d4) == 0)                        // Exact cancellation
      return assign(result, false, 0, 0, 0);
    return round(result, negative, new long[] {d0, d1, d2, d3, d4}, windowLsb);
  }

}
