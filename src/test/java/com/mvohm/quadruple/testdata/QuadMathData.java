package com.mvohm.quadruple.testdata;

import static com.mvohm.quadruple.Quadruple.EXPONENT_BIAS;
import static com.mvohm.quadruple.testdata.DataHelpers.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.stream.Stream;

import org.junit.jupiter.api.Named;
import org.junit.jupiter.params.provider.Arguments;

import com.mvohm.quadruple.Quadruple;
import com.mvohm.quadruple.testdata.generators.RandomGenerator;

/**
 * Data for {@code QuadMathTest}: the functions of {@code QuadMath} that are exact or correctly rounded
 * and operate on the binary representation or round values to integers.
 */
public class QuadMathData {

  private static final int RANDOM_COUNT = scaled(3000);
  private static final int SCALB_COUNT  = scaled(3000);

  /**
   * Finite values for rounding to integers: halves, near-integers and values around the boundaries
   * of the number of fractional bits (0, 1, 63, 64, 65, 127, 128), and random values with exponents from -4 to 132
   */
  public static Stream<Named<Quadruple>> valuesToRound() {
    final List<Named<Quadruple>> values = new ArrayList<>();
    for (final double d: new double[] {0.5, 1.5, 2.5, 3.5, -0.5, -1.5, -2.5, 0.25, 0.75, 0.4999999, 0.5000001,
                                       1, 2, 3, 7, -7, 1e-300, 123456789.5, -123456788.5, 0.9999999, 4503599627370496.5})
      values.add(Named.of(Double.toString(d), new Quadruple(d)));
    for (final long e: new long[] {-1, 0, 1, 62, 63, 64, 65, 66, 126, 127, 128, 129})
      for (final boolean negative: new boolean[] {false, true})
        for (final long[] mant: new long[][] {{0, 0}, {-1, -1}, {0, 1}, {0x8000_0000_0000_0000L, 0}, {0, 0x8000_0000_0000_0000L},
                                              {1, 0}, {-1, 0}, {0, -1}, {0x4000_0000_0000_0000L, 1}})
          values.add(named(new Quadruple(negative, (int)(EXPONENT_BIAS + e), mant[0], mant[1])));
    values.add(named(Quadruple.maxValue()));
    values.add(named(Quadruple.minValue()));
    values.add(named(Quadruple.minNormal()));
    values.add(named(negated(Quadruple.minNormal())));
    values.add(named(new Quadruple(true, 0, -1, -1)));                  // the greatest subnormal, negative
    final Random random = new Random(RandomGenerator.DEFAULT_RANDOM_SEED);
    for (int i = 0; i < RANDOM_COUNT; i++)
      values.add(named(randomNormal(random, random.nextInt(137) - 4)));
    return values.stream().map(DataHelpers::copy);
  }

  /** Finite values of all kinds: normal with various exponents, subnormal, extreme ones */
  public static Stream<Named<Quadruple>> finiteValues() {
    final List<Named<Quadruple>> values = new ArrayList<>();
    for (final Quadruple q: new Quadruple[] {Quadruple.one(), Quadruple.two(), Quadruple.maxValue(), Quadruple.minValue(),
                                             Quadruple.minNormal(), new Quadruple(false, 0, -1, -1),
                                             new Quadruple(false, 1, -1, -1), new Quadruple(false, 0, 0, 2),
                                             new Quadruple(false, 0, 1, 0), new Quadruple(false, 0, 0x8000_0000_0000_0000L, 0),
                                             new Quadruple(false, 128, 0, 0), new Quadruple(false, 129, 0, 0),
                                             new Quadruple(false, 65, 0, 0), new Quadruple(false, 66, 0, 0),
                                             new Quadruple(false, -2, 0, 0), new Quadruple(false, -2, -1, -1)}) {
      values.add(named(q));
      values.add(named(negated(q)));
    }
    new RandomGenerator().quadruples(RANDOM_COUNT).forEach(q -> values.add(named(q)));
    final Random random = new Random(RandomGenerator.DEFAULT_RANDOM_SEED + 1);
    for (int i = 0; i < RANDOM_COUNT / 4; i++) {
      final long mantHi = random.nextLong() >>> random.nextInt(64);
      final long mantLo = mantHi == 0? random.nextLong() >>> random.nextInt(64) | 1 : random.nextLong();
      values.add(named(new Quadruple(random.nextBoolean(), 0, mantHi, mantLo)));       // subnormal
    }
    return values.stream().map(DataHelpers::copy);
  }

  /** NaN, infinities and zeros */
  public static Stream<Named<Quadruple>> specialValues() {
    return Stream.of(Named.of("NaN", Quadruple.nan()), Named.of("-NaN", negated(Quadruple.nan())),
                     Named.of("Infinity", Quadruple.positiveInfinity()), Named.of("-Infinity", Quadruple.negativeInfinity()),
                     Named.of("0", new Quadruple()), Named.of("-0", negated(new Quadruple())));
  }

  /**
   * Pairs (value, scale factor) for {@code scalb}: results normal, subnormal (with rounding), near the boundaries
   * of the subnormal range and of the overflow, and the extreme scale factors
   */
  public static Stream<Arguments> scalbArguments() {
    final List<Arguments> result = new ArrayList<>();
    final List<Quadruple> values = new ArrayList<>();
    finiteValues().limit(64).forEach(v -> values.add(v.getPayload()));
    final Random random = new Random(RandomGenerator.DEFAULT_RANDOM_SEED + 2);
    for (int i = 0; i < SCALB_COUNT; i++) {
      final Quadruple q = i % 4 == 0 ? values.get(random.nextInt(values.size())) : randomNormal(random, random.nextInt(201) - 100);
      final long exponent = unbiasedExponent(q);
      final int factor = switch (random.nextInt(6)) {
        case 0  -> random.nextInt(2001) - 1000;                                       // normal result
        case 1  -> (int)(1 - EXPONENT_BIAS - exponent) - random.nextInt(132);         // subnormal, or zero
        case 2  -> (int)(-EXPONENT_BIAS - exponent) - 126 - random.nextInt(5);        // near MIN_VALUE
        case 3  -> (int)Math.min(Integer.MAX_VALUE, 0x7FFF_FFFFL - exponent - 2 + random.nextInt(4)); // near overflow
        case 4  -> random.nextBoolean() ? Integer.MAX_VALUE : Integer.MIN_VALUE;
        default -> (int)(-EXPONENT_BIAS - exponent) + random.nextInt(5);              // near MIN_NORMAL
      };
      result.add(Arguments.of(Named.of(QuadAssertFields.of(q), new Quadruple(q)), factor));
    }
    return result.stream();
  }

  /** The description of a value by its fields (a shortcut for {@code QuadAssert.fieldsOf}) */
  private static final class QuadAssertFields {
    static String of(Quadruple q) { return com.mvohm.quadruple.testutil.QuadAssert.fieldsOf(q); }
  }

}
