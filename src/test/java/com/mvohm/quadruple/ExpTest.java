package com.mvohm.quadruple;

import static com.mvohm.quadruple.testdata.DataHelpers.negated;
import static com.mvohm.quadruple.testutil.QuadAssert.*;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigInteger;
import java.util.function.Function;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import com.mvohm.quadruple.testutil.ExactValue;
import com.mvohm.quadruple.testutil.ReferenceFunctions;

/**
 * {@code QuadMath.exp} and {@code QuadMath.expm1}: almost correctly rounded (ε = 1e-15 ulp, as stated in the javadoc),
 * the same for {@code Quadruple} and {@code QuadValue}, the argument unchanged. Besides, the internal error,
 * the difference between the value before the rounding and the reference, is checked directly:
 * it must be less than {@code 2^-50} ulp (the analysis gives about {@code 2^-57}).
 */
public class ExpTest {

  private static final String DATA = "com.mvohm.quadruple.testdata.ExpData#";
  /** The allowed distance from a midpoint, in ulps, as stated in the javadoc */
  private static final double EPSILON = 1e-15;
  /** The binary logarithm of the maximum allowed internal error, in ulps */
  private static final int MAX_LOG2_ERROR = -50;

  @ParameterizedTest
  @MethodSource(DATA + "values")
  void expShouldBeAlmostCorrectlyRounded(Quadruple x) {
    final String context = "exp(" + fieldsOf(x) + ")";
    final Quadruple actual = checkBothVersions(x, QuadMath::exp, QuadMath::exp, context);
    final ExactValue exact = ReferenceFunctions.exp(x);
    assertCorrectlyRounded(actual, exact, EPSILON, context);
    if (!x.isZero() && Math.abs(x.doubleValue()) <= Exponentials.EXP_LIMIT)
      checkInternalError(Exponentials.expWide(x), exact, actual, context);
  }

  @ParameterizedTest
  @MethodSource(DATA + "values")
  void expm1ShouldBeAlmostCorrectlyRounded(Quadruple x) {
    final String context = "expm1(" + fieldsOf(x) + ")";
    final Quadruple actual = checkBothVersions(x, QuadMath::expm1, QuadMath::expm1, context);
    final double d = x.doubleValue();
    if (d < -200) {                                         // Far below the threshold, the reference is too slow
      assertSameFields(actual, negated(Quadruple.one()), context);
      return;
    }
    final ExactValue exact = ReferenceFunctions.expm1(x);
    assertCorrectlyRounded(actual, exact, EPSILON, context);
    if (!x.isZero() && d >= Exponentials.EXPM1_MINUS_ONE_LIMIT && d <= Exponentials.EXP_LIMIT)
      checkInternalError(Exponentials.expm1Wide(x), exact, actual, context);
  }

  /** The difference between the value before the rounding and the reference must be less than {@code 2^MAX_LOG2_ERROR} ulp */
  private static void checkInternalError(Exponentials.Wide wide, ExactValue exact, Quadruple rounded, String context) {
    if (rounded.isInfinite() || rounded.isZero() || !exact.isExact()) return;    // Inexact: tiny x, the series with a sticky bit
    BigInteger m = BigInteger.ZERO;
    for (int i = wide.words().length - 1; i >= 0; i--)
      m = m.shiftLeft(64).or(new BigInteger(Long.toUnsignedString(wide.words()[i])));
    final ExactValue difference = ExactValue.of(wide.negative(), m, wide.lsbExponent()).subtract(exact);
    if (difference.isZero()) return;
    final long ulpExponent = ExactValue.of(QuadMath.ulp(rounded)).binaryExponent();
    assertThat(difference.binaryExponent() - ulpExponent).as(context + ": log2 of the internal error in ulps")
      .isLessThan(MAX_LOG2_ERROR);
  }

  private static Quadruple checkBothVersions(Quadruple x, Function<Quadruple, Quadruple> function,
                                             Function<QuadValue, QuadValue> valueFunction, String context) {
    final Quadruple x0 = new Quadruple(x);
    final Quadruple result = function.apply(x);
    assertSameFields(x, x0, context + ": the argument");
    assertSameFields(new Quadruple(valueFunction.apply(new QuadValue(x))), result, context + " for QuadValue");
    return result;
  }

  @Test
  void shouldHandleSpecialValues() {
    final Quadruple nan = Quadruple.nan(), inf = Quadruple.positiveInfinity(), negInf = Quadruple.negativeInfinity();
    final Quadruple zero = new Quadruple(), negZero = negated(zero), one = Quadruple.one(), negOne = negated(one);
    final Quadruple[][] expCases = {{nan, nan}, {inf, inf}, {negInf, zero}, {zero, one}, {negZero, one},
                                    {new Quadruple(2e9), inf}, {new Quadruple(-2e9), zero}, {Quadruple.maxValue(), inf},
                                    {negated(Quadruple.maxValue()), zero}, {Quadruple.minValue(), one}};
    final Quadruple[][] expm1Cases = {{nan, nan}, {inf, inf}, {negInf, negOne}, {zero, zero}, {negZero, negZero},
                                      {new Quadruple(2e9), inf}, {new Quadruple(-101), negOne}, {Quadruple.maxValue(), inf},
                                      {negated(Quadruple.maxValue()), negOne}, {Quadruple.minValue(), Quadruple.minValue()}};
    for (final Quadruple[] c: expCases)
      assertThat(sameFields(QuadMath.exp(c[0]), c[1]) || c[1].isNaN() && QuadMath.exp(c[0]).isNaN())
        .as("exp(" + describe(c[0]) + ") = " + describe(QuadMath.exp(c[0]))).isTrue();
    for (final Quadruple[] c: expm1Cases)
      assertThat(sameFields(QuadMath.expm1(c[0]), c[1]) || c[1].isNaN() && QuadMath.expm1(c[0]).isNaN())
        .as("expm1(" + describe(c[0]) + ") = " + describe(QuadMath.expm1(c[0]))).isTrue();
    assertSameFields(QuadMath.exp(one), new Quadruple(QuadMath.E), "exp(1) must be E");
  }

}
