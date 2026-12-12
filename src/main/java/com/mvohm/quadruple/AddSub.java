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
import static com.mvohm.quadruple.MantissaOps.shiftMantLeft;
import static com.mvohm.quadruple.Quadruple.BIT_63;
import static com.mvohm.quadruple.Quadruple.EXPONENT_OF_INFINITY;
import static com.mvohm.quadruple.Quadruple.HIGH_BIT;

/**
 * Implementation of addition and subtraction.
 * The methods operate on the fields of the instance {@code q}, which holds the first operand and receives the result.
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
      return addNonZeros(q, summand);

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

    return addNonZeros(q, summand);                     // Both are regular numbers, at least one is subnormal
  } // static Quadruple add(Quadruple q, Quadruple summand) {

  /**
   * Implements {@link Quadruple#subtract(Quadruple)}: subtracts the subtrahend from {@code q}, which receives the result.
   * @param q the instance to operate on
   * @param subtrahend the value to subtract; not changed (unless it is the same instance as {@code q})
   * @return {@code q} with the new value
   */
  static Quadruple subtract(Quadruple q, Quadruple subtrahend) {
    if (bothAreNormal(q, subtrahend))                   // The most common case, a single check
      return subtractNonZeros(q, subtrahend);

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

    return subtractNonZeros(q, subtrahend);             // Both are regular numbers, at least one is subnormal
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
   * Adds a non-zero finite summand to a non-zero finite {@code q}
   * @param q the instance to operate on
   * @param summand the value to add
   * @return {@code q} with the new value
   */
  private static Quadruple addNonZeros(Quadruple q, Quadruple summand) {
    if (q.negative == summand.negative)                 // same signs
      return addUnsigned(q, summand);                   // Does not affect sign
    final boolean wasNegative = q.negative;             // signs differ
    subtractUnsigned(q, summand);                       // Subtracts ignoring sings, returns negative if the summand is greater in magnitude
    q.negative ^= wasNegative;                          // If signs differ and summand is greater in magnitude, the sign gets inverted
    return q;
  } // private static Quadruple addNonZeros(Quadruple q, Quadruple summand) {

  /**
   * Subtracts a non-zero finite subtrahend from a non-zero finite {@code q}
   * @param q the instance to operate on
   * @param subtrahend the value to subtract
   * @return {@code q} with the new value
   */
  private static Quadruple subtractNonZeros(Quadruple q, Quadruple subtrahend) {
    if (q.negative != subtrahend.negative)              // Different signs
      return addUnsigned(q, subtrahend);                // Does not affect sign, -X - Y = -(X + Y), X - (-Y) = X + Y
    final boolean wasNegative = q.negative;             // same sign
    subtractUnsigned(q, subtrahend);                    // Subtracts irrespective of sings, the result is negative if the subtrahend is greater in magnitude
    q.negative ^= wasNegative;                          // Minuend was negative and greater in magnitude or positive and less in magnitude than the subtrahend
    return q;
  } // private static Quadruple subtractNonZeros(Quadruple q, Quadruple subtrahend) {

  /* **********************************************************************************
   * Used by addition *****************************************************************
   ********************************************************************************** */

  /**
   * Adds a regular number (not NaN, not Infinity) to {@code q}, that also contains a regular number.
   * The signs are ignored and don't change (both summands are expected to have the same sign).
   * @param q the instance to operate on
   * @param summand a Quadruple to add to {@code q}
   * @return {@code q} with the new value (the sum of the two summands)
   */
  private static Quadruple addUnsigned(Quadruple q, Quadruple summand) {
    if (q.exponent != 0 && summand.exponent != 0) { // Both are normal numbers
      if (q.exponent == summand.exponent)           // Same exponent
        return addWithSameExps(q, summand);
      return addWitDifferentExps(q, summand);       // Different exponents
    }
                                                    // At least one of the summands is subnormal
    if ((q.exponent | summand.exponent) != 0)       // And one is normal
      return addNormalAndSubnormal(q, summand);

    // Both are subnormals. It's the simplest case
    q.exponent = (int)addMant(q, summand.mantHi, summand.mantLo); // if there was carry (to the implicit unity),
                                                              // it becomes normal this way
    return q;                                                 // otherwise it remains subnormal
  } // private static Quadruple addUnsigned(Quadruple q, Quadruple summand) {

  /**
   * Adds a summand to {@code q} in case when both summands are normal
   * and have the same exponent
   * @param q the instance to operate on
   * @param summand a Quadruple to add to {@code q}
   * @return {@code q} with the new value (the sum of the two summands)
   */
  private static Quadruple addWithSameExps(Quadruple q, Quadruple summand) {
    final long carryUp = addMant(q, summand.mantHi, summand.mantLo);
    final long shiftedOutBit = q.mantLo & 1;         // the bit that will be shifted out
    shiftMantissaRight(q, 1);

    if (shiftedOutBit != 0 && ++q.mantLo == 0)  // Carry to the higher word
      q.mantHi++;

    if (carryUp != 0)  q.mantHi |= BIT_63;      // Set the highest bit (where the carry should get)
    if (++q.exponent == EXPONENT_OF_INFINITY)                // Infinity
      q.mantHi = q.mantLo = 0;
    return q;
  } // private static Quadruple addWithSameExps(Quadruple q, Quadruple summand) {

  /**
   * Adds a summand to {@code q}
   * in case when both summands and this are normal and have different exponents
   * @param q the instance to operate on
   * @param summand a Quadruple to add to {@code q}
   * @return {@code q} with the new value (the sum of the two summands)
   */
  private static Quadruple addWitDifferentExps(Quadruple q, Quadruple summand) {
    long greaterHi, greaterLo, exp2;

    // Put the mantissa of the lesser summand, that is to be shifted, to the fields of q
    if (Integer.compareUnsigned(q.exponent, summand.exponent) < 0) { // Value of q is less than the value of the other
      greaterHi = summand.mantHi; greaterLo = summand.mantLo;    // mantissa of the greatest to be added
      exp2 = q.exponent;                                // the exponent of the lesser
      q.exponent = summand.exponent;                    // Copy the exponent of the greater value to q
    } else {
      greaterHi = q.mantHi; greaterLo = q.mantLo;       // mantissa of the greatest to be added
      q.mantHi = summand.mantHi; q.mantLo = summand.mantLo; // mantissa of the lesser to be shifted
      exp2 = summand.exponent;                          // the exponent of the lesser
    }

    final int shift = q.exponent - (int)exp2;
    if (Integer.compareUnsigned(shift, 129) > 0) {      // Implied higher unity of the lesser will be two positions farther than bit 0
      q.mantHi = greaterHi; q.mantLo = greaterLo;       // The lesser summand is too small to affect the result
      return q;
    }

    if (shift == 129)                                   // The implied unity of the lesser is added to the greater
      return greaterPlusLowerBit(q, greaterHi, greaterLo);

    final long shiftedOutBit = shiftAndSetUnity(q, shift);     // shifts right and adds the implicit unity of the lesser
    final long carryUp = addAndRoundUp(q, greaterHi, greaterLo, shiftedOutBit);
    if (carryUp != 0)                                   // Overflow, shift 1 bit right
      shiftAndCorrectExponent(q, shiftedOutBit);        // shiftedOutBit flags that it was rounded up already

    return q;
  } // private static Quadruple addWitDifferentExps(Quadruple q, Quadruple summand) {

  /**
   * Adds a summand to {@code q} in case when exactly one of the summands is subnormal
   * @param q the instance to operate on
   * @param summand a Quadruple to add to {@code q}
   * @return {@code q} with the new value (the sum of the two summands)
   */
  private static Quadruple addNormalAndSubnormal(Quadruple q, Quadruple summand) {
    long greaterHi; long greaterLo; long shiftedOutBit;
    // Put the subnormal mantissa, that will be shifted, into the instance fields,
    // the mantissa of the greater (normal) value into local variables,
    // And the exponent of the normal value in the exponent field of q
    if (q.exponent == 0) {                              // q is subnormal
      greaterHi = summand.mantHi; greaterLo = summand.mantLo;   // Normal value to be added to q
      q.exponent = summand.exponent;                    // Copy the exponent of the larger value to q
    } else {                                            // The other is subnormal
      greaterHi = q.mantHi; greaterLo = q.mantLo;       // Normal mantissa to be added
      q.mantHi = summand.mantHi; q.mantLo = summand.mantLo; // Subnormal mantissa to be shifted
    }

    final int shift = q.exponent - 1;                   // How far should we shift subnormal mantissa
    int lz = Long.numberOfLeadingZeros(q.mantHi);       // Leading zeros in the subnormal value
    if (lz == 64) lz = 64 + Long.numberOfLeadingZeros(q.mantLo);
    if (((shift & 0xFFFF_FF00) != 0) || (shift + lz > 128))  {  // Normal is too great or Subnormal is too small to affect the result
      q.mantHi = greaterHi; q.mantLo = greaterLo;
      return q;
    }

    shiftedOutBit = highestShiftedOutBit(q, shift);     // Shift the lesser summand rightwards
    shiftMantissaRight(q, shift);                       // Here we don't need to add the implicit 1
    final long carryUp = addAndRoundUp(q, greaterHi, greaterLo, shiftedOutBit);

    if (carryUp != 0)                                   // Overflow, shift 1 bit right
      shiftAndCorrectExponent(q, shiftedOutBit);

    return q;
  } // private static Quadruple addNormalAndSubnormal(Quadruple q, Quadruple summand) {

  /**
   * Adds the given 128-bit value to the mantissa of {@code q}
   * @param q the instance to operate on
   * @param mantHi2 the higher 64 bits of the 128-bit summand to be added
   * @param mantLo2 the lower 64 bits of the 128-bit summand to be added
   * @return the carry (1 if the addition has resulted in overflow, 0 otherwise)
   */
  private static long addMant(Quadruple q, long mantHi2, long mantLo2) {
    q.mantLo += mantLo2;
    long carry = Long.compareUnsigned(q.mantLo, mantLo2) < 0? 1: 0;
    if (carry != 0 && (q.mantHi += carry) == 0) {
      q.mantHi = mantHi2;
      carry = 1;
    } else {
      q.mantHi += mantHi2;
      carry = Long.compareUnsigned(q.mantHi, mantHi2) < 0? 1: 0;
    }
    return carry;
  } // private static long addMant(Quadruple q, long mantHi2, long mantLo2) {

  /**
   * Shifts the mantissa of {@code q} by {@code shift} bits to the right,
   * without setting the implicit unity,
   * and returns the bits of the former mantissa that dont't fit in 128 bits after the shift (shifted-out bits).
   * (e.g. if the value of {@code shift} was 3, the lowest 3 bits of {@code mantLo} will be returned in bits 63-61 of the result, the other bits will be 0).
   * If more than 64 bits are shifted out, only the highest 64 of them are returned, and the lowest bit of the result
   * is set if any of the rest is 1 (a sticky bit), so that the result can be compared with a half of the LSB.
   * @param q the instance to operate on
   * @param shift the distance to shift the mantissa
   * @return the bits of mantissa that was shifted out
   */
  private static long shiftMantissaRight(Quadruple q, int shift) {
    long shiftedOutBits;
    if (shift == 0) return 0;

    if (shift == 128) {
      shiftedOutBits = q.mantHi | (q.mantLo != 0? 1 : 0); // the sticky bit
      q.mantHi = q.mantLo = 0;
      return shiftedOutBits;
    }

    shiftedOutBits = (shift <= 64) ?
        (q.mantLo << 64 - shift) :
        (q.mantHi << 128 - shift | q.mantLo >>> shift - 64);
    if (shift > 64 && shift < 128 && q.mantLo << 128 - shift != 0)
      shiftedOutBits |= 1;                              // the sticky bit: the lower bits that don't fit in 64 bits

    if (shift >= 64) {
      q.mantLo = q.mantHi >>> shift - 64;
      q.mantHi = 0;
    } else {
      q.mantLo = q.mantLo >>> shift | q.mantHi << (64 - shift);
      q.mantHi = q.mantHi >>> shift;
    }
    return shiftedOutBits;
  } // private static long shiftMantissaRight(Quadruple q, int shift) {

  /**
   * Increments the value passed in the parameters and assigns it to the mantissa.
   * If the mantissa becomes 0 (that indicates its overflow), increments the exponent.
   * @param q the instance to operate on
   * @param greaterHi the upper 64 bits of the given value
   * @param greaterLo the lower 64 bits of the given value
   * @return {@code q} with the new value
   */
  private static Quadruple greaterPlusLowerBit(Quadruple q, long greaterHi, long greaterLo) {
    q.mantLo = ++greaterLo;
    if (q.mantLo == 0) {
      q.mantHi = ++greaterHi;
      if (q.mantHi == 0)
        q.exponent++;                  // If it becomes infinity, the mantissa is already 0
    } else
      q.mantHi = greaterHi;
    return q;
  } // private static Quadruple greaterPlusLowerBit(Quadruple q, long greaterHi, long greaterLo) {

  /**
   * Shifts the mantissa of {@code q} by {@code shift} bits right
   * and sets the implicit unity in the correspondent position
   * @param q the instance to operate on
   * @param shift the distance to shift the mantissa
   * @return the value of the highest bit that was shifted out
   */
  private static long shiftAndSetUnity(Quadruple q, int shift) {
    final long shiftedOutBit = (shift == 0)? 0:               // Keep in mind the highest bit that will be shifted out
                             (shift <= 64)?  1 & (q.mantLo >>> shift - 1) :
                                             1 & (q.mantHi >>> shift - 65);
    shiftMantissaRight(q, shift);                       // Shift the mantissa

    if (shift > 64)   q.mantLo |= 1L << (128 - shift);  // Set implicit unity (bit 129) of the lesser
    else               q.mantHi |= 1L << (64 - shift);  // as if it was shifted from beyond the mantHi

    return shiftedOutBit;                               // Return the highest shifted-out bit
  } // private static long shiftAndSetUnity(Quadruple q, int shift) {

  /**
   * Adds the given 128-bit value to the mantissa, taking into account the carry from
   * the lower part of the summand (that may have been shifted out beforehand)
   * @param q the instance to operate on
   * @param summandHi the higher part of the 128-bit summand
   * @param summandLo the lower part of the 128-bit summand
   * @param carry the carry from the lower bits (may be 0 or 1)
   * @return the carry (1 if the addition has led to overflow, 0 otherwise)
   */
  private static long addAndRoundUp(Quadruple q, long summandHi, long summandLo, long carry) {
    if (carry != 0 && (q.mantLo += carry) == 0) {
      q.mantLo = summandLo;
      carry = 1;
    } else {
      q.mantLo += summandLo;
      carry = Long.compareUnsigned(q.mantLo, summandLo) < 0? 1: 0;
    }
    if (carry != 0 && (q.mantHi += carry) == 0) {
      q.mantHi = summandHi;
      carry = 1;
    } else {
      q.mantHi += summandHi;
      carry = Long.compareUnsigned(q.mantHi, summandHi) < 0? 1: 0;
    }
    return carry;
  } // private static long addAndRoundUp(Quadruple q, long summandHi, long summandLo, long carry) {

  /**
   * Shifts the mantissa one bit right and rounds it up (unless rounding is forbidden by non-null value
   * of the {@code dontRoundUpAnyMore} parameter) and increments the exponent.
   * If the exponent becomes equal to {@code EXPONENT_OF_INFINITY}, clears the mantissa to force Infinity.
   * @param q the instance to operate on
   * @param dontRoundUpAnyMore non-zero value
   */
  private static void shiftAndCorrectExponent(Quadruple q, long dontRoundUpAnyMore) {
    final long shiftedOutBit = dontRoundUpAnyMore != 0? 0: (q.mantLo & 1);  // the lowest bit to be shifted out (if was not rounded yet)
    shiftMantissaRight(q, 1);                           // after that, the highest bit is always 0
    if (shiftedOutBit != 0)                             // Don't round up if already
      addMant(q, 0, 1);                                 // so carry after this addition is impossible
    if (++q.exponent == EXPONENT_OF_INFINITY)                        // Infinity
      q.mantHi = q.mantLo = 0;
  } // private static void shiftAndCorrectExponent(Quadruple q, long dontRoundUpAnyMore) {

  /**
   * Returns the highest bit of the mantissa that will be shifter out
   * during shift right by {@code shift} bits
   * @param q the instance to operate on
   * @param shift the distance the value will be shifted
   * @return 1, if the highest shifted-out bit is 1, 0 otherwise
   */
  private static long highestShiftedOutBit(Quadruple q, int shift) {
    if (shift == 0) return 0;
    if (shift <= 64) return 1 & (q.mantLo >>> shift - 1);
    return 1 & (q.mantHi >>> shift - 65);
  } // private static long highestShiftedOutBit(Quadruple q, int shift) {

  /* **********************************************************************************
   * Used by subtraction **************************************************************
   ********************************************************************************** */

  /**
   * Subtracts a regular number (Non-NaN, non-infinity) from {@code q}, ignoring sings.
   * returns a negative value of the difference if the subtrahend is greater in magnitude than the minuend ({@code q}),
   * and a positive one otherwise.
   * @param q the instance to operate on
   * @param subtrahend the value to be subtracted
   * @return {@code q}, with the new value that equals the difference
   */
  private static Quadruple subtractUnsigned(Quadruple q, Quadruple subtrahend) {
    long minuendLo, minuendHi;
    int lesserExp;

    final int thisIsGreater = q.compareMagnitudeTo(subtrahend); // ignores signs
    if (thisIsGreater == 0)                             // operands are equal in magnitude
      return q.assignZero(false);

    // Swap minuend and subtrahend, if minuend is less in magnitude than subtrahend
    // so that q.mantHi, q.mantLo and lesserExp contain respectively mantissa and exponent
    // of the subtrahend (the lesser of the operands),
    // and minuendHi, minuendLo and q.exponent contain ones of the minuend (the greater one)
    if (thisIsGreater > 0) {
      minuendLo = q.mantLo; minuendHi = q.mantHi;       // mantissa of the greater
      q.mantHi = subtrahend.mantHi; q.mantLo = subtrahend.mantLo; // mantissa of the lesser to be shifted rightwards
      lesserExp = subtrahend.exponent;
      q.negative = false;                               // minuend is greater than subtrahend
    } else {                                            // Subtrahend is greater in magnitude
      minuendLo = subtrahend.mantLo; minuendHi = subtrahend.mantHi; // mantissa of the greater
      lesserExp = q.exponent;
      q.exponent = subtrahend.exponent;                 // may remain unchanged
      q.negative = true;                                // minuend is less than subtrahend
    }

    if (q.exponent != 0 && lesserExp != 0)              // Both are normal
      return subtractNormals(q, minuendLo, minuendHi, lesserExp);

    if ((q.exponent | lesserExp) == 0)                  // both are subnormal
      return subtractSubnormals(q, minuendLo, minuendHi);

    return subtractSubnormalFromNormal(q, minuendLo, minuendHi); // the lesser is subnormal
  } // private static Quadruple subtractUnsigned(Quadruple q, Quadruple subtrahend) {

  /**
   * Subtracts a normal value, whose mantissa is contained by
   * {@code q} and exponent is passed in as the {@code lesserExp} parameter, from another
   * normal value, whose mantissa is contained in {@code minuendLo} and {@code minuendLo}
   * parameters and exponent is in the {@code exponent} field of {@code q}.
   * @param q the instance to operate on
   * @param minuendLo the lower 64 bits of the minuend
   * @param minuendHi the higher 64 bits of the minuend
   * @param lesserExp  the exponent of the subtrahend
   * @return  {@code q} with a new value that equals the difference
   * <br>Covered
   */
  private static Quadruple subtractNormals(Quadruple q, long minuendLo, long minuendHi, int lesserExp) {
    final int shift = q.exponent - lesserExp;         // The distance to shift the mantissa of the subtrahend
    if (Integer.compareUnsigned(shift, 130) > 0)  {   // The subtrahend is too small to affect the result
      q.mantHi = minuendHi; q.mantLo = minuendLo;
      return q;
    }

    if (shift == 130)  // the result differs from the minuend in the only case when minuend is 2^n (1.00..00 * 2^n)
      return subtract_1e_130(q, minuendLo, minuendHi);  // and subtrahend is greater than 2^(n-130).

    if (shift == 129)
      return subtract_1e_129(q, minuendLo, minuendHi);  // subtracts LSB if subtrahend > LSB

    if (shift != 0) // 0 < shift < 129, different exponents
      return subtractDifferentExp(q, minuendLo, minuendHi, shift);

    // same exponent
    return subtractSameExp(q, minuendLo, minuendHi);
  } // private static Quadruple subtractNormals(Quadruple q, long minuendLo, long minuendHi, int lesserExp) {

  /** Subtracts a value whose exponent is lower than the exponent of the minuend by 130.
   * The only case when the subtrahend affects the result is
   * when the minuend is 2^n and the subtrahend is greater than 2^(n-130).
   * The result is 1.FF..FF * 2^(n-1) in this case, otherwise it equals the minuend.
   * The result is assigned to {@code q}.
   * @param q the instance to operate on
   * @param minuendLo the lower 64 bits of the minuend
   * @param minuendHi the higher 64 bits of the minuend
   * @return {@code q}, containing the result
   * <br>Covered
   */
  private static Quadruple subtract_1e_130(Quadruple q, long minuendLo, long minuendHi) {
    if ((q.mantHi | q.mantLo) != 0 && (minuendLo | minuendHi) == 0) { // 0b1_00...00.0000 - 0.01xx, where one of the x's != 0, == 0_11..11.10
      q.mantHi = q.mantLo = -1;
      q.exponent--;
    } else {
      q.mantHi = minuendHi; q.mantLo = minuendLo;
    }
    return q;
  } // private static Quadruple subtract_1e_130(Quadruple q, long minuendLo, long minuendHi) {

  /** Subtracts unity from the LSB of the mantissa of the minuend passed in,
   * if the subtrahend is greater than 1/2 LSB of the minuend.
   * if the minuend == 2^n (1.00..00*2^n), the result is 1.FF..FF * 2^(n-1) in case if the subtrahend &lt;= 3/4 LSB,
   * and 1.FF..FE * 2^(n-1) in case if the subtrahend &gt; 3/4 LSB.
   * Assigns the result to the {@code mantHi, mantLo} fields of {@code q}
   * @param q the instance to operate on
   * @param minuendLo the lower 64 bits of the minuend
   * @param minuendHi the higher 64 bits of the minuend
   * @return {@code q}, containing the result
   * <br>Covered
   */
  private static Quadruple subtract_1e_129(Quadruple q, long minuendLo, long minuendHi) {
    final long subtrahendHi = q.mantHi, subtrahendLo = q.mantLo;

    if ((minuendHi | minuendLo) == 0) {                 // Borrow from the implicit unity is inevitable (1.000 - 0.001 = 0.FFF
        q.mantHi = q.mantLo = -1;                       // Subtrahend is not less then 1/2 LSB, 0b1.00..00 - 0b0.00..00,1 = 0b0.11..11,1 << 1 = 0b1.1111e-1
        if (     ((subtrahendHi & HIGH_BIT) !=0)        // The MSB is 1 and at least one of other bits is 1, e.g. 1.10001... > 1.5e-129
            &&   (((subtrahendHi & ~HIGH_BIT) | subtrahendLo) !=0 ) )  // i.e. subtrahend is greater than 3/4 LSB,
          q.mantLo--;                                   // in this case mantissa = 1.FF...FE
        q.exponent--;                                   // The difference can't become subnormal
      } else {
        q.mantLo = minuendLo; q.mantHi = minuendHi;
        if ((subtrahendHi | subtrahendLo) != 0)         // Subtrahend is greater than 1/2 LSB (at least one bit except the implicit unity is 1)
          if (--q.mantLo == -1) q.mantHi--;             // Can't underflow since it's not 0 here
      }
    return q;
  } // private static Quadruple subtract_1e_129(Quadruple q, long minuendLo, long minuendHi) {

  /** Subtracts a normal value, whose mantissa is contained by {@code q}
   * and exponent is less than exponent of the minuend by the amount
   * passed in the {@code shift} parameter, from another normal value,
   * whose mantissa is contained in {@code minuendLo} and {@code minuendLo} parameters
   * and exponent is contained in the {@code exponent} field of {@code q}
   * @param q the instance to operate on
   * @param minuendLo the lower 64 bits of the mantissa of the minuend
   * @param minuendHi the higher 64 bits of the mantissa of the minuend
   * @param shift the difference between the exponents
   * @return  {@code q} with a new value that equals the difference
   * <br>Covered
   */
  private static Quadruple subtractDifferentExp(Quadruple q, long minuendLo, long minuendHi, int shift) {
    final long shiftedOutBits = shiftMantissaRight(q, shift); // Shift the subtrahend's mantissa rightwards to align by bits' values
    setUnity(q, shift);                                 // The implicit highest unity of the subtrahend
    long borrow =
      Long.compareUnsigned(shiftedOutBits, HIGH_BIT) > 0? 1 : 0; // more than 1/2 of LSB
    borrow = subtrMant(q, minuendHi, minuendLo, borrow); // has borrow propagated to the implicit unity?

    if (borrow != 0) {                                  // yes, needs normalization
      if (shift == 1)
        normalizeShiftedByOneBit(q, shiftedOutBits);    // shiftedOutBits may be MIN_VALUE or 0
      else
        normalizeShiftedByAFewBits(q, shiftedOutBits);  // shift > 1, highest bit of mantHi is always 1. shift can't be o here
    } else if ((q.mantHi | q.mantLo) == 0              // 1.0 - 2^129 = 1.FFFF_... * 2^-1:
        && (shiftedOutBits == HIGH_BIT || shiftedOutBits > 0x4000_0000_0000_0000L)) { // 1/4 LSB < subtrahend's rest <= 1/2 LSB
      q.exponent--; q.mantHi = q.mantLo = 0xFFFF_FFFF_FFFF_FFFFL;
    }
    return q;
  } // private static Quadruple subtractDifferentExp(Quadruple q, long minuendLo, long minuendHi, int shift) {

  /** Normalizes the mantissa after subtraction, in case when subtrahend was shifted right by one bit.
   * There may be zeros in higher bits of the result, so we shift the mantissa left by (leadingZeros + 1) bits
   * and take into account borrow that possibly has to be propagated from the shifted-out bit of the subtrahend.
   * @param q the instance to operate on
   * @param shiftedOutBits the bits that were shifted out (in the leftmost position of the parameter)
   * <br>Covered
   */
  private static void normalizeShiftedByOneBit(Quadruple q, long shiftedOutBits) {
    int lz = numberOfLeadingZeros(q);
    if (lz == 0) {
      shiftMantLeft(q, 1); q.exponent--;                // The implicit unity was zeroed by borrow, exponent was >= 2, now >= 1
      if (shiftedOutBits != 0)                          // Is borrow to be propagated from the shifted-out bit?
        if (--q.mantLo == -1 && --q.mantHi == -1) {     // Borrow from the implicit unity
          if (--q.exponent != 0)                        // has it become subnormal?
            shiftMantLeft(q, 1);                        // no, shift out the implicit unity
        }
    } else {                                            // lz != 0, a few high bits are zeros
      if ((shiftedOutBits != 0)) {                      // Need to take borrow into account
        shiftMantLeft(q, 1); q.exponent--;
        if (--q.mantLo == -1) q.mantHi--;               // Borrow. mantHi can't become -1, since it's shifted and thus >= 2
        lz = numberOfLeadingZeros(q);                   // it has changed, so find the new value
      }
      normalize(q, lz + 1);
    }
  } // private static void normalizeShiftedByOneBit(Quadruple q, long shiftedOutBits) {

  /**
   * Normalizes the mantissa after subtraction, in case when subtrahend was shifted right
   * by more than one bit. The highest bit of mantHi is always 1 ({@code (mantHi & HIGH_BIT) != 0}),
   * for rounding the result, take into account more shifted-out bits, than just the highest of them.
   * @param q the instance to operate on
   * @param shiftedOutBits the bits that were shifted out (in the leftmost position of the parameter)
   * <br>Covered
   */
  private static void normalizeShiftedByAFewBits(Quadruple q, long shiftedOutBits) {
    shiftMantLeft(q, 1); q.exponent--;
    if (shiftedOutBits == HIGH_BIT || shiftedOutBits > 0x4000_0000_0000_0000L) {
      if (--q.mantLo == -1)                             // round down (shifted-out part of subtrahend was .1000.. or > .0100.. )
        q.mantHi--;                                     // mantHi and mantLo can't be 0 at the same, so it won't get underflowed
    } else
      if (shiftedOutBits <= 0xC000_0000_0000_0000L)     // shifted-out part of subtrahend was > .1000, so it's rounded down,
                                                        // but it was <= .1100.., so it shouldn't have been rounded down
        q.mantLo |= 1;                                  // then undo rounding down

  } // private static void normalizeShiftedByAFewBits(Quadruple q, long shiftedOutBits) {

  /**
   * Normalizes the result of subtraction,
   * shifting the mantissa leftwards by {@code shift} bits i case when the result remains normal,
   * or by {@code exponent - 1}, when the result becomes subnormal, and correcting the exponent appropriately.
   * @param q the instance to operate on
   * @param shift the distance to shift the mantissa and the amount to decrease the exponent by
   * <br>Covered
   */
  private static void normalize(Quadruple q, int shift) {
    if (Integer.compareUnsigned(q.exponent, shift) > 0) { // Remains normal
      shiftMantLeft(q, shift);
      q.exponent -= shift;
    } else {                                            // becomes subnormal
      if (q.exponent > 1)
        shiftMantLeft(q, q.exponent - 1);
      q.exponent = 0;
    }
  } // private static void normalize(Quadruple q, int shift) {

  /**
   * Subtracts subtrahend, whose mantissa in the {@code mantHi, mantLo} fields,
   * from the minuend passed in the parameters, when the exponents of the subtrahend and the minuend are equal.
   * @param q the instance to operate on
   * @param minuendLo
   * @param minuendHi
   * @return
   */
  private static Quadruple subtractSameExp(Quadruple q, long minuendLo, long minuendHi) {
    q.mantLo = minuendLo - q.mantLo;
    if (Long.compareUnsigned(minuendLo, q.mantLo) < 0)  // borrow
      minuendHi--;
    q.mantHi = minuendHi - q.mantHi;                    // Borrow impossible since minuend > subtrahend

    // The implicit unity is always 0 after this subtraction (1.xxx - 1.yyy = 0.zzz), so normalization is always needed
    normalize(q, numberOfLeadingZeros(q) + 1);
    return q;
  } // private static Quadruple subtractSameExp(Quadruple q, long minuendLo, long minuendHi) {

  /**
   * Subtracts a subnormal value, whose mantissa is contained by {@code q},
   * from a normal value, whose mantissa is contained in {@code minuendLo} and {@code minuendLo} parameters
   * and exponent is contained in the {@code exponent} field of {@code q}
   * @param q the instance to operate on
   * @param minuendLo the lower 64 bits of the mantissa of the minuend
   * @param minuendHi the higher 64 bits of the mantissa of the minuend
   * @return  {@code q} with a new value that equals the difference
   */
  private static Quadruple subtractSubnormalFromNormal(Quadruple q, long minuendLo, long minuendHi) {
    final int shift = q.exponent - 1;                   // How far should we shift subnormal mantissa
    final int lz = numberOfLeadingZeros(q);

    if (((shift & 0xFFFF_FF00) != 0) || (shift + lz > 129))  {  // Normal is too great or Subnormal is too small to affect the result
      q.mantHi = minuendHi; q.mantLo = minuendLo;
      return q;
    }

    if (shift == 129)                                   // Here lz == 0, the subtrahend is >= 1/4 and < 1/2 of the LSB of the minuend
      return subtractSubnormal_1e_129(q, minuendLo, minuendHi);

    final long shiftedOutBits = shiftMantissaRight(q, shift); // Shift the subtrahend's mantissa rightwards to align by bits' values
    long borrow = Long.compareUnsigned(shiftedOutBits, HIGH_BIT) > 0? 1 : 0; // greater than 1/2 of LSB

    borrow = subtrMant(q, minuendHi, minuendLo, borrow); // has borrow propagated to the implicit unity?
    if (borrow != 0) {                                  // yes, needs normalization
      if (shift == 1)
        normalizeShiftedByOneBit(q, shiftedOutBits);    // shiftedOutBits may be MIN_VALUE or 0
      else if (shift != 0)
        normalizeShiftedByAFewBits(q, shiftedOutBits);  // shift > 1, highest bit of mantHi is always 1
      else q.exponent = 0;                              // exponent was 1, borrow from implicit unity, becomes subnormal
    } else
      if ((q.mantHi | q.mantLo) == 0
        && (shiftedOutBits == HIGH_BIT || shiftedOutBits > 0x4000_0000_0000_0000L) ) { // 1.0 - 2^129 = 1.FFFF_... * 2^-1
        q.exponent--; q.mantHi = q.mantLo = 0xFFFF_FFFF_FFFF_FFFFL;
      }
    return q;
  } // private static Quadruple subtractSubnormalFromNormal(Quadruple q, long minuendLo, long minuendHi) {

  /**
   * Subtracts a subnormal value with the highest bit of the mantissa set, whose mantissa is contained by {@code q},
   * from a normal value with the exponent 130, whose mantissa is contained in {@code minuendLo} and {@code minuendHi} parameters.
   * The subtrahend is at least 1/4 and less than 1/2 of the LSB of the minuend, so the result is the minuend,
   * except the case when the minuend is a power of 2 and the subtrahend is greater than 1/4 of its LSB:
   * then the difference is in the lower binade, where the LSB is a half as much, and it is rounded to the minuend
   * minus a half of its LSB (a subtrahend of exactly 1/4 of the LSB gives a tie, which is rounded up, to the minuend)
   * @param q the instance to operate on
   * @param minuendLo the lower 64 bits of the mantissa of the minuend
   * @param minuendHi the higher 64 bits of the mantissa of the minuend
   * @return  {@code q} with a new value that equals the difference
   */
  private static Quadruple subtractSubnormal_1e_129(Quadruple q, long minuendLo, long minuendHi) {
    final boolean greaterThanQuarter = ((q.mantHi & ~HIGH_BIT) | q.mantLo) != 0;
    if ((minuendHi | minuendLo) == 0 && greaterThanQuarter) {  // 2^n - (2^(n-130), 2^(n-129)) = 1.FFFF_... * 2^(n-1)
      q.exponent--; q.mantHi = q.mantLo = 0xFFFF_FFFF_FFFF_FFFFL;
    } else {
      q.mantHi = minuendHi; q.mantLo = minuendLo;
    }
    return q;
  } // private static Quadruple subtractSubnormal_1e_129(Quadruple q, long minuendLo, long minuendHi) {

  /**
   * Subtracts a subnormal value, whose mantissa is contained by {@code q},
   * from another subnormal value, whose mantissa is contained in {@code minuendLo} and {@code minuendLo} parameters.
   * FYI, exponents of subnormal values are always 0
   * @param q the instance to operate on
   * @param minuendLo the lower 64 bits of the mantissa of the minuend
   * @param minuendHi the higher 64 bits of the mantissa of the minuend
   * @return  {@code q} with a new value that equals the difference
   */
  private static Quadruple subtractSubnormals(Quadruple q, long minuendLo, long minuendHi) {
    q.mantLo = minuendLo - q.mantLo;
    if (Long.compareUnsigned(q.mantLo, minuendLo) > 0)  // borrow
      minuendHi--;
    q.mantHi = minuendHi - q.mantHi;
    return q;
  } // private static Quadruple subtractSubnormals(Quadruple q, long minuendLo, long minuendHi) {

  /**
   * Sets a bit of the mantissa into 1. The position of the bit to be set is defined by the {@code shift} parameter.
   * The bits are implied to be numbered starting from the highest, from 1 to 128,
   * so that {@code setUnity(1)} sets the MSB of the {@code mantHi} field, and {@code setUnity(128)} sets the LSB of {@code mantLo}
   * @param q the instance to operate on
   * @param shift the number of the bit to set, starting from 1, that means the most significant bit of the mantissa
   */
  private static void setUnity(Quadruple q, int shift) {
    if (shift > 64)
      q.mantLo |= 1L << 128 - shift;
    else
      q.mantHi |= 1L << 64 - shift;
  } // private static void setUnity(Quadruple q, int shift) {

  /**
   * Subtracts {@code mantHi} and {@code mantLo} from {@code minuendHi} and {@code minuendLo},
   * taking into account the {@code borrow}.
   * The result is returned in {@code mantHi} and {@code mantLo}
   * @param q the instance to operate on
   * @param minuendHi the higher 64 bits of the minuend
   * @param minuendLo the lower 64 bits of the minuend
   * @param borrow the borrow from the lower (shifted out) bits (additionally subtracts 1 if borrow != 0)
   * @return the borrow from the higher bit (implicit unity). May be 0 or 1
   */
  private static long subtrMant(Quadruple q, long minuendHi, long minuendLo, long borrow) {
    if (borrow != 0 && --minuendLo == -1) {
      q.mantLo = -1 - q.mantLo; // -1 - mantLo == minuendLo - mantLo here
      borrow = 1;
    } else {
      q.mantLo = minuendLo - q.mantLo;
      borrow = Long.compareUnsigned(q.mantLo, minuendLo) > 0? 1: 0;
    }
    if (borrow != 0 && --minuendHi == -1) {
      q.mantHi = -1 - q.mantHi;
      borrow = 1;
    } else {
      q.mantHi = minuendHi - q.mantHi;
      borrow = Long.compareUnsigned(q.mantHi, minuendHi) > 0? 1: 0;
    }
    return borrow;
  } // private static long subtrMant(Quadruple q, long minuendHi, long minuendLo, long borrow) {

}
