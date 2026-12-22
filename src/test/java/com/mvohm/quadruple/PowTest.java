package com.mvohm.quadruple;

import static com.mvohm.quadruple.MathTestHelper.*;
import static com.mvohm.quadruple.testdata.DataHelpers.*;
import static com.mvohm.quadruple.testutil.QuadAssert.*;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.Random;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import com.mvohm.quadruple.testutil.ExactValue;
import com.mvohm.quadruple.testutil.ReferenceFunctions;

/**
 * {@code QuadMath.pow}: almost correctly rounded (ε = 1e-15 ulp), the internal error less than {@code 2^-85} ulp (256 bits inside);
 * for integer {@code y}, exact results and midpoints are rounded correctly (ε = 0); the same for {@code Quadruple}
 * and {@code QuadValue}, the arguments unchanged; {@code pow(x, long)} is the same as {@code pow(x, Quadruple)};
 * the special cases are the same as those of {@code Math.pow}.
 */
public class PowTest {

  /** Beyond this, {@code |y log2|x||} surely overflows or underflows: the reference is not computed */
  private static final double LOG2_LIMIT = 2.2e9;
  /** The internal error must be less than {@code 2^MAX_LOG2_ERROR} ulp (measured: {@code 2^-91}) */
  private static final int MAX_LOG2_ERROR = -85;

  @ParameterizedTest
  @MethodSource("com.mvohm.quadruple.testdata.PowData#arguments")
  void powShouldBeAlmostCorrectlyRounded(Quadruple x, Quadruple y) {
    final String context = "pow(" + fieldsOf(x) + ", " + fieldsOf(y) + ")";
    final Quadruple actual = checkBothVersions(x, y, context);
    final ExactValue exactly = ReferenceFunctions.powExactly(x, y);
    final double log2 = QuadMath.log2(abs(x)).doubleValue() * y.doubleValue();
    if (exactly == null && Math.abs(log2) > LOG2_LIMIT) {
      final boolean negative = x.isNegative() && QuadMath.rint(y).equals(y) && !isEven(y);
      assertSameFields(actual, log2 > 0 ? infinity(negative) : zero(negative), context + ", beyond the range");
      return;
    }
    final ExactValue exact = exactly != null ? exactly : ReferenceFunctions.pow(x, y);
    final ExactValue.Rounding<Quadruple> rounding = exact.round();
    final boolean tie = exactly != null && (rounding.exact() || rounding.offsetFromMidpoint() == 0);
    assertCorrectlyRounded(actual, exact, tie ? 0 : EPSILON, context);
    final WideInt.Wide wide = Powers.powWide(x, y);
    if (wide != null)
      checkInternalError(new WideInt.Wide(exact.isNegative(), wide.words(), wide.lsbExponent()), exact, actual, MAX_LOG2_ERROR, context);
  }

  @Test
  void powWithLongShouldBeTheSameAsWithQuadruple() {
    final Random random = new Random(12345);
    for (int i = 0; i < 5000; i++) {
      final long n = i < 4 ? new long[] {Long.MIN_VALUE, Long.MAX_VALUE, 0, -1}[i] : random.nextLong() >> random.nextInt(64);
      Quadruple x = randomNormal(random, random.nextInt(11) - 5);
      if (i % 3 == 0) x = Quadruple.add(Quadruple.one(), QuadMath.scalb(new Quadruple(random.nextDouble() - 0.5), -random.nextInt(70)));
      final String context = "pow(" + fieldsOf(x) + ", " + n + ")";
      final Quadruple expected = QuadMath.pow(x, new Quadruple(n));
      assertSameFields(QuadMath.pow(x, n), expected, context);
      assertSameFields(new Quadruple(QuadMath.pow(new QuadValue(x), n)), expected, context + " for QuadValue");
    }
  }

  /** Special cases, with {@code Math.pow} as the reference: either argument is NaN, ±0, ±Infinity, or {@code |x| == 1} */
  @Test
  void shouldHandleSpecialValuesLikeMathPow() {
    final double[] values = {Double.NaN, 0.0, -0.0, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, 1, -1,
                             0.5, -0.5, 2, -2, 3, -3, 2.5, -2.5, 1e-300, -1e300, Double.MIN_VALUE};
    int count = 0;
    for (final double dx: values)
      for (final double dy: values) {
        final boolean special = Double.isNaN(dx) || Double.isNaN(dy) || dx == 0 || dy == 0
                                || Double.isInfinite(dx) || Double.isInfinite(dy) || Math.abs(dx) == 1;
        if (!special) continue;
        final double expected = Math.pow(dx, dy);
        final Quadruple actual = QuadMath.pow(new Quadruple(dx), new Quadruple(dy));
        final String context = "pow(" + dx + ", " + dy + ") = " + describe(actual) + ", expected " + expected;
        if (Double.isNaN(expected))
          assertThat(actual.isNaN()).as(context).isTrue();
        else
          assertSameFields(actual, new Quadruple(expected), context);
        count++;
      }
    assertThat(count).isGreaterThan(150);
    assertThat(QuadMath.pow(new Quadruple(-8), new Quadruple(1.0 / 3)).isNaN()).as("pow(-8, 1/3)").isTrue();
    assertSameFields(QuadMath.pow(new Quadruple(-2), 3), new Quadruple(-8), "pow(-2, 3)");
    assertSameFields(QuadMath.pow(new Quadruple(-2), new Quadruple(1e300)), Quadruple.positiveInfinity(), "pow(-2, 1e300)");
    assertSameFields(QuadMath.pow(new Quadruple(-0.5), new Quadruple(1e300)), new Quadruple(), "pow(-0.5, 1e300)");
  }

  /** Applies both versions of {@code pow}, checks that the arguments are not changed and the results are the same */
  private static Quadruple checkBothVersions(Quadruple x, Quadruple y, String context) {
    final Quadruple x0 = new Quadruple(x), y0 = new Quadruple(y);
    final Quadruple result = QuadMath.pow(x, y);
    assertSameFields(x, x0, context + ": x");
    assertSameFields(y, y0, context + ": y");
    assertSameFields(new Quadruple(QuadMath.pow(new QuadValue(x), new QuadValue(y))), result, context + " for QuadValue");
    return result;
  }

  private static boolean isEven(Quadruple y) {
    return QuadMath.rint(QuadMath.scalb(y, -1)).equals(QuadMath.scalb(y, -1));
  }

  private static Quadruple infinity(boolean negative) {
    return negative ? Quadruple.negativeInfinity() : Quadruple.positiveInfinity();
  }

  private static Quadruple zero(boolean negative) {
    return negative ? negated(new Quadruple()) : new Quadruple();
  }

}
