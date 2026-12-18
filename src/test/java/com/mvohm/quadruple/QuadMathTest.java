package com.mvohm.quadruple;

import static com.mvohm.quadruple.testdata.DataHelpers.*;
import static com.mvohm.quadruple.testutil.QuadAssert.*;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.function.Function;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import com.mvohm.quadruple.testutil.ExactValue;

/**
 * The functions of {@code QuadMath} that are exact or correctly rounded: rounding to integers, the functions
 * operating on the binary representation, the constants. Each function is checked in both versions,
 * for {@code Quadruple} and for {@code QuadValue}, which must give the same result and leave the argument unchanged.
 */
public class QuadMathTest {

  private static final String DATA = "com.mvohm.quadruple.testdata.QuadMathData#";

  /* ************************************************************************
   * Rounding to integers
   */

  @ParameterizedTest
  @MethodSource(DATA + "valuesToRound")
  void shouldRoundToIntegers(Quadruple q) {
    checkRounding(q, QuadMath::floor, QuadMath::floor, RoundingMode.FLOOR,     "floor");
    checkRounding(q, QuadMath::ceil,  QuadMath::ceil,  RoundingMode.CEILING,   "ceil");
    checkRounding(q, QuadMath::rint,  QuadMath::rint,  RoundingMode.HALF_EVEN, "rint");
    checkRounding(q, QuadMath::round, QuadMath::round, RoundingMode.HALF_UP,   "round");
  }

  @ParameterizedTest
  @MethodSource(DATA + "specialValues")
  void shouldNotRoundSpecialValues(Quadruple q) {
    for (final UnaryOperator<Quadruple> f: java.util.List.<UnaryOperator<Quadruple>>of(
        QuadMath::floor, QuadMath::ceil, QuadMath::rint, QuadMath::round))
      assertSameFields(f.apply(q), q, "rounding of " + fieldsOf(q));
  }

  /** Checks the function against the exact value rounded by BigDecimal; a zero result must have the sign of q */
  private static void checkRounding(Quadruple q, UnaryOperator<Quadruple> function, UnaryOperator<QuadValue> valueFunction,
                                    RoundingMode mode, String name) {
    final String context = name + "(" + fieldsOf(q) + ")";
    if (unbiasedExponent(q) >= 128) {                 // An integer, possibly too large for BigInteger
      assertSameFields(checkBothVersions(q, function, valueFunction, context), q, context);
      return;
    }
    ExactValue exact = ExactValue.of(q);
    if (exact.binaryExponent() < -10)                 // Rounds the same way as 2^-10, and the latter is cheaper for BigDecimal
      exact = q.isNegative() ? pow2(-10).negate() : pow2(-10);
    final BigDecimal expected = exact.toBigDecimal().setScale(0, mode);
    final Quadruple actual = checkBothVersions(q, function, valueFunction, context);
    final BigDecimal actualValue = actual.isZero() ? BigDecimal.ZERO : ExactValue.of(actual).toBigDecimal();
    assertThat(actualValue.compareTo(expected)).as(context + " = " + fieldsOf(actual)
        + ", expected " + expected).isZero();
    if (actual.isZero())
      assertThat(actual.isNegative()).as(context + ": the sign of zero").isEqualTo(q.isNegative());
  }

  /* ************************************************************************
   * The binary representation
   */

  @ParameterizedTest
  @MethodSource(DATA + "finiteValues")
  void shouldFindUlp(Quadruple q) {
    final String context = "ulp(" + fieldsOf(q) + ")";
    final Quadruple actual = checkBothVersions(q, QuadMath::ulp, QuadMath::ulp, context);
    final long minExponent = 1 - Quadruple.EXPONENT_BIAS;                        // of MIN_NORMAL
    final long exponent = q.isZero() ? minExponent : Math.max(ExactValue.of(q).binaryExponent(), minExponent);
    assertSameFields(actual, toQuadruple(pow2(exponent - 128)), context);
  }

  @ParameterizedTest
  @MethodSource(DATA + "finiteValues")
  void shouldFindNeighbors(Quadruple q) {
    final Quadruple up = checkBothVersions(q, QuadMath::nextUp, QuadMath::nextUp, "nextUp(" + fieldsOf(q) + ")");
    final Quadruple down = checkBothVersions(q, QuadMath::nextDown, QuadMath::nextDown, "nextDown(" + fieldsOf(q) + ")");
    checkAdjacent(q, up, "nextUp(" + fieldsOf(q) + ")");
    checkAdjacent(down, q, "nextDown(" + fieldsOf(q) + ")");

    assertSameFields(QuadMath.nextAfter(q, Quadruple.positiveInfinity()), up, "nextAfter(q, Infinity)");
    assertSameFields(QuadMath.nextAfter(q, Quadruple.negativeInfinity()), down, "nextAfter(q, -Infinity)");
    assertSameFields(QuadMath.nextAfter(q, new Quadruple(q)), q, "nextAfter(q, q)");
    assertSameFields(new Quadruple(QuadMath.nextAfter(new QuadValue(q), QuadValue.POSITIVE_INFINITY)), up,
                     "nextAfter(QuadValue, Infinity)");
  }

  /** Checks that {@code upper} is the next value after {@code lower}: there's nothing representable between them */
  private static void checkAdjacent(Quadruple lower, Quadruple upper, String context) {
    if (upper.isInfinite()) {
      assertSameFields(lower, Quadruple.maxValue(), context + ": only MAX_VALUE is followed by Infinity");
      return;
    }
    if (lower.isInfinite()) {
      assertSameFields(upper, negated(Quadruple.maxValue()), context + ": only -MAX_VALUE follows -Infinity");
      return;
    }
    final ExactValue lo = ExactValue.of(lower), hi = ExactValue.of(upper);
    assertThat(lo.compareTo(hi)).as(context + ": " + fieldsOf(lower) + " < " + fieldsOf(upper)).isNegative();
    final ExactValue.Rounding<Quadruple> middle = lo.add(hi).multiply(pow2(-1)).round();
    assertThat(middle.exact()).as(context + ": there must be no value between them").isFalse();
    if (lower.isZero() || upper.isZero()) {                     // A zero next to ±MIN_VALUE: the sign must be right
      final Quadruple zero = lower.isZero() ? lower : upper, other = lower.isZero() ? upper : lower;
      assertThat(zero.isNegative()).as(context + ": the sign of zero next to " + fieldsOf(other))
          .isEqualTo(other.isNegative());
    }
  }

  @Test
  void shouldFindNeighborsOfSpecialValues() {
    final Quadruple nan = Quadruple.nan(), inf = Quadruple.positiveInfinity(), negInf = Quadruple.negativeInfinity();
    final Quadruple zero = new Quadruple(), negZero = negated(zero), max = Quadruple.maxValue(), min = Quadruple.minValue();
    assertSameFields(QuadMath.nextUp(nan), nan, "nextUp(NaN)");
    assertSameFields(QuadMath.nextUp(inf), inf, "nextUp(Infinity)");
    assertSameFields(QuadMath.nextUp(negInf), negated(max), "nextUp(-Infinity)");
    assertSameFields(QuadMath.nextUp(zero), min, "nextUp(0)");
    assertSameFields(QuadMath.nextUp(negZero), min, "nextUp(-0)");
    assertSameFields(QuadMath.nextUp(negated(min)), negZero, "nextUp(-MIN_VALUE)");
    assertSameFields(QuadMath.nextUp(max), inf, "nextUp(MAX_VALUE)");
    assertSameFields(QuadMath.nextDown(negInf), negInf, "nextDown(-Infinity)");
    assertSameFields(QuadMath.nextDown(inf), max, "nextDown(Infinity)");
    assertSameFields(QuadMath.nextDown(zero), negated(min), "nextDown(0)");
    assertSameFields(QuadMath.nextDown(min), zero, "nextDown(MIN_VALUE)");
    assertSameFields(QuadMath.nextAfter(zero, negZero), negZero, "nextAfter(0, -0)");
    assertSameFields(QuadMath.nextAfter(negZero, zero), zero, "nextAfter(-0, 0)");
    assertThat(QuadMath.nextAfter(nan, zero).isNaN()).as("nextAfter(NaN, 0)").isTrue();
    assertThat(QuadMath.nextAfter(zero, nan).isNaN()).as("nextAfter(0, NaN)").isTrue();
    assertSameFields(QuadMath.ulp(nan), nan, "ulp(NaN)");
    assertSameFields(QuadMath.ulp(negInf), inf, "ulp(-Infinity)");
    assertSameFields(QuadMath.ulp(negZero), min, "ulp(-0)");
  }

  @ParameterizedTest
  @MethodSource(DATA + "scalbArguments")
  void shouldScale(Quadruple q, int factor) {
    final String context = "scalb(" + fieldsOf(q) + ", " + factor + ")";
    final Quadruple q0 = new Quadruple(q);
    final Quadruple actual = QuadMath.scalb(q, factor);
    assertSameFields(q, q0, context + ": the argument");
    assertCorrectlyRounded(actual, ExactValue.of(q).multiply(pow2(factor)), 0, context);
    if (actual.isZero() || actual.isInfinite())
      assertThat(actual.isNegative()).as(context + ": the sign").isEqualTo(q.isNegative());
    assertSameFields(new Quadruple(QuadMath.scalb(new QuadValue(q), factor)), actual, context + " for QuadValue");
  }

  @ParameterizedTest
  @MethodSource(DATA + "specialValues")
  void shouldNotScaleSpecialValues(Quadruple q) {
    for (final int factor: new int[] {0, 1, -1, Integer.MAX_VALUE, Integer.MIN_VALUE})
      assertSameFields(QuadMath.scalb(q, factor), q, "scalb(" + fieldsOf(q) + ", " + factor + ")");
  }

  @ParameterizedTest
  @MethodSource(DATA + "finiteValues")
  void shouldFindExponent(Quadruple q) {
    final long expected = q.exponent() == 0 ? -Quadruple.EXPONENT_BIAS : ExactValue.of(q).binaryExponent();
    assertThat(QuadMath.getExponent(q)).as("getExponent(" + fieldsOf(q) + ")").isEqualTo(expected);
    assertThat(QuadMath.getExponent(new QuadValue(q))).as("getExponent(QuadValue)").isEqualTo(expected);
    assertThat(QuadMath.getExponent(q)).as("the same as unbiasedExponent()").isEqualTo(q.unbiasedExponent());
  }

  @Test
  void shouldFindExponentOfSpecialValues() {
    assertThat(QuadMath.getExponent(Quadruple.nan())).isEqualTo(1L << 31);
    assertThat(QuadMath.getExponent(Quadruple.negativeInfinity())).isEqualTo(1L << 31);
    assertThat(QuadMath.getExponent(QuadValue.POSITIVE_INFINITY)).isEqualTo(1L << 31);
    assertThat(QuadMath.getExponent(new Quadruple())).isEqualTo(-(long)Quadruple.EXPONENT_BIAS);
    assertThat(QuadMath.getExponent(Quadruple.maxValue())).isEqualTo(Integer.MAX_VALUE);
    assertThat(QuadMath.getExponent(Quadruple.minNormal())).isEqualTo(Integer.MIN_VALUE + 2);
  }

  @ParameterizedTest
  @MethodSource(DATA + "finiteValues")
  void shouldCopySign(Quadruple q) {
    for (final Quadruple sign: new Quadruple[] {Quadruple.one(), negated(Quadruple.one()), new Quadruple(),
                                                negated(new Quadruple()), Quadruple.nan(), negated(Quadruple.nan())}) {
      final String context = "copySign(" + fieldsOf(q) + ", " + fieldsOf(sign) + ")";
      final Quadruple expected = new Quadruple(sign.isNegative(), q.exponent(), q.mantHi(), q.mantLo());
      assertSameFields(QuadMath.copySign(q, sign), expected, context);
      assertSameFields(new Quadruple(QuadMath.copySign(new QuadValue(q), new QuadValue(sign))), expected, context);
    }
  }

  /* ************************************************************************
   * Constants
   */

  private static final MathContext MC = new MathContext(100);

  @Test
  void constantsShouldBeCorrectlyRounded() {
    BigDecimal e = BigDecimal.ONE, term = BigDecimal.ONE;               // e = sum of 1/k!
    for (int k = 1; k < 80; k++) {
      term = term.divide(BigDecimal.valueOf(k), MC);
      e = e.add(term, MC);
    }
    final BigDecimal ln2 = atanhSeries(BigDecimal.ONE.divide(BigDecimal.valueOf(3), MC));   // ln 2 = 2 atanh(1/3)
    final BigDecimal ln10 = ln2.multiply(BigDecimal.valueOf(3), MC)                         // ln 10 = 3 ln 2 + ln 1.25,
        .add(atanhSeries(BigDecimal.ONE.divide(BigDecimal.valueOf(9), MC)), MC);           // ln 1.25 = 2 atanh(1/9)
    checkConstant(QuadMath.E,    e,    "E");
    checkConstant(QuadMath.LN2,  ln2,  "LN2");
    checkConstant(QuadMath.LN10, ln10, "LN10");
    assertThat(QuadMath.PI).isSameAs(QuadValue.PI);
  }

  /** @return {@code 2 * atanh(x)} by the series {@code 2 * (x + x^3/3 + x^5/5 + ...)}, x small */
  private static BigDecimal atanhSeries(BigDecimal x) {
    BigDecimal sum = BigDecimal.ZERO, power = x;
    final BigDecimal x2 = x.multiply(x, MC);
    for (int k = 1; k < 400; k += 2) {
      sum = sum.add(power.divide(BigDecimal.valueOf(k), MC), MC);
      power = power.multiply(x2, MC);
    }
    return sum.multiply(BigDecimal.valueOf(2), MC);
  }

  /** The reference has 100 digits, its error is negligible compared to the allowed distance from the midpoint */
  private static void checkConstant(QuadValue constant, BigDecimal reference, String name) {
    final ExactValue exact = ExactValue.ofDecimal(false, reference.unscaledValue(), -reference.scale());
    assertCorrectlyRounded(new Quadruple(constant), exact, 1e-40, name);
  }

  /* ************************************************************************
   * Helpers
   */

  /**
   * Applies the function to a copy of {@code q} and to the {@code QuadValue} with its value,
   * checks that the argument isn't changed and both results are the same, returns the result
   */
  private static Quadruple checkBothVersions(Quadruple q, Function<Quadruple, Quadruple> function,
                                             Function<QuadValue, QuadValue> valueFunction, String context) {
    final Quadruple q0 = new Quadruple(q);
    final Quadruple result = function.apply(q);
    assertThat(result).as(context + " must return a new instance").isNotSameAs(q);
    assertSameFields(q, q0, context + ": the argument");
    assertSameFields(new Quadruple(valueFunction.apply(new QuadValue(q))), result, context + " for QuadValue");
    return result;
  }

}
