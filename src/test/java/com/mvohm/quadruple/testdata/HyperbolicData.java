package com.mvohm.quadruple.testdata;

import static com.mvohm.quadruple.Quadruple.EXPONENT_BIAS;
import static com.mvohm.quadruple.testdata.DataHelpers.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.stream.Stream;

import org.junit.jupiter.api.Named;

import com.mvohm.quadruple.QuadMath;
import com.mvohm.quadruple.Quadruple;
import com.mvohm.quadruple.testdata.generators.RandomGenerator;

/**
 * Data for {@code HyperbolicTest}: values of all orders, tiny and subnormal ones, and values near the switches
 * of the algorithms: {@code |x| = 100, 200} ({@code sinh}, {@code cosh}, {@code tanh}), the overflow,
 * {@code 1/2} ({@code asinh}), 1 and 2 ({@code acosh}), 1 and {@code 1/257}, where {@code 2y/(1 - y) = 1/128} ({@code atanh}).
 */
public class HyperbolicData {

  private static final int RANDOM_COUNT  = scaled(1500);
  private static final int EXTREME_COUNT = scaled(200);
  private static final int NEAR_COUNT    = scaled(300);
  /** {@code sinh} and {@code cosh} overflow at {@code (2^31 + 1) ln 2} */
  private static final double OVERFLOW = (0x1p31 + 1) * Math.log(2);

  /** Arguments of sinh, cosh, tanh: orders from -40 to 8 and tiny, near the switches and the overflow */
  public static Stream<Named<Quadruple>> directValues() {
    final List<Quadruple> result = new ArrayList<>();
    final Random random = new Random(RandomGenerator.DEFAULT_RANDOM_SEED + 10);
    for (int i = 0; i < RANDOM_COUNT; i++)
      result.add(randomNormal(random, random.nextInt(49) - 40));
    addTiny(result, random);
    for (int i = 0; i < NEAR_COUNT; i++) {
      final double point = new double[] {100, 200, 1.0 / 16, 1.0 / 32, OVERFLOW, 1}[random.nextInt(6)];
      result.add(near(new Quadruple(point), random));
    }
    for (int i = 0; i < NEAR_COUNT / 3; i++)                 // up to the overflow
      result.add(new Quadruple(random.nextDouble() * OVERFLOW));
    return randomSigns(result, random);
  }

  /** Arguments of asinh: all orders, near 1/2 */
  public static Stream<Named<Quadruple>> asinhValues() {
    final List<Quadruple> result = new ArrayList<>();
    final Random random = new Random(RandomGenerator.DEFAULT_RANDOM_SEED + 11);
    for (int i = 0; i < RANDOM_COUNT; i++)
      result.add(randomNormal(random, random.nextInt(81) - 40));
    addTiny(result, random);
    for (int i = 0; i < EXTREME_COUNT; i++)
      result.add(randomNormal(random, 41 + random.nextLong(EXPONENT_BIAS - 41)));
    for (int i = 0; i < NEAR_COUNT; i++)
      result.add(near(new Quadruple(random.nextBoolean() ? 0.5 : 1.0 / 128), random));
    result.add(Quadruple.maxValue());
    return randomSigns(result, random);
  }

  /** Arguments of acosh, {@code x > 1}: near 1 (down to 1 + ulp), near 2, all orders above */
  public static Stream<Named<Quadruple>> acoshValues() {
    final List<Quadruple> result = new ArrayList<>();
    final Random random = new Random(RandomGenerator.DEFAULT_RANDOM_SEED + 12);
    final Quadruple one = new Quadruple(1);
    for (int i = 0; i < RANDOM_COUNT; i++)
      result.add(randomNormal(random, random.nextInt(41)).abs());
    for (int i = 0; i < NEAR_COUNT; i++)                      // 1 + d, d of orders -1..-128
      result.add(Quadruple.add(one, randomNormal(random, -1 - random.nextInt(128)).abs()));
    Quadruple above = new Quadruple(one);
    for (int i = 0; i < 20; i++)
      result.add(above = QuadMath.nextUp(above));
    for (int i = 0; i < NEAR_COUNT; i++)
      result.add(near(new Quadruple(2), random));
    for (int i = 0; i < EXTREME_COUNT; i++)
      result.add(randomNormal(random, 41 + random.nextLong(EXPONENT_BIAS - 41)).abs());
    result.add(Quadruple.maxValue());
    return result.stream().filter(x -> x.compareTo(one) > 0).map(DataHelpers::named);
  }

  /** Arguments of atanh, {@code |x| < 1}: all orders, near 1, near 1/257 */
  public static Stream<Named<Quadruple>> atanhValues() {
    final List<Quadruple> result = new ArrayList<>();
    final Random random = new Random(RandomGenerator.DEFAULT_RANDOM_SEED + 13);
    final Quadruple one = new Quadruple(1);
    for (int i = 0; i < RANDOM_COUNT; i++)
      result.add(randomNormal(random, -1 - random.nextInt(40)));
    addTiny(result, random);
    for (int i = 0; i < NEAR_COUNT; i++)                      // 1 - d, d of orders -1..-129
      result.add(Quadruple.subtract(one, randomNormal(random, -2 - random.nextInt(128)).abs()));
    Quadruple below = new Quadruple(one);
    for (int i = 0; i < 20; i++)
      result.add(below = QuadMath.nextDown(below));
    for (int i = 0; i < NEAR_COUNT; i++)
      result.add(near(Quadruple.divide(one, new Quadruple(257)), random));
    return randomSigns(result.stream().filter(x -> x.abs().compareTo(one) < 0).toList(), random);
  }

  /** Adds tiny values: orders from -41 down to the minimum, and subnormal ones */
  private static void addTiny(List<Quadruple> result, Random random) {
    for (int i = 0; i < EXTREME_COUNT; i++) {
      result.add(randomNormal(random, -41 - random.nextLong(EXPONENT_BIAS - 42)));
      if (i % 3 == 0)
        result.add(new Quadruple(false, 0, random.nextLong() >>> random.nextInt(64), random.nextLong()));
    }
  }

  /** @return a positive value within a few ulps of {@code v}, or within {@code v * 2^-10} */
  private static Quadruple near(Quadruple v, Random random) {
    if (random.nextBoolean())
      return v.add(QuadMath.scalb(new Quadruple(random.nextDouble() - 0.5).multiply(v), -1 - random.nextInt(120)));
    Quadruple x = new Quadruple(v);
    for (int j = random.nextInt(7) - 3; j != 0; j -= Integer.signum(j))
      x = j > 0 ? QuadMath.nextUp(x) : QuadMath.nextDown(x);
    return x;
  }

  private static Stream<Named<Quadruple>> randomSigns(List<Quadruple> values, Random random) {
    return values.stream().filter(x -> !x.isZero()).map(x -> named(random.nextBoolean() ? x.abs() : negated(x.abs())));
  }

}
