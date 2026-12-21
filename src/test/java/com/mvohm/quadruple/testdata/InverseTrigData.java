package com.mvohm.quadruple.testdata;

import static com.mvohm.quadruple.Quadruple.EXPONENT_BIAS;
import static com.mvohm.quadruple.testdata.DataHelpers.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.stream.Stream;

import org.junit.jupiter.api.Named;
import org.junit.jupiter.params.provider.Arguments;

import com.mvohm.quadruple.QuadMath;
import com.mvohm.quadruple.Quadruple;
import com.mvohm.quadruple.testdata.generators.RandomGenerator;

/**
 * Data for {@code InverseTrigTest}. The ratio {@code t = min(|x|, |y|) / max(|x|, |y|)}, whose arctangent is computed,
 * is driven to the boundaries between the entries of the table, {@code (j + 1/2)/128}, to {@code 1/64} (the limit
 * of the series) and to 1 (the switch between {@code atan t} and {@code pi/2 - atan(1/t)}).
 */
public class InverseTrigData {

  private static final int RANDOM_COUNT   = scaled(2000);
  private static final int EXTREME_COUNT  = scaled(300);
  private static final int BOUNDARY_COUNT = scaled(600);
  private static final int NEAR_ONE_COUNT = scaled(500);
  private static final int PAIR_COUNT     = scaled(2500);

  /** Arguments of atan: all orders, ratios near the boundaries (as {@code x} and {@code 1/x}) */
  public static Stream<Named<Quadruple>> atanValues() {
    final List<Quadruple> result = new ArrayList<>();
    final Random random = new Random(RandomGenerator.DEFAULT_RANDOM_SEED);
    for (int i = 0; i < RANDOM_COUNT; i++)
      result.add(randomNormal(random, random.nextInt(81) - 40));
    addExtremes(result, random, 1);
    for (int i = 0; i < BOUNDARY_COUNT; i++) {
      final Quadruple t = nearBoundary(random);
      result.add(random.nextBoolean() ? t : Quadruple.divide(new Quadruple(1), t));
    }
    for (int k = 1; k <= 128; k++) {                          // 1 ± 2^-k
      result.add(new Quadruple(1).add(QuadMath.scalb(new Quadruple(1), -k)));
      result.add(new Quadruple(1).subtract(QuadMath.scalb(new Quadruple(1), -k)));
    }
    for (final double d: new double[] {1, 0.5, 2, 1.0 / 64, 64, 1e-10, 1e10, Double.MIN_VALUE, Double.MAX_VALUE})
      result.add(new Quadruple(d));
    result.add(Quadruple.maxValue());
    result.add(Quadruple.minValue());
    return randomSigns(result, random);
  }

  /**
   * Arguments of asin and acos, {@code |x| < 1}: all orders, near 1 (down to {@code 1 - ulp}), near {@code 1/sqrt(2)}
   * (where {@code |x| = sqrt(1 - x^2)}), and with {@code x / sqrt(1 - x^2)} near the boundaries
   */
  public static Stream<Named<Quadruple>> asinValues() {
    final List<Quadruple> result = new ArrayList<>();
    final Random random = new Random(RandomGenerator.DEFAULT_RANDOM_SEED + 1);
    for (int i = 0; i < RANDOM_COUNT; i++)
      result.add(randomNormal(random, -1 - random.nextInt(40)));
    addExtremes(result, random, -1);
    final Quadruple one = new Quadruple(1);
    for (int i = 0; i < NEAR_ONE_COUNT; i++)                  // 1 - d, d of orders -1..-129
      result.add(Quadruple.subtract(one, randomNormal(random, -2 - random.nextInt(128))));
    Quadruple below = new Quadruple(one);
    for (int i = 0; i < 20; i++)
      result.add(below = QuadMath.nextDown(below));
    final Quadruple invSqrt2 = Quadruple.sqrt(new Quadruple(0.5));
    for (int j = -10; j <= 10; j++)
      result.add(invSqrt2.add(QuadMath.ulp(invSqrt2).multiply(new Quadruple(j))));
    for (int i = 0; i < BOUNDARY_COUNT; i++) {                // x = t / sqrt(1 + t^2) (or for 1/t): x / sqrt(1 - x^2) = t
      Quadruple t = nearBoundary(random);
      if (random.nextBoolean())
        t = Quadruple.divide(one, t);
      result.add(Quadruple.divide(t, Quadruple.sqrt(Quadruple.add(one, Quadruple.multiply(t, t)))));
    }
    for (final double d: new double[] {0.5, 1.0 / 64, 1e-10, Double.MIN_VALUE})
      result.add(new Quadruple(d));
    return randomSigns(result.stream().filter(x -> x.abs().compareTo(one) < 0).toList(), random);
  }

  /** Pairs {@code (y, x)} of atan2: random orders of x, ratios of all orders, near the diagonal, extreme exponents */
  public static Stream<Arguments> atan2Pairs() {
    final List<Quadruple[]> result = new ArrayList<>();
    final Random random = new Random(RandomGenerator.DEFAULT_RANDOM_SEED + 2);
    for (int i = 0; i < PAIR_COUNT; i++) {
      final long xOrder = random.nextInt(4) == 0 ? random.nextLong(2L * EXPONENT_BIAS - 2) - EXPONENT_BIAS + 2 : random.nextInt(81) - 40;
      final int k = random.nextInt(10);
      final long ratioOrder = k < 6 ? random.nextInt(81) - 40 : k < 9 ? random.nextInt(661) - 330 : random.nextInt(2000001) - 1000000;
      final long yOrder = Math.max(-EXPONENT_BIAS + 1, Math.min(EXPONENT_BIAS, xOrder + ratioOrder));
      result.add(new Quadruple[] {randomNormal(random, yOrder), randomNormal(random, xOrder)});
    }
    for (int i = 0; i < BOUNDARY_COUNT; i++) {                // y/x near a boundary, or |y| ~ |x|
      final Quadruple x = randomNormal(random, random.nextInt(81) - 40);
      Quadruple t = i % 3 == 0 ? QuadMath.nextAfter(new Quadruple(1), new Quadruple(random.nextInt(2) * 2)) : nearBoundary(random);
      if (random.nextBoolean())
        t = Quadruple.divide(new Quadruple(1), t);
      result.add(new Quadruple[] {Quadruple.multiply(x, t), x});
    }
    for (int i = 0; i < 50; i++) {                            // subnormal ones
      final Quadruple s = new Quadruple(false, 0, random.nextLong() >>> random.nextInt(64), random.nextLong());
      final Quadruple other = randomNormal(random, random.nextInt(2) == 0 ? -EXPONENT_BIAS + 1 + random.nextInt(300) : random.nextInt(81) - 40);
      result.add(i % 2 == 0 ? new Quadruple[] {s, other} : new Quadruple[] {other, s});
    }
    final Quadruple min = Quadruple.minValue(), max = Quadruple.maxValue();
    for (final Quadruple[] p: new Quadruple[][] {{min, max}, {min, new Quadruple(2)}, {min, new Quadruple(3)}, {min, new Quadruple(1e10)},
                                                 {max, min}, {max, max}, {min, min}, {new Quadruple(1), max}})
      result.add(p);
    return result.stream().filter(p -> !p[0].isZero() && !p[1].isZero())
      .map(p -> Arguments.of(named(random.nextBoolean() ? p[0] : negated(p[0])), named(random.nextBoolean() ? p[1] : negated(p[1]))));
  }

  /** @return a positive value whose ratio to an entry {@code (j + 1/2)/128} or to {@code 1/64} differs by less than {@code 2^-10} */
  private static Quadruple nearBoundary(Random random) {
    final double boundary = random.nextInt(4) == 0 ? 1.0 / 64 : (2 + random.nextInt(126) + 0.5) / 128;
    final Quadruple b = new Quadruple(boundary);
    switch (random.nextInt(3)) {
      case 0:  return b;
      case 1:  return QuadMath.nextAfter(b, new Quadruple(random.nextInt(2) * 2));
      default: return b.add(QuadMath.scalb(new Quadruple(random.nextDouble() - 0.5).multiply(b), -1 - random.nextInt(120)));
    }
  }

  /** Adds values of extreme orders: from {@code -2^31} up to {@code maxOrder}, and subnormal ones */
  private static void addExtremes(List<Quadruple> result, Random random, long maxOrder) {
    for (int i = 0; i < EXTREME_COUNT; i++) {
      final long order = maxOrder > 0 ? random.nextLong(2L * EXPONENT_BIAS - 2) - EXPONENT_BIAS + 2 : -41 - random.nextInt(EXPONENT_BIAS - 42);
      result.add(randomNormal(random, order));
      if (i % 3 == 0)
        result.add(new Quadruple(false, 0, random.nextLong() >>> random.nextInt(64), random.nextLong()));
    }
  }

  private static Stream<Named<Quadruple>> randomSigns(List<Quadruple> values, Random random) {
    return values.stream().filter(x -> !x.isZero()).map(x -> named(random.nextBoolean() ? x : negated(x)));
  }

}
