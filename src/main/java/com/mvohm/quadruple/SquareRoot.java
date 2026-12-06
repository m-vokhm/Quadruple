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

import static com.mvohm.quadruple.Buffers.isEmpty;
import static com.mvohm.quadruple.Buffers.multPacked3x64_simply;
import static com.mvohm.quadruple.Buffers.pack_12x32_to_3x64;
import static com.mvohm.quadruple.MantissaOps.normalizeMantissa;
import static com.mvohm.quadruple.Quadruple.EXPONENT_BIAS;
import static com.mvohm.quadruple.Quadruple.HIGH_BIT;
import static com.mvohm.quadruple.Quadruple.LOWER_32_BITS;

import java.math.BigInteger;
import java.util.Arrays;

import com.mvohm.quadruple.Quadruple.ThreadLocalBuffers;

/**
 * Implementation of the square root.
 * The methods operate on the fields of the instance {@code q}, which holds the argument and receives the result.
 */
final class SquareRoot {

  private SquareRoot() {}

  /**
   * Implements {@link Quadruple#sqrt()}: replaces the value of {@code q} with its square root.
   * @param q the instance to operate on
   * @return {@code q} with the new value
   */
  static Quadruple sqrt(Quadruple q) {
    if (q.isNaN() || q.isZero()) return q;              // sqrt(NaN) = NaN, sqrt(-0) = -0, like Math.sqrt()
    if (q.negative) return q.assignNaN();
    if (q.isInfinite()) return q;

    long absExp = (q.exponent & LOWER_32_BITS) - EXPONENT_BIAS; // unbiased exponent
    if (q.exponent == 0)                                // subnormal
      absExp  -= normalizeMantissa(q);                  // It returns 0 for MIN_NORMAL / 2, 1 for MIN_NORMAL / 4... no additional correction is needed
    q.exponent = (int)(absExp / 2 + EXPONENT_BIAS);     // the exponent of the root
    final long argMantHi = q.mantHi, argMantLo = q.mantLo; // the normalized mantissa of the argument, for the exact rounding

    long thirdWord = sqrtMant(q);                       // puts 128 bit of the root into mantHi, mantLo
                                                        // and returns additional 64 bits of the root

    if (absExp % 2 != 0) {                              // Exponent is odd,
      final long[] multed = multBySqrt2(q.mantHi, q.mantLo, thirdWord); // multiply this value by sqrt(2), fill mantissa with the new value
      q.mantHi = multed[0]; q.mantLo = multed[1]; thirdWord = multed[2];
      if (absExp < 0) q.exponent--;                     // for negative odd powers of two, exp = floor(exp / 2), e.g sqrt(0.64) = 0.8, sqrt(0.36) = 0.6
    }

    if (rootRoundsUp(q, thirdWord, argMantHi, argMantLo, absExp % 2 != 0)) // The rest of the root > a half of the lowest bit
      if (++q.mantLo == 0)
        if (++q.mantHi == 0)
          q.exponent++;      // 21.01.08 18:04:02: Actually, this branch can never be executed,
                             // since derivative of sqrt(x) at point x = 4 equals 1/4
                             // and is less than 1/4 if x < 4, so
                             // sqrt(-1, -1, EXP_0Q + 1) is a little more than (-1, -1, EXP_0Q),
                             // but less than (-1, -1, EXP_0Q) + 0.5 LSB, so gets rounded down to (-1, -1, EXP_0Q)
                             // (0xFFFF_FFFF_FFFF_FFFFL, 0xFFFF_FFFF_FFFF_FFFFL, and no carry to the position of the implicit unity).
                             // Nevertheless let it remain as a safety net


    return q;
  } // static Quadruple sqrt(Quadruple q) {

  /********************************************************************************************
   *** Methods used by sqrt() *****************************************************************
   ********************************************************************************************/

  private static final int WORD_LENGTH = 64;
  private static final int DIGIT_LENGTH  = 8;
  private static final int MAX_BITS_FOR_SQRT = 20 * DIGIT_LENGTH; // To provide precision sufficient for additional multiplying by sqrt(2)

  /** Calculates the higher 136 bits of the square root of the mantissa
   * and stores the high 128 bits of result in mantHi, mantLo,
   * returns the 2 least significant bits, aligned to the left,
   * as the result for purposes of possible rounding
   * <br>Uses static arrays
   * <b><i>BUFFER_3x64_A, BUFFER_3x64_B, BUFFER_3x64_C, BUFFER_3x64_D</i></b>
   * @param q the instance to operate on
   * @return bits 128 -- 135 of the root in the high byte of the long result
   */
  /*
  Implements a variant of an iterative digit-by-digit algorithm, based on the invariant

      S >= r^2 + 2rd + d^2,

  where S is an argument, r is the root found so far and d is the next digit.
  The scheme is as following:

     private static final int REQUIRED_DIGITS = 15;
     private static final double BASE = 10.0; // To find a decimal digit at each iteration;

     private static double doubleRoot(double arg) {  // Argument is in range [1.0, 2.0)
       double scale = 1.0 / BASE;   // Used to scale the next digit in turn
                                    // before adding it to the root being computed
                                     *
       // The first (highest) digit after the point
       // is a simple function of the two first digits after the point,
       // we can use a lookup table to quickly find it
       double digit = findFirstDigit(arg);
       double root = 1.0 + digit * scale; // 1 + d * 0.1 = 1.d

       scale /= BASE;
       double remainder = (arg - root * root) / (scale);

       int digitCount = 0;
       while (remainder > 0 && digitCount++ < REQUIRED_DIGITS) {
         // Find a maximum digit such that (root * 2 + digit * scale) * digit <= remainder
         digit = findNextDigit(remainder, root, scale); // The next lower digit of the root
         remainder = (remainder - (root * 2 + digit * scale) * digit) * BASE; // 2rd + d^2 * scale
         root += digit * scale;
         scale /= BASE;
       }
       return root;
     }

   Uses base = 256, i.e. calculates 8 bits at each iteration.
 */
  private static long sqrtMant(Quadruple q) {

    final ThreadLocalBuffers buffwers = Quadruple.threadLocalBuffers.get();
    final long[] remainder = buffwers.BUFFER_3x64_A;       // aliases for static buffers
    final long[] rootX2    = buffwers.BUFFER_3x64_B; Arrays.fill(rootX2, 0);  // Doubled root with explicit higher unity
    final long[] root      = buffwers.BUFFER_3x64_C; Arrays.fill(root, 0);

    final long digit = findFirstDigit(q);                     // Find the first byte of the root

    remainder[0] = q.mantHi - ((0x200 + digit) * digit << 48); // Most significant
    remainder[1] = q.mantLo;
    remainder[2] = 0;
    shift_6_bitsLeft(remainder);

    root[0] = digit << WORD_LENGTH - DIGIT_LENGTH;     // the first digit to the high bits
    // The doubled root contains explicit unity, and the digits shifted right by 9 bits,
    // so that the first (most significant) digit's position is as follows: 0b0000_0000_1###_####_#000_...
    // Such scale is convenient for finding the next digit
    rootX2[0] = 0x0080_0000_0000_0000L + (digit << (WORD_LENGTH - (DIGIT_LENGTH * 2) - 1));

    int bitNumber = DIGIT_LENGTH;                        // The position of the nest digit

    if (!isEmpty(remainder))
      while (bitNumber < MAX_BITS_FOR_SQRT) {
        bitNumber = computeNextDigit(remainder, rootX2, root, bitNumber);
      }

    q.mantHi = root[0];
    q.mantLo = root[1];
    return root[2];
  } // private static long sqrtMant(Quadruple q) {

  /**
   * The half-width of the zone around the midpoint, in units of 2^-64 of the LSB, where the rounding of the root
   * is decided exactly; it's 2^-24 of the LSB. {@link #sqrtMant()} truncates the root to 160 bits
   * (an error less than 2^-32 of the LSB), and for odd exponents it's multiplied by sqrt(2), which gives
   * an error less than ~2^-31.5 of the LSB (the measured one is between 2^-32 and 2^-31).
   */
  private static final long SQRT_ROUNDING_WINDOW = 1L << 40;

  /**
   * Decides whether the root, whose 128 bits are in the mantissa of {@code q} and the following 64 bits
   * are in {@code thirdWord}, should be rounded up. The computed root may be inexact by a tiny fraction of the LSB,
   * so if it is close to the midpoint between two adjacent values (within {@link #SQRT_ROUNDING_WINDOW}),
   * the decision is made exactly: the root is above the midpoint {@code m} if {@code m^2} is less than the argument
   * ({@code m^2} can't be equal to it, since {@code m} has 129 significant bits).
   * @param q the instance to operate on
   * @param thirdWord the bits of the root following its 128 bits
   * @param argMantHi the higher 64 bits of the normalized mantissa of the argument
   * @param argMantLo the lower 64 bits of the normalized mantissa of the argument
   * @param oddExponent {@code true} if the unbiased exponent of the argument is odd
   * (then the root is {@code sqrt(2 * mantissa)})
   * @return {@code true} if the root should be rounded up
   */
  private static boolean rootRoundsUp(Quadruple q, long thirdWord, long argMantHi, long argMantLo, boolean oddExponent) {
    final long distance = thirdWord - HIGH_BIT;               // from the midpoint, in units of 2^-64 of the LSB
    if (distance >= SQRT_ROUNDING_WINDOW || distance <= -SQRT_ROUNDING_WINDOW)
      return (thirdWord & HIGH_BIT) != 0;
    final BigInteger midpoint = significandOf(q.mantHi, q.mantLo).shiftLeft(1).setBit(0); // in units of 2^-129
    final BigInteger argument = significandOf(argMantHi, argMantLo).shiftLeft(oddExponent? 131 : 130); // 2^-258
    return midpoint.multiply(midpoint).compareTo(argument) < 0;
  } // private static boolean rootRoundsUp(Quadruple q, long thirdWord, long argMantHi, long argMantLo, boolean oddExponent) {

  /**
   * @param mantHi the higher 64 bits of the mantissa
   * @param mantLo the lower 64 bits of the mantissa
   * @return the 129-bit significand {@code 2^128 + mantissa} as a BigInteger
   */
  private static BigInteger significandOf(long mantHi, long mantLo) {
    final byte[] bytes = new byte[17];
    bytes[0] = 1;                                             // the implicit unity
    for (int i = 0; i < 8; i++) {
      bytes[8 - i]  = (byte)(mantHi >>> 8 * i);
      bytes[16 - i] = (byte)(mantLo >>> 8 * i);
    }
    return new BigInteger(bytes);
  } // private static BigInteger significandOf(long mantHi, long mantLo) {

  /**
   * Finds the first byte of the root, using a table that maps
   * the most significant 16 bits of the mantissa of {@code q}
   * to corresponding 8 bits of the sought root
   * @param q the instance to operate on
   * @return
   */
  private static long findFirstDigit(Quadruple q) {
    final int sqrtDigit = (int)(q.mantHi >>> 48);             // first 16 bits of the argument
    int idx = Arrays.binarySearch(SQUARE_BYTES, sqrtDigit);
    if (idx < 0) idx = -idx - 2;
    final long digit = ROOT_BYTES[idx];                        // first 8 bits of the root
    return digit;
  } // private static long findFirstDigit(Quadruple q) {

  /** Shifts the contents of the buffer left by 6 bits
   * @param buffer the buffer to shift
   */
  private static void shift_6_bitsLeft(long[] buffer) {
    for (int i = 0; i < buffer.length - 1; i++)
      buffer[i] = (buffer[i] << 6 | buffer[i + 1] >>> 58);
    buffer[buffer.length - 1] <<= 6;
  } // private static void shift_6_bitsLeft(long[] buffer) {

  /**
   * Calculates the next digit of the root, appends it to the root at a suitable position
   * and changes the involved values, remainder and rootX2, accordingly
   * (extracted from sqrtMant() 20.09.02 10:19:34)
   * <br>Uses static arrays
   * <b><i>BUFFER_3x64_D</i></b>
   * @param remainder the remainder
   * @param rootX2 doubled root
   * @param root square root found so far
   * @param bitNumber the position of the digit to be found
   * @return the position of the next to be found
   */
  private static int computeNextDigit(final long[] remainder, final long[] rootX2, final long[] root, int bitNumber) {
    final long[] aux       = Quadruple.threadLocalBuffers.get().BUFFER_3x64_D; // Auxiliary variable to be subtracted from the remainder at each step, == (2r + d) * d
    final long digit = findNextDigit(rootX2, remainder, aux, bitNumber); // digit = findDigit(); aux = 2 * r + d^2 * scale) * digit
    addDigit(root, digit, bitNumber);                 // root += digit >>> (128 - bitNumber);

    final boolean remainderIsEmpty = subtractBuff(aux, remainder);   // remainder -= aux; // aux can't be greater than remainder!
    if (remainderIsEmpty || bitNumber >= MAX_BITS_FOR_SQRT - 8)
      return Integer.MAX_VALUE;

    shift_8_bitsLeft(remainder);                      // remainder <<= 8;

    addDigitToBuff(rootX2, digit, bitNumber + 9);     // rootX2 += digit * 2; (shifted properly, by 9 bits right)
    bitNumber += DIGIT_LENGTH;                        // next digit position
    return bitNumber;
  } // private static int computeNextDigit(final long[] remainder, final long[] rootX2, final long[] root, int bitNumber) {

  /** Finds the next digit in the root and the corresponding {@code aux} value,
   * that will be subtracted from the remainder.
   * @param rootX2 doubled root found so far
   * @param remainder the remainder
   * @param aux auxiliary value to be subtracted from the remainder
   * @param rootBitNumber the position of the digit in the root
   * @return the digit found
   */
  private static long findNextDigit(long[] rootX2, long[] remainder, long[] aux, int rootBitNumber) {
    long  digit = Long.divideUnsigned(remainder[0], rootX2[0]);

    digit = Math.min(digit, 0xFF);

    computeAux(digit, rootBitNumber, rootX2, aux);  // (root * 2 + digit * scale) * digit == 2rd + d^2 * scale
    while (compareBuffs64(aux, remainder) > 0) {    // aux > remainder, the digit is too large. Decrease the digit and recompute aux
                                                    // A very rare case: probability is less than 0.85%
      digit--;
      computeAux(digit, rootBitNumber, rootX2, aux);
    }
    return digit;
  } // private static long findNextDigit(long[] rootX2, long[] remainder, long[] aux, int rootBitNumber) {

  /**
   * Appends the found digit to the calculated root at the position specified by rootBitNumber.
   * for cases where the digit cannot fall on a word boundary
   * @param root a buffer containing the bits of the root found so far
   * @param digit a value of the digit to append
   * @param rootBitNumber the position to place the most significant bit of the digit at, counting from MSB
   */
  private static void addDigit(long[] root, long digit, int rootBitNumber) {
    final int buffIdx = rootBitNumber / 64;
    final int bitIdx = rootBitNumber % 64;
    root[buffIdx] += digit << 56 - bitIdx;
  } // private static void addDigit(long[] root, long digit, int rootBitNumber) {

  /**
   * Subtracts a number, represented as a big-endian array of longs, from another number of the same form
   * @param subtrahend subtrahend
   * @param minuend minuend that is replaced with the difference
   * @return  {@code true} if the result is 0 (i.e. the operands are equal)
   */
  private static boolean subtractBuff(long[] subtrahend, long[] minuend) {
    boolean diffIsEmpty = true;
    long diff, minnd;

    for (int i = subtrahend.length - 1; i >= 0; i--) {
      minnd = minuend[i];
      diff = minnd - subtrahend[i];

      if (Long.compareUnsigned(diff, minnd) > 0 ) { // Underflow.
        // It can't be the most significant word (i == 0), since aux can't be greater than remainder -- guaranteed by findNextDigit()
        if (minuend[i - 1] == 0)  subtrahend[i - 1]++;
        else                      minuend[i - 1]--;
      }
      minuend[i] = diff;
      diffIsEmpty &= diff == 0;
    }
    return diffIsEmpty;
  } // private static boolean subtractBuff(long[] subtrahend, long[] minuend) {

  /** Shifts the contents of the buffer left by 8 bits
   * @param buffer the buffer to shift
   */
  private static void shift_8_bitsLeft(long[] buffer) {
    for (int i = 0; i < buffer.length - 1; i++)
      buffer[i] = (buffer[i] << 8 | buffer[i + 1] >>> 56);
    buffer[buffer.length - 1] <<= 8;
  } // private static void shift_8_bitsLeft(long[] buffer) {

  /**
   * Appends the found digit to the calculated root at the position specified by rootBitNumber.
   * for cases where the digit can fall on a word boundary
   * @param root a buffer containing the bits of the root found so far
   * @param digit a value of the digit to append
   * @param rootBitNumber the position to place the most significant bit of the digit at, counting from MSB
   */
  private static void addDigitToBuff(long[] buff, long digit, int bitNumber) {
    final int buffIdx = bitNumber / 64;
    final int bitIdx = bitNumber % 64;

    if (bitIdx <= 64 - 8) {                // The whole digit into one word
      buff[buffIdx] += digit << 64 - 8 - bitIdx;
    } else  {                            // Parts of the digit in different words
      buff[buffIdx] += digit >>> bitIdx + 8 - 64;  // 8 is digit length
      buff[buffIdx + 1] += digit << 128 - 8 - bitIdx;
    }
  } // private static void addDigitToBuff(long[] buff, long digit, int bitNumber) {

  /** Computes the auxiliary value to be subtracted from the remainder: aux = 2rd + d^2 * scale.
   * Instead of the 'scale' the bit position {@code rootBitNumber} is used
   * @param digit the found next digit of the root
   * @param rootBitNumber the position of the digit in the root
   * @param rootX2 doubled root found so far
   * @param aux the buffer to be filled with the found value of aux
   */
  private static void computeAux(long digit, int rootBitNumber, long[] rootX2, long[] aux) {
    copyBuff(rootX2, aux);
    addDigitToBuff(aux, digit, rootBitNumber + 10);    // aux = rootX2 + digit * scale;
    multBufByDigit(aux, digit);                        // aux *= digit,
  } // private static void computeAux(long digit, int rootBitNumber, long[] rootX2, long[] aux) {

  /** Copies an array of longs from src to dst
   * @param src source
   * @param dst destination
   */
  private static void copyBuff(long[] src, long[] dst) {
    for (int i = 0; i < src.length; i++)
      dst[i] = src[i];
  } // private static void copyBuff(long[] src, long[] dst) {

  /** Compares two numbers
   * represented as arrays of {@code long} (big-endian, most significant bits in buff[0])
   * @param buff1 contains the first number to compare
   * @param buff2 contains the second number to compare
   * @return The result of comparison, according to general Java comparison convention
   */
  private static int compareBuffs64(long[] buff1, long[] buff2) {
    for (int i = 0; i < buff1.length; i++)
      if (buff1[i] != buff2[i])
        return Long.compareUnsigned(buff1[i], buff2[i]);
    return 0;
  } // private static int compareBuffs64(long[] buff1, long[] buff2) {

  /** Multiplies a number represented as {@code long[]} by a digit
   * (that's expected to be less than 32 bits long)
   * @param buff
   * @param digit
   */
  private static void multBufByDigit(long[] buff, long digit) {
    long carry = 0;
    for (int i = buff.length - 1; i >= 0; i--) {
      final long prodLo = (buff[i] & LOWER_32_BITS) * digit + carry;
      final long prodHi = (buff[i] >>> 32) * digit;
      carry = prodHi >>> 32;                    // will get beyond the boundary of the word
      final long product = prodLo + (prodHi << 32);
      if (Long.compareUnsigned(product, (prodHi << 32)) < 0)
        carry++;
      buff[i] = product;
    }
  } // private static void multBufByDigit(long[] buff, long digit) {

  /**
   * Multiplies 192 bits of the mantissa given in the arguments
   * {@code mantHi, mantLo, and thirdWord}, without implicit unity (only fractional part)
   * by 192 bits of the constant value of sqrt(2)
   * <br> uses static arrays
   * <b><i>BUFFER_4x64_A, BUFFER_6x32_A, BUFFER_6x32_B, BUFFER_12x32</i></b>
   * @param mantHi 64 most significant bits of the fractional part of the mantissa
   * @param mantLo bits 64..127 of the fractional part of the mantissa
   * @param thirdWord 64 least significant bits of the fractional part of the mantissa
   * @return 192 bits of the fractional part of the product
   */
  private static long[] multBySqrt2(long mantHi, long mantLo, long thirdWord) {
    final long[] buff4x64 = Quadruple.threadLocalBuffers.get().BUFFER_4x64_A;

    buff4x64[0] = 0;
    buff4x64[1] = mantHi >>> 1 | HIGH_BIT;                     // to take implied unities into account:
    buff4x64[2] = mantLo >>> 1 | mantHi << 63;
    buff4x64[3] = thirdWord >>> 1 | mantLo << 63;

    final long[] product = multPacked3x64(buff4x64, SQRT_2_AS_LONGS); // SQRT_2_AS_LONGS contains implied unity in the MSB

    product[0] = product[1] << 2 | product[2] >>> 62;   // x * y = ((x >>> 1) * (y >>> 1)) << 2
    product[1] = product[2] << 2 | product[3] >>> 62;
    product[2] = product[3] << 2;
    return product;
  } // private static long[] multBySqrt2(long mantHi, long mantLo, long thirdWord) {

  /**
   * Multiplies mantissas of quasidecimal numbers given as contents of arrays factor1 and factor2
   * (with exponent in buff[0] and 192 bits of mantissa in buff[1]..buff[3]),
   * replaces the mantissa of factor1 with the product. Does not affect factor1[0].<br>
   * uses static arrays <b><i>BUFFER_6x32_A, BUFFER_6x32_B, BUFFER_12x32</b></i>
   * @param factor1 an array of longs, containing the first factor
   * @param factor2 an array of longs, containing the second factor
   * @return factor1, whose mantissa is replaced with the product
   */
  private static long[] multPacked3x64(long[] factor1, long[] factor2) {
    final long[] product = multPacked3x64_simply(factor1, factor2);
    return pack_12x32_to_3x64(product, factor1);
  } // private static long[] multPacked3x64(long[] factor1, long[] factor2) {

  /**
   * The mantissa of the Sqrt(2) in a format convenient for multiplying,
   * SQRT_2_AS_LONGS[1] .. SQRT_2_AS_LONGS[3] contains the mantissa including the implied unity
   * that is in the high bit of SQRT_2_AS_LONGS[1]. The other bits contain the fractional part of the mantissa.
   * Used by multBySqrt2()
   */
  private static final long[] SQRT_2_AS_LONGS = new long[] {
    // 0, 0xb504_f333_f9de_6484L, 0x597d_89b3_754a_be9fL, 0x1d6f_60ba_893b_a84cL, // 0xed17_ac85_8333_9915L,
       0, 0xb504_f333_f9de_6484L, 0x597d_89b3_754a_be9fL, 0x1d6f_60ba_893b_a84dL, // 0xed17_ac85_8333_9915L, + carry from the next word
  }; // private static final long[] SQRT_2_AS_LONGS = new long[] {

  private static final int[] SQUARE_BYTES = {
  //   0:
    0x0000,  // 1.000000000000 (+0000_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0201,  // 1.007827758789 (+0201_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0404,  // 1.015686035156 (+0404_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0609,  // 1.023574829102 (+0609_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0810,  // 1.031494140625 (+0810_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0a19,  // 1.039443969727 (+0a19_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0c24,  // 1.047424316406 (+0c24_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0e31,  // 1.055435180664 (+0e31_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x1040,  // 1.063476562500 (+1040_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x1251,  // 1.071548461914 (+1251_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
  //  10:
    0x1464,  // 1.079650878906 (+1464_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x1679,  // 1.087783813477 (+1679_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x1890,  // 1.095947265625 (+1890_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x1aa9,  // 1.104141235352 (+1aa9_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x1cc4,  // 1.112365722656 (+1cc4_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x1ee1,  // 1.120620727539 (+1ee1_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x2100,  // 1.128906250000 (+2100_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x2321,  // 1.137222290039 (+2321_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x2544,  // 1.145568847656 (+2544_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x2769,  // 1.153945922852 (+2769_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
  //  20:
    0x2990,  // 1.162353515625 (+2990_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x2bb9,  // 1.170791625977 (+2bb9_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x2de4,  // 1.179260253906 (+2de4_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x3011,  // 1.187759399414 (+3011_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x3240,  // 1.196289062500 (+3240_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x3471,  // 1.204849243164 (+3471_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x36a4,  // 1.213439941406 (+36a4_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x38d9,  // 1.222061157227 (+38d9_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x3b10,  // 1.230712890625 (+3b10_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x3d49,  // 1.239395141602 (+3d49_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
  //  30:
    0x3f84,  // 1.248107910156 (+3f84_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x41c1,  // 1.256851196289 (+41c1_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x4400,  // 1.265625000000 (+4400_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x4641,  // 1.274429321289 (+4641_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x4884,  // 1.283264160156 (+4884_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x4ac9,  // 1.292129516602 (+4ac9_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x4d10,  // 1.301025390625 (+4d10_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x4f59,  // 1.309951782227 (+4f59_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x51a4,  // 1.318908691406 (+51a4_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x53f1,  // 1.327896118164 (+53f1_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
  //  40:
    0x5640,  // 1.336914062500 (+5640_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x5891,  // 1.345962524414 (+5891_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x5ae4,  // 1.355041503906 (+5ae4_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x5d39,  // 1.364151000977 (+5d39_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x5f90,  // 1.373291015625 (+5f90_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x61e9,  // 1.382461547852 (+61e9_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x6444,  // 1.391662597656 (+6444_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x66a1,  // 1.400894165039 (+66a1_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x6900,  // 1.410156250000 (+6900_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x6b61,  // 1.419448852539 (+6b61_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
  //  50:
    0x6dc4,  // 1.428771972656 (+6dc4_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x7029,  // 1.438125610352 (+7029_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x7290,  // 1.447509765625 (+7290_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x74f9,  // 1.456924438477 (+74f9_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x7764,  // 1.466369628906 (+7764_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x79d1,  // 1.475845336914 (+79d1_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x7c40,  // 1.485351562500 (+7c40_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x7eb1,  // 1.494888305664 (+7eb1_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x8124,  // 1.504455566406 (+8124_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x8399,  // 1.514053344727 (+8399_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
  //  60:
    0x8610,  // 1.523681640625 (+8610_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x8889,  // 1.533340454102 (+8889_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x8b04,  // 1.543029785156 (+8b04_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x8d81,  // 1.552749633789 (+8d81_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x9000,  // 1.562500000000 (+9000_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x9281,  // 1.572280883789 (+9281_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x9504,  // 1.582092285156 (+9504_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x9789,  // 1.591934204102 (+9789_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x9a10,  // 1.601806640625 (+9a10_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x9c99,  // 1.611709594727 (+9c99_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
  //  70:
    0x9f24,  // 1.621643066406 (+9f24_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0xa1b1,  // 1.631607055664 (+a1b1_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0xa440,  // 1.641601562500 (+a440_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0xa6d1,  // 1.651626586914 (+a6d1_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0xa964,  // 1.661682128906 (+a964_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0xabf9,  // 1.671768188477 (+abf9_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0xae90,  // 1.681884765625 (+ae90_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0xb129,  // 1.692031860352 (+b129_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0xb3c4,  // 1.702209472656 (+b3c4_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0xb661,  // 1.712417602539 (+b661_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
  //  80:
    0xb900,  // 1.722656250000 (+b900_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0xbba1,  // 1.732925415039 (+bba1_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0xbe44,  // 1.743225097656 (+be44_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0xc0e9,  // 1.753555297852 (+c0e9_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0xc390,  // 1.763916015625 (+c390_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0xc639,  // 1.774307250977 (+c639_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0xc8e4,  // 1.784729003906 (+c8e4_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0xcb91,  // 1.795181274414 (+cb91_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0xce40,  // 1.805664062500 (+ce40_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0xd0f1,  // 1.816177368164 (+d0f1_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
  //  90:
    0xd3a4,  // 1.826721191406 (+d3a4_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0xd659,  // 1.837295532227 (+d659_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0xd910,  // 1.847900390625 (+d910_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0xdbc9,  // 1.858535766602 (+dbc9_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0xde84,  // 1.869201660156 (+de84_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0xe141,  // 1.879898071289 (+e141_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0xe400,  // 1.890625000000 (+e400_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0xe6c1,  // 1.901382446289 (+e6c1_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0xe984,  // 1.912170410156 (+e984_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0xec49,  // 1.922988891602 (+ec49_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
  // 100:
    0xef10,  // 1.933837890625 (+ef10_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0xf1d9,  // 1.944717407227 (+f1d9_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0xf4a4,  // 1.955627441406 (+f4a4_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0xf771,  // 1.966567993164 (+f771_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0xfa40,  // 1.977539062500 (+fa40_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0xfd11,  // 1.988540649414 (+fd11_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0xffe4,  // 1.999572753906 (+ffe4_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
  }; // private static final int[] SQUARE_BYTES = {

  private static final int[] ROOT_BYTES = {
  //   0:
    0x0000,  // sqrt(1.000000000000) = 1.000000000000 (+0000_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0001,  // sqrt(1.007827758789) = 1.003906250000 (+0100_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0002,  // sqrt(1.015686035156) = 1.007812500000 (+0200_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0003,  // sqrt(1.023574829102) = 1.011718750000 (+0300_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0004,  // sqrt(1.031494140625) = 1.015625000000 (+0400_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0005,  // sqrt(1.039443969727) = 1.019531250000 (+0500_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0006,  // sqrt(1.047424316406) = 1.023437500000 (+0600_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0007,  // sqrt(1.055435180664) = 1.027343750000 (+0700_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0008,  // sqrt(1.063476562500) = 1.031250000000 (+0800_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0009,  // sqrt(1.071548461914) = 1.035156250000 (+0900_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
  //  10:
    0x000a,  // sqrt(1.079650878906) = 1.039062500000 (+0a00_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x000b,  // sqrt(1.087783813477) = 1.042968750000 (+0b00_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x000c,  // sqrt(1.095947265625) = 1.046875000000 (+0c00_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x000d,  // sqrt(1.104141235352) = 1.050781250000 (+0d00_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x000e,  // sqrt(1.112365722656) = 1.054687500000 (+0e00_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x000f,  // sqrt(1.120620727539) = 1.058593750000 (+0f00_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0010,  // sqrt(1.128906250000) = 1.062500000000 (+1000_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0011,  // sqrt(1.137222290039) = 1.066406250000 (+1100_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0012,  // sqrt(1.145568847656) = 1.070312500000 (+1200_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0013,  // sqrt(1.153945922852) = 1.074218750000 (+1300_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
  //  20:
    0x0014,  // sqrt(1.162353515625) = 1.078125000000 (+1400_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0015,  // sqrt(1.170791625977) = 1.082031250000 (+1500_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0016,  // sqrt(1.179260253906) = 1.085937500000 (+1600_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0017,  // sqrt(1.187759399414) = 1.089843750000 (+1700_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0018,  // sqrt(1.196289062500) = 1.093750000000 (+1800_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0019,  // sqrt(1.204849243164) = 1.097656250000 (+1900_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x001a,  // sqrt(1.213439941406) = 1.101562500000 (+1a00_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x001b,  // sqrt(1.222061157227) = 1.105468750000 (+1b00_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x001c,  // sqrt(1.230712890625) = 1.109375000000 (+1c00_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x001d,  // sqrt(1.239395141602) = 1.113281250000 (+1d00_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
  //  30:
    0x001e,  // sqrt(1.248107910156) = 1.117187500000 (+1e00_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x001f,  // sqrt(1.256851196289) = 1.121093750000 (+1f00_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0020,  // sqrt(1.265625000000) = 1.125000000000 (+2000_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0021,  // sqrt(1.274429321289) = 1.128906250000 (+2100_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0022,  // sqrt(1.283264160156) = 1.132812500000 (+2200_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0023,  // sqrt(1.292129516602) = 1.136718750000 (+2300_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0024,  // sqrt(1.301025390625) = 1.140625000000 (+2400_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0025,  // sqrt(1.309951782227) = 1.144531250000 (+2500_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0026,  // sqrt(1.318908691406) = 1.148437500000 (+2600_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0027,  // sqrt(1.327896118164) = 1.152343750000 (+2700_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
  //  40:
    0x0028,  // sqrt(1.336914062500) = 1.156250000000 (+2800_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0029,  // sqrt(1.345962524414) = 1.160156250000 (+2900_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x002a,  // sqrt(1.355041503906) = 1.164062500000 (+2a00_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x002b,  // sqrt(1.364151000977) = 1.167968750000 (+2b00_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x002c,  // sqrt(1.373291015625) = 1.171875000000 (+2c00_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x002d,  // sqrt(1.382461547852) = 1.175781250000 (+2d00_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x002e,  // sqrt(1.391662597656) = 1.179687500000 (+2e00_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x002f,  // sqrt(1.400894165039) = 1.183593750000 (+2f00_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0030,  // sqrt(1.410156250000) = 1.187500000000 (+3000_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0031,  // sqrt(1.419448852539) = 1.191406250000 (+3100_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
  //  50:
    0x0032,  // sqrt(1.428771972656) = 1.195312500000 (+3200_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0033,  // sqrt(1.438125610352) = 1.199218750000 (+3300_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0034,  // sqrt(1.447509765625) = 1.203125000000 (+3400_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0035,  // sqrt(1.456924438477) = 1.207031250000 (+3500_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0036,  // sqrt(1.466369628906) = 1.210937500000 (+3600_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0037,  // sqrt(1.475845336914) = 1.214843750000 (+3700_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0038,  // sqrt(1.485351562500) = 1.218750000000 (+3800_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0039,  // sqrt(1.494888305664) = 1.222656250000 (+3900_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x003a,  // sqrt(1.504455566406) = 1.226562500000 (+3a00_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x003b,  // sqrt(1.514053344727) = 1.230468750000 (+3b00_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
  //  60:
    0x003c,  // sqrt(1.523681640625) = 1.234375000000 (+3c00_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x003d,  // sqrt(1.533340454102) = 1.238281250000 (+3d00_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x003e,  // sqrt(1.543029785156) = 1.242187500000 (+3e00_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x003f,  // sqrt(1.552749633789) = 1.246093750000 (+3f00_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0040,  // sqrt(1.562500000000) = 1.250000000000 (+4000_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0041,  // sqrt(1.572280883789) = 1.253906250000 (+4100_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0042,  // sqrt(1.582092285156) = 1.257812500000 (+4200_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0043,  // sqrt(1.591934204102) = 1.261718750000 (+4300_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0044,  // sqrt(1.601806640625) = 1.265625000000 (+4400_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0045,  // sqrt(1.611709594727) = 1.269531250000 (+4500_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
  //  70:
    0x0046,  // sqrt(1.621643066406) = 1.273437500000 (+4600_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0047,  // sqrt(1.631607055664) = 1.277343750000 (+4700_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0048,  // sqrt(1.641601562500) = 1.281250000000 (+4800_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0049,  // sqrt(1.651626586914) = 1.285156250000 (+4900_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x004a,  // sqrt(1.661682128906) = 1.289062500000 (+4a00_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x004b,  // sqrt(1.671768188477) = 1.292968750000 (+4b00_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x004c,  // sqrt(1.681884765625) = 1.296875000000 (+4c00_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x004d,  // sqrt(1.692031860352) = 1.300781250000 (+4d00_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x004e,  // sqrt(1.702209472656) = 1.304687500000 (+4e00_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x004f,  // sqrt(1.712417602539) = 1.308593750000 (+4f00_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
  //  80:
    0x0050,  // sqrt(1.722656250000) = 1.312500000000 (+5000_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0051,  // sqrt(1.732925415039) = 1.316406250000 (+5100_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0052,  // sqrt(1.743225097656) = 1.320312500000 (+5200_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0053,  // sqrt(1.753555297852) = 1.324218750000 (+5300_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0054,  // sqrt(1.763916015625) = 1.328125000000 (+5400_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0055,  // sqrt(1.774307250977) = 1.332031250000 (+5500_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0056,  // sqrt(1.784729003906) = 1.335937500000 (+5600_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0057,  // sqrt(1.795181274414) = 1.339843750000 (+5700_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0058,  // sqrt(1.805664062500) = 1.343750000000 (+5800_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0059,  // sqrt(1.816177368164) = 1.347656250000 (+5900_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
  //  90:
    0x005a,  // sqrt(1.826721191406) = 1.351562500000 (+5a00_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x005b,  // sqrt(1.837295532227) = 1.355468750000 (+5b00_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x005c,  // sqrt(1.847900390625) = 1.359375000000 (+5c00_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x005d,  // sqrt(1.858535766602) = 1.363281250000 (+5d00_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x005e,  // sqrt(1.869201660156) = 1.367187500000 (+5e00_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x005f,  // sqrt(1.879898071289) = 1.371093750000 (+5f00_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0060,  // sqrt(1.890625000000) = 1.375000000000 (+6000_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0061,  // sqrt(1.901382446289) = 1.378906250000 (+6100_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0062,  // sqrt(1.912170410156) = 1.382812500000 (+6200_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0063,  // sqrt(1.922988891602) = 1.386718750000 (+6300_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
  // 100:
    0x0064,  // sqrt(1.933837890625) = 1.390625000000 (+6400_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0065,  // sqrt(1.944717407227) = 1.394531250000 (+6500_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0066,  // sqrt(1.955627441406) = 1.398437500000 (+6600_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0067,  // sqrt(1.966567993164) = 1.402343750000 (+6700_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0068,  // sqrt(1.977539062500) = 1.406250000000 (+6800_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x0069,  // sqrt(1.988540649414) = 1.410156250000 (+6900_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
    0x006a,  // sqrt(1.999572753906) = 1.414062500000 (+6a00_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff)
  }; // private static final int[] ROOT_BYTES = {

}
