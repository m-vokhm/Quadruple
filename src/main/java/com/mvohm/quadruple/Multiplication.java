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

import static com.mvohm.quadruple.Buffers.unpack_To5x32;
import static com.mvohm.quadruple.MantissaOps.exponentWouldExceedBounds;
import static com.mvohm.quadruple.MantissaOps.numberOfLeadingZeros;
import static com.mvohm.quadruple.MantissaOps.shiftMantLeft;
import static com.mvohm.quadruple.Quadruple.EXPONENT_OF_MAX_VALUE;
import static com.mvohm.quadruple.Quadruple.EXPONENT_OF_ONE;
import static com.mvohm.quadruple.Quadruple.HIGHER_32_BITS;
import static com.mvohm.quadruple.Quadruple.LOWER_32_BITS;

import java.util.Arrays;

import com.mvohm.quadruple.Quadruple.ThreadLocalBuffers;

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

  /** Multiples {@code q} by the given {@code Quadruple} factor, ignoring the signs
   * <br>Uses static arrays
   * <b><i>BUFFER_5x32_A, BUFFER_5x32_B, BUFFER_10x32_A</i></b>
   * @param q the instance to operate on
   * @param factor the factor to multiply {@code q} by
   */
  private static Quadruple multUnsigned(Quadruple q, Quadruple factor) {
    final ThreadLocalBuffers buffers = Quadruple.threadLocalBuffers.get();

    // will use these buffers to hold unpacked mantissas of the factors (5 longs each, 4 x 32 bits + higher (implicit) unity)
    final long[] factor1 = buffers.BUFFER_5x32_A;
    final long[] factor2 = buffers.BUFFER_5x32_B;
    final long[] product = buffers.BUFFER_10x32_A;

    long productExponent =  Integer.toUnsignedLong(q.exponent) // Preliminarily evaluate the exponent of the product (may get adjusted)
                          + Integer.toUnsignedLong(factor.exponent) - EXPONENT_OF_ONE;

    if (exponentWouldExceedBounds(q, productExponent, 1, 0))      // exp < 129 || exp > EXPONENT_OF_MAX_VALUE, assigns respectively 0 or Infinity
      return q;

    // put the mantissas into the buffers that will be used by the proper multiplication
    productExponent = normalizeAndUnpack(q, factor, productExponent, factor1, factor2); // May decrease productExponent
    if (productExponent < -129)                               // Product will be less than 1/2 MIN_VALUE
      return q.assignZero(false);

    multiplyBuffers(factor1, factor2, product);               // Leaves the higher half-words empty
    if (productExponent + (product[1] > 1? 1 : 0) <= 0)       // Result is subnormal: round it only once,
      return makeSubnormalProduct(q, product, productExponent); // at the position of its LSB

    final boolean isRoundedUp = roundBuffer(product);
    productExponent = normalizeProduct(product, productExponent, isRoundedUp);
    if (productExponent > EXPONENT_OF_MAX_VALUE)                            // Overflow, return infinity
      return q.assignInfinity(false);

    packBufferToMantissa(q, product);
    q.exponent = (int)productExponent;
    return q;
  } // private static Quadruple multUnsigned(Quadruple q, Quadruple factor) {

  /**
   * Prepares the mantissas for being multiplied:<br>
   * if one of the factors is subnormal, normalizes it and appropriately corrects the exponent of the product,
   * then unpack both mantissas to buffers {@code buffer1}, {@code buffer2}.
   * @param q the instance to operate on
   * @param factor the factor to multiply {@code q} by
   * @param productExponent preliminary evaluated value of the exponent of the product
   * @param buffer1 a buffer to hold unpacked mantissa of one of the factors (5 longs, each holds 32 bits )
   * @param buffer2 a buffer to hold unpacked mantissa of the other factor
   * @return the exponent of the product, corrected in case if one of the factors is subnormal
   * <br>Covered
   */
  private static long normalizeAndUnpack(Quadruple q, Quadruple factor, long productExponent, long[] buffer1, long[] buffer2) {

    // If one of the numbers is subnormal, put its mantissa in mantHi, mantLo
    long factorMantHi = factor.mantHi, factorMantLo = factor.mantLo;
    boolean oneIsSubnormal = false;
    if (q.exponent == 0) {               // q is subnormal
      oneIsSubnormal = true;
    } else if (factor.exponent == 0) {   // factor is subnormal, copy it's mantissa to q and that of q to mantHi, mantLo
      factorMantHi = q.mantHi; factorMantLo = q.mantLo;
      q.mantHi = factor.mantHi; q.mantLo = factor.mantLo;
      oneIsSubnormal = true;
    }

    if (oneIsSubnormal) {       // Subnotmal's mantissa is here now. Normalize it and adjust exponent
      final int lz = numberOfLeadingZeros(q);
      productExponent -= lz;
      if (productExponent < -129)  // Product would be less than (MIN_VALUE / 2)
        return productExponent;
      shiftMantLeft(q, lz+1);      // Normalize mantissa
    }

    unpack_To5x32(q.mantHi, q.mantLo, buffer1);
    unpack_To5x32(factorMantHi, factorMantLo, buffer2);
    return productExponent;
  } // private static long normalizeAndUnpack(Quadruple q, Quadruple factor, long productExponent, long[] buffer1, long[] buffer2) {

  /**
   * Multiplies the value stored in {@code factor1} as unpacked 128-bit}<br>
   * {@code (4 x 32 bit + highest (implicit) unity)}
   * <br>
   * by the value stored in factor2 of the same format and saves the result
   * in the {@code product} as unpacked 256-bit value}<br>
   * {@code (8 x 32 bit + 1 or 2 highest bits of the product + 0)  }
   * @param factor1 contains the unpacked value of factor1
   * @param factor2 contains the unpacked value of factor2
   * @param product gets filled with the unpacked value of the product
   */
  private static void multiplyBuffers(long[] factor1, long[] factor2, long[] product) {
    assert(factor1.length == factor2.length && product.length == factor1.length * 2):
          "Factors' lengths must be equal to each other and twice less than the product's length";

    Arrays.fill(product, 0);
    final int maxIdxFact = factor1.length - 1;
    long sum = 0;

    for (int i = maxIdxFact; i >= 0; i--) { // compute partial 32-bit products
      for (int j = maxIdxFact; j >= 0; j--) {
        sum = factor1[i] * factor2[j];
        product[i + j + 1] += sum & LOWER_32_BITS;
        product[i + j] += (sum >>> 32) + (product[i + j + 1] >>> 32);
        product[i + j + 1] &= LOWER_32_BITS;
      }
    }
  } // private static void multiplyBuffers(long[] factor1, long[] factor2, long[] product) {

  /**
   * Rounds the content of the given unpacked buffer
   * so that it contains 128 bits of the fractional part of the product.
   * The integer part of the product of two mantissas is contained in the lowest bits of it buffer[1],
   * the fractional part is contained in the lower half-words of buffer[2]..buffer[6].
   * If bit 129 (counting rightwards starting from the point position),
   * i.e. bit 31 of buffer[6], is 1, the content of buffer[1] -- buffer[5] gets incremented.
   * @return a flag signifying that the number is actually rounded up,
   * used to prevent unnecessary rounding in the future
   */
  private static boolean roundBuffer(long[] buffer) {
    buffer[6] += 0x8000_0000L;               // it's 1/2 of the LSB. Round half-up
    if ((buffer[6] & 0x1_0000_0000L) == 0)   // no carry at all
      return false;

    for (int i = 5;; i--) {             // it will inevitably break, at most at the last iteration
      buffer[i + 1] = 0;                // If there's carry here, the lower word = 0
      buffer[i]++;                      // propagate the carry. The higher half-word is always 0
      if ((buffer[i] & 0x1_0000_0000L) == 0) // Still 0. No carry to the next higher word
        break;
    }
    return true;
  } // private static boolean roundBuffer(long[] buffer) {

  /**
   * Normalizes a product of multiplication.<br>
   * The product may be => 2 (e.g. 1.9 * 1.9 = 3.61), in this case it should be
   * divided by two, and the exponent should be incremented.
   * @param product a buffer containing the product
   * @param productExponent preliminary evaluated exponent of the product (may get adjusted)
   * @param isRoundedUp a flag signifying that rounding should not be applied
   * @return the exponent of the product, perhaps adjusted
   */
  private static long normalizeProduct(long[] product, long productExponent, boolean isRoundedUp) {
    if (product[1] > 1) {                   // Carry to the highest (implied) bit --
      productExponent++;
      if (productExponent <= EXPONENT_OF_MAX_VALUE)
        shiftBufferRight(product, isRoundedUp);
    }
    return productExponent;
  } // private static long normalizeProduct(long[] product, long productExponent, boolean isRoundedUp) {

  /**
   * Packs unpacked mantissa held in the given buffer
   * (0, 1 (integer part, i.e. implicit unity), + 4 longs containing 32 bits each)
   * into the {@code mantLo}, {@code mantHi} fields of {@code q}
   * @param q the instance to operate on
   * @param buffer of 6 (at least) longs, containing the fractional part of the mantissa in the lower halves of words 2..5
   * <br> Covered (no special data required)
   */
  private static void packBufferToMantissa(Quadruple q, long[] buffer) {
    q.mantLo = buffer[5] & LOWER_32_BITS | (buffer[4] << 32);
    q.mantHi = buffer[3] & LOWER_32_BITS | (buffer[2] << 32);
  } // private static void packBufferToMantissa(Quadruple q, long[] buffer) {

  /**
   * Assigns to {@code q} the subnormal value of the product of two mantissas, contained in the given buffer
   * as an unrounded 258-bit value {@code P} (the integer part in {@code product[1]},
   * 256 bits of the fractional part in the lower halves of {@code product[2]..product[9]}).
   * The value of the product is {@code P * 2^(productExponent - EXPONENT_BIAS - 256)}, so the mantissa
   * of the subnormal result is {@code P >>> (129 - productExponent)}, rounded half-up by the highest shifted-out bit.
   * If the rounding gives {@code 2^128}, the result is {@code MIN_NORMAL}.
   * @param q the instance to operate on
   * @param product the buffer containing the product of the mantissas
   * @param productExponent the preliminary biased exponent of the product (as if the product were less than 2),
   * from 0 to -129 (from -1, if the integer part of the product is 2 or 3)
   * @return {@code q}, with the new value
   */
  private static Quadruple makeSubnormalProduct(Quadruple q, long[] product, long productExponent) {
    final int shift = (int)(129 - productExponent);          // 129..258
    q.mantLo = bitsOfBuffer(product, shift);
    q.mantHi = bitsOfBuffer(product, shift + 64);
    q.exponent = 0;
    if ((bitsOfBuffer(product, shift - 1) & 1) != 0)          // The highest shifted-out bit is 1, round up
      if (++q.mantLo == 0 && ++q.mantHi == 0)
        q.exponent = 1;                                       // MIN_NORMAL
    return q;
  } // private static Quadruple makeSubnormalProduct(Quadruple q, long[] product, long productExponent) {

  /**
   * Extracts 64 bits from an unpacked buffer, containing 32 bits in each word, the lowest bits in the last word.
   * @param buffer the buffer
   * @param position the position of the lowest bit to extract (0 is the lowest bit of the last word)
   * @return the bits from {@code position} to {@code position + 63}; the bits beyond the buffer are 0
   */
  private static long bitsOfBuffer(long[] buffer, int position) {
    final int lastWord = buffer.length - 1;
    long result = 0;
    for (int word = position / 32; word <= position / 32 + 2 && word <= lastWord; word++) {
      final long bits = buffer[lastWord - word] & LOWER_32_BITS;
      final int offset = word * 32 - position;               // the position of the lowest bit of the word in the result
      if (offset < 0)
        result |= bits >>> -offset;
      else if (offset < 64)
        result |= bits << offset;
    }
    return result;
  } // private static long bitsOfBuffer(long[] buffer, int position) {

  /**
   * Shifts the contents of a buffer, containing the unpacked mantissa
   * of a Quadruple as the lower halves of {@code buffer[2] -- buffer[5]}, rightwards one bit.
   * Rounds it up unless the {@code isRoundedUp} parameter is {@code true}.
   * @param buffer the buffer of (at least) 6 longs, containing the mantissa of a Quadruple value
   * @param isRoundedUp a flag to prevent extra rounding in case if the value is already rounded up
   */
  private static void shiftBufferRight(long[] buffer, boolean isRoundedUp) {
    if (isRoundedUp)
      shiftBuffRightWithoutRounding(buffer);
    else
      shiftBuffRightWithRounding(buffer); // There can't be carry to the highest (implied) bit, no need to check it
  } // private static void shiftBufferRight(long[] buffer, boolean isRoundedUp) {

  /**
   * Shifts the contents of a buffer, containing the unpacked mantissa
   * of a Quadruple as the lower halves of {@code buffer[2] -- buffer[5]}, rightwards one bit, and rounds it up.
   * @param buffer the buffer of (at least) 6 longs, containing the mantissa of a Quadruple value
   */
  private static void shiftBuffRightWithRounding(long[] buffer) {
    final long carry = buffer[5] & 1;
    shiftBuffRightWithoutRounding(buffer);
    buffer[5] += carry;                   // former LSB, currently shifted out
    for (int i = 5; i >= 2; i--) {        // Propagate carry.
      if ((buffer[i] & HIGHER_32_BITS) != 0) { // OVerflow of the lower 32 bits
        buffer[i] &= LOWER_32_BITS;
        buffer[i - 1]++;                  // Add carry to the next higher word
      }
    }
  } // private static void shiftBuffRightWithRounding(long[] buffer) {

  /**
   * Shifts the contents of a buffer, containing the unpacked mantissa
   * of a Quadruple as the lower halves of {@code buffer[2] -- buffer[5]}, rightwards one bit, without rounding it up
   * (the shifted-out LSB is just truncated).
   * @param buffer the buffer of (at least) 6 longs, containing the mantissa of a Quadruple value
   */
  private static void shiftBuffRightWithoutRounding(long[] buffer) {
    for (int i = 5; i >= 2; i--)
      buffer[i] = (buffer[i] >>> 1) | (buffer[i - 1] & 1) << 31;
  } // private static void shiftBuffRightWithoutRounding(long[] buffer) {

}
