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
    for (int j = 0; j < length; j++)
      result[j] = bitsAt(value, 64L * j - shift);
    return result;
  }

  /** @return the full product, {@code a.length + b.length} words */
  static long[] multiply(long[] a, long[] b) {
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

  /** @return the number of significant bits of the value, 0 for 0 */
  static int bitLength(long[] x) {
    for (int j = x.length - 1; j >= 0; j--)
      if (x[j] != 0)
        return 64 * j + 64 - Long.numberOfLeadingZeros(x[j]);
    return 0;
  }

}
