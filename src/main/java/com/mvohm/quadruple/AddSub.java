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

import static com.mvohm.quadruple.MantissaOps.numberOfLeadingZeros;
import static com.mvohm.quadruple.Quadruple.EXPONENT_OF_INFINITY;
import static com.mvohm.quadruple.UnsignedOps.branchlessBorrow;
import static com.mvohm.quadruple.UnsignedOps.branchlessCarry;
import static com.mvohm.quadruple.UnsignedOps.branchlessCarryOfSmall;

/**
 * Implementation of addition and subtraction.
 * The methods operate on the fields of the instance {@code q}, which holds the first operand and receives the result.
 * <br>The operands are unpredictable in most of calculations: which of them is greater, whether their signs differ,
 * how far their exponents are from each other, whether there is a carry. A mispredicted jump costs as much as dozens
 * of simple operations, so a single sequence of operations, almost without branching, performs both addition
 * and subtraction of any finite non-zero values:
 * <ol><li>{@link #addNormalized} puts the operand with the greater magnitude first;
 * <li>{@link #alignAndAdd} shifts the mantissa of the lesser one to align it with the greater;
 * <li>{@link #addAligned} adds or subtracts the mantissas;
 * <li>{@link #normalizeAndRound} normalizes the result, rounds it and assigns it to {@code q}.
 * </ol>
 * It is divided into these steps to keep each method smaller than 325 bytes of bytecode,
 * otherwise the JIT compiler would not inline them into the caller's code (see the {@code FreqInlineSize} option of the JVM).
 */
final class AddSub {

  private AddSub() {}

  /**
   * Implements {@link Quadruple#add(Quadruple)}: adds the summand to {@code q}, which receives the result.
   * @param q the instance to operate on
   * @param summand the value to add; not changed (unless it is the same instance as {@code q})
   * @return {@code q} with the new value
   */
  static Quadruple add(Quadruple q, Quadruple summand) {
    if (bothAreNormal(q, summand))                      // The most common case, a single check
      return addNormals(q, summand, false);

    if (q.isNaN() || summand.isNaN()) return q.assignNaN(); // NaN + whatever = NaN;

    if (q.isInfinite()) {
      if (summand.isInfinite() && (q.negative != summand.negative))
        return q.assignNaN();                           // -Infinity + Infinity = NaN
      else return q;                                    // Infinity + X = Infinity
    }

    if (summand.isInfinite()) return q.assign(summand); // x + Infinity = Infinity regardless of their signs

    if (summand.isZero() ) {
      if (q.isZero())                                   // both are zeros
        if (summand.isNegative() && q.isNegative())
          q.negative = true;                            // -0 + -0 = -0
        else q.negative = false;
      return q;                                         // X + 0 = X
    }

    if (q.isZero()) return q.assign(summand);           // 0 + X = X

    return addFinite(q, summand, false);                // Both are regular numbers, at least one is subnormal
  } // static Quadruple add(Quadruple q, Quadruple summand) {

  /**
   * Implements {@link Quadruple#subtract(Quadruple)}: subtracts the subtrahend from {@code q}, which receives the result.
   * @param q the instance to operate on
   * @param subtrahend the value to subtract; not changed (unless it is the same instance as {@code q})
   * @return {@code q} with the new value
   */
  static Quadruple subtract(Quadruple q, Quadruple subtrahend) {
    if (bothAreNormal(q, subtrahend))                   // The most common case, a single check
      return addNormals(q, subtrahend, true);

    if (q.isNaN() || subtrahend.isNaN()) return q.assignNaN(); // NaN - whatever = NaN;

    if (q.isInfinite()) {
      if (subtrahend.isInfinite() && (q.negative == subtrahend.negative))
        return q.assignNaN();                           // Infinity - Infinity = NaN
      else return q;                                    // Infinity - X = Infinity
    }

    if (subtrahend.isInfinite())
      return q.assign(subtrahend).negate();             // X - Infinity = -Infinity regardless of their signs

    if (subtrahend.isZero() ) {
      if (q.isZero())
        if (q.isNegative() && !subtrahend.isNegative())
          q.negative = true;                            // -0.0 - 0.0 = -0.0
        else q.negative = false;                        // 0 - (-0) = 0, -0 - (-0) = 0, 0 - 0 = 0
      return q;                                         // X - 0 = X
    }

    if (q.isZero()) return q.assign(subtrahend).negate(); // 0 - X = -X

    return addFinite(q, subtrahend, true);              // Both are regular numbers, at least one is subnormal
  } // static Quadruple subtract(Quadruple q, Quadruple subtrahend) {

  /**
   * Checks whether both operands are normal numbers (neither zero, nor subnormal, nor infinity, nor NaN)
   * @param q the first operand
   * @param other the second operand
   * @return {@code true} if both operands are normal numbers
   */
  private static boolean bothAreNormal(Quadruple q, Quadruple other) {
    final int e1 = q.exponent, e2 = other.exponent;
    return e1 != 0 && e2 != 0 && e1 != EXPONENT_OF_INFINITY && e2 != EXPONENT_OF_INFINITY;
  } // private static boolean bothAreNormal(Quadruple q, Quadruple other) {

  /**
   * Adds a normal value to {@code q}, which also contains a normal value, or subtracts it from {@code q}
   * @param q the instance to operate on
   * @param other the second operand
   * @param subtract {@code true} to subtract the second operand, {@code false} to add it
   * @return {@code q} with the new value
   */
  private static Quadruple addNormals(Quadruple q, Quadruple other, boolean subtract) {
    return addNormalized(q, q.mantHi, q.mantLo, Integer.toUnsignedLong(q.exponent),
                            other.mantHi, other.mantLo, Integer.toUnsignedLong(other.exponent),
                            q.negative ^ other.negative ^ subtract? 1 : 0);
  } // private static Quadruple addNormals(Quadruple q, Quadruple other, boolean subtract) {

  /**
   * Adds a finite non-zero value to {@code q}, which also contains a finite non-zero value, or subtracts it from {@code q}.
   * Any of the values may be subnormal. Such a value is converted to the normalized form, with an implicit unity
   * and an exponent that is zero or negative.
   * @param q the instance to operate on
   * @param other the second operand
   * @param subtract {@code true} to subtract the second operand, {@code false} to add it
   * @return {@code q} with the new value
   */
  private static Quadruple addFinite(Quadruple q, Quadruple other, boolean subtract) {
    final int lzA = q.exponent == 0? numberOfLeadingZeros(q) : -1; // -1 for a normal value, no shift is needed
    final int lzB = other.exponent == 0? numberOfLeadingZeros(other) : -1;
    return addNormalized(q, shiftLeftHi(q, lzA + 1), shiftLeftLo(q, lzA + 1),
                            Integer.toUnsignedLong(q.exponent) - Math.max(lzA, 0),
                            shiftLeftHi(other, lzB + 1), shiftLeftLo(other, lzB + 1),
                            Integer.toUnsignedLong(other.exponent) - Math.max(lzB, 0),
                            q.negative ^ other.negative ^ subtract? 1 : 0);
  } // private static Quadruple addFinite(Quadruple q, Quadruple other, boolean subtract) {

  /** Returns the higher word of the mantissa of {@code q} shifted left by {@code shift} bits (0..128) */
  private static long shiftLeftHi(Quadruple q, int shift) {
    if (shift == 0)  return q.mantHi;
    if (shift < 64)  return q.mantHi << shift | q.mantLo >>> 64 - shift;
    return shift == 128? 0 : q.mantLo << shift - 64;
  } // private static long shiftLeftHi(Quadruple q, int shift) {

  /** Returns the lower word of the mantissa of {@code q} shifted left by {@code shift} bits (0..128) */
  private static long shiftLeftLo(Quadruple q, int shift) {
    return shift < 64? q.mantLo << shift : 0;
  } // private static long shiftLeftLo(Quadruple q, int shift) {

  /**
   * Adds two values {@code A} and {@code B}, or subtracts the lesser magnitude from the greater one,
   * and assigns the result to {@code q}.
   * The values are given by the fractional parts of their mantissas (with the implicit unities beyond the highest bits)
   * and their biased exponents, which are zero or negative for subnormal values. Their order is arbitrary,
   * this method swaps them, if {@code A} is less than {@code B} in magnitude.
   * @param q the instance that receives the result; its sign is expected to be the sign of {@code A}
   * @param aHi the higher word of the mantissa of {@code A}
   * @param aLo the lower word of the mantissa of {@code A}
   * @param aExp the exponent of {@code A}
   * @param bHi the higher word of the mantissa of {@code B}
   * @param bLo the lower word of the mantissa of {@code B}
   * @param bExp the exponent of {@code B}
   * @param differ 1, if the signs of the summands differ (the magnitudes are to be subtracted), otherwise 0
   * @return {@code q} with the new value
   */
  private static Quadruple addNormalized(Quadruple q, long aHi, long aLo, long aExp, long bHi, long bLo, long bExp, long differ) {
    long x = aHi - bHi;
    long less = aExp - bExp - branchlessBorrow(aHi, bHi, x) >> 63; // All ones, if |A| < |B|, otherwise 0
    if (x == 0 && aExp == bExp)                         // Rare, predictable
      less = Long.compareUnsigned(aLo, bLo) < 0? -1 : 0;

    x = (aHi ^ bHi) & less;   aHi ^= x;  bHi ^= x;      // Swap A and B, if |A| < |B|
    x = (aLo ^ bLo) & less;   aLo ^= x;  bLo ^= x;
    x = (aExp ^ bExp) & less; aExp ^= x; bExp ^= x;

    q.negative ^= (less & differ) != 0;                 // The result has the sign of the greater operand
    return alignAndAdd(q, aHi, aLo, aExp, bHi, bLo, aExp - bExp, differ);
  } // private static Quadruple addNormalized(Quadruple q, long aHi, long aLo, long aExp, ...

  /**
   * Shifts the mantissa of {@code B} with its implicit unity right by {@code shift} bits, so that it consists of
   * the integer part {@code b3} (0 or 1), the words {@code b2, b1}, aligned with the words of the mantissa of {@code A},
   * and the word {@code b0} containing the shifted-out bits, then adds it to {@code A} or subtracts it from {@code A}.
   * If there are non-zero bits lower than {@code b0}, the lowest bit of {@code b0} is set (a sticky bit).
   * It's enough to round the result correctly: the shift is greater than 64 in this case,
   * and the normalization shifts the result left by at most one bit.
   * @param shift the difference between the exponents of {@code A} and {@code B}, non-negative
   * @return {@code q} with the new value
   * @see #addNormalized
   */
  private static Quadruple alignAndAdd(Quadruple q, long aHi, long aLo, long aExp, long bHi, long bLo, long shift, long differ) {
    final int sh = (int)shift;                          // Java uses only 6 lower bits of it, i.e. shift % 64; ~sh means 63 - sh
    long b3 = 1L >>> sh;                                // The implicit unity remains in place only if shift == 0
    long b2 = bHi >>> sh | 2L << ~sh;                   // x << 1 << ~sh is x << 64 - sh, valid for sh == 0 as well
    long b1 = bLo >>> sh | bHi << 1 << ~sh;
    long b0 = bLo << 1 << ~sh;
    if (shift >= 64) {                                  // Shift by whole words
      if (shift < 128)      { b0 = b1 | (b0 != 0? 1 : 0);        b1 = b2; b2 = b3; }
      else if (shift < 192) { b0 = b2 | ((b1 | b0) != 0? 1 : 0); b1 = b3; b2 = 0;  }
      else                  { b0 = 1;                            b1 = b2 = 0;      }
      b3 = 0;
    }
    return addAligned(q, aHi, aLo, aExp, b3, b2, b1, b0, differ);
  } // private static Quadruple alignAndAdd(Quadruple q, long aHi, long aLo, long aExp, long bHi, long bLo, long shift, long differ) {

  /**
   * Adds the aligned mantissa of {@code B} to the mantissa of {@code A} (which is {@code 1:aHi:aLo:0}) or subtracts it.
   * The subtraction is performed as the addition of the two's complement, {@code A - B = A + ~B + 1}.
   * @return {@code q} with the new value
   * @see #alignAndAdd
   */
  private static Quadruple addAligned(Quadruple q, long aHi, long aLo, long aExp, long b3, long b2, long b1, long b0, long differ) {
    final long mask = -differ;                          // All ones for subtraction
    final long r0 = (b0 ^ mask) + differ;
    long carry = differ & (b0 == 0? 1 : 0);             // ~0 + 1 is the only case of the carry out of r0
    b1 ^= mask; b2 ^= mask; b3 ^= mask;

    long x = b1 + carry;     carry = branchlessCarryOfSmall(b1, x);
    final long r1 = x + aLo; carry += branchlessCarry(x, aLo, r1);
    x = b2 + carry;          carry = branchlessCarryOfSmall(b2, x);
    final long r2 = x + aHi; carry += branchlessCarry(x, aHi, r2);
    return normalizeAndRound(q, 1 + b3 + carry, r2, r1, r0, aExp); // The integer part is 0..3
  } // private static Quadruple addAligned(Quadruple q, long aHi, long aLo, long aExp, long b3, long b2, long b1, long b0, long differ) {

  /**
   * Normalizes the value {@code r3:r2:r1:r0 * 2^exp}, where {@code r3} is the integer part (0..3),
   * rounds it half-up by the highest bit that doesn't fit in the mantissa, and assigns it to {@code q} (except the sign).
   * @return {@code q} with the new value
   */
  private static Quadruple normalizeAndRound(Quadruple q, long r3, long r2, long r1, long r0, long exp) {
    // Put the integer part to the two highest bits, so that the normalization is always a shift to the left.
    // The bits that are lost here are lower than the rounding bit
    final long w2 = r3 << 62 | r2 >>> 2, w1 = r2 << 62 | r1 >>> 2, w0 = r1 << 62 | r0 >>> 2;
    final int lz = Long.numberOfLeadingZeros(w2);
    exp += 1 - lz;
    if (lz >= 63 || exp <= 0 || exp >= 0xFFFF_FFFFL)
      return assignUncommon(q, w2, w1, w0, exp + lz);

    final int shift = lz + 1;                           // 1..63, shifts out the highest 1, it becomes the implicit unity
    final long roundingBit = w0 << lz >>> 62 & 1;
    long mantHi = w2 << shift | w1 >>> 64 - shift;
    final long mantLo = (w1 << shift | w0 >>> 64 - shift) + roundingBit;
    if (mantLo == 0 && roundingBit != 0 && ++mantHi == 0) // Rounding overflows the mantissa, it becomes 2.0
      exp++;                                            // If it becomes infinity, the mantissa is already 0
    q.mantHi = mantHi; q.mantLo = mantLo;
    q.exponent = (int)exp;
    return q;
  } // private static Quadruple normalizeAndRound(Quadruple q, long r3, long r2, long r1, long r0, long exp) {

  /**
   * Does the same as {@link #normalizeAndRound} for uncommon results: zero, subnormal values, infinity,
   * and the values that have lost more than 60 leading bits as a result of subtraction.
   * @param q the instance to operate on
   * @param w2 the highest word of the result
   * @param w1 the middle word of the result
   * @param w0 the lowest word of the result
   * @param exp the exponent of the result, provided that the highest bit of {@code w2} is its integer part
   * @return {@code q} with the new value
   */
  private static Quadruple assignUncommon(Quadruple q, long w2, long w1, long w0, long exp) {
    if ((w2 | w1 | w0) == 0)
      return q.assignZero();                            // +0, regardless of the signs of the operands

    while (w2 == 0) {
      w2 = w1; w1 = w0; w0 = 0;
      exp -= 64;
    }
    final int lz = Long.numberOfLeadingZeros(w2);
    exp -= lz;
    if (exp >= 0xFFFF_FFFFL)
      return q.assignInfinity(false);                   // Keeps the sign

    w2 = w2 << lz | w1 >>> 1 >>> ~lz;                   // x >>> 1 >>> ~lz is x >>> 64 - lz, valid for lz == 0 as well
    w1 = w1 << lz | w0 >>> 1 >>> ~lz;
    w0 <<= lz;
    if (exp <= 0)
      return assignSubnormal(q, w2, w1, (int)-exp);

    final long roundingBit = w0 >>> 62 & 1;
    q.mantHi = w2 << 1 | w1 >>> 63;
    q.mantLo = (w1 << 1 | w0 >>> 63) + roundingBit;
    if (q.mantLo == 0 && roundingBit != 0 && ++q.mantHi == 0)
      exp++;
    q.exponent = (int)exp;
    return q;
  } // private static Quadruple assignUncommon(Quadruple q, long w2, long w1, long w0, long exp) {

  /**
   * Assigns to {@code q} the subnormal value with the mantissa {@code hi:lo >>> shift}.
   * No rounding is needed, since a sum or a difference is always a multiple of {@code MIN_VALUE}, so the shifted-out bits are zeros.
   * @param shift the distance to shift the mantissa, 0..127
   * @return {@code q} with the new value
   */
  private static Quadruple assignSubnormal(Quadruple q, long hi, long lo, int shift) {
    q.mantHi = shift < 64? hi >>> shift : 0;
    q.mantLo = shift < 64? lo >>> shift | hi << 1 << ~shift : hi >>> shift - 64;
    q.exponent = 0;
    return q;
  } // private static Quadruple assignSubnormal(Quadruple q, long hi, long lo, int shift) {

}
