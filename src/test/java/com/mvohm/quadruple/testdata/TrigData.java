package com.mvohm.quadruple.testdata;

import static com.mvohm.quadruple.Quadruple.EXPONENT_BIAS;
import static com.mvohm.quadruple.testdata.DataHelpers.*;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.stream.Stream;

import org.junit.jupiter.api.Named;

import com.mvohm.quadruple.QuadMath;
import com.mvohm.quadruple.Quadruple;
import com.mvohm.quadruple.testdata.generators.RandomGenerator;
import com.mvohm.quadruple.testutil.ReductionWorstCases;

/**
 * Data for {@code TrigTest}: finite non-zero {@code |x| < 2^1024} of both signs.
 * <ul>
 *   <li>random values of all binary orders from -40 to 1023, small ones (orders from -300 to -1), tiny and subnormal;</li>
 *   <li>the worst cases of the argument reduction (the closest to the multiples of {@code pi/2} for each binary order);</li>
 *   <li>neighbors of {@code k pi/2} for small and large {@code k};</li>
 *   <li>values whose reduced arguments are close to the boundaries between the entries of the table,
 *       {@code (j + 1/2)/128}, and to {@code 1/256} (the limit of the series), near 0 and near {@code k pi/2};</li>
 *   <li>values whose reduced arguments are in {@code [1/256, 1/64)}, where the results are the smallest
 *       among those computed with the tables, near 0 and near {@code k pi/2};</li>
 *   <li>values near {@code pi/4} (the limit of the reduction).</li>
 * </ul>
 */
public class TrigData {

  private static final int RANDOM_COUNT   = scaled(3000);
  private static final int SMALL_COUNT    = scaled(600);
  private static final int MULTIPLE_COUNT = scaled(800);
  private static final int BOUNDARY_COUNT = scaled(800);
  private static final int BAND_COUNT     = scaled(300);

  /** ~pi/2 with 36 digits, enough to construct values near its multiples */
  private static final BigDecimal HALF_PI = new BigDecimal("1.57079632679489661923132169163975144");

  public static Stream<Named<Quadruple>> values() {
    final List<Quadruple> result = new ArrayList<>();
    final Random random = new Random(RandomGenerator.DEFAULT_RANDOM_SEED);
    for (int i = 0; i < RANDOM_COUNT; i++)
      result.add(randomNormal(random, random.nextInt(1064) - 40));
    for (int i = 0; i < SMALL_COUNT; i++) {
      result.add(randomNormal(random, -1 - random.nextInt(300)));
      if (i % 3 == 0) {
        result.add(randomNormal(random, -301 - random.nextInt(EXPONENT_BIAS - 301)));
        result.add(new Quadruple(random.nextBoolean(), 0, random.nextLong() >>> random.nextInt(64), random.nextLong()));
      }
    }
    for (final ReductionWorstCases.Case c: ReductionWorstCases.cases()) {
      final Quadruple x = QuadMath.scalb(new Quadruple(new BigDecimal(c.significand())), c.order() - 128);
      result.add(random.nextBoolean() ? x : negated(x));
    }
    for (int i = 0; i < MULTIPLE_COUNT; i++)
      result.add(near(HALF_PI.multiply(multiplier(random, i)), random, 0));
    for (int i = 0; i < BOUNDARY_COUNT; i++) {                 // r close to (j + 1/2)/128 or to 1/256
      final double r = random.nextInt(4) == 0 ? 1.0 / 256 : (random.nextInt(102) + 0.5) / 128;
      final BigDecimal base = random.nextBoolean() ? BigDecimal.ZERO : HALF_PI.multiply(multiplier(random, i));
      result.add(near(base.add(new BigDecimal(random.nextBoolean() ? r : -r)), random, 1 + random.nextInt(100)));
    }
    for (int i = 0; i < BAND_COUNT; i++) {                     // 1/256 <= r < 1/64
      final double r = Math.pow(4, random.nextDouble()) / 256;
      final BigDecimal base = random.nextBoolean() ? BigDecimal.ZERO : HALF_PI.multiply(multiplier(random, i));
      result.add(near(base.add(new BigDecimal(random.nextBoolean() ? r : -r)), random, 1 + random.nextInt(100)));
    }
    final Quadruple quarterPi = Quadruple.pi().multiply(new Quadruple(0.25));
    for (int j = -3; j <= 3; j++)
      result.add(quarterPi.add(QuadMath.ulp(quarterPi).multiply(new Quadruple(j))));
    for (final double d: new double[] {0.78, 0.7799999999999999, 1e-10, 1, 2, 3, 10, 100, 1e22, 1e300, Double.MAX_VALUE})
      result.add(new Quadruple(d));
    result.add(QuadMath.nextDown(QuadMath.scalb(Quadruple.one(), 1024)));
    result.add(QuadMath.nextDown(QuadMath.scalb(Quadruple.one(), 128)));
    result.add(QuadMath.scalb(Quadruple.one(), 127));
    return result.stream().filter(x -> !x.isZero()).map(x -> named(random.nextBoolean() ? x : negated(x)));
  } // public static Stream<Named<Quadruple>> values() {

  /** @return a small or a large integer */
  private static BigDecimal multiplier(Random random, int i) {
    return i % 2 == 0 ? BigDecimal.valueOf(1 + random.nextInt(1000))
                      : new BigDecimal(random.nextLong() >>> 1).multiply(BigDecimal.TEN.pow(random.nextInt(280)));
  }

  /** @return a value near {@code v}: within a few ulps, or a random value below {@code |v| * 2^-shift} (if shift > 0) away */
  private static Quadruple near(BigDecimal v, Random random, int shift) {
    Quadruple x = new Quadruple(v);
    if (shift > 0 && random.nextBoolean())
      return x.add(QuadMath.scalb(new Quadruple(random.nextDouble() - 0.5).multiply(x), -shift));
    for (int j = random.nextInt(5) - 2; j != 0; j -= Integer.signum(j))
      x = j > 0 ? QuadMath.nextUp(x) : QuadMath.nextDown(x);
    return x;
  }

}
