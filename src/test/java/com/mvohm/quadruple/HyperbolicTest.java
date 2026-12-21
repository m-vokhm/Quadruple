package com.mvohm.quadruple;

import static com.mvohm.quadruple.MathTestHelper.*;
import static com.mvohm.quadruple.testutil.QuadAssert.*;

import java.util.List;
import java.util.function.Function;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import com.mvohm.quadruple.testutil.ExactValue;
import com.mvohm.quadruple.testutil.ReferenceFunctions;

/**
 * {@code QuadMath.sinh}, {@code cosh}, {@code tanh}, {@code asinh}, {@code acosh}, {@code atanh}: almost correctly rounded
 * (ε = 1e-15 ulp), the internal error less than {@code 2^-50} ulp, the same for {@code Quadruple} and {@code QuadValue},
 * the argument unchanged; the special values.
 */
public class HyperbolicTest {

  private static final String[] NAMES = {"sinh", "cosh", "tanh", "asinh", "acosh", "atanh"};
  private static final List<Function<Quadruple, Quadruple>> FUNCTIONS =
      List.of(QuadMath::sinh, QuadMath::cosh, QuadMath::tanh, QuadMath::asinh, QuadMath::acosh, QuadMath::atanh);
  private static final List<Function<QuadValue, QuadValue>> VALUE_FUNCTIONS =
      List.of(QuadMath::sinh, QuadMath::cosh, QuadMath::tanh, QuadMath::asinh, QuadMath::acosh, QuadMath::atanh);

  @ParameterizedTest
  @MethodSource("com.mvohm.quadruple.testdata.HyperbolicData#directValues")
  void sinhCoshTanhShouldBeAlmostCorrectlyRounded(Quadruple x) {
    final ExactValue[] exact = ReferenceFunctions.sinhCoshTanh(x);
    for (int f = Hyperbolic.SINH; f <= Hyperbolic.TANH; f++)
      check(x, f, exact[f]);
  }

  @ParameterizedTest
  @MethodSource("com.mvohm.quadruple.testdata.HyperbolicData#asinhValues")
  void asinhShouldBeAlmostCorrectlyRounded(Quadruple x) {
    check(x, Hyperbolic.ASINH, ReferenceFunctions.asinh(x));
  }

  @ParameterizedTest
  @MethodSource("com.mvohm.quadruple.testdata.HyperbolicData#acoshValues")
  void acoshShouldBeAlmostCorrectlyRounded(Quadruple x) {
    check(x, Hyperbolic.ACOSH, ReferenceFunctions.acosh(x));
  }

  @ParameterizedTest
  @MethodSource("com.mvohm.quadruple.testdata.HyperbolicData#atanhValues")
  void atanhShouldBeAlmostCorrectlyRounded(Quadruple x) {
    check(x, Hyperbolic.ATANH, ReferenceFunctions.atanh(x));
  }

  private static void check(Quadruple x, int f, ExactValue exact) {
    final String context = NAMES[f] + "(" + fieldsOf(x) + ")";
    final Quadruple actual = checkBothVersions(x, FUNCTIONS.get(f), VALUE_FUNCTIONS.get(f), context);
    if (exact.binaryExponent() > Quadruple.EXPONENT_BIAS) {   // Beyond the range: the result is infinite
      assertSameFields(actual, x.isNegative() && f == Hyperbolic.SINH ? Quadruple.negativeInfinity() : Quadruple.positiveInfinity(), context);
      return;
    }
    assertCorrectlyRounded(actual, exact, EPSILON, context);
    checkInternalError(Hyperbolic.wide(x, f), exact, actual, context);
  }

  @Test
  void shouldHandleSpecialValues() {
    final Quadruple nan = Quadruple.nan(), inf = Quadruple.positiveInfinity(), negInf = Quadruple.negativeInfinity();
    final Quadruple zero = new Quadruple(), negZero = new Quadruple(-0.0), one = new Quadruple(1), negOne = new Quadruple(-1);
    final Quadruple huge = new Quadruple(1.5e9), half = new Quadruple(0.5);
    final Quadruple[][] cases = {   // x, sinh, cosh, tanh, asinh, acosh, atanh
        {nan, nan, nan, nan, nan, nan, nan},
        {zero, zero, one, zero, zero, nan, zero},
        {negZero, negZero, one, negZero, negZero, nan, negZero},
        {inf, inf, inf, one, inf, inf, nan},
        {negInf, negInf, inf, negOne, negInf, nan, nan},
        {huge, inf, inf, one, null, null, nan},
        {new Quadruple(-1.5e9), negInf, inf, negOne, null, nan, nan},
        {one, null, null, null, null, zero, inf},
        {negOne, null, null, null, null, nan, negInf},
        {half, null, null, null, null, nan, null},
        {new Quadruple(-2), null, null, null, null, nan, nan},
        {new Quadruple(1000), null, null, one, null, null, nan}};
    for (final Quadruple[] c: cases)
      for (int f = 0; f < 6; f++)
        if (c[f + 1] != null) {
          final Quadruple actual = FUNCTIONS.get(f).apply(c[0]);
          final String context = NAMES[f] + "(" + c[0] + ")";
          if (c[f + 1].isNaN())
            assertSameFields(actual.isNaN() ? Quadruple.nan() : actual, Quadruple.nan(), context);
          else
            assertSameFields(actual, c[f + 1], context);
        }
  }

}
