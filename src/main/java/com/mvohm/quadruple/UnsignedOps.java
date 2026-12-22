/*

 Copyright 2021 M.Vokhmentsev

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

/**
 * Unsigned arithmetic on multi-word values made of 64-bit words.
 * Multi-word values are stored in arrays, most significant word first.
 */
final class UnsignedOps {

  private UnsignedOps() {}

  /**
   * Returns the higher 64 bits of the unsigned 128-bit product of two unsigned 64-bit values
   * (the same as {@code Math.unsignedMultiplyHigh()} of Java 18+, which is used for Java 21+, see {@link MultiplyHigh})
   */
  static long unsignedMultiplyHigh(long x, long y) {
    return MultiplyHigh.unsignedMultiplyHigh(x, y);
  } // static long unsignedMultiplyHigh(long x, long y) {

  /**
   * Returns the carry (0 or 1) out of the unsigned addition {@code sum = x + y}
   * @param x the first summand
   * @param y the second summand
   * @param sum {@code x + y}
   */
  static long carry(long x, long y, long sum) {
    return Long.compareUnsigned(sum, x) < 0? 1 : 0;           // x + y wraps around iff the sum is less than x
  } // static long carry(long x, long y, long sum) {

  /**
   * Returns the same value as {@link #carry(long, long, long)}, but computes it without a comparison.
   * The JIT compiler may turn the comparison into a conditional jump, and the carry out of random words is unpredictable,
   * so that a mispredicted jump costs much more than these few bitwise operations.
   * Where the carries are predictable or few, {@code carry()} may be faster.
   * @param x the first summand
   * @param y the second summand
   * @param sum {@code x + y}
   */
  static long branchlessCarry(long x, long y, long sum) {
    return (x & y | (x | y) & ~sum) >>> 63;
  } // static long branchlessCarry(long x, long y, long sum) {

  /**
   * Returns the carry (0 or 1) out of the unsigned addition {@code sum = x + y}, where {@code y} is non-negative
   * (as a signed value), without a comparison, see {@link #branchlessCarry(long, long, long)}
   * @param x the first summand
   * @param sum {@code x + y}
   */
  static long branchlessCarryOfSmall(long x, long sum) {
    return (x & ~sum) >>> 63;                                 // The highest bit could only change from 1 to 0 by wrapping around
  } // static long branchlessCarryOfSmall(long x, long sum) {

  /**
   * Returns the borrow (0 or 1) out of the unsigned subtraction {@code difference = x - y}
   * without a comparison, see {@link #branchlessCarry(long, long, long)}
   * @param x the minuend
   * @param y the subtrahend
   * @param difference {@code x - y}
   */
  static long branchlessBorrow(long x, long y, long difference) {
    return (~x & y | (~x | y) & difference) >>> 63;
  } // static long branchlessBorrow(long x, long y, long difference) {

  /**
   * Returns the borrow (0 or 1) out of the unsigned subtraction {@code difference = x - y}, where {@code y} is non-negative
   * (as a signed value), without a comparison, see {@link #branchlessCarry(long, long, long)}
   * @param x the minuend
   * @param difference {@code x - y}
   */
  static long branchlessBorrowOfSmall(long x, long difference) {
    return (~x & difference) >>> 63;                          // The highest bit could only change from 0 to 1 by wrapping around
  } // static long branchlessBorrowOfSmall(long x, long difference) {

  /**
   * Returns the borrow (0 or 1) out of the unsigned subtraction {@code difference = x - y}
   * @param x the minuend
   * @param y the subtrahend
   * @param difference {@code x - y}
   */
  static long borrow(long x, long y, long difference) {
    return Long.compareUnsigned(x, y) < 0? 1 : 0;
  } // static long borrow(long x, long y, long difference) {

  /**
   * Multiplies two normalized unsigned 192-bit values (with the most significant bit set),
   * each taken as 3 words starting at the given index of the given array, and puts
   * the higher 192 bits of the normalized product into {@code product[0..2]}.
   * The lower bits of the product are discarded (truncated).<br>
   * If the factors are {@code A * 2^-191} and {@code B * 2^-191} (values in {@code [1, 2)}),
   * the product is {@code P * 2^(-191 + r)}, where {@code P} is the result put into {@code product}
   * and {@code r} is the returned value.
   * @param a the array containing the first factor
   * @param ai the index of the most significant word of the first factor
   * @param b the array containing the second factor
   * @param bi the index of the most significant word of the second factor
   * @param product an array to put the 3 words of the normalized product to, may be the same as {@code a} or {@code b}
   * @return 1 if the product is {@code >= 2^383} (i.e. its value as defined above is {@code >= 2}), 0 otherwise
   */
  static int multiply192(long[] a, int ai, long[] b, int bi, long[] product) {
    final long a2 = a[ai], a1 = a[ai + 1], a0 = a[ai + 2];    // a0 is the least significant
    final long b2 = b[bi], b1 = b[bi + 1], b0 = b[bi + 2];
    long lo, hi, s, t;

    // Row 0: a0 * b -> r0..r3; r0 (the lowest word) is not needed, only the carry from it
    long c = unsignedMultiplyHigh(a0, b0);

    lo = a0 * b1; hi = unsignedMultiplyHigh(a0, b1);
    s = lo + c;   hi += carry(lo, c, s);
    long r1 = s;  c = hi;

    lo = a0 * b2; hi = unsignedMultiplyHigh(a0, b2);
    s = lo + c;   hi += carry(lo, c, s);
    long r2 = s;
    long r3 = hi;

    // Row 1: a1 * b added to r1..r4
    lo = a1 * b0; hi = unsignedMultiplyHigh(a1, b0);
    t = lo + r1;  hi += carry(lo, r1, t);
    r1 = t;       c = hi;

    lo = a1 * b1; hi = unsignedMultiplyHigh(a1, b1);
    s = lo + c;   hi += carry(lo, c, s);
    t = s + r2;   hi += carry(s, r2, t);
    r2 = t;       c = hi;

    lo = a1 * b2; hi = unsignedMultiplyHigh(a1, b2);
    s = lo + c;   hi += carry(lo, c, s);
    t = s + r3;   hi += carry(s, r3, t);
    r3 = t;
    long r4 = hi;

    // Row 2: a2 * b added to r2..r5
    lo = a2 * b0; hi = unsignedMultiplyHigh(a2, b0);
    t = lo + r2;  hi += carry(lo, r2, t);
    r2 = t;       c = hi;

    lo = a2 * b1; hi = unsignedMultiplyHigh(a2, b1);
    s = lo + c;   hi += carry(lo, c, s);
    t = s + r3;   hi += carry(s, r3, t);
    r3 = t;       c = hi;

    lo = a2 * b2; hi = unsignedMultiplyHigh(a2, b2);
    s = lo + c;   hi += carry(lo, c, s);
    t = s + r4;   hi += carry(s, r4, t);
    r4 = t;
    final long r5 = hi;

    if (r5 < 0) {                         // The highest bit is set, the product >= 2^383
      product[0] = r5;
      product[1] = r4;
      product[2] = r3;
      return 1;
    }
    product[0] = r5 << 1 | r4 >>> 63;     // Otherwise it's >= 2^382, shift left by 1 bit
    product[1] = r4 << 1 | r3 >>> 63;
    product[2] = r3 << 1 | r2 >>> 63;
    return 0;
  } // static int multiply192(long[] a, int ai, long[] b, int bi, long[] product) {

  /**
   * Multiplies two normalized unsigned 256-bit values (with the most significant bit set),
   * each taken as 4 words starting at the given index of the given array, and puts
   * the higher 256 bits of the normalized product into {@code product[0..3]}.
   * The lower bits of the product are discarded (truncated).<br>
   * If the factors are {@code A * 2^-255} and {@code B * 2^-255} (values in {@code [1, 2)}),
   * the product is {@code P * 2^(-255 + r)}, where {@code P} is the result put into {@code product}
   * and {@code r} is the returned value.
   * @param a the array containing the first factor
   * @param ai the index of the most significant word of the first factor
   * @param b the array containing the second factor
   * @param bi the index of the most significant word of the second factor
   * @param product an array to put the 4 words of the normalized product to, may be the same as {@code a} or {@code b}
   * @return 1 if the product is {@code >= 2^511} (i.e. its value as defined above is {@code >= 2}), 0 otherwise
   */
  static int multiply256(long[] a, int ai, long[] b, int bi, long[] product) {
    final long a3 = a[ai], a2 = a[ai + 1], a1 = a[ai + 2], a0 = a[ai + 3];    // a0 is the least significant
    final long b3 = b[bi], b2 = b[bi + 1], b1 = b[bi + 2], b0 = b[bi + 3];
    long lo, hi, s, t;

    // Row 0: a0 * b -> r0..r4; r0 (the lowest word) is not needed, only the carry from it
    long c = unsignedMultiplyHigh(a0, b0);

    lo = a0 * b1; hi = unsignedMultiplyHigh(a0, b1);
    s = lo + c;   hi += carry(lo, c, s);
    long r1 = s;  c = hi;

    lo = a0 * b2; hi = unsignedMultiplyHigh(a0, b2);
    s = lo + c;   hi += carry(lo, c, s);
    long r2 = s;  c = hi;

    lo = a0 * b3; hi = unsignedMultiplyHigh(a0, b3);
    s = lo + c;   hi += carry(lo, c, s);
    long r3 = s;
    long r4 = hi;

    // Row 1: a1 * b added to r1..r5
    lo = a1 * b0; hi = unsignedMultiplyHigh(a1, b0);
    t = lo + r1;  hi += carry(lo, r1, t);
    r1 = t;       c = hi;

    lo = a1 * b1; hi = unsignedMultiplyHigh(a1, b1);
    s = lo + c;   hi += carry(lo, c, s);
    t = s + r2;   hi += carry(s, r2, t);
    r2 = t;       c = hi;

    lo = a1 * b2; hi = unsignedMultiplyHigh(a1, b2);
    s = lo + c;   hi += carry(lo, c, s);
    t = s + r3;   hi += carry(s, r3, t);
    r3 = t;       c = hi;

    lo = a1 * b3; hi = unsignedMultiplyHigh(a1, b3);
    s = lo + c;   hi += carry(lo, c, s);
    t = s + r4;   hi += carry(s, r4, t);
    r4 = t;
    long r5 = hi;

    // Row 2: a2 * b added to r2..r6
    lo = a2 * b0; hi = unsignedMultiplyHigh(a2, b0);
    t = lo + r2;  hi += carry(lo, r2, t);
    r2 = t;       c = hi;

    lo = a2 * b1; hi = unsignedMultiplyHigh(a2, b1);
    s = lo + c;   hi += carry(lo, c, s);
    t = s + r3;   hi += carry(s, r3, t);
    r3 = t;       c = hi;

    lo = a2 * b2; hi = unsignedMultiplyHigh(a2, b2);
    s = lo + c;   hi += carry(lo, c, s);
    t = s + r4;   hi += carry(s, r4, t);
    r4 = t;       c = hi;

    lo = a2 * b3; hi = unsignedMultiplyHigh(a2, b3);
    s = lo + c;   hi += carry(lo, c, s);
    t = s + r5;   hi += carry(s, r5, t);
    r5 = t;
    long r6 = hi;

    // Row 3: a3 * b added to r3..r7
    lo = a3 * b0; hi = unsignedMultiplyHigh(a3, b0);
    t = lo + r3;  hi += carry(lo, r3, t);
    r3 = t;       c = hi;

    lo = a3 * b1; hi = unsignedMultiplyHigh(a3, b1);
    s = lo + c;   hi += carry(lo, c, s);
    t = s + r4;   hi += carry(s, r4, t);
    r4 = t;       c = hi;

    lo = a3 * b2; hi = unsignedMultiplyHigh(a3, b2);
    s = lo + c;   hi += carry(lo, c, s);
    t = s + r5;   hi += carry(s, r5, t);
    r5 = t;       c = hi;

    lo = a3 * b3; hi = unsignedMultiplyHigh(a3, b3);
    s = lo + c;   hi += carry(lo, c, s);
    t = s + r6;   hi += carry(s, r6, t);
    r6 = t;
    final long r7 = hi;

    if (r7 < 0) {                         // The highest bit is set, the product >= 2^511
      product[0] = r7;
      product[1] = r6;
      product[2] = r5;
      product[3] = r4;
      return 1;
    }
    product[0] = r7 << 1 | r6 >>> 63;     // Otherwise it's >= 2^510, shift left by 1 bit
    product[1] = r6 << 1 | r5 >>> 63;
    product[2] = r5 << 1 | r4 >>> 63;
    product[3] = r4 << 1 | r3 >>> 63;
    return 0;
  } // static int multiply256(long[] a, int ai, long[] b, int bi, long[] product) {

  /**
   * Multiplies two unsigned multi-word values and puts the full product into {@code product}.
   * The factors are given most significant word first, the product is put least significant word first.
   * @param a the array containing the first factor
   * @param ai the index of the most significant word of the first factor
   * @param an the number of words in the first factor
   * @param b the array containing the second factor
   * @param bi the index of the most significant word of the second factor
   * @param bn the number of words in the second factor
   * @param product an array to put the {@code an + bn} words of the product to, different from {@code a} and {@code b}
   */
  static void multiplyFull(long[] a, int ai, int an, long[] b, int bi, int bn, long[] product) {
    for (int j = 0; j < bn; j++)
      product[j] = 0;
    for (int i = 0; i < an; i++) {                           // Row i: a[i] * b added to product[i..i + bn]
      final long x = a[ai + an - 1 - i];
      long c = 0;
      for (int j = 0; j < bn; j++) {
        final long y = b[bi + bn - 1 - j], r = product[i + j];
        long lo = x * y, hi = unsignedMultiplyHigh(x, y);
        final long s = lo + c;    hi += carry(lo, c, s);
        final long t = s + r;     hi += carry(s, r, t);
        product[i + j] = t;
        c = hi;
      }
      product[i + bn] = c;                                   // Not yet touched by the previous rows
    }
  } // static void multiplyFull(long[] a, int ai, int an, long[] b, int bi, int bn, long[] product) {

  /**
   * Multiplies two normalized unsigned 512-bit values (with the most significant bit set),
   * each taken as 8 words starting at the given index of the given array, and puts
   * the higher 512 bits of the normalized product into {@code product[0..7]}.
   * The lower bits of the product are discarded (truncated).<br>
   * If the factors are {@code A * 2^-511} and {@code B * 2^-511} (values in {@code [1, 2)}),
   * the product is {@code P * 2^(-511 + r)}, where {@code P} is the result put into {@code product}
   * and {@code r} is the returned value.
   * @param a the array containing the first factor
   * @param ai the index of the most significant word of the first factor
   * @param b the array containing the second factor
   * @param bi the index of the most significant word of the second factor
   * @param product an array to put the 8 words of the normalized product to, may be the same as {@code a} or {@code b}
   * @return 1 if the product is {@code >= 2^1023} (i.e. its value as defined above is {@code >= 2}), 0 otherwise
   */
  static int multiply512(long[] a, int ai, long[] b, int bi, long[] product) {
    final long[] full = new long[16];                        // Least significant word first
    multiplyFull(a, ai, 8, b, bi, 8, full);
    if (full[15] < 0) {                                      // The highest bit is set, the product >= 2^1023
      for (int w = 0; w < 8; w++)
        product[w] = full[15 - w];
      return 1;
    }
    for (int w = 0; w < 8; w++)                              // Otherwise it's >= 2^1022, shift left by 1 bit
      product[w] = full[15 - w] << 1 | full[14 - w] >>> 63;
    return 0;
  } // static int multiply512(long[] a, int ai, long[] b, int bi, long[] product) {

} // final class UnsignedOps
