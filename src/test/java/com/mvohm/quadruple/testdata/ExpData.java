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
 * Data for {@code ExpTest}: finite arguments of {@code exp} and {@code expm1}.
 * <ul>
 *   <li>random values with exponents from -10 to 5, small ones (exponents -140..-4), tiny and subnormal ones,
 *   large ones (exponents 6..31, including those beyond the overflow threshold);</li>
 *   <li>values near the overflow threshold {@code ln(MAX_VALUE)}, near the thresholds of subnormal results
 *   ({@code ln(MIN_NORMAL)}) and of zero results ({@code ln(MIN_VALUE)});</li>
 *   <li>values near {@code k ln(2)} (results near powers of two), near the boundaries of the argument reduction
 *   {@code (n + 1/2) ln(2)/256}, near {@code ±1/16} (where {@code expm1} changes the method) and near {@code -100}.</li>
 * </ul>
 */
public class ExpData {

  private static final int RANDOM_COUNT    = scaled(3000);
  private static final int SMALL_COUNT     = scaled(1500);
  private static final int TINY_COUNT      = scaled(300);
  private static final int LARGE_COUNT     = scaled(1500);
  private static final int THRESHOLD_COUNT = scaled(300);
  private static final int NEAR_COUNT      = scaled(600);

  public static Stream<Named<Quadruple>> values() {
    final List<Named<Quadruple>> result = new ArrayList<>();
    final Random random = new Random(RandomGenerator.DEFAULT_RANDOM_SEED);
    for (int i = 0; i < RANDOM_COUNT; i++) result.add(named(randomNormal(random, random.nextInt(16) - 10)));
    for (int i = 0; i < SMALL_COUNT; i++)  result.add(named(randomNormal(random, random.nextInt(137) - 140)));
    for (int i = 0; i < TINY_COUNT; i++)   result.add(named(randomNormal(random, -141 - random.nextInt(EXPONENT_BIAS - 141))));
    for (int i = 0; i < TINY_COUNT / 2; i++)
      result.add(named(new Quadruple(random.nextBoolean(), 0, random.nextLong() >>> random.nextInt(64), random.nextLong())));
    for (int i = 0; i < LARGE_COUNT; i++)  result.add(named(randomNormal(random, 6 + random.nextInt(26))));

    final Quadruple ln2 = new Quadruple(QuadMath.LN2);
    for (final long k: new long[] {0x8000_0000L, 1 - 0x7FFF_FFFFL, -0x7FFF_FFFFL - 127, -0x7FFF_FFFFL - 128}) {
      final Quadruple threshold = Quadruple.multiply(ln2, k);     // ~ln(2^k): ln(MAX), ln(MIN_NORMAL), ln(MIN_VALUE) and below
      for (int i = 0; i < THRESHOLD_COUNT; i++)
        result.add(named(near(threshold, random)));
    }

    for (int i = 0; i < NEAR_COUNT; i++) {
      result.add(named(near(Quadruple.multiply(ln2, random.nextInt(2001) - 1000), random)));            // k ln 2
      final double n = random.nextInt(200_001) - 100_000 + 0.5;                                         // (n + 1/2) ln2 / 256
      result.add(named(near(Quadruple.multiply(ln2, n).divide(256), random)));
      result.add(named(near(new Quadruple(random.nextBoolean() ? 0.0625 : -0.0625), random)));
      result.add(named(near(new Quadruple(-100), random)));
    }
    return result.stream().map(DataHelpers::copy);
  } // public static Stream<Named<Quadruple>> values() {

  /** @return a value differing from {@code q} by a random amount from a few ulps to ~1 */
  private static Quadruple near(Quadruple q, Random random) {
    final int steps = random.nextInt(3);
    if (random.nextBoolean()) {
      Quadruple r = new Quadruple(q);
      for (int i = 0; i < steps; i++) r = random.nextBoolean() ? QuadMath.nextUp(r) : QuadMath.nextDown(r);
      return r;
    }
    return Quadruple.add(q, QuadMath.scalb(new Quadruple(random.nextDouble() - 0.5), -random.nextInt(130)));
  }

}
