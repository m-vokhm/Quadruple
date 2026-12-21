package com.mvohm.quadruple;

import static com.mvohm.quadruple.MathTestHelper.*;
import static com.mvohm.quadruple.testutil.QuadAssert.*;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import java.util.function.Function;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import com.mvohm.quadruple.testutil.ExactValue;
import com.mvohm.quadruple.testutil.ReferenceFunctions;

/**
 * {@code QuadMath.atan}, {@code asin}, {@code acos}, {@code atan2}: almost correctly rounded (ε = 1e-15 ulp),
 * the internal error less than {@code 2^-50} ulp, the same for {@code Quadruple} and {@code QuadValue},
 * the arguments unchanged; the special values as in {@code Math}.
 */
public class InverseTrigTest {

  @ParameterizedTest
  @MethodSource("com.mvohm.quadruple.testdata.InverseTrigData#atanValues")
  void atanShouldBeAlmostCorrectlyRounded(Quadruple x) {
    check(x, InverseTrigonometry.ATAN, QuadMath::atan, QuadMath::atan, ReferenceFunctions.atan(x));
  }

  @ParameterizedTest
  @MethodSource("com.mvohm.quadruple.testdata.InverseTrigData#asinValues")
  void asinShouldBeAlmostCorrectlyRounded(Quadruple x) {
    check(x, InverseTrigonometry.ASIN, QuadMath::asin, QuadMath::asin, ReferenceFunctions.asin(x));
  }

  @ParameterizedTest
  @MethodSource("com.mvohm.quadruple.testdata.InverseTrigData#asinValues")
  void acosShouldBeAlmostCorrectlyRounded(Quadruple x) {
    check(x, InverseTrigonometry.ACOS, QuadMath::acos, QuadMath::acos, ReferenceFunctions.acos(x));
  }

  @ParameterizedTest
  @MethodSource("com.mvohm.quadruple.testdata.InverseTrigData#atan2Pairs")
  void atan2ShouldBeAlmostCorrectlyRounded(Quadruple y, Quadruple x) {
    final String context = "atan2(" + fieldsOf(y) + ", " + fieldsOf(x) + ")";
    final Quadruple y0 = new Quadruple(y), x0 = new Quadruple(x);
    final Quadruple actual = QuadMath.atan2(y, x);
    assertSameFields(y, y0, context + ": y");
    assertSameFields(x, x0, context + ": x");
    assertSameFields(new Quadruple(QuadMath.atan2(new QuadValue(y), new QuadValue(x))), actual, context + " for QuadValue");
    final ExactValue exact = ReferenceFunctions.atan2(y, x);
    assertCorrectlyRounded(actual, exact, EPSILON, context);
    checkInternalError(InverseTrigonometry.wide(y, x), exact, actual, context);
  }

  private static void check(Quadruple x, int function, Function<Quadruple, Quadruple> f, Function<QuadValue, QuadValue> fv,
                            ExactValue exact) {
    final String context = List.of("atan", "asin", "acos").get(function) + "(" + fieldsOf(x) + ")";
    final Quadruple actual = checkBothVersions(x, f, fv, context);
    assertCorrectlyRounded(actual, exact, EPSILON, context);
    checkInternalError(InverseTrigonometry.wide(x, function), exact, actual, context);
  }

  private static final double[] SPECIAL = {Double.NaN, 0.0, -0.0, 1, -1, 2, -2, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY};

  /** The results for NaN, zeros, ±1, ±2 and infinities are the same as {@code Math} gives: NaN, ±0 or multiples of {@code pi/4} */
  @Test
  void specialValuesShouldBeAsInMath() {
    int count = 0;
    for (final double a: SPECIAL) {
      count += compare(QuadMath.atan(new Quadruple(a)), Math.atan(a), "atan(" + a + ")");
      count += compare(QuadMath.asin(new Quadruple(a)), Math.asin(a), "asin(" + a + ")");
      count += compare(QuadMath.acos(new Quadruple(a)), Math.acos(a), "acos(" + a + ")");
      for (final double b: SPECIAL)
        count += compare(QuadMath.atan2(new Quadruple(a), new Quadruple(b)), Math.atan2(a, b), "atan2(" + a + ", " + b + ")");
    }
    assertThat(count).as("the number of compared cases").isGreaterThan(90);
  }

  /** @return 1 if compared, 0 if the result of Math is neither NaN, nor zero, nor a multiple of pi/4 */
  private static int compare(Quadruple actual, double expected, String context) {
    if (Double.isNaN(expected) || expected == 0) {
      assertSameFields(actual, new Quadruple(expected), context);
      return 1;
    }
    final long n = Math.round(expected / (Math.PI / 4));
    if (Math.abs(expected - n * (Math.PI / 4)) > 1e-15)
      return 0;
    final ExactValue exact = ReferenceFunctions.toExact(ReferenceFunctions.pi().multiply(BigDecimal.valueOf(n)).divide(BigDecimal.valueOf(4)));
    assertCorrectlyRounded(actual, exact, 0, context);
    return 1;
  }

}
