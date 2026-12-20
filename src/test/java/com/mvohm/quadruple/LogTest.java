package com.mvohm.quadruple;

import static com.mvohm.quadruple.MathTestHelper.*;
import static com.mvohm.quadruple.testdata.DataHelpers.negated;
import static com.mvohm.quadruple.testutil.QuadAssert.*;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import com.mvohm.quadruple.testutil.ExactValue;
import com.mvohm.quadruple.testutil.ReferenceFunctions;

/**
 * {@code QuadMath.log}, {@code log2}, {@code log10} and {@code log1p}: almost correctly rounded (ε = 1e-15 ulp),
 * the internal error less than {@code 2^-50} ulp, the same for {@code Quadruple} and {@code QuadValue},
 * the argument unchanged.
 */
public class LogTest {

  private static final String DATA = "com.mvohm.quadruple.testdata.LogData#";

  @ParameterizedTest
  @MethodSource(DATA + "values")
  void logShouldBeAlmostCorrectlyRounded(Quadruple x) {
    check(x, QuadMath.log(x), ReferenceFunctions.log(x), Logarithms.NATURAL, "log");
    assertSameFields(new Quadruple(QuadMath.log(new QuadValue(x))), QuadMath.log(x), "log for QuadValue");
  }

  @ParameterizedTest
  @MethodSource(DATA + "values")
  void log2ShouldBeAlmostCorrectlyRounded(Quadruple x) {
    check(x, QuadMath.log2(x), ReferenceFunctions.log2(x), Logarithms.BINARY, "log2");
    assertSameFields(new Quadruple(QuadMath.log2(new QuadValue(x))), QuadMath.log2(x), "log2 for QuadValue");
  }

  @ParameterizedTest
  @MethodSource(DATA + "values")
  void log10ShouldBeAlmostCorrectlyRounded(Quadruple x) {
    check(x, QuadMath.log10(x), ReferenceFunctions.log10(x), Logarithms.DECIMAL, "log10");
    assertSameFields(new Quadruple(QuadMath.log10(new QuadValue(x))), QuadMath.log10(x), "log10 for QuadValue");
  }

  private static void check(Quadruple x, Quadruple actual, ExactValue exact, int base, String name) {
    final String context = name + "(" + fieldsOf(x) + ")";
    assertCorrectlyRounded(actual, exact, EPSILON, context);
    checkInternalError(Logarithms.logWide(x, base), exact, actual, context);
  }

  @ParameterizedTest
  @MethodSource(DATA + "log1pValues")
  void log1pShouldBeAlmostCorrectlyRounded(Quadruple x) {
    final String context = "log1p(" + fieldsOf(x) + ")";
    final Quadruple actual = checkBothVersions(x, QuadMath::log1p, QuadMath::log1p, context);
    final ExactValue exact = ReferenceFunctions.log1p(x);
    assertCorrectlyRounded(actual, exact, EPSILON, context);
    if (!x.isZero())
      checkInternalError(Logarithms.log1pWide(x), exact, actual, context);
  }

  @Test
  void exactPowersShouldGiveExactIntegers() {
    for (int n = -1000; n <= 1000; n++)
      assertSameFields(QuadMath.log2(QuadMath.scalb(Quadruple.one(), n)), new Quadruple(n), "log2(2^" + n + ")");
    for (int n = 0; n <= 55; n++)
      assertSameFields(QuadMath.log10(new Quadruple("1e" + n)), new Quadruple(n), "log10(10^" + n + ")");
    assertSameFields(QuadMath.log(new Quadruple(QuadMath.E)), Quadruple.one(), "log(E)");
  }

  @Test
  void shouldHandleSpecialValues() {
    final Quadruple nan = Quadruple.nan(), inf = Quadruple.positiveInfinity(), negInf = Quadruple.negativeInfinity();
    final Quadruple zero = new Quadruple(), negZero = negated(zero), one = Quadruple.one(), negOne = negated(one);
    final Quadruple[][] logCases = {{nan, nan}, {negOne, nan}, {negInf, nan}, {negated(Quadruple.minValue()), nan},
                                    {inf, inf}, {zero, negInf}, {negZero, negInf}, {one, zero}};
    for (final Quadruple[] c: logCases) {
      check(QuadMath.log(c[0]), c[1], "log(" + describe(c[0]) + ")");
      check(QuadMath.log2(c[0]), c[1], "log2(" + describe(c[0]) + ")");
      check(QuadMath.log10(c[0]), c[1], "log10(" + describe(c[0]) + ")");
    }
    final Quadruple[][] log1pCases = {{nan, nan}, {negated(Quadruple.two()), nan}, {negInf, nan},
                                      {QuadMath.nextDown(negOne), nan}, {negOne, negInf}, {inf, inf},
                                      {zero, zero}, {negZero, negZero}, {Quadruple.minValue(), Quadruple.minValue()}};
    for (final Quadruple[] c: log1pCases)
      check(QuadMath.log1p(c[0]), c[1], "log1p(" + describe(c[0]) + ")");
  }

  private static void check(Quadruple actual, Quadruple expected, String context) {
    assertThat(sameFields(actual, expected) || expected.isNaN() && actual.isNaN())
      .as(context + " = " + describe(actual) + ", expected " + describe(expected)).isTrue();
  }

}
