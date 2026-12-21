package com.mvohm.quadruple;

import static com.mvohm.quadruple.MathTestHelper.*;
import static com.mvohm.quadruple.testdata.DataHelpers.negated;
import static com.mvohm.quadruple.testutil.QuadAssert.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.function.Function;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import com.mvohm.quadruple.testutil.ExactValue;
import com.mvohm.quadruple.testutil.ReferenceFunctions;

/**
 * {@code QuadMath.sin}, {@code cos}, {@code tan} and their checked versions: almost correctly rounded (ε = 1e-15 ulp),
 * the internal error less than {@code 2^-50} ulp, the same for {@code Quadruple} and {@code QuadValue}, the argument unchanged;
 * the checked versions give the same results for {@code |x| < 2^128} and throw {@code ArithmeticException} for greater ones;
 * NaN for {@code |x| >= 2^1024}.
 */
public class TrigTest {

  private static final String[] NAMES = {"sin", "cos", "tan"};
  private static final List<Function<Quadruple, Quadruple>> FUNCTIONS = List.of(QuadMath::sin, QuadMath::cos, QuadMath::tan);
  private static final List<Function<QuadValue, QuadValue>> VALUE_FUNCTIONS = List.of(QuadMath::sin, QuadMath::cos, QuadMath::tan);
  private static final List<Function<Quadruple, Quadruple>> CHECKED = List.of(QuadMath::sinChecked, QuadMath::cosChecked, QuadMath::tanChecked);
  private static final List<Function<QuadValue, QuadValue>> VALUE_CHECKED =
      List.of(QuadMath::sinChecked, QuadMath::cosChecked, QuadMath::tanChecked);
  private static final Quadruple MEANINGFUL_LIMIT = QuadMath.scalb(Quadruple.one(), 128);

  @ParameterizedTest
  @MethodSource("com.mvohm.quadruple.testdata.TrigData#values")
  void functionsShouldBeAlmostCorrectlyRounded(Quadruple x) {
    final ExactValue[] exact = ReferenceFunctions.sinCosTan(x);
    final boolean meaningful = QuadMath.getExponent(x) < 128;
    for (int f = 0; f < 3; f++) {
      final String context = NAMES[f] + "(" + fieldsOf(x) + ")";
      final Quadruple actual = checkBothVersions(x, FUNCTIONS.get(f), VALUE_FUNCTIONS.get(f), context);
      assertCorrectlyRounded(actual, exact[f], EPSILON, context);
      checkInternalError(Trigonometry.wide(x, f), exact[f], actual, context);
      if (meaningful) {
        assertSameFields(CHECKED.get(f).apply(x), actual, context + ", checked");
        assertSameFields(new Quadruple(VALUE_CHECKED.get(f).apply(new QuadValue(x))), actual, context + ", checked, QuadValue");
      } else {
        final int function = f;
        assertThatThrownBy(() -> CHECKED.get(function).apply(x)).as(context + ", checked").isInstanceOf(ArithmeticException.class);
        assertThatThrownBy(() -> VALUE_CHECKED.get(function).apply(new QuadValue(x))).as(context + ", checked, QuadValue")
          .isInstanceOf(ArithmeticException.class);
      }
    }
  }

  @Test
  void shouldHandleSpecialValues() {
    final Quadruple nan = Quadruple.nan(), inf = Quadruple.positiveInfinity(), negInf = Quadruple.negativeInfinity();
    final Quadruple zero = new Quadruple(), negZero = negated(zero), one = Quadruple.one();
    final Quadruple huge = QuadMath.scalb(one, 1024), max = Quadruple.maxValue();
    final Quadruple[][] cases = {   // x, sin, cos, tan
        {nan, nan, nan, nan}, {inf, nan, nan, nan}, {negInf, nan, nan, nan},
        {zero, zero, one, zero}, {negZero, negZero, one, negZero},
        {huge, nan, nan, nan}, {negated(huge), nan, nan, nan}, {max, nan, nan, nan}};
    for (final Quadruple[] c: cases)
      for (int f = 0; f < 3; f++) {
        check(FUNCTIONS.get(f).apply(c[0]), c[f + 1], NAMES[f] + "(" + describe(c[0]) + ")");
        if (c[0].isNaN() || c[0].isInfinite() || c[0].isZero())          // the checked versions: the same for NaN, infinities and zeros
          check(CHECKED.get(f).apply(c[0]), c[f + 1], NAMES[f] + "Checked(" + describe(c[0]) + ")");
      }
  }

  @Test
  void checkedVersionsShouldThrowFromTwoTo128() {
    final Quadruple[] meaningless = {MEANINGFUL_LIMIT, negated(MEANINGFUL_LIMIT), QuadMath.scalb(Quadruple.one(), 1023),
                                     QuadMath.scalb(Quadruple.one(), 1024), Quadruple.maxValue()};
    for (final Quadruple x: meaningless)
      for (int f = 0; f < 3; f++) {
        final int function = f;
        assertThatThrownBy(() -> CHECKED.get(function).apply(x)).as(NAMES[f] + "Checked(" + x + ")")
          .isInstanceOf(ArithmeticException.class).hasMessageContaining("meaningless");
      }
    final Quadruple below = QuadMath.nextDown(MEANINGFUL_LIMIT);
    for (int f = 0; f < 3; f++)
      assertSameFields(CHECKED.get(f).apply(below), FUNCTIONS.get(f).apply(below), NAMES[f] + "Checked(2^128 - ulp)");
  }

  private static void check(Quadruple actual, Quadruple expected, String context) {
    assertThat(sameFields(actual, expected) || expected.isNaN() && actual.isNaN())
      .as(context + " = " + describe(actual) + ", expected " + describe(expected)).isTrue();
  }

}
