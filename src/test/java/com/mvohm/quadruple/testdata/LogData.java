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
 * Data for {@code LogTest}.
 * <p>
 * Arguments of {@code log}, {@code log2}, {@code log10} (positive finite values): random ones over the whole range,
 * with moderate exponents, subnormal; close to 1 (a few ulps and up to ~1/2 away), near {@code 1 ± 1/128}
 * (where the method changes), near the boundaries between the entries of the table, {@code (1 + (j + 1/2)/256) * 2^e},
 * near {@code 1 - 1/1024}, exact powers of 2 and 10 and their neighbors.
 * <p>
 * Arguments of {@code log1p} (finite values greater than -1): random ones with various exponents, tiny and subnormal,
 * near {@code ±1/128} (where the method changes) and {@code ±1/512}, close to {@code -1}, large ones (with and without the negligible 1).
 */
public class LogData {

  private static final int RANDOM_COUNT   = scaled(2000);
  private static final int MODERATE_COUNT = scaled(2000);
  private static final int NEAR_ONE_COUNT = scaled(1500);
  private static final int BOUNDARY_COUNT = scaled(800);
  private static final int LOG1P_COUNT    = scaled(3000);

  public static Stream<Named<Quadruple>> values() {
    final List<Named<Quadruple>> result = new ArrayList<>();
    final Random random = new Random(RandomGenerator.DEFAULT_RANDOM_SEED);
    new RandomGenerator().quadruples(RANDOM_COUNT).map(DataHelpers::abs).forEach(q -> result.add(named(q)));
    for (int i = 0; i < MODERATE_COUNT; i++)
      result.add(named(abs(randomNormal(random, random.nextInt(41) - 20))));
    for (int i = 0; i < RANDOM_COUNT / 8; i++)
      result.add(named(new Quadruple(false, 0, random.nextLong() >>> random.nextInt(64), random.nextLong())));

    for (int i = 0; i < NEAR_ONE_COUNT; i++)
      result.add(named(near(Quadruple.one(), random, 1 + random.nextInt(140))));

    for (int i = 0; i < BOUNDARY_COUNT; i++) {
      final int j = random.nextInt(256);
      final int e = random.nextInt(3) == 0 ? random.nextInt(2001) - 1000 : random.nextInt(2) - 1;
      final Quadruple boundary = new Quadruple(1 + (j + 0.5) / 256).multiply(QuadMath.scalb(Quadruple.one(), e));
      result.add(named(near(boundary, random, 1 + random.nextInt(140))));
      result.add(named(near(new Quadruple(1 - 1.0 / 1024), random, 1 + random.nextInt(140))));
      result.add(named(near(new Quadruple(random.nextBoolean() ? 1 + 1.0 / 128 : 1 - 1.0 / 128), random, 1 + random.nextInt(140))));
    }

    for (int i = 0; i < 200; i++) {
      final Quadruple p2 = QuadMath.scalb(Quadruple.one(), (random.nextBoolean() ? 1 : -1) * random.nextInt(EXPONENT_BIAS));
      result.add(named(p2));
      result.add(named(QuadMath.nextUp(p2)));
      result.add(named(QuadMath.nextDown(p2)));
    }
    for (int n = 0; n <= 55; n++) {                                   // 5^55 < 2^128: 10^n are exact
      final Quadruple p10 = new Quadruple("1e" + n);
      result.add(Named.of("10^" + n, p10));
      result.add(named(QuadMath.nextUp(p10)));
      result.add(named(QuadMath.nextDown(p10)));
    }
    result.add(named(Quadruple.maxValue()));
    result.add(named(Quadruple.minValue()));
    result.add(named(Quadruple.minNormal()));
    return result.stream().map(DataHelpers::copy);
  } // public static Stream<Named<Quadruple>> values() {

  public static Stream<Named<Quadruple>> log1pValues() {
    final List<Named<Quadruple>> result = new ArrayList<>();
    final Random random = new Random(RandomGenerator.DEFAULT_RANDOM_SEED + 1);
    for (int i = 0; i < LOG1P_COUNT; i++) {
      final Quadruple q = randomNormal(random, random.nextInt(320) - 150);
      result.add(named(q.isNegative() && unbiasedExponent(q) >= 0 ? abs(q) : q));      // > -1
    }
    for (int i = 0; i < LOG1P_COUNT / 4; i++) {
      result.add(named(randomNormal(random, -151 - random.nextInt(EXPONENT_BIAS - 151))));
      result.add(named(new Quadruple(random.nextBoolean(), 0, random.nextLong() >>> random.nextInt(64), random.nextLong())));
      result.add(named(abs(randomNormal(random, 280 + random.nextInt(40)))));          // Around the negligible 1
      result.add(named(abs(randomNormal(random, random.nextInt(EXPONENT_BIAS)))));
    }
    for (int i = 0; i < BOUNDARY_COUNT; i++) {
      result.add(named(near(new Quadruple(random.nextBoolean() ? 1.0 / 512 : -1.0 / 512), random, 1 + random.nextInt(140))));
      result.add(named(near(new Quadruple(random.nextBoolean() ? 1.0 / 128 : -1.0 / 128), random, 1 + random.nextInt(140))));
      Quadruple minusOne = negated(Quadruple.one());                                   // -1 + a little
      for (int k = 1 + random.nextInt(3); k > 0; k--) minusOne = QuadMath.nextUp(minusOne);
      result.add(named(random.nextBoolean() ? minusOne
                       : Quadruple.add(negated(Quadruple.one()), QuadMath.scalb(new Quadruple(random.nextDouble()), -random.nextInt(128)))));
    }
    return result.stream().filter(v -> !(v.getPayload().isNegative() && unbiasedExponent(v.getPayload()) >= 0))
                          .map(DataHelpers::copy);
  } // public static Stream<Named<Quadruple>> log1pValues() {

  /** @return {@code q} ± a few ulps, or {@code q} ± a random value below {@code q * 2^-shift} */
  private static Quadruple near(Quadruple q, Random random, int shift) {
    if (random.nextBoolean()) {
      Quadruple r = new Quadruple(q);
      for (int i = random.nextInt(4); i > 0; i--) r = random.nextBoolean() ? QuadMath.nextUp(r) : QuadMath.nextDown(r);
      return r;
    }
    return Quadruple.add(q, QuadMath.scalb(new Quadruple(random.nextDouble() - 0.5).multiply(q), -shift));
  }

}
