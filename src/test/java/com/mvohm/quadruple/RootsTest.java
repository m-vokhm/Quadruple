package com.mvohm.quadruple;

import static com.mvohm.quadruple.testdata.DataHelpers.*;
import static com.mvohm.quadruple.testutil.QuadAssert.*;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import com.mvohm.quadruple.testutil.ExactValue;

/**
 * {@code QuadMath.hypot} and {@code QuadMath.cbrt}: correctly rounded (ε = 0), the same for {@code Quadruple}
 * and {@code QuadValue}, the arguments unchanged.
 */
public class RootsTest {

  private static final String DATA = "com.mvohm.quadruple.testdata.RootsData#";

  @ParameterizedTest
  @MethodSource(DATA + "hypotArguments")
  void hypotShouldBeCorrectlyRounded(Quadruple x, Quadruple y) {
    final String context = "hypot(" + fieldsOf(x) + ", " + fieldsOf(y) + ")";
    final Quadruple actual = checkHypot(x, y, context);
    final ExactValue exact = ExactValue.of(x).multiply(ExactValue.of(x)).add(ExactValue.of(y).multiply(ExactValue.of(y))).sqrt();
    assertCorrectlyRounded(actual, exact, 0, context);
  }

  @ParameterizedTest
  @MethodSource(DATA + "hypotFarArguments")
  void hypotOfFarValuesShouldBeTheGreaterOne(Quadruple x, Quadruple y) {
    final String context = "hypot(" + fieldsOf(x) + ", " + fieldsOf(y) + ")";
    final Quadruple greater = ExactValue.of(abs(x)).compareTo(ExactValue.of(abs(y))) >= 0 ? abs(x) : abs(y);
    assertSameFields(checkHypot(x, y, context), greater, context);
  }

  /** Checks that the arguments are unchanged, the result doesn't depend on the order and the signs, returns it */
  private static Quadruple checkHypot(Quadruple x, Quadruple y, String context) {
    final Quadruple x0 = new Quadruple(x), y0 = new Quadruple(y);
    final Quadruple actual = QuadMath.hypot(x, y);
    assertSameFields(x, x0, context + ": x");
    assertSameFields(y, y0, context + ": y");
    assertSameFields(QuadMath.hypot(y, x), actual, context + ", swapped");
    assertSameFields(QuadMath.hypot(negated(x), abs(y)), actual, context + ", other signs");
    assertSameFields(new Quadruple(QuadMath.hypot(new QuadValue(x), new QuadValue(y))), actual, context + " for QuadValue");
    return actual;
  }

  @Test
  void hypotShouldHandleSpecialValues() {
    final Quadruple nan = Quadruple.nan(), inf = Quadruple.positiveInfinity(), negInf = Quadruple.negativeInfinity();
    final Quadruple zero = new Quadruple(), negZero = negated(zero), one = Quadruple.one();
    final Quadruple[][] cases = {         // x, y, expected
        {inf, nan, inf}, {nan, negInf, inf}, {negInf, one, inf}, {zero, inf, inf},
        {nan, one, nan}, {zero, nan, nan},
        {zero, negZero, zero}, {negZero, negZero, zero}, {negZero, negated(one), one}};
    for (final Quadruple[] c: cases) {
      final Quadruple actual = QuadMath.hypot(c[0], c[1]);
      assertThat(sameFields(actual, c[2]) || c[2].isNaN() && actual.isNaN())
        .as("hypot(" + describe(c[0]) + ", " + describe(c[1]) + ") = " + describe(actual)).isTrue();
    }
  }

  @ParameterizedTest
  @MethodSource(DATA + "cbrtArguments")
  void cbrtShouldBeCorrectlyRounded(Quadruple x) {
    final String context = "cbrt(" + fieldsOf(x) + ")";
    final Quadruple x0 = new Quadruple(x);
    final Quadruple actual = QuadMath.cbrt(x);
    assertSameFields(x, x0, context + ": the argument");
    assertSameFields(new Quadruple(QuadMath.cbrt(new QuadValue(x))), actual, context + " for QuadValue");
    assertSameFields(QuadMath.cbrt(negated(x)), negated(actual), context + ": cbrt(-x) must be -cbrt(x)");
    assertThat(actual.isNegative()).as(context + ": the sign").isEqualTo(x.isNegative());

    // The root r is correctly rounded if (r + nextDown(r))/2)^3 <= |x| < ((r + nextUp(r))/2)^3
    final Quadruple r = abs(actual);
    final ExactValue value = ExactValue.of(r), half = ExactValue.of(false, java.math.BigInteger.ONE, -1);
    final ExactValue lower = value.add(ExactValue.of(QuadMath.nextDown(r))).multiply(half);
    final ExactValue upper = value.add(ExactValue.of(QuadMath.nextUp(r))).multiply(half);
    final ExactValue absX = ExactValue.of(abs(x));
    assertThat(cube(lower).compareTo(absX)).as(context + " = " + fieldsOf(actual) + " is too great").isLessThanOrEqualTo(0);
    assertThat(cube(upper).compareTo(absX)).as(context + " = " + fieldsOf(actual) + " is too small").isPositive();
  }

  private static ExactValue cube(ExactValue v) {
    return v.multiply(v).multiply(v);
  }

  @Test
  void cbrtShouldHandleSpecialValues() {
    for (final Quadruple q: new Quadruple[] {Quadruple.nan(), Quadruple.positiveInfinity(), Quadruple.negativeInfinity(),
                                             new Quadruple(), negated(new Quadruple())})
      assertThat(sameFields(QuadMath.cbrt(q), q)).as("cbrt(" + describe(q) + ")").isTrue();
    assertSameFields(QuadMath.cbrt(new Quadruple(-27)), new Quadruple(-3), "cbrt(-27)");
  }

}
