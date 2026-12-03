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

/**
 * Operations on arrays holding unpacked mantissas that are common to several operations.
 */
final class Buffers {

  private Buffers() {}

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

}
