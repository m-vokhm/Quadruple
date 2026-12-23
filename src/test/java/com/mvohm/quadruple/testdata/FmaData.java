package com.mvohm.quadruple.testdata;

import static com.mvohm.quadruple.Quadruple.EXPONENT_BIAS;
import static com.mvohm.quadruple.testdata.DataHelpers.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.stream.Stream;

import org.junit.jupiter.params.provider.Arguments;

import com.mvohm.quadruple.QuadMath;
import com.mvohm.quadruple.Quadruple;
import com.mvohm.quadruple.testdata.generators.RandomGenerator;
import com.mvohm.quadruple.testutil.ExactValue;

/**
 * Data for {@code FmaTest}: triples {@code (a, b, c)} of finite values.
 * <ul>
 *   <li>random values, with the exponent of {@code c} at various distances from that of the product: close
 *   (cancellation), around 128, around -189 and 61 (where the lesser addend, {@code c} or the product, starts
 *   to get below the 320-bit window of the implementation and is replaced with a sticky bit), far away;</li>
 *   <li>the same with mantissas that are runs of ones and zeros (they make long chains of carries in the computation);</li>
 *   <li>{@code c} equal to the negated rounded product, or close to it (the result is the rounding error of the product);</li>
 *   <li>{@code c} making the exact result a midpoint between two adjacent Quadruple values, or very close to it;</li>
 *   <li>products that are exact midpoints with a tiny {@code c} that decides the rounding;</li>
 *   <li>subnormal operands and results, results near the overflow threshold, zero {@code c}.</li>
 * </ul>
 * Special values are tested by {@code FmaTest} separately.
 */
public class FmaData {

  private static final int RANDOM_COUNT       = scaled(6000);
  private static final int CANCELLATION_COUNT = scaled(1500);
  private static final int MIDPOINT_COUNT     = scaled(2000);
  private static final int SUBNORMAL_COUNT    = scaled(1500);
  private static final int OVERFLOW_COUNT     = scaled(500);
  private static final int STICKY_COUNT       = scaled(300);
  private static final int PATTERN_COUNT      = scaled(3000);

  /** The maximum unbiased exponent of finite values */
  private static final long MAX_EXPONENT = 0xFFFF_FFFEL - EXPONENT_BIAS;
  private static final long MIN_EXPONENT = 1 - EXPONENT_BIAS;

  public static Stream<Arguments> triples() {
    final List<Arguments> result = new ArrayList<>();
    final Random random = new Random(RandomGenerator.DEFAULT_RANDOM_SEED);

    for (int i = 0; i < RANDOM_COUNT + PATTERN_COUNT; i++) {
      final boolean patterned = i >= RANDOM_COUNT;
      final Quadruple a = normal(random, random.nextInt(401) - 200, patterned), b = normal(random, random.nextInt(401) - 200, patterned);
      final long distance = switch (random.nextInt(7)) {
        case 0  -> random.nextInt(7) - 3;
        case 1  -> random.nextInt(601) - 300;
        case 2  -> (random.nextBoolean() ? 1 : -1) * (124 + random.nextInt(10));
        case 3  -> random.nextBoolean() ? -192 + random.nextInt(7) : 58 + random.nextInt(7);
        case 4  -> (random.nextBoolean() ? 1 : -1) * (random.nextInt(1_000_000) + 300);
        case 5  -> (random.nextBoolean() ? 1 : -1) * (250 + random.nextInt(16));
        default -> random.nextInt(260) - 130;
      };
      result.add(triple(a, b, normal(random, unbiasedExponent(a) + unbiasedExponent(b) + distance, patterned)));
    }

    for (int i = 0; i < CANCELLATION_COUNT; i++) {
      final Quadruple a = randomNormal(random, random.nextInt(401) - 200), b = randomNormal(random, random.nextInt(401) - 200);
      Quadruple c = Quadruple.multiply(a, b).negate();
      for (int k = random.nextInt(7) - 3; k != 0; k -= Integer.signum(k))
        c = k > 0 ? QuadMath.nextUp(c) : QuadMath.nextDown(c);
      result.add(triple(a, b, c));
    }

    int added = 0;
    for (int attempts = 0; added < MIDPOINT_COUNT && attempts < MIDPOINT_COUNT * 10; attempts++) {
      final Quadruple a = randomNormal(random, random.nextInt(401) - 200), b = randomNormal(random, random.nextInt(401) - 200);
      final Quadruple c = midpointAddend(a, b, random.nextBoolean());
      if (c == null) continue;
      added++;
      result.add(triple(a, b, c));
      result.add(triple(a, b, QuadMath.nextUp(c)));               // Just off the midpoint, on both sides
      result.add(triple(a, b, QuadMath.nextDown(c)));
    }

    for (int i = 0; i < SUBNORMAL_COUNT; i++) {
      final long productExponent = MIN_EXPONENT - random.nextInt(200) + 40;   // Around the subnormal range
      final long ea = productExponent - MIN_EXPONENT - 1 - random.nextInt(1000);    // b is normal
      final Quadruple a = randomNormal(random, ea), b = randomNormal(random, productExponent - ea);
      final Quadruple c = switch (random.nextInt(4)) {
        case 0  -> new Quadruple(random.nextBoolean(), 0, random.nextLong() >>> random.nextInt(64), random.nextLong());
        case 1  -> random.nextBoolean() ? new Quadruple() : negated(new Quadruple());
        case 2  -> Quadruple.multiply(a, b).negate();
        default -> randomNormal(random, MIN_EXPONENT + random.nextInt(10));
      };
      result.add(triple(a, b, c));
      // A subnormal factor with a large other one
      final Quadruple s = new Quadruple(random.nextBoolean(), 0, random.nextLong() >>> random.nextInt(64), random.nextLong());
      result.add(triple(s, randomNormal(random, random.nextInt(EXPONENT_BIAS)), randomNormal(random, random.nextInt(2001) - 1000)));
    }

    for (int i = 0; i < OVERFLOW_COUNT; i++) {
      final long ea = 2 + random.nextInt(1000);                                     // b is finite
      final Quadruple a = randomNormal(random, ea), b = randomNormal(random, MAX_EXPONENT - ea - 1 + random.nextInt(3));
      final Quadruple c = switch (random.nextInt(3)) {
        case 0  -> random.nextBoolean() ? Quadruple.maxValue() : negated(Quadruple.maxValue());
        case 1  -> randomNormal(random, MAX_EXPONENT - random.nextInt(3));
        default -> randomNormal(random, random.nextInt(2001) - 1000);
      };
      result.add(triple(a, b, c));
    }

    // The product is exactly a midpoint, (1 + 2^-64) * (1 + 2^-65) = 1 + 2^-64 + 2^-65 + 2^-129, scaled;
    // a tiny c far below it (where it becomes a sticky bit) decides the rounding
    for (int i = 0; i < STICKY_COUNT; i++) {
      final long ea = random.nextInt(2001) - 1000, eb = random.nextInt(2001) - 1000;
      final Quadruple a = new Quadruple(random.nextBoolean(), (int)(EXPONENT_BIAS + ea), 1, 0);
      final Quadruple b = new Quadruple(random.nextBoolean(), (int)(EXPONENT_BIAS + eb), 0, 0x8000_0000_0000_0000L);
      final long gap = 130 + random.nextInt(random.nextBoolean() ? 200 : 100_000);
      result.add(triple(a, b, randomNormal(random, ea + eb - gap)));
    }

    // Triples that make rare carries in the implementation (a sum word of all ones with a carry into it),
    // found by a search over values with patterned mantissas
    final long[][] rare = {     // {negative, exponent, mantHi, mantLo} of a, b, c
      {1, 0x7fff_fff9L, 0x0000_0000_0000_0003L, 0xffff_ffff_ffff_ffffL,   1, 0x8000_000dL, 0xffff_ffff_ffff_fffeL, 0xeeb9_39c5_a1b3_312bL,
       1, 0x7fff_ff5aL, 0xffff_ffff_ffff_ffffL, 0x4000_000f_f1ff_ffffL},
      {1, 0x7fff_ffeeL, 0xffff_ffff_ffff_ffffL, 0x0000_0000_0000_0002L,   0, 0x8000_0012L, 0xffff_ffff_ffff_ffffL, 0xffff_ffff_ffff_ffffL,
       1, 0x8000_0077L, 0xffff_ffff_ffff_ffc0L, 0x0000_0000_0000_0000L},
      {1, 0x7fff_fff6L, 0xffff_ffff_ffff_ffffL, 0x0000_0000_0000_0101L,   1, 0x7fff_fff8L, 0xffff_ffff_ffff_ffffL, 0xffff_ffff_ffff_ff00L,
       0, 0x8000_0007L, 0x4f16_63ad_96f6_683cL, 0xffff_ffff_ffff_ff7eL},
      {1, 0x7fff_ffebL, 0x0000_0000_0000_0002L, 0xffff_ffff_ffff_ffffL,   0, 0x7fff_ffebL, 0xffff_ffff_ffff_ffffL, 0xed26_2c05_8cdb_1e13L,
       0, 0x7fff_ffd4L, 0xffff_ffff_ffff_ffffL, 0x0000_0000_000f_01feL},
      {1, 0x7fff_fff8L, 0xffff_ffff_ffff_ffffL, 0xffff_ffff_ffff_ffffL,   0, 0x7fff_fff3L, 0xffff_ffff_ffff_ffffL, 0x8fd9_a6d3_184f_5601L,
       1, 0x7fff_ff82L, 0xffff_ffff_ffff_ffffL, 0xffff_ffff_ffff_ffffL},
      {1, 0x7fff_fff9L, 0xffff_ffff_ffff_ffffL, 0xffff_ffff_ffff_ffffL,   1, 0x7fff_fff5L, 0xffff_ffff_ffff_ffffL, 0x0414_bced_2f91_ef41L,
       0, 0x7fff_ffa8L, 0xffff_ffff_ffff_ffffL, 0xffff_ffff_ffff_ffffL},
      {1, 0x7fff_fff2L, 0xffff_ffff_ffff_ffffL, 0xffff_ffff_ffff_ffffL,   1, 0x7fff_ffefL, 0xffff_ffff_ffff_ffffL, 0xa556_3fd0_9489_50e1L,
       0, 0x7fff_ff76L, 0xffff_ffff_ffff_ffffL, 0xffff_ffff_ffff_ffffL},
      {0, 0x7fff_fff6L, 0xffff_ffff_ffff_ffffL, 0x0001_f1ff_ffff_ffdfL,   1, 0x8000_0001L, 0xffff_ffff_ffff_ffffL, 0xffff_ffff_ffff_ffffL,
       1, 0x7fff_ff79L, 0xffff_ffff_ffff_ffffL, 0xc000_0000_000f_ffffL},
    };
    for (final long[] t: rare) {
      final Quadruple[] q = new Quadruple[3];
      for (int k = 0; k < 3; k++)
        q[k] = new Quadruple(t[4 * k] != 0, (int)t[4 * k + 1], t[4 * k + 2], t[4 * k + 3]);
      result.add(triple(q[0], q[1], q[2]));
    }

    for (final Quadruple c: new Quadruple[] {new Quadruple(), negated(new Quadruple())})
      for (int i = 0; i < 100; i++)
        result.add(triple(randomNormal(random, random.nextInt(401) - 200), randomNormal(random, random.nextInt(401) - 200), c));

    return result.stream();
  } // public static Stream<Arguments> triples() {

  private static Quadruple normal(Random random, long exponent, boolean patterned) {
    return patterned ? patternedNormal(random, exponent) : randomNormal(random, exponent);
  }

  /**
   * @return {@code c} such that {@code a * b + c} is exactly the midpoint between the rounded product and its neighbor
   * (above it if {@code up}, by magnitude), or null if such {@code c} is not representable
   */
  private static Quadruple midpointAddend(Quadruple a, Quadruple b, boolean up) {
    final ExactValue product = ExactValue.of(a).multiply(ExactValue.of(b));
    final Quadruple rounded = Quadruple.multiply(a, b);
    final ExactValue half = ExactValue.of(QuadMath.ulp(rounded)).multiply(pow2(-1));
    final ExactValue roundedValue = ExactValue.of(rounded);
    final ExactValue midpoint = up == rounded.isNegative() ? roundedValue.subtract(half) : roundedValue.add(half);
    final ExactValue.Rounding<Quadruple> c = midpoint.subtract(product).round();
    return c.exact() ? c.rounded() : null;
  }

  private static Arguments triple(Quadruple a, Quadruple b, Quadruple c) {
    return Arguments.of(a, b, c);
  }

}
