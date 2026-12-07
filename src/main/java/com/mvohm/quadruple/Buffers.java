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

import static com.mvohm.quadruple.Quadruple.LOWER_32_BITS;

import java.util.Arrays;

/**
 * Operations on arrays holding unpacked mantissas that are common to several operations,
 * and the thread-local buffers used by them.
 */
final class Buffers {

  private Buffers() {}

  // Version with thread local
  static final ThreadLocal<ThreadLocalBuffers> threadLocalBuffers = ThreadLocal.withInitial(ThreadLocalBuffers::new);

  static class ThreadLocalBuffers {
    final long[]  BUFFER_4x32_A       = new long[4];

    final long[]  BUFFER_4x64_A       = new long[4];
    final long[]  BUFFER_4x64_B       = new long[4];

    final long[]  BUFFER_3x64_A       = new long[3];
    final long[]  BUFFER_3x64_B       = new long[3];
    final long[]  BUFFER_3x64_C       = new long[3];
    final long[]  BUFFER_3x64_D       = new long[3];

    final long[]  BUFFER_5x32_A       = new long[5];
    final int[]   BUFFER_5x32_A_INT   = new int[5];
    final long[]  BUFFER_5x32_B       = new long[5];
    final int[]   BUFFER_5x32_B_INT   = new int[5];

    final long[]  BUFFER_6x32_A       = new long[6];
    final long[]  BUFFER_6x32_B       = new long[6];
    final long[]  BUFFER_6x32_C       = new long[6];

    final long[]  BUFFER_10x32_A      = new long[10];
    final int[]   BUFFER_10x32_A_INT  = new int[10];

    final long[]  BUFFER_12x32        = new long[12];
  }

  /**
   * Unpacks the value of the two longs, containing 128 bits of a fractional
   * part of the mantissa, to an "unpacked" buffer, that consists of 5 longs,
   * the first of which contains the integer part of the mantissa, aka implicit
   * unity (that is always 1), and the others (the items
   * {@code buffer[1] -- buffer[4]}) contain 128 bits of the fractional part in
   * their lower halves (bits 31 - 0), the highest 32 bits in
   * {@code buffer[1]). @param factHi the higher 64 bits of the fractional part
   * of the mantissa
   *
   * @param mantLo
   *          the lower 64 bits of the fractional part of the mantissa
   * @param buffer
   *          the buffer to hold the unpacked mantissa, should be array of at
   *          least 5 longs
   * @return the buffer holding the unpacked value (the same reference as passed
   *         in as the {@code buffer} parameter
   */
  static long[] unpack_To5x32(long mantHi, long mantLo, long[] buffer) {
    buffer[0] = 1;
    buffer[1] = mantHi >>> 32;
    buffer[2] = mantHi & LOWER_32_BITS;
    buffer[3] = mantLo >>> 32;
    buffer[4] = mantLo & LOWER_32_BITS;
    return buffer;
  } // static long[] unpack_To5x32(long mantHi, long mantLo, long[] buffer) {

  /** Unpacks the value of the two longs, containing 128 bits of a fractional part of the mantissa,
   * to an "unpacked" buffer, that consists of 5 ints,
   * the first of which contains the integer part of the mantissa, aka implicit unity (that is always 1),
   * and the others (the items {@code buffer[1] -- buffer[4]}) contain 128 bits
   * of the fractional part (bits 31 - 0),
   * the highest 32 bits in {@code buffer[1]).
   * @param factHi the higher 64 bits of the fractional part of the mantissa
   * @param mantLo the lower 64 bits of the fractional part of the mantissa
   * @param buffer the buffer to hold the unpacked mantissa, should be array of at least 5 longs
   * @return the buffer holding the unpacked value (the same reference as passed in as the {@code buffer} parameter
   */
  static int[] unpack_To5x32(long mantHi, long mantLo, int[] buffer) {
    buffer[0] = 1;
    buffer[1] = (int)(mantHi >>> 32);
    buffer[2] = (int)(mantHi);
    buffer[3] = (int)(mantLo >>> 32);
    buffer[4] = (int)(mantLo);
    return buffer;
  } // static int[] unpack_To5x32(long mantHi, long mantLo, int[] buffer) {

  /**
   * Unpacks the mantissa of a 192-bit quasidecimal (4 longs: exp10, mantHi, mantMid, mantLo)
   * to a buffer of 6 longs, where the least significant 32 bits of each long contains
   * respective 32 bits of the mantissa
   * @param qd192 array of 4 longs containing the number to unpack
   * @param buff_6x32 buffer of 6 long to hold the unpacked mantissa
   */
  static void unpack_3x64_to_6x32(long[] qd192, long[] buff_6x32) {
    buff_6x32[0] = qd192[1] >>> 32;
    buff_6x32[1] = qd192[1] & LOWER_32_BITS;
    buff_6x32[2] = qd192[2] >>> 32;
    buff_6x32[3] = qd192[2] & LOWER_32_BITS;
    buff_6x32[4] = qd192[3] >>> 32;
    buff_6x32[5] = qd192[3] & LOWER_32_BITS;
  } // static void unpack_3x64_to_6x32(long[] qd192, long[] buff_6x32) {

  /**
   * Multiplies mantissas of two packed quasidecimal values
   * (each is an array of 4 longs, exponent + 3 x 64 bits of mantissa)
   * Returns the product as unpacked buffer of 12 x 32 (12 x 32 bits of product)<br>
   * uses static arrays <b><i>BUFFER_6x32_A, BUFFER_6x32_B, BUFFER_12x32</b></i>
   * @param factor1 an array of longs containing factor 1 as packed quasidecimal
   * @param factor2 an array of longs containing factor 2 as packed quasidecimal
   * @return BUFF_12x32 filled with the product of mantissas
   */
  static long[] multPacked3x64_simply(long[] factor1, long[] factor2) {
    final ThreadLocalBuffers buffers = threadLocalBuffers.get();
    final long[] buff12x32 = buffers.BUFFER_12x32;
    final long[] buff6x32a = buffers.BUFFER_6x32_A;
    final long[] buff6x32b = buffers.BUFFER_6x32_B;

    Arrays.fill(buff12x32, 0);
    // TODO2 19.01.16 21:23:06 for the next version -- rebuild the table of powers to make the numbers unpacked, to avoid packing/unpacking
    unpack_3x64_to_6x32(factor1, buff6x32a);
    unpack_3x64_to_6x32(factor2, buff6x32b);

    for (int i = 5; i >= 0; i--) // compute partial 32-bit products
      for (int j = 5; j >= 0; j--) {
        final long part = buff6x32a[i] * buff6x32b[j];
        buff12x32[j + i + 1] += part & LOWER_32_BITS;
        buff12x32[j + i] += part >>> 32;
      }

    for (int i = 11; i > 0; i--) { // Carry higher bits of the product to the lower bits of the next word
      buff12x32[i - 1] += buff12x32[i] >>> 32;
      buff12x32[i] &= LOWER_32_BITS;
    }
    return buff12x32;
  } // static long[] multPacked3x64_simply(long[] factor1, long[] factor2) {

  /**
   * converts 192 most significant bits of the mantissa of a number from an unpacked quasidecimal form (where 32 least significant bits only used)
   * to a packed quasidecimal form (where buff[0] contains the exponent and buff[1]..buff[3] contain 3 x 64 = 192 bits of mantissa)
   * @param unpackedMant a buffer of at least 6 longs containing an unpacked value
   * @param result a buffer of at least 4 long to hold the packed value
   * @return packedQD192 with words 1..3 filled with the packed mantissa. packedQD192[0] is not affected.
   */
  static long[] pack_12x32_to_3x64(long[] unpackedMant, long[] result) {
    result[1] = (unpackedMant[0]   << 32) + unpackedMant[1];
    result[2] = (unpackedMant[2]   << 32) + unpackedMant[3];
    result[3] = (unpackedMant[4]   << 32) + unpackedMant[5];
    return result;
  } // static long[] pack_12x32_to_3x64(long[] unpackedMant, long[] result) {

  /**
   * Checks if the buffer is empty (contains nothing but zeros)
   * @param buffer the buffer to check
   * @return {@code true} if the buffer is empty, {@code false} otherwise
   */
  static boolean isEmpty(long[] buffer) {
    for (int i = 0; i < buffer.length; i++)
      if (buffer[i] != 0)
        return false;
    return true;
  } // static boolean isEmpty(long[] buffer) {

  /**
   * Corrects possible underflow of the decimal mantissa, passed in in the {@code buffer_10x32},
   * by multiplying it by a power of ten. The corresponding value to adjust the decimal exponent is returned as the result
   * @param buffer_10x32 a buffer containing the mantissa to be corrected
   * @return a corrective (addition) that is needed to adjust the decimal exponent of the number
   */
  static int correctPossibleUnderflow(long[] buffer_10x32) {
    int expCorr = 0;
    while (isLessThanOne(buffer_10x32)) { // Underflow
      multBuffBy10(buffer_10x32);
      expCorr -= 1;
    }
    return expCorr;
  } // static int correctPossibleUnderflow(long[] buffer_10x32) {

  /**
   * Checks if the unpacked quasidecimal value held in the given buffer
   * is less than one (in this format, one is represented as { 0x1999_9999L, 0x9999_9999L, 0x9999_9999L,...}
   * @param buffer a buffer containing the value to check
   * @return {@code true}, if the value is less than one
   */
  static boolean isLessThanOne(long[] buffer) {
    if (buffer[0] < 0x1999_9999L) return true;
    if (buffer[0] > 0x1999_9999L) return false;

    // A note regarding the coverage:
    // Multiplying a 128-bit number by another 192-bit number,
    // as well as multiplying of two 192-bit numbers,
    // can never produce 320 (or 384 bits, respectively) of 0x1999_9999L, 0x9999_9999L,
    for (int i = 1; i < buffer.length; i++) { // so this loop can't be covered entirely
      if (buffer[i] < 0x9999_9999L) return true;
      if (buffer[i] > 0x9999_9999L) return false;
    }
    // and it can never rich this point in real life.
    return false; // Still Java requires the return statement here.
  } // static boolean isLessThanOne(long[] buffer) {

  /**
   * Divides the unpacked value stored in the given buffer by 10
   * @param buffer contains the unpacked value to divide (32 least significant bits are used)
   */
  static void divBuffBy10(long[] buffer) {
    long r;
    final int maxIdx = buffer.length - 1;
    for (int i = 0; i <= maxIdx; i++) { // big/endian
      r = Long.remainderUnsigned(buffer[i], 10);
      buffer[i] = Long.divideUnsigned(buffer[i], 10);
      if (i < maxIdx)
        buffer[i+1] += r << 32;
    }
  } // static void divBuffBy10(long[] buffer) {

  /**
   * Multiplies the unpacked value stored in the given buffer by 10
   * @param buffer contains the unpacked value to multiply (32 least significant bits are used)
   */
  static void multBuffBy10(long[] buffer) {
    final int maxIdx = buffer.length - 1;
    buffer[0] &= LOWER_32_BITS;
    buffer[maxIdx] *= 10;
    for (int i = maxIdx - 1; i >= 0; i--) {
      buffer[i] = buffer[i] * 10 + (buffer[i + 1] >>> 32);
      buffer[i + 1] &= LOWER_32_BITS;
    }
  } // static void multBuffBy10(long[] buffer) {

}
