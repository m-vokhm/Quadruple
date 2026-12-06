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
import static com.mvohm.quadruple.Quadruple.HIGH_BIT;

import static com.mvohm.quadruple.Quadruple.EXPONENT_OF_MAX_VALUE;

/**
 * Operations on the mantissa and the exponent of a {@code Quadruple} that are common to several arithmetic operations.
 */
final class MantissaOps {

  private MantissaOps() {}

  /**
   * Calculates the number of leading zeros in the mantissa
   * @param q the instance to operate on
   * @return the number of leading zeros in the mantissa
   * <br>Covered
   */
  static int numberOfLeadingZeros(Quadruple q) {
    int lz = Long.numberOfLeadingZeros(q.mantHi);       // Leading zeros in high 64 bits
    if (lz == 64) lz += Long.numberOfLeadingZeros(q.mantLo); // if all zeros, add zeros of lower 64 bits
    return lz;
  } // static int numberOfLeadingZeros(Quadruple q) {

  /** Shifts the mantissa leftwards by {@code shift} bits
   * @param q the instance to operate on
   * @param shift the distance to shift the mantissa by
   */
  static void shiftMantLeft(Quadruple q, int shift) {
    assert( shift >= 0 && shift < 129) : "Can't shift by more than 128 or less than 1 bits";
    if (shift == 0) return;
    if (shift >= 128) {
      q.mantHi = q.mantLo = 0;
      return;
    }
    if (shift >= 64) {
      q.mantHi = q.mantLo << (shift - 64);
      q.mantLo = 0;
    } else {
      q.mantHi = q.mantHi << shift | q.mantLo >>> (64 - shift);
      q.mantLo = q.mantLo << shift;
    }
  } // static void shiftMantLeft(Quadruple q, int shift) {

  /**
   * Checks if the exponent of the result exceeds acceptable bounds and sets the
   * corresponding value in this case.<br>
   * If it is below {@code  -(128 + lowerBoundTolerance) }, assigns zero to {@code q} and returns {@code true}.
   * If it is above {@code EXPONENT_OF_MAX_VALUE + upperBoundTolerance}, assigns Infinity to {@code q} and returns {@code true}.
   * returns {@code false} without changing the value, if the exponent is within the bounds.
   * @param q the instance to operate on
   * @param exponent the exponent of the result to be examined
   * <br>Covered
   */
  static boolean exponentWouldExceedBounds(Quadruple q, long exponent, long lowerBoundTolerance, long upperBoundTolerance) {
    if (exponent > EXPONENT_OF_MAX_VALUE + upperBoundTolerance) { // Overflow, return infinity
      q.assignInfinity(false);
      return true;
    }
    if (exponent < -(128 + lowerBoundTolerance)) {                            // The result may be subnormal, so expSum may be negative
      q.assignZero(false);
      return true;
    }
    return false;
  } // static boolean exponentWouldExceedBounds(Quadruple q, long exponent, long lowerBoundTolerance, long upperBoundTolerance) {

  /**
   * Shifts the mantissa (of a subnormal value) leftwards so that it has
   * the conventional format (with implied higher unity to the left of the highest bit of mantHi
   * and higher 64 bits of the fractional part in mantHi)
   * @param q the instance to operate on
   * @return the number of bits the mantissa is shifted by, minus one (e.g. 0 for MIN_NORMAL / 2)
   * to use as an exponent correction
   * <br>Covered
   */
  static long normalizeMantissa(Quadruple q) {
    int shift = Long.numberOfLeadingZeros(q.mantHi);
    if (shift == 64)
      shift += Long.numberOfLeadingZeros(q.mantLo);
    shiftMantLeft(q, shift + 1); // shift by at least one position (for MIN_NORMAL / 2)
    return shift;             // exponent correction = shift value - 1, it's 0 for MIN_NORMAL / 2
  } // static long normalizeMantissa(Quadruple q) {


  /**
   * For a Quadruple with a normal mantissa (with implied unity)
   * and non-positive biased exponent, converts it into the conventional subnormal form, with the exponent = 0
   * and the mantissa shifted rightwards with explicit 1 in the appropriate position.<br>
   * Shifts mantissa rightwards by |exp2| + 1 bits, sets explicit 1, and rounds it up, taking into account the bits having been shifted-out
   * @param q the instance to operate on
   * @param exp2 the exponent of the newly-found subnormal value (always negative)
   * @return the exponent for the new value, 0 in an ordinary case, an 1 if the rounding has led to overflow of the mantissa
   */
  static long makeSubnormal(Quadruple q, long exp2) {
    exp2 = -exp2;                               // just for convenience
    if (exp2 > 127) {                           // Effectively 0 or MIN_VALUE
      q.mantLo = q.mantHi = 0;
      if (exp2 == 128) q.mantLo++;              // MIN_VALUE
      return 0;                                 // exp2 >= 129 means 0
    }

    final long shiftedOutBit = shiftMantissa(q, exp2);

    exp2 = 0;                                   // it's subnormal
    if (shiftedOutBit != 0)
      if (++q.mantLo == 0 && ++q.mantHi == 0)   // Round up. carry beyond the higher word?
        exp2++;                                 // it becomes MIN_NORMAL

    return exp2;
  } // static long makeSubnormal(Quadruple q, long exp2) {


  /**
   * Shifts the mantissa by exp2 + 1 bits rightwards, to make a conventional subnormal value
   * @param q the instance to operate on
   * @param exp2 unbiased exponent of the value (negated)
   * @return the highest bit that has been shifted out beyond the two longs of mantissa (1L if it was 1, 0 otherwise)
   */
  private static long shiftMantissa(Quadruple q, long exp2) {
    long shiftedOut = q.mantLo & 1;              // The highest of shifted out bits to evaluate carry
    q.mantLo = (q.mantLo >>> 1) | (q.mantHi << 63);
    q.mantHi = (q.mantHi >>> 1) | HIGH_BIT;      // move 1 bit right and set unity that was implied

    if (exp2 >= 64) {                            // the higher word move into the lower
      if (exp2 == 64)
        shiftedOut = q.mantLo >>> 63;            // former lowest bit of mantHi now is the highest bit of mantLo
      else
        shiftedOut = (q.mantHi >>> (exp2 - 65)) & 1; // one of the bits of the high word
      q.mantLo = q.mantHi >>> exp2 - 64;
      q.mantHi = 0;
    } else if (exp2 > 0) {                      // Shift both words
      shiftedOut = (q.mantLo >>> exp2 - 1) & 1;
      q.mantLo = (q.mantLo >>> exp2) | (q.mantHi << 64 - exp2);
      q.mantHi = q.mantHi >>> exp2;
    }
    return shiftedOut;
  } // private static long shiftMantissa(Quadruple q, long exp2) {

}
