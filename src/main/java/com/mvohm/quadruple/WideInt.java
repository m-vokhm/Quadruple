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
import static com.mvohm.quadruple.UnsignedOps.branchlessBorrow;
import static com.mvohm.quadruple.UnsignedOps.branchlessBorrowOfSmall;
import static com.mvohm.quadruple.UnsignedOps.branchlessCarry;
import static com.mvohm.quadruple.UnsignedOps.branchlessCarryOfSmall;
import static com.mvohm.quadruple.UnsignedOps.unsignedMultiplyHigh;

/**
 * Operations on unsigned multi-word integers, used by the functions of {@link QuadMath}: arrays of {@code long},
 * least significant word first. A value with an exponent, {@code W * 2^lsbExponent}, can be rounded to a
 * {@code Quadruple} with {@link #round(Quadruple, boolean, long[], long)}.
 * <p>
 * Fixed-point values are such integers with an implied scale, e.g. 3 words of a 192-bit fraction.
 */
final class WideInt {

  private WideInt() {}

  /**
   * @return a new array with {@code count} words of {@code source} from {@code offset}; for 3, 4 and 5 words,
   * explicitly (it's notably faster than copying a variable number of words); words beyond {@code source} are 0
   */
  static long[] words(long[] source, int offset, int count) {
    return switch (count) {
      case 3 -> new long[] {source[offset], source[offset + 1], source[offset + 2]};
      case 4 -> new long[] {source[offset], source[offset + 1], source[offset + 2], word(source, offset + 3)};
      case 5 -> new long[] {source[offset], source[offset + 1], source[offset + 2], source[offset + 3], word(source, offset + 4)};
      default -> {
        final long[] result = new long[count];
        System.arraycopy(source, offset, result, 0, Math.min(count, source.length - offset));
        yield result;
      }
    };
  }

  private static long word(long[] source, int index) {
    return index < source.length ? source[index] : 0;
  }

  /**
   * @return a table of 3-word entries, the entries of the given table of 4-word entries rounded to the nearest
   * (half up), i.e. without the least significant word; the values must be less than {@code 2^256 - 2^63}
   */
  static long[] narrowed(long[] wide) {
    final long[] result = new long[wide.length / 4 * 3];
    for (int i = 0, k = 0; i < wide.length; i += 4, k += 3) {
      final long[] entry = {wide[i + 1], wide[i + 2], wide[i + 3]};
      addTo(entry, new long[] {wide[i] >>> 63});
      System.arraycopy(entry, 0, result, k, 3);
    }
    return result;
  }

  /** A value before the final rounding: {@code |words| * 2^lsbExponent} with the given sign */
  record Wide(boolean negative, long[] words, long lsbExponent) {
    Quadruple roundTo(Quadruple result) {
      return round(result, negative, words, lsbExponent);
    }
  }

  /** The exponent of the LSB of subnormal values */
  static final long MIN_LSB_EXPONENT  = 1L - EXPONENT_BIAS - 128;
  /** The biased exponent of infinity, as an unsigned value */
  static final long INFINITY_EXPONENT = EXPONENT_OF_INFINITY & 0xFFFF_FFFFL;

  /**
   * Rounds {@code |value| * 2^lsbExponent} to the nearest Quadruple value, ties away from zero, the same way
   * for normal and subnormal results, and assigns it with the given sign to {@code result}.
   * Too large values become infinity, too small ones become zero.
   * @return {@code result}
   */
  static Quadruple round(Quadruple result, boolean negative, long[] value, long lsbExponent) {
    final int top = bitLength(value) - 1;
    if (top < 0)
      return assign(result, negative, 0, 0, 0);
    final long topExponent = lsbExponent + top;
    if (topExponent + EXPONENT_BIAS >= INFINITY_EXPONENT)
      return assign(result, negative, INFINITY_EXPONENT, 0, 0);
    long resultLsb = Math.max(topExponent - 128, MIN_LSB_EXPONENT);
    final long k = resultLsb - lsbExponent;                   // The position of the LSB of the result in the value
    long lo = bitsAt(value, k), hi = bitsAt(value, k + 64);
    long unity = bitsAt(value, k + 128) & 1;                  // 1 for normal results, 0 for subnormal ones
    if ((bitsAt(value, k - 1) & 1) != 0                       // Round up
        && ++lo == 0 && ++hi == 0 && ++unity == 2) {          // The significand overflowed
      unity = 1;
      resultLsb++;
    }
    if (unity == 0)                                           // Subnormal, possibly zero
      return assign(result, negative, 0, hi, lo);
    final long exponent = resultLsb + 128 + EXPONENT_BIAS;
    if (exponent >= INFINITY_EXPONENT)
      return assign(result, negative, INFINITY_EXPONENT, 0, 0);
    return assign(result, negative, exponent, hi, lo);
  } // static Quadruple round(Quadruple result, boolean negative, long[] value, long lsbExponent) {

  static Quadruple assign(Quadruple q, boolean negative, long exponent, long mantHi, long mantLo) {
    q.negative = negative;
    q.exponent = (int)exponent;
    q.mantHi = mantHi;
    q.mantLo = mantLo;
    return q;
  }

  /**
   * Puts the 129-bit significand of a finite non-zero value with the implied unity into {@code significand}
   * (3 words, least significant first), normalizing subnormal values
   * @return the exponent of the LSB of the significand
   */
  static long unpack(Quadruple q, long[] significand) {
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
  } // static long unpack(Quadruple q, long[] significand) {

  /** @return the 64 bits of the value starting at the position {@code pos} (any, the bits outside the value are 0) */
  static long bitsAt(long[] words, long pos) {
    final int n = words.length;
    if (pos >= 64L * n || pos <= -64)
      return 0;
    if (pos < 0)
      return words[0] << -pos;
    final int i = (int)(pos >>> 6), s = (int)(pos & 63);
    long bits = words[i] >>> s;
    if (s != 0 && i + 1 < n)
      bits |= words[i + 1] << 64 - s;
    return bits;
  } // static long bitsAt(long[] words, long pos) {

  /** @return true if any of the lower {@code count} bits of the value is not zero */
  static boolean lowBitsAreNotZero(long[] words, long count) {
    final int n = words.length;
    final int full = (int)Math.min(count >>> 6, n);
    for (int i = 0; i < full; i++)
      if (words[i] != 0) return true;
    final int rest = (int)(count & 63);
    return full < n && rest != 0 && (words[full] & (1L << rest) - 1) != 0;
  }

  /** @return {@code value * 2^shift} ({@code floor} of it, if {@code shift < 0}) in {@code length} words */
  static long[] shifted(long[] value, long shift, int length) {
    final long[] result = new long[length];
    final long start = -shift;                                // The position in value of the bit 0 of the result
    final long first = start >> 6;                            // The word of value with this bit (floor), may be outside
    final int bit = (int)(start & 63);
    long low = wordAt(value, first);
    for (int j = 0; j < length; j++) {                        // The same as bitsAt(value, 64 * j - shift)
      final long high = wordAt(value, first + j + 1);
      result[j] = bit == 0 ? low : low >>> bit | high << 64 - bit;
      low = high;
    }
    return result;
  }

  /** @return {@code value[index]}, or 0 if {@code index} is outside {@code value} */
  private static long wordAt(long[] value, long index) {
    return index >= 0 && index < value.length ? value[(int)index] : 0;
  }

  /** @return the full product, {@code a.length + b.length} words */
  static long[] multiply(long[] a, long[] b) {
    if (a.length == 3 && b.length == 3)
      return multiply3x3(a, b, false);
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
  } // static long[] multiply(long[] a, long[] b) {

  /**
   * @return the upper half of the product of two values of 3 or 2 words (of the same length),
   * i.e. the truncated product of 192-bit or 128-bit fractions
   */
  static long[] multiplyFractions(long[] a, long[] b) {
    return a.length == 3 ? multiply3x3(a, b, true) : multiply2x2Upper(a, b);
  }

  /** @return the upper 2 words of the product of 2-word values, unrolled like {@link #multiply3x3(long[], long[], boolean)} */
  private static long[] multiply2x2Upper(long[] a, long[] b) {
    final long a0 = a[0], a1 = a[1], b0 = b[0], b1 = b[1];
    long lo, hi, s, t;
    // Row 0: a0 * b -> w0..w2, w0 is only needed for the carry, which is in the upper half of a0 * b0
    hi = unsignedMultiplyHigh(a0, b0);
    lo = a0 * b1;   s = lo + hi;  hi = unsignedMultiplyHigh(a0, b1) + branchlessCarry(lo, hi, s);  long w1 = s;
    long w2 = hi;
    // Row 1: a1 * b added to w1..w3
    lo = a1 * b0;   hi = unsignedMultiplyHigh(a1, b0);
    t = w1 + lo;    hi += branchlessCarry(w1, lo, t);
    lo = a1 * b1;   s = lo + hi;  hi = unsignedMultiplyHigh(a1, b1) + branchlessCarry(lo, hi, s);
    t = w2 + s;     hi += branchlessCarry(w2, s, t);      w2 = t;
    return new long[] {w2, hi};
  } // private static long[] multiply2x2Upper(long[] a, long[] b) {

  /** For {@link #series(long[], long[], int, int, int, int, boolean, int, int)}: no steps with fewer words */
  static final int NO_NARROW_STEPS = Integer.MAX_VALUE;

  /**
   * Computes a series by Horner's scheme: {@code c(first) -+ x (c(first + step) -+ x (... -+ x c(last)))},
   * i.e. {@code sum((-+x)^k c(first + k * step))}, with fractions of {@code w = x.length} words (3 or 4);
   * each product is truncated to {@code w} words, as with {@link #multiplyFractions(long[], long[])}.
   * <p>
   * The computation is unrolled, in local variables, without arrays and without branches on the carries.
   * The steps with greater {@code n} (the first of them gives {@code c(last)}) may be computed with fewer words,
   * the upper words of {@code x} and of the coefficients: with 3 words (for {@code w = 4}) for {@code n >= threeWordsFrom},
   * with 2 words for {@code n >= twoWordsFrom}; the errors of such steps, less than {@code 2^-191} and {@code 2^-127},
   * are multiplied by the powers of {@code x} in the result.
   *
   * @param x the variable, {@code w} words
   * @param table the coefficients, {@code w} words each, {@code c(n)} at the index {@code w * (n - tableFirst)}
   * @param tableFirst the {@code n} of the first entry of {@code table}
   * @param first the {@code n} of the first (the greatest) term
   * @param last the {@code n} of the last term, {@code last = first + k * step}
   * @param step the difference of {@code n} of the adjacent terms
   * @param subtract if true, the terms alternate ({@code -x}), otherwise all are added
   * @param threeWordsFrom the least {@code n} of the steps with 3 words ({@code w = 4} only), or {@link #NO_NARROW_STEPS}
   * @param twoWordsFrom the least {@code n} of the steps with 2 words, or {@link #NO_NARROW_STEPS};
   *        for {@code w = 4}, only the steps with 3 words may be computed with 2 words
   * @return the sum, {@code w} words (modulo {@code 2^(64 w)}; the partial sums are expected to be positive)
   */
  static long[] series(long[] x, long[] table, int tableFirst, int first, int last, int step,
                       boolean subtract, int threeWordsFrom, int twoWordsFrom) {
    return x.length == 3 ? series3(x, table, 3, tableFirst, first, last, step, subtract, twoWordsFrom)
                         : series4(x, table, tableFirst, first, last, step, subtract, threeWordsFrom, twoWordsFrom);
  }

  /** {@link #series(long[], long[], int, int, int, int, boolean, int, int)} without the steps with 3 words */
  static long[] series(long[] x, long[] table, int tableFirst, int first, int last, int step,
                       boolean subtract, int twoWordsFrom) {
    return series(x, table, tableFirst, first, last, step, subtract, NO_NARROW_STEPS, twoWordsFrom);
  }

  /**
   * {@link #series(long[], long[], int, int, int, int, boolean, int, int)} for 3 words; the coefficients are
   * the upper 3 words of the entries of {@code table}, {@code stride} words each (3, or 4 for the steps of a 4-word series)
   */
  private static long[] series3(long[] x, long[] table, int stride, int tableFirst, int first, int last, int step,
                                boolean subtract, int twoWordsFrom) {
    final long x0 = x[0], x1 = x[1], x2 = x[2];
    final int offset = stride - 3;
    long lo, hi, s, t, w1, w2, w3, w4, s0, s1, s2;
    int n = last, i = stride * (last - tableFirst) + offset;
    if (n >= twoWordsFrom) {                                   // The steps with 128 bits: (s1, s2) and (x1, x2)
      s1 = table[i + 1];
      s2 = table[i + 2];
      final int narrowLast = Math.max(twoWordsFrom, first);   // The least n of the steps with 128 bits
      while ((n -= step) >= narrowLast) {
        // (p1, p2) = the upper 2 words of (x1, x2) * (s1, s2), as in multiply2x2Upper
        hi = unsignedMultiplyHigh(x1, s1);
        lo = x1 * s2;   s = lo + hi;  hi = unsignedMultiplyHigh(x1, s2) + branchlessCarry(lo, hi, s);  w1 = s;
        w2 = hi;
        lo = x2 * s1;   hi = unsignedMultiplyHigh(x2, s1);
        t = w1 + lo;    hi += branchlessCarry(w1, lo, t);
        lo = x2 * s2;   s = lo + hi;  hi = unsignedMultiplyHigh(x2, s2) + branchlessCarry(lo, hi, s);
        t = w2 + s;     hi += branchlessCarry(w2, s, t);
        final long p1 = t, p2 = hi;
        i = stride * (n - tableFirst) + offset;
        final long c1 = table[i + 1], c2 = table[i + 2];
        if (subtract) {                                        // (s1, s2) = (c1, c2) - (p1, p2)
          s1 = c1 - p1;   s2 = c2 - p2 - branchlessBorrow(c1, p1, s1);
        } else {
          s1 = c1 + p1;   s2 = c2 + p2 + branchlessCarry(c1, p1, s1);
        }
      }
      s0 = 0;
    } else {
      s0 = table[i];
      s1 = table[i + 1];
      s2 = table[i + 2];
      n -= step;
    }
    for (; n >= first; n -= step) {                            // The steps with 192 bits
      // (p0, p1, p2) = the upper 3 words of (x0, x1, x2) * (s0, s1, s2), as in multiply3x3
      hi = unsignedMultiplyHigh(x0, s0);
      lo = x0 * s1;   s = lo + hi;  hi = unsignedMultiplyHigh(x0, s1) + branchlessCarry(lo, hi, s);  w1 = s;
      lo = x0 * s2;   s = lo + hi;  hi = unsignedMultiplyHigh(x0, s2) + branchlessCarry(lo, hi, s);  w2 = s;
      w3 = hi;
      lo = x1 * s0;   hi = unsignedMultiplyHigh(x1, s0);
      t = w1 + lo;    hi += branchlessCarry(w1, lo, t);
      lo = x1 * s1;   s = lo + hi;  hi = unsignedMultiplyHigh(x1, s1) + branchlessCarry(lo, hi, s);
      t = w2 + s;     hi += branchlessCarry(w2, s, t);      w2 = t;
      lo = x1 * s2;   s = lo + hi;  hi = unsignedMultiplyHigh(x1, s2) + branchlessCarry(lo, hi, s);
      t = w3 + s;     hi += branchlessCarry(w3, s, t);      w3 = t;
      w4 = hi;
      lo = x2 * s0;   hi = unsignedMultiplyHigh(x2, s0);
      t = w2 + lo;    hi += branchlessCarry(w2, lo, t);
      lo = x2 * s1;   s = lo + hi;  hi = unsignedMultiplyHigh(x2, s1) + branchlessCarry(lo, hi, s);
      t = w3 + s;     hi += branchlessCarry(w3, s, t);      w3 = t;
      lo = x2 * s2;   s = lo + hi;  hi = unsignedMultiplyHigh(x2, s2) + branchlessCarry(lo, hi, s);
      t = w4 + s;     hi += branchlessCarry(w4, s, t);      w4 = t;
      final long p0 = w3, p1 = w4, p2 = hi;
      i = stride * (n - tableFirst) + offset;
      final long c0 = table[i], c1 = table[i + 1], c2 = table[i + 2];
      if (subtract) {                                          // (s0, s1, s2) = (c0, c1, c2) - (p0, p1, p2)
        s0 = c0 - p0;   long b = branchlessBorrow(c0, p0, s0);
        t = c1 - p1;    s1 = t - b;   b = branchlessBorrow(c1, p1, t) + branchlessBorrowOfSmall(t, s1);
        s2 = c2 - p2 - b;
      } else {
        s0 = c0 + p0;   long c = branchlessCarry(c0, p0, s0);
        t = c1 + p1;    s1 = t + c;   c = branchlessCarry(c1, p1, t) + branchlessCarryOfSmall(t, s1);
        s2 = c2 + p2 + c;
      }
    }
    return new long[] {s0, s1, s2};
  } // private static long[] series3(long[] x, long[] table, int stride, int tableFirst, int first, int last, ...

  /**
   * {@link #series(long[], long[], int, int, int, int, boolean, int, int)} for 4 words; the steps with fewer words
   * form a 3-word series of the upper words of {@code x} and of the coefficients, from the least {@code n >= threeWordsFrom}
   */
  private static long[] series4(long[] x, long[] table, int tableFirst, int first, int last, int step, boolean subtract,
                                int threeWordsFrom, int twoWordsFrom) {
    final long x0 = x[0], x1 = x[1], x2 = x[2], x3 = x[3];
    long lo, hi, s, t, w1, w2, w3, w4, w5, w6, s0, s1, s2, s3;
    int n, i;
    if (last >= threeWordsFrom) {
      final int from = threeWordsFrom <= first ? first : first + (threeWordsFrom - first + step - 1) / step * step;
      final long[] tail = series3(new long[] {x1, x2, x3}, table, 4, tableFirst, from, last, step, subtract, twoWordsFrom);
      s0 = 0;
      s1 = tail[0];
      s2 = tail[1];
      s3 = tail[2];
      n = from - step;
    } else {
      i = 4 * (last - tableFirst);
      s0 = table[i];
      s1 = table[i + 1];
      s2 = table[i + 2];
      s3 = table[i + 3];
      n = last - step;
    }
    for (; n >= first; n -= step) {
      // (p0, p1, p2, p3) = the upper 4 words of (x0, x1, x2, x3) * (s0, s1, s2, s3), row by row as in multiply3x3
      hi = unsignedMultiplyHigh(x0, s0);
      lo = x0 * s1;   s = lo + hi;  hi = unsignedMultiplyHigh(x0, s1) + branchlessCarry(lo, hi, s);  w1 = s;
      lo = x0 * s2;   s = lo + hi;  hi = unsignedMultiplyHigh(x0, s2) + branchlessCarry(lo, hi, s);  w2 = s;
      lo = x0 * s3;   s = lo + hi;  hi = unsignedMultiplyHigh(x0, s3) + branchlessCarry(lo, hi, s);  w3 = s;
      w4 = hi;
      lo = x1 * s0;   hi = unsignedMultiplyHigh(x1, s0);
      t = w1 + lo;    hi += branchlessCarry(w1, lo, t);
      lo = x1 * s1;   s = lo + hi;  hi = unsignedMultiplyHigh(x1, s1) + branchlessCarry(lo, hi, s);
      t = w2 + s;     hi += branchlessCarry(w2, s, t);      w2 = t;
      lo = x1 * s2;   s = lo + hi;  hi = unsignedMultiplyHigh(x1, s2) + branchlessCarry(lo, hi, s);
      t = w3 + s;     hi += branchlessCarry(w3, s, t);      w3 = t;
      lo = x1 * s3;   s = lo + hi;  hi = unsignedMultiplyHigh(x1, s3) + branchlessCarry(lo, hi, s);
      t = w4 + s;     hi += branchlessCarry(w4, s, t);      w4 = t;
      w5 = hi;
      lo = x2 * s0;   hi = unsignedMultiplyHigh(x2, s0);
      t = w2 + lo;    hi += branchlessCarry(w2, lo, t);
      lo = x2 * s1;   s = lo + hi;  hi = unsignedMultiplyHigh(x2, s1) + branchlessCarry(lo, hi, s);
      t = w3 + s;     hi += branchlessCarry(w3, s, t);      w3 = t;
      lo = x2 * s2;   s = lo + hi;  hi = unsignedMultiplyHigh(x2, s2) + branchlessCarry(lo, hi, s);
      t = w4 + s;     hi += branchlessCarry(w4, s, t);      w4 = t;
      lo = x2 * s3;   s = lo + hi;  hi = unsignedMultiplyHigh(x2, s3) + branchlessCarry(lo, hi, s);
      t = w5 + s;     hi += branchlessCarry(w5, s, t);      w5 = t;
      w6 = hi;
      lo = x3 * s0;   hi = unsignedMultiplyHigh(x3, s0);
      t = w3 + lo;    hi += branchlessCarry(w3, lo, t);
      lo = x3 * s1;   s = lo + hi;  hi = unsignedMultiplyHigh(x3, s1) + branchlessCarry(lo, hi, s);
      t = w4 + s;     hi += branchlessCarry(w4, s, t);      w4 = t;
      lo = x3 * s2;   s = lo + hi;  hi = unsignedMultiplyHigh(x3, s2) + branchlessCarry(lo, hi, s);
      t = w5 + s;     hi += branchlessCarry(w5, s, t);      w5 = t;
      lo = x3 * s3;   s = lo + hi;  hi = unsignedMultiplyHigh(x3, s3) + branchlessCarry(lo, hi, s);
      t = w6 + s;     hi += branchlessCarry(w6, s, t);      w6 = t;
      final long p0 = w4, p1 = w5, p2 = w6, p3 = hi;
      i = 4 * (n - tableFirst);
      final long c0 = table[i], c1 = table[i + 1], c2 = table[i + 2], c3 = table[i + 3];
      if (subtract) {                                          // (s0, s1, s2, s3) = (c0, c1, c2, c3) - (p0, p1, p2, p3)
        s0 = c0 - p0;   long b = branchlessBorrow(c0, p0, s0);
        t = c1 - p1;    s1 = t - b;   b = branchlessBorrow(c1, p1, t) + branchlessBorrowOfSmall(t, s1);
        t = c2 - p2;    s2 = t - b;   b = branchlessBorrow(c2, p2, t) + branchlessBorrowOfSmall(t, s2);
        s3 = c3 - p3 - b;
      } else {
        s0 = c0 + p0;   long c = branchlessCarry(c0, p0, s0);
        t = c1 + p1;    s1 = t + c;   c = branchlessCarry(c1, p1, t) + branchlessCarryOfSmall(t, s1);
        t = c2 + p2;    s2 = t + c;   c = branchlessCarry(c2, p2, t) + branchlessCarryOfSmall(t, s2);
        s3 = c3 + p3 + c;
      }
    }
    return new long[] {s0, s1, s2, s3};
  } // private static long[] series4(long[] x, long[] table, int tableFirst, int first, int last, int step, ...

  /**
   * @return the product of 3-word values: all 6 words, or the upper 3 of them if {@code upper};
   * the same as the loop of {@link #multiply(long[], long[])}, but unrolled, in local variables
   * and without branches on the (unpredictable) carries; about twice as fast
   */
  private static long[] multiply3x3(long[] a, long[] b, boolean upper) {
    final long a0 = a[0], a1 = a[1], a2 = a[2], b0 = b[0], b1 = b[1], b2 = b[2];
    long lo, hi, s, t;
    // Row 0: a0 * b -> w0..w3
    final long w0 = a0 * b0;
    hi = unsignedMultiplyHigh(a0, b0);
    lo = a0 * b1;   s = lo + hi;  hi = unsignedMultiplyHigh(a0, b1) + branchlessCarry(lo, hi, s);  long w1 = s;
    lo = a0 * b2;   s = lo + hi;  hi = unsignedMultiplyHigh(a0, b2) + branchlessCarry(lo, hi, s);  long w2 = s;
    long w3 = hi;
    // Row 1: a1 * b added to w1..w4
    lo = a1 * b0;   hi = unsignedMultiplyHigh(a1, b0);
    t = w1 + lo;    hi += branchlessCarry(w1, lo, t);     w1 = t;
    lo = a1 * b1;   s = lo + hi;  hi = unsignedMultiplyHigh(a1, b1) + branchlessCarry(lo, hi, s);
    t = w2 + s;     hi += branchlessCarry(w2, s, t);      w2 = t;
    lo = a1 * b2;   s = lo + hi;  hi = unsignedMultiplyHigh(a1, b2) + branchlessCarry(lo, hi, s);
    t = w3 + s;     hi += branchlessCarry(w3, s, t);      w3 = t;
    long w4 = hi;
    // Row 2: a2 * b added to w2..w5
    lo = a2 * b0;   hi = unsignedMultiplyHigh(a2, b0);
    t = w2 + lo;    hi += branchlessCarry(w2, lo, t);     w2 = t;
    lo = a2 * b1;   s = lo + hi;  hi = unsignedMultiplyHigh(a2, b1) + branchlessCarry(lo, hi, s);
    t = w3 + s;     hi += branchlessCarry(w3, s, t);      w3 = t;
    lo = a2 * b2;   s = lo + hi;  hi = unsignedMultiplyHigh(a2, b2) + branchlessCarry(lo, hi, s);
    t = w4 + s;     hi += branchlessCarry(w4, s, t);      w4 = t;
    final long w5 = hi;
    return upper ? new long[] {w3, w4, w5} : new long[] {w0, w1, w2, w3, w4, w5};
  } // private static long[] multiply3x3(long[] a, long[] b, boolean upper) {

  /** Adds {@code y} to {@code x} (modulo {@code 2^(64 * x.length)}); {@code y} may be shorter */
  static void addTo(long[] x, long[] y) {
    long carry = 0;
    for (int j = 0; j < x.length; j++) {
      final long yj = j < y.length ? y[j] : 0;
      final long s = x[j] + yj + carry;
      carry = Long.compareUnsigned(s, x[j]) < 0 || carry != 0 && s == x[j] ? 1 : 0;
      x[j] = s;
    }
  }

  /**
   * Subtracts {@code y} from {@code x} (modulo {@code 2^(64 * x.length)}); {@code y} may be shorter
   * @return true if {@code y > x}, i.e. there's a borrow out of {@code x}
   */
  static boolean subtractFrom(long[] x, long[] y) {
    long borrow = 0;
    for (int j = 0; j < x.length; j++) {
      final long yj = j < y.length ? y[j] : 0;
      final long d = x[j] - yj - borrow;
      borrow = Long.compareUnsigned(x[j], yj) < 0 || borrow != 0 && x[j] == yj ? 1 : 0;
      x[j] = d;
    }
    return borrow != 0;
  }

  /** Negates {@code x} (two's complement modulo {@code 2^(64 * x.length)}) */
  static void negate(long[] x) {
    long carry = 1;
    for (int j = 0; j < x.length; j++) {
      x[j] = ~x[j] + carry;
      carry = carry != 0 && x[j] == 0 ? 1 : 0;
    }
  }

  /** Compares two values of any lengths */
  static int compare(long[] x, long[] y) {
    for (int j = Math.max(x.length, y.length) - 1; j >= 0; j--) {
      final long xj = j < x.length ? x[j] : 0, yj = j < y.length ? y[j] : 0;
      if (xj != yj)
        return Long.compareUnsigned(xj, yj);
    }
    return 0;
  }

  /**
   * @return {@code a / b} (with the given sign) before the rounding, for positive {@code a} and {@code b};
   * the relative error is less than {@code 2^-200}
   * <p>
   * {@code y = 1/B}, {@code B = b / 2^Lb} in {@code [1, 2)}, by Newton's method, {@code y <- y + y e}, {@code e = 1 - B y},
   * each step with the needed width only: the initial {@code y} (from a {@code double}) has the relative error
   * {@code |e| < 1.5 * 2^-52}; then {@code y} with 127 fractional bits (2 words), {@code |e| < 2^-102.5};
   * then with 255 fractional bits (4 words), {@code |e| < 2^-204.5}. Since {@code e} is small, only its significant words
   * are multiplied by {@code y}.
   */
  static Wide divide(Wide a, Wide b, boolean negative) {
    final int topA = bitLength(a.words()) - 1, topB = bitLength(b.words()) - 1;
    final long[] na = shifted(a.words(), 255 - topA, 4);      // a = na * 2^(a.lsb + topA - 255), na in [2^255, 2^256)
    final long[] nb = shifted(b.words(), 255 - topB, 4);      // B = nb / 2^255
    final long y0 = (long)(1 / ((nb[3] >>> 11) * 0x1p-52) * 0x1p62);      // 1/B with 62 fractional bits, in (2^61, 2^62]

    // y1 = y0 + y0 e0, e0 = 1 - B y0, with B truncated to 127 fractional bits (B y0 has 189)
    final long[] e0 = multiply(new long[] {nb[2], nb[3]}, new long[] {y0});
    final boolean e0Negative = differenceFromPowerOfTwo(e0, 189);         // |e0| * 2^189 < 2^139
    final long[] y1 = {0, y0 << 1};                           // y0 with 127 fractional bits (y < 2)
    addOrSubtract(y1, shifted(multiply(new long[] {y0}, e0), -124, 2), e0Negative);   // y0 e0, 62 + 189 - 124 = 127

    // y2 = y1 + y1 e1, e1 = 1 - B y1 (B y1 has 255 + 127 = 382 fractional bits)
    final long[] e1 = multiply(nb, y1);
    final boolean e1Negative = differenceFromPowerOfTwo(e1, 382);         // |e1| * 2^382 < 2^280
    final long[] e1Upper = shifted(e1, -126, 3);              // |e1| with 256 fractional bits, < 2^154
    final long[] y2 = shifted(y1, 128, 4);                   // y1 with 255 fractional bits
    addOrSubtract(y2, shifted(multiply(y1, e1Upper), -128, 4), e1Negative);   // y1 e1, 127 + 256 - 128 = 255

    // a = na * 2^La, b = (nb / 2^255) * 2^(255 + Lb), a / b = na * (y2 / 2^255) * 2^(La - 255 - Lb)
    return new Wide(negative, multiply(na, y2), a.lsbExponent() + topA - 255 - 255 - 255 - (b.lsbExponent() + topB - 255));
  } // static Wide divide(Wide a, Wide b, boolean negative) {

  /**
   * @return {@code sqrt(a)} before the rounding, for a positive {@code a}; the relative error is less than {@code 2^-200}
   * <p>
   * {@code sqrt(a) = m y 2^(k/2)}, {@code a = m 2^k}, {@code m} in {@code [1, 4)}, {@code y = 1/sqrt(m)} by Newton's method,
   * {@code y <- y + y e / 2}, {@code e = 1 - m y^2}, like in {@link #divide(Wide, Wide, boolean)}: the relative error
   * of {@code y}, {@code d}, becomes about {@code 1.5 d^2}: {@code 2^-52} for the initial {@code y}, {@code 2^-103.4}
   * with 127 fractional bits, {@code 2^-206} with 255 fractional bits.
   */
  static Wide sqrt(Wide a) {
    final int top = bitLength(a.words()) - 1;
    long k = a.lsbExponent() + top;                           // a = m * 2^k, m in [1, 2)
    final long[] m = shifted(a.words(), 256 - top + (k & 1), 5);         // m * 2^256, or 2m if k is odd, in [1, 4)
    k -= k & 1;
    final long y0 = (long)(1 / Math.sqrt(m[4] + (m[3] >>> 11) * 0x1p-53) * 0x1p62);   // 1/sqrt(m), 62 fractional bits

    // y1 = y0 + y0 e0 / 2, e0 = 1 - m y0^2, with m truncated to 126 fractional bits (m y0^2 has 126 + 124 = 250)
    final long[] e0 = multiply(shifted(m, -130, 2), multiply(new long[] {y0}, new long[] {y0}));
    final boolean e0Negative = differenceFromPowerOfTwo(e0, 250);         // |e0| * 2^250 < 2^200
    final long[] y1 = {0, y0 << 1};                           // y0 with 127 fractional bits (y < 2)
    addOrSubtract(y1, shifted(multiply(new long[] {y0}, e0), -186, 2), e0Negative);    // y0 e0 / 2, 62 + 250 - 186 = 126 + 1

    // y2 = y1 + y1 e1 / 2, e1 = 1 - m y1^2 (m with 254 fractional bits, y1^2 with 254, the product with 508)
    final long[] e1 = multiply(shifted(m, -2, 4), multiply(y1, y1));
    final boolean e1Negative = differenceFromPowerOfTwo(e1, 508);         // |e1| * 2^508 < 2^406
    final long[] e1Upper = shifted(e1, -252, 3);              // |e1| with 256 fractional bits, < 2^154
    final long[] y2 = shifted(y1, 128, 4);                   // y1 with 255 fractional bits
    addOrSubtract(y2, shifted(multiply(y1, e1Upper), -129, 4), e1Negative);   // y1 e1 / 2, 127 + 256 - 129 = 254 + 1

    return new Wide(false, multiply(m, y2), k / 2 - 256 - 255);           // sqrt(a) = m / sqrt(m) * 2^(k/2)
  } // static Wide sqrt(Wide a) {

  /**
   * Replaces {@code p} by {@code |2^k - p|}, which must be less than {@code 2^(64 p.length - 1)}
   * @return true if {@code p > 2^k}
   */
  private static boolean differenceFromPowerOfTwo(long[] p, int k) {
    negate(p);                                                // -p modulo 2^(64 p.length)
    final long[] power = new long[p.length];
    power[k >>> 6] = 1L << (k & 63);
    addTo(p, power);                                          // 2^k - p
    final boolean negative = p[p.length - 1] < 0;
    if (negative)
      negate(p);
    return negative;
  }

  /** Adds {@code y} to {@code x}, or subtracts it if {@code subtract} */
  private static void addOrSubtract(long[] x, long[] y, boolean subtract) {
    if (subtract)
      subtractFrom(x, y);
    else
      addTo(x, y);
  }

  /**
   * @return {@code a + b}, or {@code a - b} for {@code a >= b}, of positive values (signs are ignored),
   * with 320 bits below the top of the greater one, truncated
   */
  static Wide addPositive(Wide a, Wide b, boolean subtract) {
    final long top = Math.max(a.lsbExponent() + bitLength(a.words()), b.lsbExponent() + bitLength(b.words()));
    final long lsb = top - 320;
    final long[] result = shifted(a.words(), a.lsbExponent() - lsb, 6);
    final long[] other = shifted(b.words(), b.lsbExponent() - lsb, 6);
    if (subtract)
      subtractFrom(result, other);
    else
      addTo(result, other);
    return new Wide(false, result, lsb);
  }

  /** @return the number of significant bits of the value, 0 for 0 */
  static int bitLength(long[] x) {
    for (int j = x.length - 1; j >= 0; j--)
      if (x[j] != 0)
        return 64 * j + 64 - Long.numberOfLeadingZeros(x[j]);
    return 0;
  }

}
