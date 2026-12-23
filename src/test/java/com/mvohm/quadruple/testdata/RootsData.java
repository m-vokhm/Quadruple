package com.mvohm.quadruple.testdata;

import static com.mvohm.quadruple.Quadruple.EXPONENT_BIAS;
import static com.mvohm.quadruple.testdata.DataHelpers.*;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.stream.Stream;

import org.junit.jupiter.api.Named;
import org.junit.jupiter.params.provider.Arguments;

import com.mvohm.quadruple.QuadMath;
import com.mvohm.quadruple.Quadruple;
import com.mvohm.quadruple.testdata.generators.RandomGenerator;
import com.mvohm.quadruple.testutil.ExactValue;

/**
 * Data for {@code RootsTest}: arguments of {@code hypot} and {@code cbrt}.
 * <p>
 * {@code hypot(x, y)} can be exactly a midpoint between two adjacent Quadruple values: for {@code m > n} of opposite
 * parity, {@code (m^2 - n^2, 2mn, m^2 + n^2)} is a Pythagorean triple with an odd hypotenuse; with the hypotenuse
 * of 130 bits and the legs of no more than 129 bits, the hypotenuse is a midpoint. Such triples are scaled by random
 * powers of two. Besides, random pairs with various differences of exponents (including the threshold of 70 bits,
 * beyond which the result is just the greater argument), subnormal values, values near the overflow threshold,
 * and values whose mantissas are runs of ones and zeros (they make long chains of carries in the computation).
 * <p>
 * The cube root can't be exactly a midpoint, and constructing arguments whose roots are very close to midpoints
 * is not easy (unlike square roots), so the data are random values over the whole range, subnormal values,
 * exact cubes, the cubes of midpoints rounded to Quadruple (whose roots are within ~1/3 ulp of the midpoints),
 * and values whose mantissas are runs of ones and zeros.
 */
public class RootsData {

  private static final int HYPOT_RANDOM_COUNT    = scaled(5000);
  private static final int PYTHAGOREAN_COUNT     = scaled(1500);
  private static final int HYPOT_SUBNORMAL_COUNT = scaled(1000);
  private static final int HYPOT_OVERFLOW_COUNT  = scaled(300);
  private static final int HYPOT_PATTERN_COUNT   = scaled(3000);
  private static final int CBRT_RANDOM_COUNT     = scaled(5000);
  private static final int CBRT_EXACT_COUNT      = scaled(1000);
  private static final int CBRT_MIDPOINT_COUNT   = scaled(2000);
  private static final int CBRT_PATTERN_COUNT    = scaled(2000);

  private static final long MAX_EXPONENT = 0xFFFF_FFFEL - EXPONENT_BIAS;

  /** Pairs {@code (x, y)}, with the differences of exponents up to 190 (larger ones are checked separately) */
  public static Stream<Arguments> hypotArguments() {
    final List<Arguments> result = new ArrayList<>();
    final Random random = new Random(RandomGenerator.DEFAULT_RANDOM_SEED);

    for (int i = 0; i < HYPOT_RANDOM_COUNT; i++) {
      final long ex = random.nextInt(2001) - 1000;
      final long distance = switch (random.nextInt(4)) {
        case 0  -> random.nextInt(5);
        case 1  -> 60 + random.nextInt(20);                     // Around the shortcut threshold
        case 2  -> random.nextInt(191);
        default -> random.nextInt(140);
      };
      result.add(pair(randomNormal(random, ex), randomNormal(random, ex - distance), random));
    }

    int added = 0;
    for (int attempts = 0; added < PYTHAGOREAN_COUNT && attempts < PYTHAGOREAN_COUNT * 20; attempts++) {
      final BigInteger m = new BigInteger(65, random).setBit(64), n = new BigInteger(64 + random.nextInt(2), random);
      if (m.compareTo(n) <= 0 || m.testBit(0) == n.testBit(0)) continue;
      final BigInteger a = m.pow(2).subtract(n.pow(2)), b = m.multiply(n).shiftLeft(1), c = m.pow(2).add(n.pow(2));
      if (c.bitLength() != 130 || a.bitLength() > 129 || b.bitLength() - b.getLowestSetBit() > 129) continue;
      final long scale = random.nextInt(2001) - 1000;
      final Quadruple x = toQuadruple(ExactValue.of(false, a, scale)), y = toQuadruple(ExactValue.of(false, b, scale));
      added++;
      result.add(pair(x, y, random));
      result.add(pair(QuadMath.nextUp(x), y, random));         // Near the midpoint, on both sides
      result.add(pair(x, QuadMath.nextDown(y), random));
    }

    for (int i = 0; i < HYPOT_SUBNORMAL_COUNT; i++) {
      final Quadruple x = subnormal(random);
      final Quadruple y = switch (random.nextInt(3)) {
        case 0  -> subnormal(random);
        case 1  -> randomNormal(random, 1 - EXPONENT_BIAS + random.nextInt(4));
        default -> new Quadruple(random.nextBoolean(), 0, random.nextLong(), random.nextLong());   // Near MIN_NORMAL
      };
      result.add(pair(x, y, random));
    }

    for (int i = 0; i < HYPOT_PATTERN_COUNT; i++) {
      final long ex = random.nextInt(2001) - 1000;
      result.add(pair(patternedNormal(random, ex), patternedNormal(random, ex - random.nextInt(random.nextBoolean() ? 3 : 72)), random));
    }

    // Mantissas whose squares (as computed by the implementation) have a rare carry into their bits 256 and up,
    // found by solving for it: the upper words are the fractional bits of sqrt(2) and sqrt(3)
    for (final long[] mantissa: new long[][] {{0x6a09_e667_f3bc_c908L, 0xf73a_3f12_9870_57d0L},
                                              {0xbb67_ae85_84ca_a73bL, 0x43d7_1a74_48b3_43a4L}})
      for (int i = 0; i < 20; i++) {
        final long ex = random.nextInt(2001) - 1000;
        final Quadruple x = new Quadruple(false, (int)(EXPONENT_BIAS + ex), mantissa[0], mantissa[1]);
        result.add(pair(x, randomNormal(random, ex - random.nextInt(72)), random));
        result.add(pair(randomNormal(random, ex + random.nextInt(72)), x, random));
      }

    for (int i = 0; i < HYPOT_OVERFLOW_COUNT; i++) {
      final Quadruple x = randomNormal(random, MAX_EXPONENT - random.nextInt(2));
      result.add(pair(x, random.nextBoolean() ? new Quadruple(x) : randomNormal(random, MAX_EXPONENT - random.nextInt(140)), random));
    }
    result.add(pair(Quadruple.maxValue(), Quadruple.maxValue(), random));
    result.add(pair(Quadruple.minValue(), Quadruple.minValue(), random));
    result.add(pair(Quadruple.one(), new Quadruple(), random));
    result.add(pair(new Quadruple(3), new Quadruple(4), random));
    return result.stream();
  } // public static Stream<Arguments> hypotArguments() {

  /** Pairs {@code (x, y)} with the differences of exponents from 200 to 2^31 */
  public static Stream<Arguments> hypotFarArguments() {
    final List<Arguments> result = new ArrayList<>();
    final Random random = new Random(RandomGenerator.DEFAULT_RANDOM_SEED + 1);
    final long minLsbExponent = 1 - EXPONENT_BIAS - 128;          // The exponent of MIN_VALUE
    for (int i = 0; i < scaled(1000); i++) {
      final long ex = random.nextInt(EXPONENT_BIAS) - EXPONENT_BIAS / 2;
      final Quadruple x = randomNormal(random, ex);
      final long distance = 200 + (random.nextBoolean() ? random.nextInt(1000) : random.nextInt(Integer.MAX_VALUE));
      if (ex - distance >= 1 - EXPONENT_BIAS)
        result.add(pair(x, randomNormal(random, ex - distance), random));
      else if (ex - 200 >= minLsbExponent + 63)                    // A subnormal value with mantHi == 0, far enough
        result.add(pair(x, new Quadruple(random.nextBoolean(), 0, 0, random.nextLong() | 1), random));
    }
    return result.stream();
  }

  /** Arguments of {@code cbrt} */
  public static Stream<Named<Quadruple>> cbrtArguments() {
    final List<Named<Quadruple>> result = new ArrayList<>();
    final Random random = new Random(RandomGenerator.DEFAULT_RANDOM_SEED + 2);
    new RandomGenerator().quadruples(CBRT_RANDOM_COUNT).forEach(q -> result.add(named(q)));
    for (int i = 0; i < CBRT_RANDOM_COUNT / 2; i++)
      result.add(named(randomNormal(random, random.nextInt(2001) - 1000)));
    for (int i = 0; i < CBRT_RANDOM_COUNT / 4; i++)
      result.add(named(subnormal(random)));
    for (int i = 0; i < CBRT_EXACT_COUNT; i++) {                // c^3 for c of up to 43 bits
      final BigInteger c = new BigInteger(1 + random.nextInt(43), random).setBit(0);
      final ExactValue cube = ExactValue.of(random.nextBoolean(), c.pow(3), 3L * (random.nextInt(2001) - 1000));
      result.add(Named.of("exact cube " + c, toQuadruple(cube)));
    }
    for (int i = 0; i < CBRT_MIDPOINT_COUNT; i++) {             // round(M^3) for a midpoint M
      final BigInteger m = new BigInteger(129, random).setBit(129).setBit(0);
      final ExactValue cube = ExactValue.of(random.nextBoolean(), m.pow(3), 3L * (random.nextInt(2001) - 1000) - 3 * 129);
      result.add(named(cube.round().rounded()));
    }
    for (int i = 0; i < CBRT_PATTERN_COUNT; i++)
      result.add(named(patternedNormal(random, random.nextInt(2001) - 1000)));
    for (int i = 0; i < CBRT_EXACT_COUNT / 4; i++) {            // Just below 2^(3j): the root may round up to 2^j
      Quadruple q = new Quadruple(random.nextBoolean(), (int)(EXPONENT_BIAS + 3L * (random.nextInt(2001) - 1000)), 0, 0);
      for (int steps = 1 + random.nextInt(3); steps > 0; steps--)
        q = QuadMath.nextDown(abs(q));
      result.add(named(q));
    }
    result.add(named(Quadruple.maxValue()));
    result.add(named(Quadruple.minValue()));
    result.add(named(Quadruple.minNormal()));
    result.add(named(new Quadruple(false, 0, -1, -1)));
    result.add(named(Quadruple.two()));
    result.add(named(new Quadruple(false, (int)(EXPONENT_BIAS + 2), -1, -1)));   // 8 - ulp
    result.add(named(new Quadruple(false, (int)(EXPONENT_BIAS + 3), 0, 1)));     // 8 + ulp
    return result.stream().map(DataHelpers::copy);
  } // public static Stream<Named<Quadruple>> cbrtArguments() {

  /** A random subnormal value with a random sign */
  private static Quadruple subnormal(Random random) {
    final long mantHi = random.nextLong() >>> random.nextInt(64);
    final long mantLo = mantHi == 0 ? random.nextLong() >>> random.nextInt(64) | 1 : random.nextLong();
    return new Quadruple(random.nextBoolean(), 0, mantHi, mantLo);
  }

  /** The pair with random signs and in a random order */
  private static Arguments pair(Quadruple x, Quadruple y, Random random) {
    if (random.nextBoolean()) x = negated(x);
    if (random.nextBoolean()) y = negated(y);
    return random.nextBoolean() ? Arguments.of(x, y) : Arguments.of(y, x);
  }


}
