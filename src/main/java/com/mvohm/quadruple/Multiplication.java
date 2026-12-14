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

import static com.mvohm.quadruple.MantissaOps.exponentWouldExceedBounds;
import static com.mvohm.quadruple.Quadruple.EXPONENT_OF_MAX_VALUE;
import static com.mvohm.quadruple.Quadruple.EXPONENT_OF_ONE;
import static com.mvohm.quadruple.UnsignedOps.branchlessCarry;
import static com.mvohm.quadruple.UnsignedOps.branchlessCarryOfSmall;
import static com.mvohm.quadruple.UnsignedOps.unsignedMultiplyHigh;

/**
 * Implementation of multiplication.
 * The methods operate on the fields of the instance {@code q}, which holds the first operand and receives the result.
 */
final class Multiplication {

  private Multiplication() {}

  /**
   * Implements {@link Quadruple#multiply(Quadruple)}: multiplies {@code q} by the factor; {@code q} receives the result.
   * @param q the instance to operate on
   * @param factor the value to multiply by; not changed (unless it is the same instance as {@code q})
   * @return {@code q} with the new value
   */
  static Quadruple multiply(Quadruple q, Quadruple factor) {
    if (q.isNaN() || factor.isNaN()) return q.assignNaN(); // NaN * whatever = NaN;

    if (q.isInfinite()) {
      if (factor.isZero()) return q.assignNaN();        // Inf * 0 = NaN
      return q.assignInfinity(factor.negative);         // Change sign if factor is negative:
    }                                                   // Inf * x = Inf, Inf * -x = -Inf...

    if (q.isZero()) {
      if (factor.isInfinite()) return q.assignNaN();    // 0 * Inf = NaN
      return q.assignZero(factor.negative);             // Change sign if factor is negative:
    }                                                   // 0 * x = (x < 0)? -0 : 0; -0 * x = (x < 0)? 0 : -0

    // This is a normal number, non-zero, non-infinity, and factor != NaN
    if (factor.isInfinite())  return q.assignInfinity(factor.negative);
    if (factor.isZero() )     return q.assignZero(factor.negative);

    // Both are regular numbers
    multUnsigned(q, factor);
    q.negative ^= factor.negative;                      // Change sign if factor is negative
    return q;
  } // static Quadruple multiply(Quadruple q, Quadruple factor) {

  /**
   * Multiplies {@code q} by the given {@code Quadruple} factor, ignoring the signs.
   * <br>The calculation is divided into this method, {@link #multMantissas}, {@link #addFactors} and {@link #roundProduct}
   * to keep each of them smaller than 325 bytes of bytecode, otherwise the JIT compiler would not inline them
   * into the caller's code (see the {@code FreqInlineSize} option of the JVM).
   * <br>The product of the mantissas with their implicit unities, {@code P = (2^128 + a) * (2^128 + b)},
   * is computed in local variables as {@code 2^256 + 2^128 * (a + b) + a * b},
   * where {@code a * b} is a 256-bit value obtained from four 64 x 64-bit products.
   * Only the higher 194 bits of {@code P} are needed, since the rounding is half-up by the highest shifted-out bit,
   * which in any case lies above the lowest 64 bits.
   * @param q the instance to operate on
   * @param factor the factor to multiply {@code q} by
   * @return {@code q} with the new value
   */
  private static Quadruple multUnsigned(Quadruple q, Quadruple factor) {
    long productExponent =  Integer.toUnsignedLong(q.exponent) // Preliminarily evaluate the exponent of the product (may get adjusted)
                          + Integer.toUnsignedLong(factor.exponent) - EXPONENT_OF_ONE;

    if (exponentWouldExceedBounds(q, productExponent, 1, 0))      // exp < 129 || exp > EXPONENT_OF_MAX_VALUE, assigns respectively 0 or Infinity
      return q;

    long aHi = q.mantHi, aLo = q.mantLo, bHi = factor.mantHi, bLo = factor.mantLo;
    if (q.exponent == 0 || factor.exponent == 0) {             // One of the factors is subnormal (both can't be, the product would be 0)
      final boolean qIsSubnormal = q.exponent == 0;
      final long hi = qIsSubnormal? aHi : bHi, lo = qIsSubnormal? aLo : bLo;
      final int lz = hi != 0? Long.numberOfLeadingZeros(hi) : 64 + Long.numberOfLeadingZeros(lo);
      productExponent -= lz;
      if (productExponent < -129)                               // Product will be less than 1/2 MIN_VALUE
        return q.assignZero(false);
      final int shift = lz + 1;                                 // Normalize the mantissa: its highest 1 becomes the implicit unity
      final long normHi = shift >= 64? (shift == 128? 0 : lo << shift - 64) : hi << shift | lo >>> 64 - shift;
      final long normLo = shift >= 64? 0 : lo << shift;
      if (qIsSubnormal) { aHi = normHi; aLo = normLo; }
      else              { bHi = normHi; bLo = normLo; }
    }

    return multMantissas(q, aHi, aLo, bHi, bLo, productExponent);
  } // private static Quadruple multUnsigned(Quadruple q, Quadruple factor) {

  /**
   * Computes the product {@code a * b} of the fractional parts of the mantissas, then completes the multiplication
   * @param productExponent the preliminary biased exponent of the product (as if the product were less than 2)
   * @return {@code q} with the new value
   * @see #multUnsigned
   */
  private static Quadruple multMantissas(Quadruple q, long aHi, long aLo, long bHi, long bLo, long productExponent) {
    // a * b: the lowest word (aLo * bLo) is not needed, only the carries out of the word above it
    final long llHi = unsignedMultiplyHigh(aLo, bLo);
    final long lhLo = aLo * bHi, lhHi = unsignedMultiplyHigh(aLo, bHi);
    final long hlLo = aHi * bLo, hlHi = unsignedMultiplyHigh(aHi, bLo);
    final long hhLo = aHi * bHi, hhHi = unsignedMultiplyHigh(aHi, bHi);

    long sum = llHi + lhLo, carry = branchlessCarry(llHi, lhLo, sum);
    final long w1 = sum + hlLo;                                 // bits 64..127 of P
    carry += branchlessCarry(sum, hlLo, w1);

    sum = lhHi + hlHi;   long carry2 = branchlessCarry(lhHi, hlHi, sum);
    final long w2 = sum + hhLo;   carry2 += branchlessCarry(sum, hhLo, w2);
    sum = w2 + carry;    carry2 += branchlessCarryOfSmall(w2, sum);
    final long w3 = hhHi + carry2;                              // a * b < 2^256, no carry out of here
    return addFactors(q, aHi, aLo, bHi, bLo, w3, sum, w1, productExponent);
  } // private static Quadruple multMantissas(Quadruple q, long aHi, long aLo, long bHi, long bLo, long productExponent) {

  /**
   * Adds {@code 2^128 * (a + b) + 2^256} to the product {@code a * b}, given by its higher words {@code w3:w2:w1},
   * then completes the multiplication
   * @return {@code q} with the new value
   * @see #multUnsigned
   */
  private static Quadruple addFactors(Quadruple q, long aHi, long aLo, long bHi, long bLo, long w3, long w2, long w1, long productExponent) {
    long sum = w2 + aLo;   long carry = branchlessCarry(w2, aLo, sum);
    w2 = sum + bLo;   carry += branchlessCarry(sum, bLo, w2);   // bits 128..191 of P
    sum = w3 + aHi;   long intPart = 1 + branchlessCarry(w3, aHi, sum);
    w3 = sum + bHi;   intPart += branchlessCarry(sum, bHi, w3);
    sum = w3 + carry; intPart += branchlessCarryOfSmall(w3, sum);
    return roundProduct(q, intPart, sum, w2, w1, productExponent); // sum = bits 192..255 of P; intPart = bits 256, 257 (1..3)
  } // private static Quadruple addFactors(Quadruple q, long aHi, long aLo, long bHi, long bLo, long w3, long w2, long w1, ...

  /**
   * Normalizes and rounds the product of the mantissas {@code P}, given by its integer part and its higher bits
   * {@code w3:w2:w1} (bits 64..255), and assigns the result to {@code q} (except the sign)
   * @return {@code q} with the new value
   * @see #multUnsigned
   */
  private static Quadruple roundProduct(Quadruple q, long intPart, long w3, long w2, long w1, long productExponent) {
    if (productExponent + (intPart > 1? 1 : 0) <= 0)           // Result is subnormal: round it only once,
      return makeSubnormalProduct(q, intPart, w3, w2, productExponent); // at the position of its LSB

    // If P >= 2^257, the product of the mantissas is >= 2 and has to be shifted right by 1 bit. It's as likely as not,
    // therefore it's done without branching
    final int shift = (int)(intPart >>> 1);                     // 1 if P >= 2^257, otherwise 0
    final long mask = -(long)shift;                             // all ones if P >= 2^257, otherwise 0
    final long roundingBit = w1 >>> 63 & ~mask | w2 & 1 & mask;
    productExponent += shift;
    long mantLo = w2 >>> shift | w3 << 63 & mask;
    long mantHi = w3 >>> shift | intPart << 63 & mask;          // the lower bit of intPart; its higher bit is the implicit unity
    mantLo += roundingBit;
    if (mantLo == 0 && roundingBit != 0 && ++mantHi == 0)      // Rounding overflows the mantissa, it becomes 2.0
      productExponent++;
    if (productExponent > EXPONENT_OF_MAX_VALUE)                // Overflow, return infinity
      return q.assignInfinity(false);

    q.mantHi = mantHi;
    q.mantLo = mantLo;
    q.exponent = (int)productExponent;
    return q;
  } // private static Quadruple roundProduct(Quadruple q, long intPart, long w3, long w2, long w1, long productExponent) {

  /**
   * Assigns to {@code q} the subnormal value of the product of two mantissas, given by its higher bits
   * {@code intPart:w3:w2} (bits 128..257 of the unrounded 258-bit value {@code P}).
   * The value of the product is {@code P * 2^(productExponent - EXPONENT_BIAS - 256)}, so the mantissa
   * of the subnormal result is {@code P >>> (129 - productExponent)}, rounded half-up by the highest shifted-out bit.
   * If the rounding gives {@code 2^128}, the result is {@code MIN_NORMAL}.
   * @param q the instance to operate on
   * @param intPart bits 256..257 of the product (its integer part, 1..3)
   * @param w3 bits 192..255 of the product
   * @param w2 bits 128..191 of the product
   * @param productExponent the preliminary biased exponent of the product (as if the product were less than 2),
   * from 0 to -129 (from -1, if the integer part of the product is 2 or 3)
   * @return {@code q}, with the new value
   */
  private static Quadruple makeSubnormalProduct(Quadruple q, long intPart, long w3, long w2, long productExponent) {
    final int shift = (int)(1 - productExponent);             // the shift of P minus 128, 1..130
    q.mantLo = bitsOfProduct(intPart, w3, w2, shift);
    q.mantHi = bitsOfProduct(intPart, w3, w2, shift + 64);
    q.exponent = 0;
    if ((bitsOfProduct(intPart, w3, w2, shift - 1) & 1) != 0) // The highest shifted-out bit is 1, round up
      if (++q.mantLo == 0 && ++q.mantHi == 0)
        q.exponent = 1;                                         // MIN_NORMAL
    return q;
  } // private static Quadruple makeSubnormalProduct(Quadruple q, long intPart, long w3, long w2, long productExponent) {

  /**
   * Extracts 64 bits from the 192-bit value {@code w4:w3:w2}
   * @param w4 the highest word
   * @param w3 the middle word
   * @param w2 the lowest word
   * @param position the position of the lowest bit to extract (0 is the lowest bit of {@code w2})
   * @return the bits from {@code position} to {@code position + 63}; the bits beyond {@code w4} are 0
   */
  private static long bitsOfProduct(long w4, long w3, long w2, int position) {
    if (position >= 128)
      return position >= 192? 0 : w4 >>> position - 128;
    final long hi = position >= 64? w4 : w3, lo = position >= 64? w3 : w2;
    final int shift = position & 63;
    return shift == 0? lo : lo >>> shift | hi << 64 - shift;
  } // private static long bitsOfProduct(long w4, long w3, long w2, int position) {

}
