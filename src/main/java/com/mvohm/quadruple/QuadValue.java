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

import java.math.BigDecimal;
import java.util.Random;

/**
 * An immutable floating-point number with the same range, precision and internal representation
 * as {@link Quadruple}: a sign, a 32-bit binary exponent and a 128-bit fractional part of the mantissa.
 * <p>
 * The value of an instance never changes, so instances can be freely shared, used as keys of maps
 * and by different threads simultaneously, without any copying or synchronization.
 * In return, each arithmetic operation creates a new instance, while the instance methods of {@link Quadruple} don't.
 * Long calculations are faster with a {@code Quadruple}, whose arithmetic methods accept {@code QuadValue} arguments as well:
 * <pre>{@code
 * Quadruple sum = new Quadruple();
 * for (QuadValue x : values)
 *   sum.add(x);                              // changes sum
 * QuadValue result = new QuadValue(sum);
 * }</pre>
 * The result of an operation has the type of its first operand: {@code QuadValue.add(Quadruple)} returns
 * a new {@code QuadValue}.
 * <p>
 * Whether a method returns a new instance or an existing one with the same value is not specified,
 * so the values should be compared by {@link #equals(Object)} or {@link #compareTo(QuadValue)}, not by {@code ==}.
 * <p>
 * The two classes are converted to each other exactly, by {@link #QuadValue(Quadruple)},
 * {@link Quadruple#Quadruple(QuadValue)} and {@link Quadruple#assign(QuadValue)}. All the conversions, comparisons and roundings
 * are the same as those of {@link Quadruple}, see <a href="Quadruple.html#accuracy">Accuracy</a>.
 * However, {@link #equals(Object)} never considers instances of different classes equal,
 * like {@code Integer} and {@code Long}; to compare their values, use {@link #compareTo(Quadruple)}.
 *
 * @author M.Vokhmentsev
 * @see Quadruple
 */
public final class QuadValue extends Number implements Comparable<QuadValue> {

  private static final long serialVersionUID = 1L;

  // The same representation as that of Quadruple
  /** The sign flag */
  private final boolean negative;
  /** The biased binary exponent */
  private final int exponent;
  /** The higher 64 bits of the fractional part of the mantissa */
  private final long mantHi;
  /** The lower 64 bits of the fractional part of the mantissa */
  private final long mantLo;

  /* **********************************************************************
   ******* Constants ******************************************************
   ************************************************************************/

  /** The value of 0.0 */
  public static final QuadValue ZERO              = new QuadValue(false, 0, 0, 0);
  /** The value of 1.0 */
  public static final QuadValue ONE               = new QuadValue(Quadruple.one());
  /** The value of 2.0 */
  public static final QuadValue TWO               = new QuadValue(Quadruple.two());
  /** The value of 10.0 */
  public static final QuadValue TEN               = new QuadValue(Quadruple.ten());
  /** The value nearest to the number {@code π} (pi), 3.141592653589793238462643383279502884195 */
  public static final QuadValue PI                = new QuadValue(Quadruple.pi());
  /** The smallest positive (subnormal) value, {@code 2^-2147483774} = 6.67282948260747430814835377499134611597699952e-646457032 */
  public static final QuadValue MIN_VALUE         = new QuadValue(Quadruple.minValue());
  /** The smallest positive normal value, {@code 2^-2147483646} = 2.27064621040149253752656726517958758124747730e-646456993 */
  public static final QuadValue MIN_NORMAL        = new QuadValue(Quadruple.minNormal());
  /** The greatest finite value, {@code 2^2147483647 * (2 - 2^-128)} = 1.76161305168396335320749314979184028566452310e+646456993 */
  public static final QuadValue MAX_VALUE         = new QuadValue(Quadruple.maxValue());
  /** Positive infinity */
  public static final QuadValue POSITIVE_INFINITY = new QuadValue(Quadruple.positiveInfinity());
  /** Negative infinity */
  public static final QuadValue NEGATIVE_INFINITY = new QuadValue(Quadruple.negativeInfinity());
  /** Not a number */
  public static final QuadValue NaN               = new QuadValue(Quadruple.nan());

  /* **********************************************************************
   ******* Constructors ***************************************************
   ************************************************************************/

  /**
   * Creates a new instance with the value of the given {@code Quadruple}. The value is copied exactly,
   * later changes of the argument don't affect the new instance.
   * @param value the value of the new instance
   */
  public QuadValue(Quadruple value) {
    this(value.negative, value.exponent, value.mantHi, value.mantLo);
  }

  /**
   * Creates a new instance with the given {@code double} value, converted exactly, see {@link Quadruple#assign(double)}.
   * @param value the value of the new instance
   */
  public QuadValue(double value) {
    this(new Quadruple(value));
  }

  /**
   * Creates a new instance with the given {@code long} value, converted exactly.
   * @param value the value of the new instance
   */
  public QuadValue(long value) {
    this(new Quadruple(value));
  }

  /**
   * Creates a new instance with the value represented by the given string.
   * The admissible strings and the rounding are described in {@link Quadruple#assign(String)}.
   * @param value the string to convert
   * @throws NumberFormatException if the string does not represent a number
   */
  public QuadValue(String value) throws NumberFormatException {
    this(new Quadruple(value));
  }

  /**
   * Creates a new instance with the value of the given {@code BigDecimal}, rounded as described
   * in {@link Quadruple#assign(BigDecimal)}.
   * @param value the value to convert
   */
  public QuadValue(BigDecimal value) {
    this(new Quadruple(value));
  }

  /**
   * Creates a new instance built from the given parts.
   * @param negative the sign of the value ({@code true} signifies negative values)
   * @param exponent the biased binary exponent, as returned by {@link #exponent()} (see {@link Quadruple#EXPONENT_BIAS})
   * @param mantHi the most significant 64 bits of the fractional part of the mantissa
   * @param mantLo the least significant 64 bits of the fractional part of the mantissa
   */
  public QuadValue(boolean negative, int exponent, long mantHi, long mantLo) {
    this.negative = negative;
    this.exponent = exponent;
    this.mantHi = mantHi;
    this.mantLo = mantLo;
  }

  /** Returns a mutable copy of this value, to perform an operation implemented by {@code Quadruple} */
  private Quadruple mutable() {
    return new Quadruple(negative, exponent, mantHi, mantLo);
  }

  /* **********************************************************************
   ******* The parts of the value *****************************************
   ************************************************************************/

  /**
   * Returns the raw (biased) value of the binary exponent, see {@link Quadruple#exponent()}.
   * @return the biased binary exponent, an unsigned 32-bit value
   */
  public int exponent()         { return exponent; }

  /**
   * Returns the unbiased value of the binary exponent, e.g. 0 for values in {@code [1.0 .. 2.0)}.
   * @return the unbiased binary exponent
   */
  public int unbiasedExponent() { return exponent - Quadruple.EXPONENT_BIAS; }

  /**
   * Returns the most significant 64 bits of the fractional part of the mantissa.
   * @return the most significant 64 bits of the fractional part of the mantissa
   */
  public long mantHi()          { return mantHi; }

  /**
   * Returns the least significant 64 bits of the fractional part of the mantissa.
   * @return the least significant 64 bits of the fractional part of the mantissa
   */
  public long mantLo()          { return mantLo; }

  /**
   * Checks if the value is negative (including {@code -0}).
   * @return {@code true} if the value is negative
   */
  public boolean isNegative()   { return negative; }

  /**
   * Checks if the value is infinite, either positive or negative.
   * @return {@code true} if the value is infinite
   */
  public boolean isInfinite()   { return exponent == Quadruple.EXPONENT_OF_INFINITY && (mantHi | mantLo) == 0; }

  /**
   * Checks if the value is not a number.
   * @return {@code true} if the value is NaN
   */
  public boolean isNaN()        { return exponent == Quadruple.EXPONENT_OF_INFINITY && (mantHi | mantLo) != 0; }

  /**
   * Checks if the value is zero, either positive or negative.
   * @return {@code true} if the value is 0 or -0
   */
  public boolean isZero()       { return (mantHi | mantLo | exponent) == 0; }

  /**
   * Returns the sign of the value, see {@link Quadruple#signum()} about {@code -0} and NaN.
   * @return 1 for positive values, -1 for negative values (including {@code -0}), 0 for the positive zero
   */
  public int signum()           { return negative? -1 : isZero()? 0 : 1; }

  /* **********************************************************************
   ******* Conversions to other types *************************************
   ************************************************************************/

  /** Converts the value to {@code int}, see {@link Quadruple#intValue()} */
  @Override
  public int intValue()               { return mutable().intValue(); }

  /** Converts the value to {@code long}, see {@link Quadruple#longValue()} */
  @Override
  public long longValue()             { return mutable().longValue(); }

  /** Converts the value to the nearest {@code float}, see {@link Quadruple#floatValue()} */
  @Override
  public float floatValue()           { return mutable().floatValue(); }

  /** Converts the value to the nearest {@code double}, see {@link Quadruple#doubleValue()} */
  @Override
  public double doubleValue()         { return mutable().doubleValue(); }

  /**
   * Converts the value to {@code BigDecimal}, rounded to 100 significant digits, see {@link Quadruple#bigDecimalValue()}.
   * @return the value as a {@code BigDecimal}
   * @throws NumberFormatException if the value is infinite or NaN
   */
  public BigDecimal bigDecimalValue() throws NumberFormatException { return mutable().bigDecimalValue(); }

  /**
   * Returns a decimal representation of the value with 40 significant digits, see {@link Quadruple#toString()}.
   * The string is always read back exactly by {@link #QuadValue(String)}.
   */
  @Override
  public String toString()            { return mutable().toString(); }

  /**
   * Formats the value in accordance with the given pattern, see {@link Quadruple#format(String)}.
   * @param format a pattern to format the value, like for {@code BigDecimal} in {@link String#format(String, Object...)}
   * @return the formatted value
   */
  public String format(String format) { return mutable().format(format); }

  /**
   * Returns a hexadecimal representation of the value, see {@link Quadruple#toHexString()}.
   * The string can be read back by {@link #QuadValue(String)}.
   * @return a hexadecimal representation of the value
   */
  public String toHexString()         { return mutable().toHexString(); }

  /**
   * Returns the parts of the value as an array of three {@code long}s, see {@link Quadruple#toLongWords()}.
   * @return a new array containing the parts of the value
   */
  public long[] toLongWords()         { return mutable().toLongWords(); }

  /**
   * Returns the nearest IEEE-754 quadruple precision value as two {@code long}s, see {@link Quadruple#toIeee754Longs()}.
   * @return a new array containing the bits of the IEEE-754 value
   */
  public long[] toIeee754Longs()      { return mutable().toIeee754Longs(); }

  /**
   * Returns the nearest IEEE-754 quadruple precision value as 16 bytes, see {@link Quadruple#toIeee754Bytes()}.
   * @return a new array containing the bytes of the IEEE-754 value
   */
  public byte[] toIeee754Bytes()      { return mutable().toIeee754Bytes(); }

  /* **********************************************************************
   ******* Comparisons ****************************************************
   ************************************************************************/

  /**
   * Compares this value with the other one, in the order of {@link Double#compare(double, double)}:
   * {@code -0} is less than {@code +0}, NaN is greater than any other value, all NaNs are equal to each other.
   * @param other the value to compare with
   * @return a negative integer, zero, or a positive integer as this value is less than, equal to, or greater than the other one
   */
  @Override
  public int compareTo(QuadValue other)      { return mutable().compareTo(other.mutable()); }

  /**
   * Compares this value with the value of the given {@code Quadruple}, in the same order as {@link #compareTo(QuadValue)}.
   * @param other the value to compare with
   * @return a negative integer, zero, or a positive integer as this value is less than, equal to, or greater than the other one
   */
  public int compareTo(Quadruple other) { return mutable().compareTo(other); }

  /**
   * Compares this value with the given {@code long} value.
   * @param other the value to compare with
   * @return a negative integer, zero, or a positive integer as this value is less than, equal to, or greater than the other one
   */
  public int compareTo(long other)      { return mutable().compareTo(other); }

  /**
   * Compares this value with the given {@code double} value, in the same order as {@link #compareTo(QuadValue)}.
   * @param other the value to compare with
   * @return a negative integer, zero, or a positive integer as this value is less than, equal to, or greater than the other one
   */
  public int compareTo(double other)    { return mutable().compareTo(other); }

  /**
   * Compares the magnitudes (absolute values), see {@link Quadruple#compareMagnitudeTo(Quadruple)}.
   * @param other the value to compare with
   * @return -1, 0, or 1 as this value is less than, equal to, or greater than the other one in magnitude
   */
  public int compareMagnitudeTo(QuadValue other) { return mutable().compareMagnitudeTo(other.mutable()); }

  /**
   * Checks whether the given object is a {@code QuadValue} with the same value. Like {@link Double#equals(Object)},
   * all NaNs are equal to each other, and {@code -0} is not equal to {@code +0}.
   * An instance of any other class, including {@link Quadruple}, is never equal to a {@code QuadValue}.
   * @param obj the object to compare with
   * @return {@code true} if the given object is a {@code QuadValue} with the same value
   */
  @Override
  public boolean equals(Object obj) {
    return this == obj || obj instanceof QuadValue && mutable().equals(((QuadValue)obj).mutable());
  }

  /** Returns a hash code based on the value */
  @Override
  public int hashCode()               { return mutable().hashCode(); }

  /**
   * Returns the greater of two values. Like {@link Math#max(double, double)}, the result is NaN if any of the operands is NaN,
   * and {@code -0} is considered less than {@code +0}.
   * @param a the first operand
   * @param b the second operand
   * @return {@code a} or {@code b}, whichever is greater
   */
  public static QuadValue max(QuadValue a, QuadValue b) {
    return a.compareTo(b) > 0? a : b;                   // compareTo() considers NaN the greatest
  }

  /**
   * Returns the lesser of two values. Like {@link Math#min(double, double)}, the result is NaN if any of the operands is NaN,
   * and {@code -0} is considered less than {@code +0}.
   * @param a the first operand
   * @param b the second operand
   * @return {@code a} or {@code b}, whichever is less
   */
  public static QuadValue min(QuadValue a, QuadValue b) {
    return a.isNaN() || !b.isNaN() && a.compareTo(b) < 0? a : b;
  }

  /* **********************************************************************
   ******* Arithmetic *****************************************************
   ************************************************************************/

  // The core classes compute the result in a temporary mutable copy of the first operand, the second one is not changed

  /**
   * Adds the given value to this one.
   * The exact result is rounded to the nearest representable value, ties away from zero
   * (see <a href="Quadruple.html#accuracy">Accuracy</a>).
   * @param summand the value to add
   * @return the value of the sum, {@code this + summand}
   */
  public QuadValue add(QuadValue summand) {
    return new QuadValue(AddSub.add(mutable(), summand.mutable()));
  }

  /**
   * Adds the given value to this one.
   * The argument is not changed.
   * The exact result is rounded to the nearest representable value, ties away from zero
   * (see <a href="Quadruple.html#accuracy">Accuracy</a>).
   * @param summand the value to add
   * @return the value of the sum, {@code this + summand}
   */
  public QuadValue add(Quadruple summand) {
    return new QuadValue(AddSub.add(mutable(), summand));
  }

  /**
   * Adds the given value to this one.
   * The argument is preliminarily converted to quadruple precision, exactly.
   * The exact result is rounded to the nearest representable value, ties away from zero
   * (see <a href="Quadruple.html#accuracy">Accuracy</a>).
   * @param summand the value to add
   * @return the value of the sum, {@code this + summand}
   */
  public QuadValue add(long summand) {
    return new QuadValue(AddSub.add(mutable(), new Quadruple(summand)));
  }

  /**
   * Adds the given value to this one.
   * The argument is preliminarily converted to quadruple precision, exactly.
   * The exact result is rounded to the nearest representable value, ties away from zero
   * (see <a href="Quadruple.html#accuracy">Accuracy</a>).
   * @param summand the value to add
   * @return the value of the sum, {@code this + summand}
   */
  public QuadValue add(double summand) {
    return new QuadValue(AddSub.add(mutable(), new Quadruple(summand)));
  }

  /**
   * Subtracts the given value from this one.
   * The exact result is rounded to the nearest representable value, ties away from zero
   * (see <a href="Quadruple.html#accuracy">Accuracy</a>).
   * @param subtrahend the value to subtract
   * @return the value of the difference, {@code this - subtrahend}
   */
  public QuadValue subtract(QuadValue subtrahend) {
    return new QuadValue(AddSub.subtract(mutable(), subtrahend.mutable()));
  }

  /**
   * Subtracts the given value from this one.
   * The argument is not changed.
   * The exact result is rounded to the nearest representable value, ties away from zero
   * (see <a href="Quadruple.html#accuracy">Accuracy</a>).
   * @param subtrahend the value to subtract
   * @return the value of the difference, {@code this - subtrahend}
   */
  public QuadValue subtract(Quadruple subtrahend) {
    return new QuadValue(AddSub.subtract(mutable(), subtrahend));
  }

  /**
   * Subtracts the given value from this one.
   * The argument is preliminarily converted to quadruple precision, exactly.
   * The exact result is rounded to the nearest representable value, ties away from zero
   * (see <a href="Quadruple.html#accuracy">Accuracy</a>).
   * @param subtrahend the value to subtract
   * @return the value of the difference, {@code this - subtrahend}
   */
  public QuadValue subtract(long subtrahend) {
    return new QuadValue(AddSub.subtract(mutable(), new Quadruple(subtrahend)));
  }

  /**
   * Subtracts the given value from this one.
   * The argument is preliminarily converted to quadruple precision, exactly.
   * The exact result is rounded to the nearest representable value, ties away from zero
   * (see <a href="Quadruple.html#accuracy">Accuracy</a>).
   * @param subtrahend the value to subtract
   * @return the value of the difference, {@code this - subtrahend}
   */
  public QuadValue subtract(double subtrahend) {
    return new QuadValue(AddSub.subtract(mutable(), new Quadruple(subtrahend)));
  }

  /**
   * Multiplies this value by the given one.
   * The exact result is rounded to the nearest representable value, ties away from zero
   * (see <a href="Quadruple.html#accuracy">Accuracy</a>).
   * @param factor the value to multiply by
   * @return the value of the product, {@code this * factor}
   */
  public QuadValue multiply(QuadValue factor) {
    return new QuadValue(Multiplication.multiply(mutable(), factor.mutable()));
  }

  /**
   * Multiplies this value by the given one.
   * The argument is not changed.
   * The exact result is rounded to the nearest representable value, ties away from zero
   * (see <a href="Quadruple.html#accuracy">Accuracy</a>).
   * @param factor the value to multiply by
   * @return the value of the product, {@code this * factor}
   */
  public QuadValue multiply(Quadruple factor) {
    return new QuadValue(Multiplication.multiply(mutable(), factor));
  }

  /**
   * Multiplies this value by the given one.
   * The argument is preliminarily converted to quadruple precision, exactly.
   * The exact result is rounded to the nearest representable value, ties away from zero
   * (see <a href="Quadruple.html#accuracy">Accuracy</a>).
   * @param factor the value to multiply by
   * @return the value of the product, {@code this * factor}
   */
  public QuadValue multiply(long factor) {
    return new QuadValue(Multiplication.multiply(mutable(), new Quadruple(factor)));
  }

  /**
   * Multiplies this value by the given one.
   * The argument is preliminarily converted to quadruple precision, exactly.
   * The exact result is rounded to the nearest representable value, ties away from zero
   * (see <a href="Quadruple.html#accuracy">Accuracy</a>).
   * @param factor the value to multiply by
   * @return the value of the product, {@code this * factor}
   */
  public QuadValue multiply(double factor) {
    return new QuadValue(Multiplication.multiply(mutable(), new Quadruple(factor)));
  }

  /**
   * Divides this value by the given one.
   * The exact result is rounded to the nearest representable value, ties away from zero
   * (see <a href="Quadruple.html#accuracy">Accuracy</a>).
   * @param divisor the value to divide by
   * @return the value of the quotient, {@code this / divisor}
   */
  public QuadValue divide(QuadValue divisor) {
    return new QuadValue(Division.divide(mutable(), divisor.mutable()));
  }

  /**
   * Divides this value by the given one.
   * The argument is not changed.
   * The exact result is rounded to the nearest representable value, ties away from zero
   * (see <a href="Quadruple.html#accuracy">Accuracy</a>).
   * @param divisor the value to divide by
   * @return the value of the quotient, {@code this / divisor}
   */
  public QuadValue divide(Quadruple divisor) {
    return new QuadValue(Division.divide(mutable(), divisor));
  }

  /**
   * Divides this value by the given one.
   * The argument is preliminarily converted to quadruple precision, exactly.
   * The exact result is rounded to the nearest representable value, ties away from zero
   * (see <a href="Quadruple.html#accuracy">Accuracy</a>).
   * @param divisor the value to divide by
   * @return the value of the quotient, {@code this / divisor}
   */
  public QuadValue divide(long divisor) {
    return new QuadValue(Division.divide(mutable(), new Quadruple(divisor)));
  }

  /**
   * Divides this value by the given one.
   * The argument is preliminarily converted to quadruple precision, exactly.
   * The exact result is rounded to the nearest representable value, ties away from zero
   * (see <a href="Quadruple.html#accuracy">Accuracy</a>).
   * @param divisor the value to divide by
   * @return the value of the quotient, {@code this / divisor}
   */
  public QuadValue divide(double divisor) {
    return new QuadValue(Division.divide(mutable(), new Quadruple(divisor)));
  }

  /**
   * Computes the square root of this value, correctly rounded (see <a href="Quadruple.html#accuracy">Accuracy</a>).
   * Like {@link Math#sqrt(double)}, the square root of a negative value or NaN is NaN,
   * the square root of {@code -0} is {@code -0}, and the square root of {@code Infinity} is {@code Infinity}.
   * @return the value of the square root
   */
  public QuadValue sqrt() {
    return new QuadValue(SquareRoot.sqrt(mutable()));
  }

  /* **********************************************************************
   ******* Miscellaneous **************************************************
   ************************************************************************/

  /**
   * Returns the value of the same magnitude with the opposite sign.
   * @return {@code -this}
   */
  public QuadValue negate() {
    return new QuadValue(!negative, exponent, mantHi, mantLo);
  }

  /**
   * Returns the absolute value.
   * @return this instance if it is not negative, otherwise a new instance with the opposite sign
   */
  public QuadValue abs() {
    return negative? negate() : this;
  }

  /**
   * Returns a pseudo-random value from 0.0 (inclusive) to 1.0 (exclusive), see {@link Quadruple#nextRandom()}.
   * @return the next random value
   */
  public static QuadValue nextRandom() {
    return new QuadValue(Quadruple.nextRandom());
  }

  /**
   * Returns a pseudo-random value from 0.0 (inclusive) to 1.0 (exclusive) obtained from the given generator,
   * see {@link Quadruple#nextRandom(Random)}.
   * @param random the generator to use
   * @return the next random value
   */
  public static QuadValue nextRandom(Random random) {
    return new QuadValue(Quadruple.nextRandom(random));
  }

}
