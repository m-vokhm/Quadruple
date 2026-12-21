package com.mvohm.quadruple;

import static com.mvohm.quadruple.MathTestHelper.value;
import static com.mvohm.quadruple.testdata.DataHelpers.*;
import static com.mvohm.quadruple.testutil.QuadAssert.fieldsOf;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import com.mvohm.quadruple.testdata.generators.RandomGenerator;
import com.mvohm.quadruple.testutil.ReductionWorstCases;
import com.mvohm.quadruple.testutil.ReferenceFunctions;

/**
 * The argument reduction of the trigonometric functions, {@code Trigonometry.reduce()}: the quadrant must be exact
 * and the relative error of the reduced argument less than {@code 2^-230}. The data: random values of all binary orders
 * from -1 to 1023 of both signs, the worst cases (the closest to the multiples of {@code pi/2}), the neighbors
 * of the multiples of {@code pi/2}, values near {@code pi/4}.
 */
public class TrigReductionTest {

  private static final int RANDOM_COUNT = scaled(3000);
  private static final int NEAR_MULTIPLES_COUNT = scaled(1000);
  private static final double MAX_LOG2_ERROR = -230;

  @ParameterizedTest
  @MethodSource("arguments")
  void reductionShouldBeAccurate(Quadruple x) {
    final String context = "reduce(" + fieldsOf(x) + ")";
    final Trigonometry.Reduced actual = Trigonometry.reduce(x);
    final ReferenceFunctions.ReducedArgument expected = ReferenceFunctions.reduceModHalfPi(x);
    assertThat(actual.quadrant()).as(context + ": quadrant").isEqualTo(expected.quadrant());
    final BigDecimal r = value(actual.r()).toBigDecimal();
    assertThat(r.signum()).as(context + ": the sign of r").isEqualTo(expected.r().signum());
    final BigDecimal relativeError = r.subtract(expected.r()).divide(expected.r(), MathContext.DECIMAL64).abs();
    final double log2 = relativeError.signum() == 0 ? -1000 : Math.log(relativeError.doubleValue()) / Math.log(2);
    assertThat(log2).as(context + ": log2 of the relative error of r").isLessThan(MAX_LOG2_ERROR);
    assertThat(r.abs().doubleValue()).as(context + ": |r|").isLessThanOrEqualTo(Math.PI / 4 + 1e-3);
  }

  static Stream<Quadruple> arguments() {
    final List<Quadruple> result = new ArrayList<>();
    final Random random = new Random(RandomGenerator.DEFAULT_RANDOM_SEED);
    for (int i = 0; i < RANDOM_COUNT; i++)
      result.add(randomNormal(random, random.nextInt(1025) - 1));
    for (final ReductionWorstCases.Case c: ReductionWorstCases.cases()) {
      final Quadruple x = QuadMath.scalb(new Quadruple(new BigDecimal(c.significand())), c.order() - 128);
      result.add(x);
      result.add(negated(x));
    }
    final BigDecimal halfPi = new BigDecimal(Math.PI / 2).add(new BigDecimal("6.123233995736766035868820147291818e-17"));   // ~pi/2 to 34 digits
    for (int i = 0; i < NEAR_MULTIPLES_COUNT; i++) {          // The neighbors of k pi/2 for small and large k
      final BigDecimal k = i % 2 == 0 ? BigDecimal.valueOf(1 + random.nextInt(1000))
                                      : new BigDecimal(random.nextLong() >>> 1).multiply(BigDecimal.TEN.pow(random.nextInt(250)));
      Quadruple x = new Quadruple(halfPi.multiply(k));
      for (int j = random.nextInt(5) - 2; j != 0; j -= Integer.signum(j))
        x = j > 0 ? QuadMath.nextUp(x) : QuadMath.nextDown(x);
      result.add(random.nextBoolean() ? x : negated(x));
    }
    final Quadruple quarterPi = Quadruple.pi().multiply(new Quadruple(0.25));
    for (int j = -3; j <= 3; j++)
      result.add(QuadMath.scalb(quarterPi, 0).add(QuadMath.scalb(QuadMath.ulp(quarterPi), 0).multiply(new Quadruple(j))));
    for (final double d: new double[] {0.77, 0.7799999999, 0.78, 0.785, 0.786, 1, 1.5, Math.PI / 2, Math.PI, 2 * Math.PI, 1e300})
      result.add(new Quadruple(d));
    return result.stream();
  }

}
