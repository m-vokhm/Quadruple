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

import static com.mvohm.quadruple.MantissaOps.makeSubnormal;
import static com.mvohm.quadruple.Quadruple.EXPONENT_BIAS;
import static com.mvohm.quadruple.Quadruple.EXPONENT_OF_INFINITY;
import static com.mvohm.quadruple.Quadruple.EXPONENT_OF_MAX_VALUE;
import static com.mvohm.quadruple.Quadruple.EXP_0D;
import static com.mvohm.quadruple.Quadruple.LOG2_10;
import static com.mvohm.quadruple.Quadruple.MAX_EXP10;
import static com.mvohm.quadruple.Quadruple.MAX_VALUE;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

/**
 * Implementation of the conversions to and from {@code BigDecimal} and IEEE-754 quadruple,
 * and of the conversion of subnormal {@code double} values.
 */
final class Conversions {

  private Conversions() {}

  /** Just for convenience: 0x0000_0000_0000_7FFFL */
  private static final long LOWER_15_BITS     = 0x0000_0000_0000_7FFFL;
  /** Just for convenience: 0x0000_FFFF_FFFF_FFFFL */
  private static final long LOWER_48_BITS     = 0x0000_FFFF_FFFF_FFFFL;

  private static final int  IEEE754_EXPONENT_BIAS         = 16383; // 0x3FFF;
  private static final int  IEEE754_MAX_EXPONENT          = IEEE754_EXPONENT_BIAS;
  private static final int  IEEE754_MIN_NORMAL_EXPONENT   = -16382; // 0xFFFF_C002
  private static final int  IEEE754_MIN_EXPONENT          = IEEE754_MIN_NORMAL_EXPONENT - 112; //

  private static final long IEEE754_MINUS_ZERO_LEAD       = 0x8000_0000_0000_0000L;
  private static final long IEEE754_NAN_LEAD              = 0x7FFF_8000_0000_0000L;
  private static final long IEEE754_MINUS_INFINITY_LEAD   = 0xFFFF_0000_0000_0000L;
  private static final long IEEE754_INFINITY_LEAD         = 0x7FFF_0000_0000_0000L;
  private static final long IEEE754_EXPONENT_MASK         = 0x7FFF_0000_0000_0000L;

  /** Approximate value of log<sub>2</sub>(e) */
  private static final double LOG2_E                      = 1/Math.log(2.0);

  /* */
  private static final MathContext MC_120_HALF_EVEN       = new MathContext(120, RoundingMode.HALF_EVEN);
  /** = new MathContext(100, RoundingMode.HALF_EVEN) */
  private static final MathContext MC_100_HALF_EVEN       = new MathContext(100, RoundingMode.HALF_EVEN);

  private static final MathContext MC_40_HALF_EVEN        = new MathContext(40, RoundingMode.HALF_EVEN);

  /* */
  private static final MathContext MC_20_HALF_EVEN        = new MathContext(20, RoundingMode.HALF_EVEN);

  /** BigDecimal value of 0.5 */
  private static final BigDecimal HALF_OF_ONE             = new BigDecimal("0.5");

  /** BigDecimal value of 2 */
  private static final BigDecimal BD_TWO                  = new BigDecimal("2");

  /** Exact BigDecimal value of 2^63 */
  private static final BigDecimal TWO_RAISED_TO_63        = new BigDecimal( "9223372036854775808"); // 2^63

  /** Exact BigDecimal value of 2^64 */
  private static final BigDecimal TWO_RAISED_TO_64        = new BigDecimal("18446744073709551616"); // 2^64

  /** 2^100_000_000 */
  private static final BigDecimal TWO_RAISED_TO_1E8 = // 2^100_000_000 == BD_TWO.pow(100_000_000, new MathContext(80, RoundingMode.HALF_EVEN)) ==
  //  new BigDecimal("3.6846659369804587632090923909842219150699658122675497084939429616965837768179883E+30102999");
      new BigDecimal("3.6846659369804587632090923909842219150699658122675497084939429616965837768179882661472291330278812763136896778414689207236912875516200052340E+30102999");

  /**
   * Implements {@link Quadruple#assign(BigDecimal)}.
   * @param q the instance to operate on
   * @param value the value to assign
   * @return {@code q} with the new value
   */
  static Quadruple assign(Quadruple q, BigDecimal value) {

    if (value.signum() == 0) return q.assignZero();
    q.negative = value.signum() < 0;
    if ((long)value.precision() - value.scale() - 1 > MAX_EXP10)  // The exponent of the leading digit (may not fit in int):
      return q.assignInfinity(false);                   // the value >= 1e646456994 > MAX_VALUE

    value = value.stripTrailingZeros();                 // Eliminates extra work and thus speeds up in some cases
    if (q.negative) value = value.negate();

    long exp2 = findBinaryExponent(value);              // Binary exponent, unbiased, = floor(log2(value))
    if (!inAcceptableRange(exp2))                       // May the value fit in the range?
      return assignBoundaryValue(q, exp2);              // no, return 0 or Infinity

    final boolean expNegative = exp2 < 0;
    exp2 = Math.abs(exp2);

    BigDecimal mant2 = findBinaryMantissa(value, exp2, expNegative);  // Binary mantissa as BigDecimal

    if (mant2.compareTo(BigDecimal.ONE) < 0) {          // Correct possible logarithm inaccuracy
      mant2 = mant2.multiply(BD_TWO);
      exp2 += expNegative? 1 : -1;
    } else if (mant2.compareTo(BD_TWO) >= 0) {
      mant2 = mant2.divide(BD_TWO);
      exp2 += expNegative? -1 : 1;
    }

    exp2 = assigndMantValue(q, mant2, exp2, expNegative); // assigns the mantissa to mantHi, mantLo. May round up and correct exp2
    exp2 = (expNegative? -exp2 : exp2) + EXPONENT_BIAS; // Make it biased

    if (exp2 <= 0)                                      // subnormal
      exp2 = makeSubnormal(q, exp2);
    q.exponent = (int)exp2;

    if (q.exponent == EXPONENT_OF_INFINITY)                          // if after rounding up, it has grown up to Infinity
      q.mantHi = q.mantLo = 0;

    return q;
  } // static Quadruple assign(Quadruple q, BigDecimal value) {

  /**
   * Implements {@link Quadruple#bigDecimalValue()}.
   * @param q the instance to operate on
   * @return a {@code BigDecimal} holding the value of {@code q}
   */
  static BigDecimal bigDecimalValue(Quadruple q) {
    checkNaNInfinity(q);                                // Throws exception if the value is not convertible
    if (q.isZero()) return BigDecimal.ZERO;

    BigDecimal result = buildBDMantissa(q);             // binary mantissa (in range 1.0 - 1.999..)

    final int exponent = q.unbiasedExponent();          // Binary exponent in normal (unbiased) form
    final boolean expNegative = exponent < 0;
    final BigDecimal powerOf2 = twoRaisedTo(Math.abs(exponent));  // 2^|exp2|

    // Limit precision with some reasonable value, say, 45 digits after the point
    if (expNegative)   result = result.divide(powerOf2, MC_100_HALF_EVEN);     // mantissa * 2^|exp2|
    else               result = result.multiply(powerOf2, MC_100_HALF_EVEN);  // mantissa / 2^|exp2|

    result = result.stripTrailingZeros();
    return q.negative? result.negate() : result;
  } // static BigDecimal bigDecimalValue(Quadruple q) {

  /**
   * Implements {@link Quadruple#toIeee754Longs()}.
   * @param q the instance to operate on
   * @return the 128 bits of the nearest IEEE-754 quadruple value
   */
  static long[] toIeee754Longs(Quadruple q) {
    final long[] result = new long[2];
    if (q.exponent == EXPONENT_OF_INFINITY) {       // NaN or Infinity;
      result[0] = (q.mantHi != 0 || q.mantLo != 0 )? IEEE754_NAN_LEAD :
                                            q.negative ?
                                                IEEE754_MINUS_INFINITY_LEAD :
                                                IEEE754_INFINITY_LEAD;
      return result;
    }

    final int unbiasedExponent = q.unbiasedExponent();
    if (unbiasedExponent > IEEE754_MAX_EXPONENT) {
      result[0] = q.negative ?  IEEE754_MINUS_INFINITY_LEAD :
                              IEEE754_INFINITY_LEAD;
      return result;
    } else if (unbiasedExponent < IEEE754_MIN_EXPONENT - 1) {  // less than a half of the min subnormal: 0
      if (q.negative)
        result[0] = IEEE754_MINUS_ZERO_LEAD;
      return result;
    } else if (unbiasedExponent >= IEEE754_MIN_NORMAL_EXPONENT) {
      return makeNormal_IEEELongs(q, result);
    } else {
      return makeSubnormal_IEEELongs(q, result);
    }
  } // static long[] toIeee754Longs(Quadruple q) {

  /**
   * Implements {@link Quadruple#assignIeee754(long[])}.
   * @param q the instance to operate on
   * @param value the value to assign
   * @return {@code q} with the new value
   */
  static Quadruple assignIeee754(Quadruple q, long[] value) {
    if (value.length != 2)
      throw new IllegalArgumentException("the length of the input array must be 2, not " + value.length);

    q.negative = value[0] < 0;
    final int ieeeExponent = (int)((value[0] & IEEE754_EXPONENT_MASK) >>> 48);

    if (ieeeExponent == LOWER_15_BITS) {                                  // NaN or Infinity
      if (((value[0] & LOWER_48_BITS) | value[1]) != 0)                   // Significand is not 0: NaN
        return q.assignNaN();
      return q.assignInfinity(false);
    }

    if (ieeeExponent == 0) {                        // 0 or subnormal
      if (((value[0] & LOWER_48_BITS) | value[1]) == 0)                   // Significand is 0: 0 or -0
        return q.assignZero(false);
    }

    q.mantHi = value[0] & LOWER_48_BITS; q.mantLo = value[1];
    final int expDiff = EXPONENT_BIAS - IEEE754_EXPONENT_BIAS;
    if (ieeeExponent == 0) {                                              // Subnormal
      int shift = Long.numberOfLeadingZeros(q.mantHi) + 1;
      if (shift < 64) {                                                   // There are significant bits in the high word
        q.mantHi = q.mantHi << shift | q.mantLo >>> (64 - shift);
        q.mantLo <<= shift;
        q.exponent = expDiff + 17 - shift;
      } else if (shift == 64) {
        q.mantHi = q.mantLo;
        q.mantLo = 0;
        q.exponent = expDiff  + 17 - shift;
      } else {
        shift = Long.numberOfLeadingZeros(q.mantLo) + 1;
        q.mantHi = shift == 64? 0: q.mantLo << shift;                     // shift == 64 means it's smallest subnormal
        q.mantLo = 0;
        q.exponent = expDiff  + 17 - shift - 64;
      }
    } else {                                                              // normal
      q.mantHi = q.mantHi << 16 | q.mantLo >>> (48);
      q.mantLo <<= 16;
      q.exponent = ieeeExponent + expDiff;
    }
    return q;
  } // static Quadruple assignIeee754(Quadruple q, long[] value) {

  // Used by assign(double)

  /** Gets a subnormal double value as long (as {@code Double#doubleToLongBits(double)} returns,
   * but without sign bit) and sets the {@code exponent and mantHi} fields of {@code q} so that
   * the resulting value is equal to the original double value. {@code mantLo} field is expected to be cleared already.
   * @param q the instance to operate on
   * @param  doubleAsLong the original subnormal double value as long, with cleared sign bit
   * @return {@code q}, with exponent and mantHi set appropriately
   */
  static Quadruple makeQuadOfSubnormDoubleAsLong(Quadruple q, long doubleAsLong) {
    final int numOfZeros = Long.numberOfLeadingZeros(doubleAsLong); // sign is cleared, exponent is 0 -- so it's the number of zeros to the left of the most significant bit
    q.exponent = EXPONENT_BIAS - EXP_0D - (numOfZeros - 12);         // bias - position of MSB relative to implied high bit in normal double
    q.mantHi = numOfZeros < 63?                                   // msb to the normal position (to the left from the highest bit);
        doubleAsLong << numOfZeros + 1 :                          // for Double.MIN_VALUE (numOfZeros == 63) d << 64 would do nothing,
        0;                                                        // and its mantissa is 0 (only the implicit unity)
    return q;
  } // static Quadruple makeQuadOfSubnormDoubleAsLong(Quadruple q, long doubleAsLong) {

  // Used by assign(BigDecimal) and bigDecimalValue()

  /**
   * Calculates a value of the unbiased binary exponent of the given value ({@code floor(log2(value))})
   * and returns it as a {@code long}. Due to rounding errors, the result may differ from the true exponent value
   * by +/-1.
   * @param value the value whose exponent we need to find
   * @return unbiased binary exponent of the given value
   */
  private static long findBinaryExponent(BigDecimal value) {
    final int exp10 = value.precision() - value.scale() - 1;             // floor(log10(value))
    final double mant10d = value.divide( raise10toPower(exp10), MC_20_HALF_EVEN).doubleValue(); // Decimal mantissa, in range [1.0, 10.0)
    return (long) Math.floor( exp10 * LOG2_10 + log2(mant10d) );   // Binary exponent = floor(log2(value))
  } // private static long findBinaryExponent(BigDecimal value) {

  /**
   * Raises {@code BigDecimal} value of {@code 10.0} to power exp10
   * @param exp10 the power to raise to
   * @return {@code BigDecimal} value of 10.0<sup>exp10}</sup>
   */
  private static BigDecimal raise10toPower(int exp10) {
    return BigDecimal.ONE.scaleByPowerOfTen(exp10);
  } // private static BigDecimal raise10toPower(int exp10) {

  /**
   * Calculates log<sub>2</sub> of the given x
   * @param x argument that can't be 0
   * @return the value of log<sub>2</sub>(x)
   */
  private static double log2(double x) {
    // x can't be 0
    return LOG2_E * Math.log(x);
  } // static double log2(double x) {

  /**
   * Preliminary checks whether a value with the given binary exponent may belong
   * to the range that is acceptable for {@code Quadruple}. For this purpose,
   * the exponent value exceeding the strict limits of the allowed range by +/-1 is considered
   * permissible, since it may get adjusted later.
   * @param unbiasedExp the unbiased binary exponent of the value
   * @return {@code true} if the exponent, being converted to biased form, falls within the range
   * <span class="nowrap">{@code -129 < exp < EXPONENT_OF_MAX_VALUE + 1},</span> {@code false} otherwise
   */
  private static boolean inAcceptableRange(long unbiasedExp) {
    final long exponent = unbiasedExp + EXPONENT_BIAS;           // exp2 unbiased - bias it
    if ((exponent   < -129) || (exponent > EXPONENT_OF_MAX_VALUE + 1))
      return false;
    return true;
  } // private static boolean inAcceptableRange(long unbiasedExp) {

  /**
   * For values of the unbiased binary exponent, corresponding to Quadruple values that would exceed
   * the acceptable range, assigns to {@code q} corresponding boundary values -- {@code 0} or {@code Infinity) -- without affecting the sign.
   * @param q the instance to operate on
   * @param unbiasedExp
   * @return {@code q} of Quadruple with the value of: 0 or -0 if the exponent value is less than -129,
   * Infinity or -Infinity, if the exponent is greater than EXPONENT_OF_MAX_VALUE + 1, and unchanged value in other cases
   * @param unbiasedExp the unbiased binary exponent of the value
   * @see #inAcceptableRange(long)
   */
  private static Quadruple assignBoundaryValue(Quadruple q, long unbiasedExp) {
    final long exponent = unbiasedExp + EXPONENT_BIAS;           // exp2 unbiased - bias it
    if (exponent   < -129)
      return q.assignZero(false);
    if (exponent > EXPONENT_OF_MAX_VALUE + 1)
      return q.assignInfinity(false);
    return q;
  } // private static Quadruple assignBoundaryValue(Quadruple q, long unbiasedExp) {

  /**
   * Finds the binary mantissa of the given value: <br>
   * {@code mant = value / 2^exp2} for non-negative values of exp2,}<br>
   * {@code mant = value * 2^exp2} for negative values of exp2.}<br>
   * If {@code exp2} is found correctly, result falls in the range [1.0, 2.0)
   * @param value a value whose mantissa is to be found (non-negative)
   * @param exp2 the magnitude (absolute value) of the unbiased binary exponent of the value
   * @param negExp a flag signifying that the real exponent is negative (i.e. the value < 1.0)
   * @return the binary mantissa of the value
   */
  private static BigDecimal findBinaryMantissa(BigDecimal value, long exp2, boolean negExp) {
    final BigDecimal pow2 = twoRaisedTo(exp2);                      // power of 2
    return (negExp)?  value.multiply(pow2, MC_120_HALF_EVEN) :  // binary mantissa
                      value.divide(pow2, MC_120_HALF_EVEN);
  } // private static BigDecimal findBinaryMantissa(BigDecimal value, long exp2, boolean negExp) {

  /**
   * Raises {@code BigDecimal} value {@code 2.0} to the given power and returns the result
   * @param exp2 the power to raise to
   * @return {@code BigDecimal} value of {@code 2^exp2}
   */
  private static BigDecimal twoRaisedTo(long exp2) {
    final int _1e8 = 100_000_000;             // We can't raise a BigDecimal to a power >= 1_000_000_000 directly
    return exp2 <= _1e8?
        BD_TWO.pow((int)exp2, MC_120_HALF_EVEN) :
        TWO_RAISED_TO_1E8.pow((int)(exp2 / _1e8), MC_120_HALF_EVEN )
                       .multiply(BD_TWO.pow((int)(exp2 % _1e8), MC_120_HALF_EVEN), MC_120_HALF_EVEN);
  } // private static BigDecimal twoRaisedTo(long exp2) {

  /** Assigns the value of the binary mantissa to the fields mantHi, mantLo of {@code q}.
   * if the remainder that is to be lopped-off is >= 0.5 * 2^-128 and the value is not subnormal,
   * the mantissa gets incremented and the exponent may be adjusted in the case of overflow.
   * @param q the instance to operate on
   * @param mant2 the binary mantissa of the value
   * @param exp2 the magnitude (absolute value) of the binary exponent of the value
   * @param negExp a flag signifying that original exponent was negative (to distinguish subnormal values)
   * @return the value of exp2 (may have been adjusted in case of rounding-up)
   */
  private static long assigndMantValue(Quadruple q, BigDecimal mant2, long exp2, boolean negExp) {
    BigDecimal fractPart = mant2.subtract(BigDecimal.ONE).multiply(TWO_RAISED_TO_64); // fract. part * 2^64
    q.mantHi = fractPart.longValue();                                          // Higher 64 bits of mantissa

    fractPart = fractPart.subtract(new BigDecimal(Long.toUnsignedString(q.mantHi))).multiply(TWO_RAISED_TO_64); // lower 64 bits
    q.mantLo = fractPart.longValue();

    // 20.09.22 18:14:37 1 + 2^-129 * (n + 0.499...) will round up
    fractPart = fractPart.subtract(new BigDecimal(Long.toUnsignedString(q.mantLo)), MC_40_HALF_EVEN); // Fraction left after multiplying by 2^128

    // For subnormal values, negExp == true and exp2 >= Integer.MAX_VALUE
    // Don't round them up, makeSubnormal will do it --
    // unless the fractPart >= 1. fractPart may get rounded up to 1.0 for some subnormal values, since the value of mant2 may occur
    // 1.99999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999999
    // in the cases where it should be 2.0, due to the imprecision of twoRaisedTo()
    if (    (!negExp || exp2 < Integer.MAX_VALUE)     // Not a subnormal
         || fractPart.compareTo(BigDecimal.ONE) >= 0  // Or fractPart >= 1.0 (as a result of rounding of 0.9999999999...
       ) {
      if (fractPart.compareTo(HALF_OF_ONE) >= 0)
        if (++q.mantLo == 0 && ++q.mantHi == 0)       //  Rounding up
        exp2 += negExp? -1 : 1;                       // Overflow, adjust exponent
    }
    return exp2;
  } // private static long assigndMantValue(Quadruple q, BigDecimal mant2, long exp2, boolean negExp) {

  // Used by bigDecimalValue() and the IEEE-754 conversions

  /**
   * Builds a {@code BigDecimal} containing the value of the mantissa
   * (in the range 1.0 -- 1.9999... for normal values or less for subnormal values)
   * @param q the instance to operate on
   * @return a {@code BigDecimal} containing the value of the mantissa
   */
  private static BigDecimal buildBDMantissa(Quadruple q) {
    BigDecimal mant = new BigDecimal(Long.toUnsignedString(q.mantLo));
    mant = mant.divide(TWO_RAISED_TO_64).add(new BigDecimal(Long.toUnsignedString(q.mantHi)));

    if (q.exponent == 0) // subnormal
      mant = mant.divide(TWO_RAISED_TO_63);                        // No Implied "1.", just divide by 2^63
    else
      mant = BigDecimal.ONE.add(mant.divide(TWO_RAISED_TO_64));    // + Implied "1.", and now we have the mantissa
    return mant;
  } // private static BigDecimal buildBDMantissa(Quadruple q) {

  /**
   * Throws a {@code NumberFormatException} with an appropriate message
   * if we attempt to get a {@code BigDecimal} value of {@code NaN} or {@code Infinity}
   * @param q the instance to operate on
   */
  private static void checkNaNInfinity(Quadruple q) {
    if (q.exponent == EXPONENT_OF_INFINITY) {
      throw new NumberFormatException("Can't convert "
                  + (((q.mantHi | q.mantLo) != 0)? "NaN" :
                       q.negative? "NEGATIVE_INFINITY" : "POSITIVE_INFINITY")
                  + " to BigDecimal");
    }
  } // private static void checkNaNInfinity(Quadruple q) {

  /**
   * Converts the value of {@code this} instance to the value of the nearest IEEE-754
   * quadruple-precision number, represented as an array of two {@code long}s,
   * containing the 128 bits of the IEEE-754 quadruple, in the big-endian order,
   * for the case when the value of {@code q} falls in the range of normal IEEE-754 quadruple values.
   * @param q the instance to operate on
   * @param result -- the array of 2 longs that is to be filled with the 128 bits of the resulting IEEE-754 quadruple
   * @return the same input array filled with the bits of the resulting IEEE-754 quadruple
   */
  private static long[] makeNormal_IEEELongs(Quadruple q, long[] result) {
    int unbiasedExponent = q.unbiasedExponent();
    final long carry = (q.mantLo >>> 15) & 1L;            // The shifted-out bit
    long ieeeMantLo = (q.mantLo >>> 16) | (q.mantHi << 48); // Low-order 64 bits of the mantissa of IEEE-754 Quadruple
    long ieeeMantHi = q.mantHi >>> 16;                    // High-order 48 bits

    ieeeMantLo += carry;
    if (carry != 0 && ieeeMantLo == 0) {                  // Propagate carry
      if (++ieeeMantHi == 0x0001_0000_0000_0000L) {       // Mantissa overflow, need to adjust exponent
        unbiasedExponent++;
        ieeeMantHi  &= 0xFFFF_FFFF_FFFFL;                 // Clear this bit
      }
    }

    if (unbiasedExponent > IEEE754_MAX_EXPONENT) {        // Overflow, return infinity
      result[0] = q.negative ?  IEEE754_MINUS_INFINITY_LEAD :
                              IEEE754_INFINITY_LEAD;
      return result;
    }

    // Mantissa:
    result[1] = ieeeMantLo;
    result[0] = ieeeMantHi;
    // Exponent:
    final long biasedExponent = unbiasedExponent + IEEE754_EXPONENT_BIAS;
    result[0] |= biasedExponent << 48;                    // To high-order 16 bits (the highest remains 0)
    // Sign:
    if (q.negative)
      result[0] |= IEEE754_MINUS_ZERO_LEAD;               // sign bit

    return result;
  } // private static long[] makeNormal_IEEELongs(Quadruple q, long[] result) {

  /**
   * Converts the value of {@code this} instance to the value of the nearest IEEE-754
   * quadruple-precision number, represented as an array of two {@code long}s,
   * containing the 128 bits of the IEEE-754 quadruple, in the big-endian order,
   * for the case when the value of {@code q} falls in the range of subnormal IEEE-754 quadruple values.
   * @param q the instance to operate on
   * @param result -- the array of 2 longs that is to be filled with the 128 bits of the resulting IEEE-754 quadruple
   * @return the same input array filled with the bits of the resulting IEEE-754 quadruple
   */
  private static long[] makeSubnormal_IEEELongs(Quadruple q, long[] result) {
    final int unbiasedExponent = q.unbiasedExponent();
    long ieeeMantLo = (q.mantLo >>> 16) | (q.mantHi << 48); // Low-order 64 bits of the mantissa of IEEE-754 Quadruple
    // High-order 48 bits + implicit lead bit which is getting explicit for subnormals:
    long ieeeMantHi = (q.mantHi >>> 16) | 0x0001_0000_0000_0000L;

    final int shift =  IEEE754_MIN_NORMAL_EXPONENT - unbiasedExponent;
    final long shiftedOutBit = shift > 64?  (ieeeMantHi >>> (shift - 65)) & 1L:
                                            (ieeeMantLo >>> (shift - 1)) & 1L;
    if (shift >= 64) {
      ieeeMantLo = ieeeMantHi >>> (shift - 64);
      ieeeMantHi = 0;
    } else {
      ieeeMantLo = (ieeeMantLo >>> shift) | (ieeeMantHi << 64 - shift);
      ieeeMantHi = ieeeMantHi >>> shift;
    }
    ieeeMantLo += shiftedOutBit;
    if (shiftedOutBit != 0 && ieeeMantLo == 0)
      ieeeMantHi++;                           // If carry propagates to bit 0x0001_000.., it becomes the exponent, and that's all right
                                              // A subnormal becomes min normal
    result[1] = ieeeMantLo;
    result[0] = ieeeMantHi;                   //
    // Sign:
    if (q.negative)
      result[0] |= IEEE754_MINUS_ZERO_LEAD;           // sign bit

    return result;
  } // private static long[] makeSubnormal_IEEELongs(Quadruple q, long[] result) {


  /**
   * Splits the {@code long} items of the given array into bytes and returns
   * an array of bytes containing the bits of the original longs, in the big-endian order.
   * The most significant bit of {@code longs[0]} becomes the MSB of result[0], etc.
   * @param longs an array of longs to be split
   * @return an array of resulting bytes
   */
  static byte[] splitToBytes(long[] longs) {
    final byte[] bytes = new byte[longs.length * 8];
    for (int i = 0; i < longs.length; i++) {
      long currentLong = longs[i];
      for (int j = 7; j >= 0; j--) {
        bytes[i * 8 + j] = (byte) currentLong;
        currentLong >>>= 8;
      }
    }
    return bytes;
  } // static byte[] splitToBytes(long[] longs) {

  /**
   * Merges the {@code byte} items of the given array into longs, 8 bytes per each long, and returns
   * an array of longs containing the bits of the original bytes, in the big-endian order.
   * The most significant bit of {@code bytes[0]} becomes the MSB of result[0], etc.
   * @param longs an array of longs to be split
   * @return an array of resulting bytes
   */
  static long[] mergeBytesToLongs(byte[] bytes) {
    final long[] longs = new long[bytes.length / 8];
    for (int i = 0; i < longs.length; i++) {
      for (int j = 0; j < 8; j++) {
        longs[i] = (longs[i] << 8) | (bytes[i * 8 + j]) & 0xFFL;
      }
    }
    return longs;
  } // static long[] mergeBytesToLongs(byte[] bytes) {

}
