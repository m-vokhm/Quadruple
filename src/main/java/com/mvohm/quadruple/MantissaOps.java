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

}
