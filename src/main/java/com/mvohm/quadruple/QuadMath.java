/*

 Copyright 2026 M.Vokhmentsev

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
import static com.mvohm.quadruple.MantissaOps.normalizeMantissa;
import static com.mvohm.quadruple.Quadruple.EXPONENT_BIAS;
import static com.mvohm.quadruple.Quadruple.EXPONENT_OF_INFINITY;
import static com.mvohm.quadruple.Quadruple.EXPONENT_OF_MAX_VALUE;

/**
 * Mathematical functions of {@link Quadruple} and {@link QuadValue} values, like those of {@link java.lang.Math}.
 * <p>
 * Each function is a static method that has a version for {@code Quadruple} and a version for {@code QuadValue}
 * arguments; it returns a new instance of the same type as its (first) argument, and doesn't change its arguments:
 * <pre>
 *   Quadruple  y = QuadMath.floor(x);    // x is a Quadruple
 *   QuadValue  w = QuadMath.floor(v);    // v is a QuadValue
 * </pre>
 * The special values ({@code NaN}, infinities, {@code -0}) are treated the same way as by the corresponding
 * methods of {@code Math}, unless stated otherwise.
 * <p>
 * The functions that round values to integers, the functions that operate on the binary representation
 * ({@link #ulp(Quadruple) ulp}, {@link #nextUp(Quadruple) nextUp}, {@link #scalb(Quadruple, int) scalb}, etc.),
 * {@link #fma(Quadruple, Quadruple, Quadruple) fma}, {@link #hypot(Quadruple, Quadruple) hypot},
 * {@link #cbrt(Quadruple) cbrt} and the constants are exact or correctly rounded (to the nearest, ties away from zero).
 * The transcendental functions ({@link #exp(Quadruple) exp}, {@link #log(Quadruple) log},
 * {@link #pow(Quadruple, Quadruple) pow}, {@link #sin(Quadruple) sin}, {@link #atan(Quadruple) atan},
 * {@link #sinh(Quadruple) sinh}, etc.)
 * are almost correctly rounded:
 * the result is the nearest {@code Quadruple} value, unless the exact value is closer than {@code 1e-15} ulp
 * to the midpoint between two adjacent values, in which case it may be either of them
 * (for {@code pow} with an integer exponent, exact midpoints are rounded correctly).
 * <p>
 * The trigonometric functions ({@link #sin(Quadruple) sin}, {@link #cos(Quadruple) cos}, {@link #tan(Quadruple) tan})
 * reduce the argument exactly for any {@code |x| < 2^1024}, like {@code Math}, and return NaN for greater ones.
 * Since for {@code |x| >= 2^128} the ulp of {@code x} is greater than {@code pi/4}, their results for such arguments
 * are meaningless; the checked versions ({@link #sinChecked(Quadruple) sinChecked} etc.) throw an
 * {@code ArithmeticException} for them.
 *
 * @author M.Vokhmentsev
 * @see Quadruple
 * @see QuadValue
 */
public final class QuadMath {

  private QuadMath() {}

  /* ***********************************************************************************
   ****** Constants ********************************************************************
   *********************************************************************************** */

  /** The value closest to <i>e</i>, the base of the natural logarithms (2.718281828459045235360287471352662497757) */
  public static final QuadValue E    = new QuadValue(false, 0x8000_0000, 0x5bf0_a8b1_4576_9535L, 0x5fb8_ac40_4e7a_79e4L);

  /** The value closest to <i>π</i> (3.141592653589793238462643383279502884197), the same as {@link QuadValue#PI} */
  public static final QuadValue PI   = QuadValue.PI;

  /** The value closest to the natural logarithm of 2 (0.6931471805599453094172321214581765680755) */
  public static final QuadValue LN2  = new QuadValue(false, 0x7FFF_FFFE, 0x62e4_2fef_a39e_f357L, 0x93c7_6730_07e5_ed5fL);

  /** The value closest to the natural logarithm of 10 (2.302585092994045684017991454684364207601) */
  public static final QuadValue LN10 = new QuadValue(false, 0x8000_0000, 0x26bb_1bbb_5551_582dL, 0xd4ad_ac57_05a6_1452L);

  /* ***********************************************************************************
   ****** Rounding to integers *********************************************************
   *********************************************************************************** */

  /**
   * Returns the largest integer value that is less than or equal to the argument, like {@link Math#floor(double)}.
   * If the argument is an integer, NaN, infinity or zero, the result is the same as the argument;
   * {@code floor(-0.5)} is {@code -1}, {@code floor(0.5)} is {@code 0}.
   * @param x the value to round
   * @return a new instance with the largest integer value that is not greater than {@code x}
   */
  public static Quadruple floor(Quadruple x)    { return toInteger(new Quadruple(x), FLOOR); }

  /**
   * Returns the largest integer value that is less than or equal to the argument,
   * see {@link #floor(Quadruple)}.
   * @param x the value to round
   * @return the largest integer value that is not greater than {@code x}
   */
  public static QuadValue floor(QuadValue x)    { return new QuadValue(toInteger(new Quadruple(x), FLOOR)); }

  /**
   * Returns the smallest integer value that is greater than or equal to the argument, like {@link Math#ceil(double)}.
   * If the argument is an integer, NaN, infinity or zero, the result is the same as the argument;
   * {@code ceil(-0.5)} is {@code -0}, {@code ceil(0.5)} is {@code 1}.
   * @param x the value to round
   * @return a new instance with the smallest integer value that is not less than {@code x}
   */
  public static Quadruple ceil(Quadruple x)     { return toInteger(new Quadruple(x), CEIL); }

  /**
   * Returns the smallest integer value that is greater than or equal to the argument,
   * see {@link #ceil(Quadruple)}.
   * @param x the value to round
   * @return the smallest integer value that is not less than {@code x}
   */
  public static QuadValue ceil(QuadValue x)     { return new QuadValue(toInteger(new Quadruple(x), CEIL)); }

  /**
   * Returns the integer value that is closest to the argument, the even one if the argument is exactly
   * halfway between two integers, like {@link Math#rint(double)}: {@code rint(2.5)} is {@code 2}, {@code rint(3.5)} is {@code 4}.
   * If the argument is an integer, NaN, infinity or zero, the result is the same as the argument;
   * the sign of a zero result is that of the argument ({@code rint(-0.5)} is {@code -0}).
   * @param x the value to round
   * @return a new instance with the integer value closest to {@code x}, ties to even
   * @see #round(Quadruple)
   */
  public static Quadruple rint(Quadruple x)     { return toInteger(new Quadruple(x), RINT); }

  /**
   * Returns the integer value that is closest to the argument, ties to even, see {@link #rint(Quadruple)}.
   * @param x the value to round
   * @return the integer value closest to {@code x}, ties to even
   */
  public static QuadValue rint(QuadValue x)     { return new QuadValue(toInteger(new Quadruple(x), RINT)); }

  /**
   * Returns the integer value that is closest to the argument, the one farther from zero if the argument is exactly
   * halfway between two integers: {@code round(2.5)} is {@code 3}, {@code round(-2.5)} is {@code -3}.
   * This is the way the arithmetic operations of {@code Quadruple} round their results,
   * and the same as {@link java.math.RoundingMode#HALF_UP}.
   * <p>
   * Unlike {@link Math#round(double)}, the method returns a value of the same type as its argument,
   * and rounds the negative ties away from zero, not up ({@code Math.round(-2.5)} is {@code -2}).
   * If the argument is an integer, NaN, infinity or zero, the result is the same as the argument;
   * the sign of a zero result is that of the argument ({@code round(-0.4)} is {@code -0}).
   * @param x the value to round
   * @return a new instance with the integer value closest to {@code x}, ties away from zero
   * @see #rint(Quadruple)
   */
  public static Quadruple round(Quadruple x)    { return toInteger(new Quadruple(x), ROUND); }

  /**
   * Returns the integer value that is closest to the argument, ties away from zero, see {@link #round(Quadruple)}.
   * @param x the value to round
   * @return the integer value closest to {@code x}, ties away from zero
   */
  public static QuadValue round(QuadValue x)    { return new QuadValue(toInteger(new Quadruple(x), ROUND)); }

  /* ***********************************************************************************
   ****** The binary representation ***************************************************
   *********************************************************************************** */

  /**
   * Returns the size of an ulp of the argument, i.e. the positive distance between it and the {@code Quadruple}
   * value next larger in magnitude, like {@link Math#ulp(double)}. For a normal value with the binary exponent
   * {@code e} it is {@code 2^(e - 128)}; for zero and subnormal values it is {@link Quadruple#minValue() MIN_VALUE}.
   * The ulp of NaN is NaN, the ulp of an infinity is positive infinity.
   * @param x the value whose ulp is to be returned
   * @return a new instance with the size of an ulp of the argument
   */
  public static Quadruple ulp(Quadruple x)      { return ulp(new Quadruple(x), x); }

  /**
   * Returns the size of an ulp of the argument, see {@link #ulp(Quadruple)}.
   * @param x the value whose ulp is to be returned
   * @return the size of an ulp of the argument
   */
  public static QuadValue ulp(QuadValue x)      { final Quadruple q = new Quadruple(x); return new QuadValue(ulp(q, q)); }

  /**
   * Returns the value adjacent to the argument in the direction of positive infinity, like {@link Math#nextUp(double)}.
   * For NaN and positive infinity, the result is the same as the argument; for zero of either sign,
   * it's {@link Quadruple#minValue() MIN_VALUE}; for {@code -MIN_VALUE}, it's {@code -0}.
   * @param x the starting value
   * @return a new instance with the value adjacent to {@code x} in the direction of positive infinity
   */
  public static Quadruple nextUp(Quadruple x)   { return nextUpInPlace(new Quadruple(x)); }

  /**
   * Returns the value adjacent to the argument in the direction of positive infinity, see {@link #nextUp(Quadruple)}.
   * @param x the starting value
   * @return the value adjacent to {@code x} in the direction of positive infinity
   */
  public static QuadValue nextUp(QuadValue x)   { return new QuadValue(nextUpInPlace(new Quadruple(x))); }

  /**
   * Returns the value adjacent to the argument in the direction of negative infinity, like {@link Math#nextDown(double)}.
   * For NaN and negative infinity, the result is the same as the argument; for zero of either sign,
   * it's {@code -MIN_VALUE}; for {@code MIN_VALUE}, it's {@code +0}.
   * @param x the starting value
   * @return a new instance with the value adjacent to {@code x} in the direction of negative infinity
   */
  public static Quadruple nextDown(Quadruple x) { return nextDownInPlace(new Quadruple(x)); }

  /**
   * Returns the value adjacent to the argument in the direction of negative infinity, see {@link #nextDown(Quadruple)}.
   * @param x the starting value
   * @return the value adjacent to {@code x} in the direction of negative infinity
   */
  public static QuadValue nextDown(QuadValue x) { return new QuadValue(nextDownInPlace(new Quadruple(x))); }

  /**
   * Returns the value adjacent to {@code start} in the direction of {@code direction},
   * like {@link Math#nextAfter(double, double)}. If either argument is NaN, the result is NaN;
   * if the arguments are equal (including {@code 0} and {@code -0}), the result has the value of {@code direction}.
   * @param start the starting value
   * @param direction the value indicating which of the neighbors of {@code start} is to be returned
   * @return a new instance with the value adjacent to {@code start} in the direction of {@code direction}
   */
  public static Quadruple nextAfter(Quadruple start, Quadruple direction) {
    return nextAfter(new Quadruple(start), start, direction);
  }

  /**
   * Returns the value adjacent to {@code start} in the direction of {@code direction},
   * see {@link #nextAfter(Quadruple, Quadruple)}.
   * @param start the starting value
   * @param direction the value indicating which of the neighbors of {@code start} is to be returned
   * @return the value adjacent to {@code start} in the direction of {@code direction}
   */
  public static QuadValue nextAfter(QuadValue start, QuadValue direction) {
    final Quadruple q = new Quadruple(start);
    return new QuadValue(nextAfter(q, q, new Quadruple(direction)));
  }

  /**
   * Returns the value with the magnitude of the first argument and the sign of the second one,
   * like {@link Math#copySign(double, double)}. The sign of a NaN {@code sign} argument is taken as it is
   * ({@link Quadruple#isNegative()}).
   * @param magnitude the value providing the magnitude of the result
   * @param sign the value providing the sign of the result
   * @return a new instance with the magnitude of {@code magnitude} and the sign of {@code sign}
   */
  public static Quadruple copySign(Quadruple magnitude, Quadruple sign) {
    final Quadruple result = new Quadruple(magnitude);
    result.negative = sign.negative;
    return result;
  }

  /**
   * Returns the value with the magnitude of the first argument and the sign of the second one,
   * see {@link #copySign(Quadruple, Quadruple)}.
   * @param magnitude the value providing the magnitude of the result
   * @param sign the value providing the sign of the result
   * @return the value with the magnitude of {@code magnitude} and the sign of {@code sign}
   */
  public static QuadValue copySign(QuadValue magnitude, QuadValue sign) {
    return magnitude.isNegative() == sign.isNegative() ? magnitude :
      new QuadValue(sign.isNegative(), magnitude.exponent(), magnitude.mantHi(), magnitude.mantLo());
  }

  /**
   * Returns {@code x * 2^scaleFactor}, like {@link Math#scalb(double, int)}.
   * The result is exact if it's a normal value. If it is too large, the result is an infinity of the sign of {@code x};
   * if it is subnormal, it gets rounded to the nearest subnormal value, ties away from zero
   * (as all the operations of {@code Quadruple} round their results), and may become a zero of the sign of {@code x}.
   * NaN, infinities and zeros are returned as they are.
   * @param x the value to be scaled
   * @param scaleFactor the power of two to scale {@code x} by
   * @return a new instance with the value of {@code x * 2^scaleFactor}
   */
  public static Quadruple scalb(Quadruple x, int scaleFactor) { return scalbInPlace(new Quadruple(x), scaleFactor); }

  /**
   * Returns {@code x * 2^scaleFactor}, see {@link #scalb(Quadruple, int)}.
   * @param x the value to be scaled
   * @param scaleFactor the power of two to scale {@code x} by
   * @return the value of {@code x * 2^scaleFactor}
   */
  public static QuadValue scalb(QuadValue x, int scaleFactor) {
    return new QuadValue(scalbInPlace(new Quadruple(x), scaleFactor));
  }

  /**
   * Returns the unbiased binary exponent of the argument, like {@link Math#getExponent(double)}:
   * {@code e} for values in {@code [2^e, 2^(e+1))}, from {@code -2^31 + 2} for {@link Quadruple#minNormal() MIN_NORMAL}
   * to {@code 2^31 - 1} for {@link Quadruple#maxValue() MAX_VALUE}. For zero and subnormal values,
   * it's {@code -2^31 + 1} (the minimum exponent minus one); for NaN and infinities, it's {@code 2^31}
   * (the maximum exponent plus one), which doesn't fit into an {@code int}, so the type of the result is {@code long}.
   * <p>
   * For finite values, the result is the same as that of {@link Quadruple#unbiasedExponent()}, which returns an {@code int}
   * and is cheaper; for NaN and infinities, the latter returns {@code -2^31} ({@code Integer.MIN_VALUE}).
   * @param x the value whose exponent is to be returned
   * @return the unbiased binary exponent of {@code x}
   */
  public static long getExponent(Quadruple x)   { return (x.exponent & 0xFFFF_FFFFL) - EXPONENT_BIAS; }

  /**
   * Returns the unbiased binary exponent of the argument, see {@link #getExponent(Quadruple)}.
   * For finite values, the result is the same as that of {@link QuadValue#unbiasedExponent()}.
   * @param x the value whose exponent is to be returned
   * @return the unbiased binary exponent of {@code x}
   */
  public static long getExponent(QuadValue x)   { return (x.exponent() & 0xFFFF_FFFFL) - EXPONENT_BIAS; }

  /* ***********************************************************************************
   ****** Arithmetic ******************************************************************
   *********************************************************************************** */

  /**
   * Returns the fused multiply-add of the three arguments, {@code a * b + c}, computed as if with unlimited precision
   * and then rounded once to the nearest {@code Quadruple} value, ties away from zero (as all the operations
   * of {@code Quadruple} round their results), like {@link Math#fma(double, double, double)}.
   * <p>
   * Special cases:
   * <ul>
   *   <li>If any argument is NaN, the result is NaN.</li>
   *   <li>If one of the first two arguments is infinite and the other one is zero, the result is NaN.</li>
   *   <li>If the exact product of the first two arguments is infinite (one of them is infinite and the other is
   *   neither zero nor NaN) and the third argument is an infinity of the opposite sign, the result is NaN.</li>
   *   <li>If the exact result is zero, it's {@code -0} only if the product is {@code -0} and {@code c} is {@code -0};
   *   an exact zero resulting from the cancellation of non-zero values is {@code +0}.</li>
   * </ul>
   * @param a the first factor
   * @param b the second factor
   * @param c the value to add to the product
   * @return a new instance with the value of {@code a * b + c}, rounded once
   */
  public static Quadruple fma(Quadruple a, Quadruple b, Quadruple c) {
    return FusedMultiplyAdd.fma(new Quadruple(), a, b, c);
  }

  /**
   * Returns the fused multiply-add of the three arguments, {@code a * b + c}, rounded once,
   * see {@link #fma(Quadruple, Quadruple, Quadruple)}.
   * @param a the first factor
   * @param b the second factor
   * @param c the value to add to the product
   * @return the value of {@code a * b + c}, rounded once
   */
  public static QuadValue fma(QuadValue a, QuadValue b, QuadValue c) {
    return new QuadValue(FusedMultiplyAdd.fma(new Quadruple(), new Quadruple(a), new Quadruple(b), new Quadruple(c)));
  }

  /**
   * Returns {@code sqrt(x^2 + y^2)} without intermediate overflow or underflow, like {@link Math#hypot(double, double)}.
   * The result is correctly rounded: it's the {@code Quadruple} value nearest to the exact value, the one farther
   * from zero if the exact value is halfway between two of them (it's possible, e.g. for {@code hypot(3, 4)}
   * scaled to have 130-bit significands).
   * <p>
   * If either argument is infinite, the result is positive infinity (even if the other one is NaN);
   * otherwise, if either argument is NaN, the result is NaN.
   * @param x a value
   * @param y a value
   * @return a new instance with the value of {@code sqrt(x^2 + y^2)}
   */
  public static Quadruple hypot(Quadruple x, Quadruple y) {
    return Roots.hypot(new Quadruple(), x, y);
  }

  /**
   * Returns {@code sqrt(x^2 + y^2)} without intermediate overflow or underflow, correctly rounded,
   * see {@link #hypot(Quadruple, Quadruple)}.
   * @param x a value
   * @param y a value
   * @return the value of {@code sqrt(x^2 + y^2)}
   */
  public static QuadValue hypot(QuadValue x, QuadValue y) {
    return new QuadValue(Roots.hypot(new Quadruple(), new Quadruple(x), new Quadruple(y)));
  }

  /**
   * Returns the cube root of the argument, like {@link Math#cbrt(double)}: {@code cbrt(-x) == -cbrt(x)}.
   * The result is correctly rounded (the {@code Quadruple} value nearest to the exact cube root);
   * the cube roots of exact cubes are exact.
   * NaN, infinities and zeros are returned as they are.
   * @param x a value
   * @return a new instance with the cube root of {@code x}
   */
  public static Quadruple cbrt(Quadruple x) {
    return Roots.cbrt(new Quadruple(), x);
  }

  /**
   * Returns the cube root of the argument, correctly rounded, see {@link #cbrt(Quadruple)}.
   * @param x a value
   * @return the cube root of {@code x}
   */
  public static QuadValue cbrt(QuadValue x) {
    return new QuadValue(Roots.cbrt(new Quadruple(), new Quadruple(x)));
  }

  /* ***********************************************************************************
   ****** Exponential functions *******************************************************
   *********************************************************************************** */

  /**
   * Returns <i>e</i> raised to the power of the argument, like {@link Math#exp(double)}.
   * The result is almost correctly rounded: it's the {@code Quadruple} value nearest to the exact value, unless the latter
   * is closer than {@code 1e-15} ulp to the midpoint between two adjacent values, in which case it may be either of them
   * (i.e., the error is less than {@code 0.5 + 1e-15} ulp).
   * <p>
   * {@code exp(NaN)} is NaN, {@code exp(Infinity)} is {@code Infinity}, {@code exp(-Infinity)} is {@code +0},
   * {@code exp(±0)} is 1. The result overflows to infinity for {@code x > ~1.4885e9}, and is subnormal or zero
   * for {@code x < ~-1.4885e9}.
   * @param x the exponent to raise <i>e</i> to
   * @return a new instance with the value of <i>e</i><sup>{@code x}</sup>
   */
  public static Quadruple exp(Quadruple x) {
    return Exponentials.exp(new Quadruple(), x);
  }

  /**
   * Returns <i>e</i> raised to the power of the argument, almost correctly rounded, see {@link #exp(Quadruple)}.
   * @param x the exponent to raise <i>e</i> to
   * @return the value of <i>e</i><sup>{@code x}</sup>
   */
  public static QuadValue exp(QuadValue x) {
    return new QuadValue(Exponentials.exp(new Quadruple(), new Quadruple(x)));
  }

  /**
   * Returns <i>e</i><sup>{@code x}</sup>{@code  - 1}, like {@link Math#expm1(double)}; for small {@code x},
   * it's much more accurate than {@code exp(x) - 1}. The result is almost correctly rounded, the same way as that
   * of {@link #exp(Quadruple)}: the error is less than {@code 0.5 + 1e-15} ulp.
   * <p>
   * {@code expm1(NaN)} is NaN, {@code expm1(Infinity)} is {@code Infinity}, {@code expm1(-Infinity)} is {@code -1},
   * {@code expm1(±0)} is {@code ±0}.
   * @param x the exponent to raise <i>e</i> to
   * @return a new instance with the value of <i>e</i><sup>{@code x}</sup>{@code  - 1}
   */
  public static Quadruple expm1(Quadruple x) {
    return Exponentials.expm1(new Quadruple(), x);
  }

  /**
   * Returns <i>e</i><sup>{@code x}</sup>{@code  - 1}, almost correctly rounded, see {@link #expm1(Quadruple)}.
   * @param x the exponent to raise <i>e</i> to
   * @return the value of <i>e</i><sup>{@code x}</sup>{@code  - 1}
   */
  public static QuadValue expm1(QuadValue x) {
    return new QuadValue(Exponentials.expm1(new Quadruple(), new Quadruple(x)));
  }

  /* ***********************************************************************************
   ****** Logarithmic functions *******************************************************
   *********************************************************************************** */

  /**
   * Returns the natural logarithm of {@code x}, like {@link Math#log(double)}.
   * The result is almost correctly rounded, the same way as that of {@link #exp(Quadruple)}:
   * the error is less than {@code 0.5 + 1e-15} ulp.
   * <p>
   * If {@code x} is NaN or less than zero, the result is NaN; {@code log(Infinity)} is {@code Infinity};
   * {@code log(±0)} is {@code -Infinity}; {@code log(1)} is {@code +0}.
   * @param x a value
   * @return a new instance with the natural logarithm of {@code x}
   */
  public static Quadruple log(Quadruple x) {
    return Logarithms.log(new Quadruple(), x, Logarithms.NATURAL);
  }

  /**
   * Returns the natural logarithm of {@code x}, almost correctly rounded, see {@link #log(Quadruple)}.
   * @param x a value
   * @return the natural logarithm of {@code x}
   */
  public static QuadValue log(QuadValue x) {
    return new QuadValue(Logarithms.log(new Quadruple(), new Quadruple(x), Logarithms.NATURAL));
  }

  /**
   * Returns the binary logarithm of {@code x}.
   * The result is almost correctly rounded, the same way as that of {@link #exp(Quadruple)}:
   * the error is less than {@code 0.5 + 1e-15} ulp.
   * The logarithms of the exact powers of two, {@code 2^n}, are exactly {@code n}.
   * <p>
   * If {@code x} is NaN or less than zero, the result is NaN; {@code log2(Infinity)} is {@code Infinity};
   * {@code log2(±0)} is {@code -Infinity}.
   * @param x a value
   * @return a new instance with the binary logarithm of {@code x}
   */
  public static Quadruple log2(Quadruple x) {
    return Logarithms.log(new Quadruple(), x, Logarithms.BINARY);
  }

  /**
   * Returns the binary logarithm of {@code x}, almost correctly rounded, see {@link #log2(Quadruple)}.
   * @param x a value
   * @return the binary logarithm of {@code x}
   */
  public static QuadValue log2(QuadValue x) {
    return new QuadValue(Logarithms.log(new Quadruple(), new Quadruple(x), Logarithms.BINARY));
  }

  /**
   * Returns the decimal logarithm of {@code x}, like {@link Math#log10(double)}.
   * The result is almost correctly rounded, the same way as that of {@link #exp(Quadruple)}:
   * the error is less than {@code 0.5 + 1e-15} ulp.
   * The logarithms of the powers of ten that are exactly representable, {@code 10^n}, are exactly {@code n}.
   * <p>
   * If {@code x} is NaN or less than zero, the result is NaN; {@code log10(Infinity)} is {@code Infinity};
   * {@code log10(±0)} is {@code -Infinity}.
   * @param x a value
   * @return a new instance with the decimal logarithm of {@code x}
   */
  public static Quadruple log10(Quadruple x) {
    return Logarithms.log(new Quadruple(), x, Logarithms.DECIMAL);
  }

  /**
   * Returns the decimal logarithm of {@code x}, almost correctly rounded, see {@link #log10(Quadruple)}.
   * @param x a value
   * @return the decimal logarithm of {@code x}
   */
  public static QuadValue log10(QuadValue x) {
    return new QuadValue(Logarithms.log(new Quadruple(), new Quadruple(x), Logarithms.DECIMAL));
  }

  /**
   * Returns the natural logarithm of {@code 1 + x}, like {@link Math#log1p(double)}; for small {@code x},
   * it's much more accurate than {@code log(1 + x)}.
   * The result is almost correctly rounded, the same way as that of {@link #exp(Quadruple)}:
   * the error is less than {@code 0.5 + 1e-15} ulp.
   * <p>
   * If {@code x} is NaN or less than {@code -1}, the result is NaN; {@code log1p(-1)} is {@code -Infinity};
   * {@code log1p(Infinity)} is {@code Infinity}; {@code log1p(±0)} is {@code ±0}.
   * @param x a value
   * @return a new instance with the natural logarithm of {@code 1 + x}
   */
  public static Quadruple log1p(Quadruple x) {
    return Logarithms.log1p(new Quadruple(), x);
  }

  /**
   * Returns the natural logarithm of {@code 1 + x}, almost correctly rounded, see {@link #log1p(Quadruple)}.
   * @param x a value
   * @return the natural logarithm of {@code 1 + x}
   */
  public static QuadValue log1p(QuadValue x) {
    return new QuadValue(Logarithms.log1p(new Quadruple(), new Quadruple(x)));
  }

  /* ***********************************************************************************
   ****** Powers **********************************************************************
   *********************************************************************************** */

  /**
   * Returns {@code x} raised to the power of {@code y}, like {@link Math#pow(double, double)}.
   * <p>
   * The result is almost correctly rounded: the error is less than {@code 0.5 + 1e-15} ulp, see the class description.
   * For integer {@code y}, it is correctly rounded if the exact value of {@code x^y} is representable or is halfway between
   * two adjacent representable values (it's possible, e.g. for {@code x^2}, when the significand of {@code x}
   * has no more than 65 significant bits): such values are found exactly, rounded half away from zero.
   * <p>
   * The special cases are the same as those of {@link Math#pow(double, double)}:
   * <ul>
   *   <li>if {@code y} is {@code ±0}, the result is 1, even if {@code x} is NaN;</li>
   *   <li>otherwise, if either argument is NaN, the result is NaN (including {@code pow(1, NaN)});</li>
   *   <li>if {@code y} is infinite: if {@code |x| > 1}, the result is {@code Infinity} for {@code y = Infinity}
   *       and {@code +0} for {@code y = -Infinity}; if {@code |x| < 1}, vice versa; if {@code |x| == 1}, the result is NaN;</li>
   *   <li>if {@code x} is {@code ±0} or infinite, the result is {@code ±0} or infinite, as the limit of {@code x^y},
   *       negative only if {@code x} is negative and {@code y} is an odd integer;</li>
   *   <li>if {@code x} is negative and finite: if {@code y} is an integer, the result is {@code |x|^y}, negated
   *       for odd {@code y}; otherwise it's NaN.</li>
   * </ul>
   * @param x the base
   * @param y the exponent
   * @return a new instance with the value of {@code x^y}
   */
  public static Quadruple pow(Quadruple x, Quadruple y) {
    return Powers.pow(new Quadruple(), x, y);
  }

  /**
   * Returns {@code x} raised to the power of {@code y}, almost correctly rounded, see {@link #pow(Quadruple, Quadruple)}.
   * @param x the base
   * @param y the exponent
   * @return the value of {@code x^y}
   */
  public static QuadValue pow(QuadValue x, QuadValue y) {
    return new QuadValue(Powers.pow(new Quadruple(), new Quadruple(x), new Quadruple(y)));
  }

  /**
   * Returns {@code x} raised to the power of {@code n}; the same as {@code pow(x, new Quadruple(n))},
   * see {@link #pow(Quadruple, Quadruple)}.
   * @param x the base
   * @param n the exponent
   * @return a new instance with the value of {@code x^n}
   */
  public static Quadruple pow(Quadruple x, long n) {
    return Powers.pow(new Quadruple(), x, new Quadruple(n));
  }

  /**
   * Returns {@code x} raised to the power of {@code n}; the same as {@code pow(x, new QuadValue(n))},
   * see {@link #pow(Quadruple, Quadruple)}.
   * @param x the base
   * @param n the exponent
   * @return the value of {@code x^n}
   */
  public static QuadValue pow(QuadValue x, long n) {
    return new QuadValue(Powers.pow(new Quadruple(), new Quadruple(x), new Quadruple(n)));
  }

  /* ***********************************************************************************
   ****** Trigonometric functions *****************************************************
   *********************************************************************************** */

  /**
   * Returns the sine of {@code x}, like {@link Math#sin(double)}; the argument is in radians.
   * <p>
   * The result is almost correctly rounded: the error is less than {@code 0.5 + 1e-15} ulp, see the class description.
   * The argument is reduced exactly for any {@code |x| < 2^1024}, i.e. for any value of {@code double}, the same way
   * as {@code Math} does. For greater {@code |x|}, the result is NaN. Note that already for {@code |x| >= 2^128},
   * the ulp of {@code x} is greater than {@code pi/4}, so that adjacent values of {@code x} give unrelated results;
   * {@link #sinChecked(Quadruple)} throws an exception for such arguments.
   * <p>
   * If {@code x} is NaN or infinite, the result is NaN; {@code sin(±0)} is {@code ±0}.
   * @param x an angle, in radians
   * @return a new instance with the sine of {@code x}
   */
  public static Quadruple sin(Quadruple x) {
    return Trigonometry.compute(new Quadruple(), x, Trigonometry.SIN, false);
  }

  /**
   * Returns the sine of {@code x}, almost correctly rounded, see {@link #sin(Quadruple)}.
   * @param x an angle, in radians
   * @return the sine of {@code x}
   */
  public static QuadValue sin(QuadValue x) {
    return new QuadValue(Trigonometry.compute(new Quadruple(), new Quadruple(x), Trigonometry.SIN, false));
  }

  /**
   * Returns the sine of {@code x}, the same as {@link #sin(Quadruple)}, but throws an {@code ArithmeticException}
   * if {@code |x| >= 2^128}: for such arguments, the ulp of {@code x} is greater than {@code pi/4}, and the result,
   * though defined mathematically for the exact value of {@code x}, is meaningless.
   * @param x an angle, in radians
   * @return a new instance with the sine of {@code x}
   * @throws ArithmeticException if {@code |x| >= 2^128}
   */
  public static Quadruple sinChecked(Quadruple x) {
    return Trigonometry.compute(new Quadruple(), x, Trigonometry.SIN, true);
  }

  /**
   * Returns the sine of {@code x}, the same as {@link #sin(QuadValue)}, but throws an {@code ArithmeticException}
   * if {@code |x| >= 2^128}, see {@link #sinChecked(Quadruple)}.
   * @param x an angle, in radians
   * @return the sine of {@code x}
   * @throws ArithmeticException if {@code |x| >= 2^128}
   */
  public static QuadValue sinChecked(QuadValue x) {
    return new QuadValue(Trigonometry.compute(new Quadruple(), new Quadruple(x), Trigonometry.SIN, true));
  }

  /**
   * Returns the cosine of {@code x}, like {@link Math#cos(double)}; the argument is in radians.
   * <p>
   * The result is almost correctly rounded: the error is less than {@code 0.5 + 1e-15} ulp, see the class description.
   * The argument is reduced exactly for any {@code |x| < 2^1024}, i.e. for any value of {@code double}, the same way
   * as {@code Math} does. For greater {@code |x|}, the result is NaN. Note that already for {@code |x| >= 2^128},
   * the ulp of {@code x} is greater than {@code pi/4}, so that adjacent values of {@code x} give unrelated results;
   * {@link #cosChecked(Quadruple)} throws an exception for such arguments.
   * <p>
   * If {@code x} is NaN or infinite, the result is NaN; {@code cos(±0)} is 1.
   * @param x an angle, in radians
   * @return a new instance with the cosine of {@code x}
   */
  public static Quadruple cos(Quadruple x) {
    return Trigonometry.compute(new Quadruple(), x, Trigonometry.COS, false);
  }

  /**
   * Returns the cosine of {@code x}, almost correctly rounded, see {@link #cos(Quadruple)}.
   * @param x an angle, in radians
   * @return the cosine of {@code x}
   */
  public static QuadValue cos(QuadValue x) {
    return new QuadValue(Trigonometry.compute(new Quadruple(), new Quadruple(x), Trigonometry.COS, false));
  }

  /**
   * Returns the cosine of {@code x}, the same as {@link #cos(Quadruple)}, but throws an {@code ArithmeticException}
   * if {@code |x| >= 2^128}: for such arguments, the ulp of {@code x} is greater than {@code pi/4}, and the result,
   * though defined mathematically for the exact value of {@code x}, is meaningless.
   * @param x an angle, in radians
   * @return a new instance with the cosine of {@code x}
   * @throws ArithmeticException if {@code |x| >= 2^128}
   */
  public static Quadruple cosChecked(Quadruple x) {
    return Trigonometry.compute(new Quadruple(), x, Trigonometry.COS, true);
  }

  /**
   * Returns the cosine of {@code x}, the same as {@link #cos(QuadValue)}, but throws an {@code ArithmeticException}
   * if {@code |x| >= 2^128}, see {@link #cosChecked(Quadruple)}.
   * @param x an angle, in radians
   * @return the cosine of {@code x}
   * @throws ArithmeticException if {@code |x| >= 2^128}
   */
  public static QuadValue cosChecked(QuadValue x) {
    return new QuadValue(Trigonometry.compute(new Quadruple(), new Quadruple(x), Trigonometry.COS, true));
  }

  /**
   * Returns the tangent of {@code x}, like {@link Math#tan(double)}; the argument is in radians.
   * <p>
   * The result is almost correctly rounded: the error is less than {@code 0.5 + 1e-15} ulp, see the class description.
   * The argument is reduced exactly for any {@code |x| < 2^1024}, i.e. for any value of {@code double}, the same way
   * as {@code Math} does. For greater {@code |x|}, the result is NaN. Note that already for {@code |x| >= 2^128},
   * the ulp of {@code x} is greater than {@code pi/4}, so that adjacent values of {@code x} give unrelated results;
   * {@link #tanChecked(Quadruple)} throws an exception for such arguments.
   * <p>
   * If {@code x} is NaN or infinite, the result is NaN; {@code tan(±0)} is {@code ±0}.
   * The result is never infinite: no {@code Quadruple} value is an odd multiple of {@code pi/2}.
   * @param x an angle, in radians
   * @return a new instance with the tangent of {@code x}
   */
  public static Quadruple tan(Quadruple x) {
    return Trigonometry.compute(new Quadruple(), x, Trigonometry.TAN, false);
  }

  /**
   * Returns the tangent of {@code x}, almost correctly rounded, see {@link #tan(Quadruple)}.
   * @param x an angle, in radians
   * @return the tangent of {@code x}
   */
  public static QuadValue tan(QuadValue x) {
    return new QuadValue(Trigonometry.compute(new Quadruple(), new Quadruple(x), Trigonometry.TAN, false));
  }

  /**
   * Returns the tangent of {@code x}, the same as {@link #tan(Quadruple)}, but throws an {@code ArithmeticException}
   * if {@code |x| >= 2^128}: for such arguments, the ulp of {@code x} is greater than {@code pi/4}, and the result,
   * though defined mathematically for the exact value of {@code x}, is meaningless.
   * @param x an angle, in radians
   * @return a new instance with the tangent of {@code x}
   * @throws ArithmeticException if {@code |x| >= 2^128}
   */
  public static Quadruple tanChecked(Quadruple x) {
    return Trigonometry.compute(new Quadruple(), x, Trigonometry.TAN, true);
  }

  /**
   * Returns the tangent of {@code x}, the same as {@link #tan(QuadValue)}, but throws an {@code ArithmeticException}
   * if {@code |x| >= 2^128}, see {@link #tanChecked(Quadruple)}.
   * @param x an angle, in radians
   * @return the tangent of {@code x}
   * @throws ArithmeticException if {@code |x| >= 2^128}
   */
  public static QuadValue tanChecked(QuadValue x) {
    return new QuadValue(Trigonometry.compute(new Quadruple(), new Quadruple(x), Trigonometry.TAN, true));
  }

  /* ***********************************************************************************
   ****** Inverse trigonometric functions *********************************************
   *********************************************************************************** */

  /**
   * Returns the arc sine of {@code x}, like {@link Math#asin(double)}, in the range from {@code -pi/2} to {@code pi/2}.
   * <p>
   * The result is almost correctly rounded: the error is less than {@code 0.5 + 1e-15} ulp, see the class description.
   * If {@code x} is NaN or {@code |x| > 1}, the result is NaN; {@code asin(±0)} is {@code ±0}.
   * @param x the argument
   * @return a new instance with the arc sine of {@code x}
   */
  public static Quadruple asin(Quadruple x) {
    return InverseTrigonometry.compute(new Quadruple(), x, InverseTrigonometry.ASIN);
  }

  /**
   * Returns the arc sine of {@code x}, almost correctly rounded, see {@link #asin(Quadruple)}.
   * @param x the argument
   * @return the arc sine of {@code x}
   */
  public static QuadValue asin(QuadValue x) {
    return new QuadValue(InverseTrigonometry.compute(new Quadruple(), new Quadruple(x), InverseTrigonometry.ASIN));
  }

  /**
   * Returns the arc cosine of {@code x}, like {@link Math#acos(double)}, in the range from 0 to {@code pi}.
   * <p>
   * The result is almost correctly rounded: the error is less than {@code 0.5 + 1e-15} ulp, see the class description.
   * If {@code x} is NaN or {@code |x| > 1}, the result is NaN; {@code acos(1)} is {@code +0}.
   * @param x the argument
   * @return a new instance with the arc cosine of {@code x}
   */
  public static Quadruple acos(Quadruple x) {
    return InverseTrigonometry.compute(new Quadruple(), x, InverseTrigonometry.ACOS);
  }

  /**
   * Returns the arc cosine of {@code x}, almost correctly rounded, see {@link #acos(Quadruple)}.
   * @param x the argument
   * @return the arc cosine of {@code x}
   */
  public static QuadValue acos(QuadValue x) {
    return new QuadValue(InverseTrigonometry.compute(new Quadruple(), new Quadruple(x), InverseTrigonometry.ACOS));
  }

  /**
   * Returns the arc tangent of {@code x}, like {@link Math#atan(double)}, in the range from {@code -pi/2} to {@code pi/2}.
   * <p>
   * The result is almost correctly rounded: the error is less than {@code 0.5 + 1e-15} ulp, see the class description.
   * If {@code x} is NaN, the result is NaN; {@code atan(±0)} is {@code ±0}, {@code atan(±infinity)} is {@code ±pi/2}.
   * @param x the argument
   * @return a new instance with the arc tangent of {@code x}
   */
  public static Quadruple atan(Quadruple x) {
    return InverseTrigonometry.compute(new Quadruple(), x, InverseTrigonometry.ATAN);
  }

  /**
   * Returns the arc tangent of {@code x}, almost correctly rounded, see {@link #atan(Quadruple)}.
   * @param x the argument
   * @return the arc tangent of {@code x}
   */
  public static QuadValue atan(QuadValue x) {
    return new QuadValue(InverseTrigonometry.compute(new Quadruple(), new Quadruple(x), InverseTrigonometry.ATAN));
  }

  /**
   * Returns the angle {@code theta} of the point {@code (x, y)} in polar coordinates, like {@link Math#atan2(double, double)},
   * in the range from {@code -pi} to {@code pi}; for {@code x > 0}, it equals {@code atan(y/x)}.
   * <p>
   * The result is almost correctly rounded: the error is less than {@code 0.5 + 1e-15} ulp, see the class description.
   * The special cases (NaN, zeros of both signs, infinities) are the same as for {@code Math.atan2}.
   * @param y the ordinate
   * @param x the abscissa
   * @return a new instance with the angle
   */
  public static Quadruple atan2(Quadruple y, Quadruple x) {
    return InverseTrigonometry.atan2(new Quadruple(), y, x);
  }

  /**
   * Returns the angle {@code theta} of the point {@code (x, y)} in polar coordinates, almost correctly rounded,
   * see {@link #atan2(Quadruple, Quadruple)}.
   * @param y the ordinate
   * @param x the abscissa
   * @return the angle
   */
  public static QuadValue atan2(QuadValue y, QuadValue x) {
    return new QuadValue(InverseTrigonometry.atan2(new Quadruple(), new Quadruple(y), new Quadruple(x)));
  }

  /* ***********************************************************************************
   ****** Hyperbolic functions ********************************************************
   *********************************************************************************** */

  /**
   * Returns the hyperbolic sine of {@code x}, like {@link Math#sinh(double)}.
   * <p>
   * The result is almost correctly rounded: the error is less than {@code 0.5 + 1e-15} ulp, see the class description.
   * If {@code x} is NaN, the result is NaN; {@code sinh(±0)} is {@code ±0}, {@code sinh(±infinity)} is {@code ±infinity};
   * the result overflows to an infinity for {@code |x| > ~1.4885e9}.
   * @param x the argument
   * @return a new instance with the hyperbolic sine of {@code x}
   */
  public static Quadruple sinh(Quadruple x) {
    return Hyperbolic.compute(new Quadruple(), x, Hyperbolic.SINH);
  }

  /**
   * Returns the hyperbolic sine of {@code x}, almost correctly rounded, see {@link #sinh(Quadruple)}.
   * @param x the argument
   * @return the hyperbolic sine of {@code x}
   */
  public static QuadValue sinh(QuadValue x) {
    return new QuadValue(Hyperbolic.compute(new Quadruple(), new Quadruple(x), Hyperbolic.SINH));
  }

  /**
   * Returns the hyperbolic cosine of {@code x}, like {@link Math#cosh(double)}.
   * <p>
   * The result is almost correctly rounded: the error is less than {@code 0.5 + 1e-15} ulp, see the class description.
   * If {@code x} is NaN, the result is NaN; {@code cosh(±0)} is 1, {@code cosh(±infinity)} is {@code +infinity};
   * the result overflows to infinity for {@code |x| > ~1.4885e9}.
   * @param x the argument
   * @return a new instance with the hyperbolic cosine of {@code x}
   */
  public static Quadruple cosh(Quadruple x) {
    return Hyperbolic.compute(new Quadruple(), x, Hyperbolic.COSH);
  }

  /**
   * Returns the hyperbolic cosine of {@code x}, almost correctly rounded, see {@link #cosh(Quadruple)}.
   * @param x the argument
   * @return the hyperbolic cosine of {@code x}
   */
  public static QuadValue cosh(QuadValue x) {
    return new QuadValue(Hyperbolic.compute(new Quadruple(), new Quadruple(x), Hyperbolic.COSH));
  }

  /**
   * Returns the hyperbolic tangent of {@code x}, like {@link Math#tanh(double)}.
   * <p>
   * The result is almost correctly rounded: the error is less than {@code 0.5 + 1e-15} ulp, see the class description.
   * If {@code x} is NaN, the result is NaN; {@code tanh(±0)} is {@code ±0}, {@code tanh(±infinity)} is {@code ±1}.
   * @param x the argument
   * @return a new instance with the hyperbolic tangent of {@code x}
   */
  public static Quadruple tanh(Quadruple x) {
    return Hyperbolic.compute(new Quadruple(), x, Hyperbolic.TANH);
  }

  /**
   * Returns the hyperbolic tangent of {@code x}, almost correctly rounded, see {@link #tanh(Quadruple)}.
   * @param x the argument
   * @return the hyperbolic tangent of {@code x}
   */
  public static QuadValue tanh(QuadValue x) {
    return new QuadValue(Hyperbolic.compute(new Quadruple(), new Quadruple(x), Hyperbolic.TANH));
  }

  /**
   * Returns the inverse hyperbolic sine of {@code x}, {@code log(x + sqrt(x^2 + 1))}.
   * <p>
   * The result is almost correctly rounded: the error is less than {@code 0.5 + 1e-15} ulp, see the class description.
   * If {@code x} is NaN, the result is NaN; {@code asinh(±0)} is {@code ±0}, {@code asinh(±infinity)} is {@code ±infinity}.
   * @param x the argument
   * @return a new instance with the inverse hyperbolic sine of {@code x}
   */
  public static Quadruple asinh(Quadruple x) {
    return Hyperbolic.compute(new Quadruple(), x, Hyperbolic.ASINH);
  }

  /**
   * Returns the inverse hyperbolic sine of {@code x}, almost correctly rounded, see {@link #asinh(Quadruple)}.
   * @param x the argument
   * @return the inverse hyperbolic sine of {@code x}
   */
  public static QuadValue asinh(QuadValue x) {
    return new QuadValue(Hyperbolic.compute(new Quadruple(), new Quadruple(x), Hyperbolic.ASINH));
  }

  /**
   * Returns the inverse hyperbolic cosine of {@code x}, {@code log(x + sqrt(x^2 - 1))}.
   * <p>
   * The result is almost correctly rounded: the error is less than {@code 0.5 + 1e-15} ulp, see the class description.
   * If {@code x} is NaN or less than 1, the result is NaN; {@code acosh(1)} is {@code +0}, {@code acosh(+infinity)} is {@code +infinity}.
   * @param x the argument
   * @return a new instance with the inverse hyperbolic cosine of {@code x}
   */
  public static Quadruple acosh(Quadruple x) {
    return Hyperbolic.compute(new Quadruple(), x, Hyperbolic.ACOSH);
  }

  /**
   * Returns the inverse hyperbolic cosine of {@code x}, almost correctly rounded, see {@link #acosh(Quadruple)}.
   * @param x the argument
   * @return the inverse hyperbolic cosine of {@code x}
   */
  public static QuadValue acosh(QuadValue x) {
    return new QuadValue(Hyperbolic.compute(new Quadruple(), new Quadruple(x), Hyperbolic.ACOSH));
  }

  /**
   * Returns the inverse hyperbolic tangent of {@code x}, {@code log((1 + x) / (1 - x)) / 2}.
   * <p>
   * The result is almost correctly rounded: the error is less than {@code 0.5 + 1e-15} ulp, see the class description.
   * If {@code x} is NaN or {@code |x| > 1}, the result is NaN; {@code atanh(±0)} is {@code ±0}, {@code atanh(±1)} is {@code ±infinity}.
   * @param x the argument
   * @return a new instance with the inverse hyperbolic tangent of {@code x}
   */
  public static Quadruple atanh(Quadruple x) {
    return Hyperbolic.compute(new Quadruple(), x, Hyperbolic.ATANH);
  }

  /**
   * Returns the inverse hyperbolic tangent of {@code x}, almost correctly rounded, see {@link #atanh(Quadruple)}.
   * @param x the argument
   * @return the inverse hyperbolic tangent of {@code x}
   */
  public static QuadValue atanh(QuadValue x) {
    return new QuadValue(Hyperbolic.compute(new Quadruple(), new Quadruple(x), Hyperbolic.ATANH));
  }

  /* ***********************************************************************************
   ****** Private methods: operate on the fields of the given instance and return it ***
   *********************************************************************************** */

  private static final int FLOOR = 0, CEIL = 1, RINT = 2, ROUND = 3;

  /** Rounds {@code q} to an integer in the given mode */
  private static Quadruple toInteger(Quadruple q, int mode) {
    if (q.exponent == EXPONENT_OF_INFINITY || q.isZero())     // NaN, Infinity, 0 and -0 remain as they are
      return q;
    final long e = (q.exponent & 0xFFFF_FFFFL) - EXPONENT_BIAS; // unbiased; very negative for subnormal values
    if (e >= 128)                                             // No fractional bits
      return q;
    if (e < 0) {                                              // 0 < |q| < 1: the result is 0 or 1 of the same sign
      final boolean one = switch (mode) {
        case FLOOR -> q.negative;
        case CEIL  -> !q.negative;
        case ROUND -> e == -1;                                // [0.5, 1)
        default    -> e == -1 && (q.mantHi | q.mantLo) != 0;  // (0.5, 1), 0.5 goes to 0, the even one
      };
      return one ? q.assignOne(false) : q.assignZero(false);
    }

    final int f = 128 - (int)e;                               // The number of fractional bits, 1..128
    final long loMask = f >= 64 ? -1L : (1L << f) - 1;        // The fractional bits in mantLo
    final long hiMask = f <= 64 ? 0 : f == 128 ? -1L : (1L << f - 64) - 1;
    final long hi = q.mantHi, lo = q.mantLo;
    final boolean fraction = ((hi & hiMask) | (lo & loMask)) != 0;
    final int h = f - 1;                                      // The position of the bit of 1/2
    final boolean half = ((h >= 64 ? hi >>> h - 64 : lo >>> h) & 1) != 0;
    final boolean increment = switch (mode) {
      case FLOOR -> q.negative && fraction;
      case CEIL  -> !q.negative && fraction;
      case ROUND -> half;
      default    -> half && (belowHalf(hi, lo, h) || isOdd(hi, lo, f));
    };

    long newHi = hi & ~hiMask, newLo = lo & ~loMask;
    if (increment) {                                          // Add 2^f to the mantissa
      boolean carry;
      if (f == 128) {
        carry = true;
      } else if (f >= 64) {
        newHi += 1L << f - 64;
        carry = newHi == 0;
      } else {
        newLo += 1L << f;
        carry = newLo == 0 && ++newHi == 0;
      }
      if (carry) q.exponent++;                                // The mantissa is 0 now, the value is a power of two
    }
    q.mantHi = newHi;
    q.mantLo = newLo;
    return q;
  }

  /** Whether any bit of the 128-bit mantissa {@code hi:lo} below the bit {@code h} is set */
  private static boolean belowHalf(long hi, long lo, int h) {
    if (h > 64)
      return (lo | hi & (1L << h - 64) - 1) != 0;
    if (h == 64)
      return lo != 0;
    return (lo & (1L << h) - 1) != 0;
  }

  /** Whether the bit of the units ({@code f} bits above the LSB of the 128-bit mantissa, with the implied unity) is set */
  private static boolean isOdd(long hi, long lo, int f) {
    if (f == 128) return true;                                // The implied unity
    return ((f >= 64 ? hi >>> f - 64 : lo >>> f) & 1) != 0;
  }

  /** Assigns the ulp of {@code x} to {@code q} */
  private static Quadruple ulp(Quadruple q, Quadruple x) {
    if (x.isNaN()) return q;
    final long exp = x.exponent & 0xFFFF_FFFFL;
    q.negative = false;
    if (exp == (EXPONENT_OF_INFINITY & 0xFFFF_FFFFL)) return q;  // +Infinity
    q.mantHi = q.mantLo = 0;
    if (exp > 128) {                                          // A normal value, 2^(e - 128)
      q.exponent = (int)(exp - 128);
    } else {                                                  // A subnormal value
      q.exponent = 0;
      if (exp <= 1)       q.mantLo = 1;                       // MIN_VALUE, for subnormal x, zero and MIN_NORMAL
      else if (exp > 64)  q.mantHi = 1L << exp - 65;
      else                q.mantLo = 1L << exp - 1;
    }
    return q;
  }

  private static Quadruple nextUpInPlace(Quadruple q) {
    if (q.isNaN()) return q;
    if (q.isInfinite()) {
      if (q.negative) {                                       // -MAX_VALUE
        q.exponent = (int)EXPONENT_OF_MAX_VALUE;
        q.mantHi = q.mantLo = -1;
      }
      return q;
    }
    if (q.isZero()) {                                         // MIN_VALUE
      q.negative = false;
      q.mantLo = 1;
      return q;
    }
    if (q.negative) {                                         // Decrease the magnitude
      if (q.mantLo-- == 0 && q.mantHi-- == 0)
        q.exponent--;                                         // MIN_NORMAL becomes the greatest subnormal value
    } else if (++q.mantLo == 0 && ++q.mantHi == 0) {          // Increase the magnitude
      q.exponent++;                                           // MAX_VALUE becomes Infinity
    }
    return q;
  }

  private static Quadruple nextDownInPlace(Quadruple q) {
    return nextUpInPlace(q.negate()).negate();
  }

  /** Assigns to {@code q} (the same as {@code start} or a copy of it) the neighbor of {@code start} */
  private static Quadruple nextAfter(Quadruple q, Quadruple start, Quadruple direction) {
    if (start.isNaN() || direction.isNaN())
      return q.assignNaN();
    final int comparison = start.isZero() && direction.isZero() ? 0 : start.compareTo(direction);
    if (comparison == 0)
      return q.assign(direction);
    return comparison < 0 ? nextUpInPlace(q) : nextDownInPlace(q);
  }

  private static Quadruple scalbInPlace(Quadruple q, int scaleFactor) {
    if (q.exponent == EXPONENT_OF_INFINITY || q.isZero())     // NaN, Infinity, 0 and -0 remain as they are
      return q;
    long exponent = q.exponent & 0xFFFF_FFFFL;
    if (exponent == 0)                                        // Subnormal: make the mantissa normal
      exponent = -normalizeMantissa(q);
    exponent += scaleFactor;
    if (exponent >= (EXPONENT_OF_INFINITY & 0xFFFF_FFFFL))
      return q.assignInfinity(false);
    if (exponent <= 0)
      exponent = makeSubnormal(q, exponent);                  // 0, or 1 if rounded up to MIN_NORMAL; 0 may become zero
    q.exponent = (int)exponent;
    return q;
  }

}
