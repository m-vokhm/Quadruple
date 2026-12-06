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

import static com.mvohm.quadruple.Buffers.correctPossibleUnderflow;
import static com.mvohm.quadruple.Buffers.divBuffBy10;
import static com.mvohm.quadruple.Buffers.isEmpty;
import static com.mvohm.quadruple.Buffers.multBuffBy10;
import static com.mvohm.quadruple.Buffers.unpack_3x64_to_6x32;
import static com.mvohm.quadruple.Quadruple.EXPONENT_BIAS;
import static com.mvohm.quadruple.Quadruple.EXPONENT_OF_INFINITY;
import static com.mvohm.quadruple.Quadruple.HIGHER_32_BITS;
import static com.mvohm.quadruple.Quadruple.LOWER_32_BITS;

import java.util.Arrays;

import com.mvohm.quadruple.Quadruple.ThreadLocalBuffers;

/**
 * Implementation of {@code toString()} and {@code toHexString()}.
 */
final class Formatter {

  private Formatter() {}

  /** A number of digits to use in the toString() method */
  private static final int SIGNIFICANT_DIGITS = 40;

  private static final char[] ZEROS = "0000000000000000000000000000000000000000".toCharArray(); // 40 zeros

  /**
   * Implements {@link Quadruple#toString()}: returns a decimal string representation of the value of {@code q}.
   * @param q the instance to operate on
   * @return the string representation of the value
   */
  static String toString(Quadruple q) {

    if (q.exponent == EXPONENT_OF_INFINITY)                          // infinity or NaN
      return ((q.mantHi | q.mantLo) != 0)? "NaN" : (q.negative)? "-Infinity" : "Infinity";

    if ((q.exponent | q.mantHi | q.mantLo) == 0)        // 0.0 / -0.0
      return q.negative? "-0.0" : "0.0";

    final int exp2 = q.exponent - EXPONENT_BIAS;           // Unbiased exponent

    // Decimal mantissa M and decimal exponent E are found from the binary mantissa m and the binary exponent e as
    // M = m * 2^e / 10^E.
    // Since E is always either (floor((e+1)*log(2))) or (floor((e+1)*log(2)) - 1),
    // we can find E' = floor((e+1)*log(2)) and M' = m * 2^e / 10^E',
    // and if M' < 1, we just multiply it by 10 and subtract 1 from E' to obtain M and E.
    // To avoid division by a power of 10, we multiply the mantissa by a power of 2,
    // encoded in a form of (what I call) quasidecimal number,
    // that is an array of 4 longs, where qd[0] contains the decimal exponent of the number,
    // and qd[1] - qd[3] contain 192 bits of the decimal mantissa, divided by 10,
    // so that 1.0 looks like 0x1999_9999..., and 9.9999999... looks like 0xFFFF_FFFF_.
    // (in other words, it ranges from 1/10 * 2^192 to 9.999... * 2^192)
    // The result is in the same form, that allows for easy conversion into a string of decimal digits.

    long[] mant10 = Quadruple.threadLocalBuffers.get().BUFFER_4x64_A;

    if (q.exponent == 0) {          // Subnormal, multiply by (2^-2147483646 / 10^-646456993)
      mant10 = multMantByMinNormal(q, mant10); // special multiplication by MIN_NORMAL == 2^-2147483646
    } else {                        // Find the quasidecimal value of 2^exp2 and multiply it by the mantissa
      mant10 = multMantByPowerOfTwo(q, PowersOfTwo.powerOfTwo(exp2), mant10);
    }
    final StringBuilder mantStr = decimalMantToString(mant10, SIGNIFICANT_DIGITS);  // to a string of decimal digits
    final int exp10 = (int)mant10[0] - 1;

    mantStr.insert(1, '.');                               // point after the 1st digit
    mantStr.append("e" + String.format("%+03d", exp10));  // exponent
    if (q.negative) mantStr.insert(0, '-');               // sign

    return mantStr.toString();
  } // static String toString(Quadruple q) {

  /**
   * Multiplies the fractional part of the mantissa of {@code q},
   * that is expected to be subnormal,
   * by 192-bit quasidecimal value of MIN_MORMAL
   * <br>Uses static buffers
   * <b><i>BUFFER_4x32_A, BUFFER_6x32_A, BUFFER_10x32_A</i></b>
   * @param q the instance to operate on
   * @param product_4x64 a buffer of 4 longs to be filled with the result
   * @return product_4x64, filled with the product in a form of a 192-bit quasidecimal value
   */
  private static long[] multMantByMinNormal(Quadruple q,  long[] product_4x64) {
    final ThreadLocalBuffers buffers = Quadruple.threadLocalBuffers.get();
    final long[] factor_6x32 = buffers.BUFFER_6x32_A;
    unpack_3x64_to_6x32(PowersOfTwo.MIN_NORMAL_QUASIDEC, factor_6x32);
    final long decimalExpOfPow2 = PowersOfTwo.MIN_NORMAL_QUASIDEC[0];

    final long[] buffer_10x32 = buffers.BUFFER_10x32_A;
    Arrays.fill(buffer_10x32, 0);
    return multMantBy192bits(q, factor_6x32, decimalExpOfPow2, product_4x64, buffer_10x32);
  } // private static long[] multMantByMinNormal(Quadruple q,  long[] product_4x64) {

  /**
   * Multiplies the mantissa of {@code q}
   * of Quadruple by 192-bit quasidecimal value of a power of 2.
   * <br>Uses static buffers
   * <b><i>BUFFER_4x32_A, BUFFER_6x32_A, BUFFER_10x32_A</i></b>
   * @param q the instance to operate on
   * @param product_4x64 a buffer of 4 longs to be filled with the result
   * @return product_4x64, filled with the product in a form of a 192-bit quasidecimal value
   */
  private static long[] multMantByPowerOfTwo(Quadruple q, long[] pow2,  long[] product_4x64) {
    final ThreadLocalBuffers buffers = Quadruple.threadLocalBuffers.get();
    final long[] factor_6x32 = buffers.BUFFER_6x32_A;
    unpack_3x64_to_6x32(pow2, factor_6x32);
    final long decimalExpOfPow2 = pow2[0];

    // pow2 multiplied by the implicit unity that's to the left of the point in the Quadruple factor:
    final long[] buffer_10x32 = buffers.BUFFER_10x32_A;
    Arrays.fill(buffer_10x32, 0); // !!! 20.05.21 11:03:18 Don't move it to multiply_4x32_by_6x32 !!!
    System.arraycopy(factor_6x32, 0, buffer_10x32, 0, 6);

    return multMantBy192bits(q, factor_6x32, decimalExpOfPow2, product_4x64, buffer_10x32);
  } // private static long[] multMantByPowerOfTwo(Quadruple q, long[] pow2,  long[] product_4x64) {

  /**
   * Multiplies the mantissa of {@code q} by a 192-bit number (a power of 2),
   * given as the content of an unpacked buffer of 6 longs (6 x 32 bits) and the decimal exponent,
   * corrects possible overflow or underflow to ensure that the product is within the range
   * 1/10 * 2^192 .. 9.999.../10 and thus fits the quasidecimal format, packs it into
   * 3 less significant words of {@code product_4x64}, corrects the exponent respectively
   * and puts it in the most significant word of {@code product_4x64}.
   * Used to multiple a quadruple value by a power of 2 while converting it to a String.<br>
   * Uses static buffers <b><i>BUFFER_4x32_A</i></b>
   * @param q the instance to operate on
   * @param factor_6x32 factor 2, 192 bits as unpacked buffer 6 x 32, without the integer part (implicit unity)
   * @param decimalExpOfPow2 decimal exponent of the power of 2, whose mantissa is in
   * @param product_4x64 buffer of 4 longs to hold the product
   * @param buffer_10x32 temporal buffer used for multiplication
   *
   * @return product_4x64 filled with the product
   */
  private static long[] multMantBy192bits(Quadruple q, long[] factor_6x32,  final long decimalExpOfPow2,
                                         long[] product_4x64, long[] buffer_10x32) {
    final long[] buff4x32 = Quadruple.threadLocalBuffers.get().BUFFER_4x32_A;
    unpackQuadToBuff(q, buff4x32);

    // multiply 6 x 32 bits by 4 x 32 bits
    for (int i = 5; i >= 0; i--) // compute partial 32-bit products
      for (int j = 3; j >= 0; j--) {
        final long product = factor_6x32[i] * buff4x32[j];
        buffer_10x32[j + i + 1] += product & LOWER_32_BITS;
        buffer_10x32[j + i] += product >>> 32;
      }

    for (int i = 9; i > 0; i--) { // Carry higher bits of the product to the lower bits of the next word
      buffer_10x32[i - 1] += buffer_10x32[i] >>> 32;
      buffer_10x32[i] &= LOWER_32_BITS;
    }

    final int expCorrection = (q.exponent == 0)? // Subnormal
                                correctPossibleUnderflow(buffer_10x32) :
                                correctPossibleOverflow(buffer_10x32);

    pack_10x32_to_3x64(buffer_10x32, product_4x64);
    product_4x64[0] = decimalExpOfPow2 + expCorrection;    // Correct exponent
    return product_4x64;
  } // private static long[] multMantBy192bits(Quadruple q, long[] factor_6x32,  final long decimalExpOfPow2, long[] product_4x64, long[] buffer_10x32) {

  /**
   * Corrects possible overflow of the decimal mantissa, passed in in the {@code buffer_10x32},
   * by dividing it by a power of ten. The corresponding value to adjust the decimal exponent is returned as the result
   * @param buffer_10x32 a buffer containing the mantissa to be corrected
   * @return a corrective (addition) that is needed to adjust the decimal exponent of the number
   */
  private static int correctPossibleOverflow(long[] buffer_10x32) {
    int expCorr = 0;
    if ((buffer_10x32[0] & HIGHER_32_BITS) != 0) { // Overflow
      divBuffBy10(buffer_10x32);
      expCorr = 1;
    }
    return expCorr;
  } // private static int correctPossibleOverflow(long[] buffer_10x32) {

  /**
   * Unpacks the mantissa of given quadruple to 4 longs of buffer,
   * so that each word of the buffer contains the corresponding 32 bits of the mantissa
   * in its least significant 32 bits
   * @param quad a quadruple to unpack
   * @param buffer a buffer to hold the unpacked mantissa
   */
  private static void unpackQuadToBuff(Quadruple quad, long[] buffer) {
    buffer[0] = quad.mantHi >>> 32;                // big-endian, highest word
    buffer[1] = quad.mantHi & LOWER_32_BITS;
    buffer[2] = quad.mantLo >>> 32;
    buffer[3] = quad.mantLo & LOWER_32_BITS;
  } // private static void unpackQuadToBuff(Quadruple quad, long[] buffer) {

  /**
   * Packs the unpacked quasidecimal value contained in unpackedQDMant
   * (which uses only the least significant 32 bits of each word)
   * to packed quasidecimal value (whose exponent should be in v[0] and 192 bits of mantissa in v[1]..v[3] )
   * @param unpackedQDMant a buffer of at least 6 longs, containing the unpacked mantissa
   * @param packedQDValue a buffer of at least 4 longs to hold the result
   */
  private static void pack_10x32_to_3x64(long[] unpackedQDMant, long[] packedQDValue) {
    packedQDValue[1] = (unpackedQDMant[0] << 32) + unpackedQDMant[1];
    packedQDValue[2] = (unpackedQDMant[2] << 32) + unpackedQDMant[3];
    packedQDValue[3] = (unpackedQDMant[4] << 32) + unpackedQDMant[5];
  } // private static void pack_10x32_to_3x64(long[] unpackedQDMant, long[] packedQDValue) {

  /**
   * Converts the decimal mantissa of a number given in a binary form into
   * a string of decimal digits of the required length.
   * Rounds it up as needed and corrects the number's exponent in case of overflow caused by rounding up (e.g. 9.9999...e-1 -> 1.0e0)
   * <br>Uses static arrays
   * <b><i>BUFFER_6x32_A</i></b>
   * <pre>
   * @param qdNumber contains a quasi-decimal representation of the number
   *    ({@code qdNumber[0]} -- decimal exponent,
   *     {@code qdNumber[1]..qdNumber[3]} -- decimal mantissa divided by 10)}</pre>
   * @param strLen the required length of the string (number of significant digits of the mantissa to print,
   * including one that precedes the decimal point)
   * @return
   */
  private static StringBuilder decimalMantToString(long[] qdNumber, int strLen) {
    final long[] multBuffer = Quadruple.threadLocalBuffers.get().BUFFER_6x32_A; // BUFFER_6x32_A;
    final StringBuilder sb = convertMantToString(qdNumber, multBuffer, strLen);

    if ((multBuffer[0] & 0x8000_0000L) != 0)  // if the remainder > 5e-40, round up
      if (addCarry(sb) == 1)       // 0.9999.. rounded to 1.00000...
        qdNumber[0]++;              // Increase exponent, 9.9999...e-1 -> 1.0e0

    if (sb.length() < strLen)       // Supplement with zeros up to the required length
      sb.append(ZEROS, 0, strLen - sb.length());

    return sb;
  } // private static StringBuilder decimalMantToString(long[] qdNumber, int strLen) {

  /**
   * Converts the decimal mantissa of a number given in a binary form into
   * a string of decimal digits of the length that is less or equal to {@code maxLen}.
   * Leaves a result of multiplying mantissa by {@code 10^maxLen} in the {@code multBuffer}
   * <pre>
   * @param qdNumber contains a quasi-decimal representation of the number (packed)
   *    ({@code qdNumber[0]} -- decimal exponent,
   *     {@code qdNumber[1]..qdNumber[3]} -- decimal mantissa divided by 10)}</pre>
   * @param multBuffer a buffer of 6 longs to store interim products of m * 10^n
   * @param maxLen maximal number of decimal digits to find
   * @return a new {@code StringBuilder}, containing decimal digits of the number
   */
  private static StringBuilder convertMantToString(long[] qdNumber, long[] multBuffer, int maxLen) {
    final StringBuilder sb = new StringBuilder(maxLen);
    unpack_3x64_to_6x32(qdNumber, multBuffer);      // 6 longs where only 32 lower bits of each are filled
    int charCount = 0;
    do {
      multBuffBy10(multBuffer);                      // next digit in turn gets into bits 35..32 of multBuffer
      sb.append(Character.forDigit((int)(multBuffer[0] >>> 32), 10)); // Here it is
      charCount++;
    } while (charCount < maxLen && !isEmpty(multBuffer));
    return sb;
  } // private static StringBuilder convertMantToString(long[] qdNumber, long[] multBuffer, int maxLen) {

  /**
   * Adds one to a decimal number represented as a sequence of decimal digits contained in {@code StringBuilder}.
   * propagates carry as needed, so that {@code addCarryTo("6789") = "6790", addCarryTo("9999") = "10000"} etc.
   * @param sb a {@code StringBuilder} containing the number that is added one to
   * @return 1 if an additional higher "1" was added in front of the number as a result of rounding-up,
   * 0 otherwise
   */
  static int addCarry(StringBuilder sb) {
    for (int i = sb.length() - 1; i >= 0; i--) { // starting with the lowest digit
      final char c = sb.charAt(i);
      if (c == '9') sb.setCharAt(i, '0');  // replace with '0' and continue with the next higher digit
      else {
        sb.setCharAt(i, (char)(c + 1));    // replace n with n+1 and quit
        return 0;
      }
    }
    sb.insert(0, '1'); // all the digits were 9s and turned to 0s, "000" -> "1000"
    sb.deleteCharAt(sb.length() - 1); // Remove the last (excessive) 0, "1000" -> "100"
    return 1;
  } // static int addCarry(StringBuilder sb) {

  /** Returns String representing the given Quadruple as a sequence of
   * hexadecimal records of the fields of the Quadruple,
   * formatted as '(+/-)hex(mantHi) hex(mantLo) e hex(exponent),
   * e.g for -1.5 it will be "-8000_0000_0000_0000 0000_0000_0000_0000 e 7fff_ffff"
   * @param q1 the Quadruple instance to format
   * @return
   */
  static String hexString(Quadruple q1) {
    return String.format( "%s%s %s e %s", (q1.isNegative()? "-":"+"),
                  hexStr(q1.mantHi()), hexStr(q1.mantLo()),
                  hexStr(q1.exponent()));
  } // static String hexString(Quadruple q1) {

  /**
   * Returns a hexadecimal string representation of the given long value in form
   * 'DDDD_DDDD_DDDD_DDDD', where D stands for a hexadecimal digit
   * @param lValue a {@code long} value to convert to a hex string
   * @return Hexadecimal string with separators
   */
  private static String hexStr(long lValue) {
    return String.format(
        "%04x_%04x_%04x_%04x",
        lValue >> 48 & 0xFFFF, lValue >> 32 & 0xFFFF,
        lValue >> 16 & 0xFFFF, lValue & 0xFFFF);
  } // private static String hexStr(long lValue) {

  /**
   * Returns a hexadecimal string representation of the given int value in form
   * 'DDDD_DDDD', where D stands for a hexadecimal digit
   * @param iValue an int value to convert to a hex string
   * @return Hexadecimal string with separators
   */
  private static String hexStr(int iValue) {
    return String.format(
        "%04x_%04x",
        iValue >> 16 & 0xFFFF, iValue & 0xFFFF);
  } // private static String hexStr(int iValue) {

}
