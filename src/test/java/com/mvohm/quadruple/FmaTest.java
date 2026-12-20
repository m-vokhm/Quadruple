package com.mvohm.quadruple;

import static com.mvohm.quadruple.testdata.DataHelpers.negated;
import static com.mvohm.quadruple.testutil.QuadAssert.*;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import com.mvohm.quadruple.testutil.ExactValue;

/**
 * {@code QuadMath.fma(a, b, c)}: must be the exact {@code a * b + c}, correctly rounded (ε = 0),
 * the same for {@code Quadruple} and {@code QuadValue}; also compared with {@code multiply} and {@code add}.
 */
public class FmaTest {

  private static final String DATA = "com.mvohm.quadruple.testdata.FmaData#";

  @ParameterizedTest
  @MethodSource(DATA + "triples")
  void shouldBeCorrectlyRounded(Quadruple a, Quadruple b, Quadruple c) {
    final String context = "fma(" + fieldsOf(a) + ", " + fieldsOf(b) + ", " + fieldsOf(c) + ")";
    final Quadruple a0 = new Quadruple(a), b0 = new Quadruple(b), c0 = new Quadruple(c);
    final Quadruple actual = QuadMath.fma(a, b, c);
    assertSameFields(a, a0, context + ": a");
    assertSameFields(b, b0, context + ": b");
    assertSameFields(c, c0, context + ": c");

    final ExactValue exact = ExactValue.of(a).multiply(ExactValue.of(b)).add(ExactValue.of(c));
    assertCorrectlyRounded(actual, exact, 0, context);
    assertSameFields(new Quadruple(QuadMath.fma(new QuadValue(a), new QuadValue(b), new QuadValue(c))), actual,
                     context + " for QuadValue");
    if (c.isZero())
      assertSameFields(actual, Quadruple.multiply(a, b), context + " vs. multiply()");
    assertSameFields(QuadMath.fma(a, Quadruple.one(), c), Quadruple.add(a, c), "fma(a, 1, c) vs. add(), " + context);
  }

  @Test
  void shouldHandleSpecialValues() {
    final Quadruple nan = Quadruple.nan(), inf = Quadruple.positiveInfinity(), negInf = Quadruple.negativeInfinity();
    final Quadruple zero = new Quadruple(), negZero = negated(zero), one = Quadruple.one(), two = Quadruple.two();
    final Quadruple negOne = negated(one), max = Quadruple.maxValue();
    final Object[][] cases = {        // a, b, c, expected
        {nan, one, one, nan}, {one, nan, one, nan}, {one, one, nan, nan}, {inf, zero, nan, nan},
        {inf, zero, one, nan}, {zero, negInf, one, nan},
        {inf, one, negInf, nan}, {negInf, one, inf, nan}, {inf, negOne, inf, nan},
        {inf, one, inf, inf}, {inf, two, one, inf}, {inf, negOne, one, negInf}, {negInf, negOne, inf, inf}, {negInf, negOne, negInf, nan},
        {one, one, inf, inf}, {max, max, negInf, negInf}, {zero, zero, negInf, negInf},
        {zero, one, zero, zero}, {zero, one, negZero, zero}, {negZero, one, zero, zero}, {negZero, one, negZero, negZero},
        {zero, negOne, negZero, negZero}, {zero, one, two, two}, {negZero, max, negOne, negOne},
        {one, one, negOne, zero}, {negOne, one, one, zero}, {two, two, negated(Quadruple.multiply(two, two)), zero},
        {max, two, negated(max), max}, {max, two, zero, inf}, {max, negOne, negated(max), negInf},
    };
    for (final Object[] t: cases) {
      final Quadruple a = (Quadruple)t[0], b = (Quadruple)t[1], c = (Quadruple)t[2], expected = (Quadruple)t[3];
      final String context = "fma(" + describe(a) + ", " + describe(b) + ", " + describe(c) + ")";
      assertThat(sameFields(QuadMath.fma(a, b, c), expected) || expected.isNaN() && QuadMath.fma(a, b, c).isNaN())
        .as(context + " = " + describe(QuadMath.fma(a, b, c)) + ", expected " + describe(expected)).isTrue();
      final Quadruple fromValue = new Quadruple(QuadMath.fma(new QuadValue(a), new QuadValue(b), new QuadValue(c)));
      assertThat(sameFields(fromValue, expected) || expected.isNaN() && fromValue.isNaN())
        .as(context + " for QuadValue").isTrue();
    }
  }

}
