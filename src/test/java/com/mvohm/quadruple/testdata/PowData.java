package com.mvohm.quadruple.testdata;

import static com.mvohm.quadruple.Quadruple.EXPONENT_BIAS;
import static com.mvohm.quadruple.testdata.DataHelpers.*;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.stream.Stream;

import org.junit.jupiter.params.provider.Arguments;

import com.mvohm.quadruple.QuadMath;
import com.mvohm.quadruple.Quadruple;
import com.mvohm.quadruple.testdata.generators.RandomGenerator;

/**
 * Data for {@code PowTest}: pairs {@code (x, y)} of finite non-zero values, {@code x > 0} or an integer {@code y}.
 * <ul>
 *   <li>random {@code x} and {@code y} with moderate exponents;</li>
 *   <li>{@code x} close to 1 ({@code 1 ± 2^-k}, {@code k} up to 128) with large {@code y}, so that {@code y ln x} is moderate;</li>
 *   <li>{@code y ln x} close to the limits of the range (overflow, subnormal results, underflow to zero),
 *       also exact subnormal results {@code M^y * 2^(y e)}, some of them midpoints;</li>
 *   <li>integer {@code y = 2..40} and {@code x = ±M * 2^e} with an odd {@code M} of about {@code 130/y} bits,
 *       so that {@code x^y} is representable, or is a midpoint (130-bit odd significand), or is slightly longer;</li>
 *   <li>large integer {@code y}, positive and negative, with {@code x} of both signs;</li>
 *   <li>{@code x = ±2^k} with integer {@code y}: around the minimum subnormal value (including the midpoint between it and 0)
 *       and the maximum value;</li>
 *   <li>{@code x = W^2}, {@code y = 1.5} etc. with dyadic results, some of them midpoints;</li>
 *   <li>tiny and subnormal {@code y}, subnormal {@code x}.</li>
 * </ul>
 */
public class PowData {

  private static final int GENERAL_COUNT   = scaled(2000);
  private static final int NEAR_ONE_COUNT  = scaled(1000);
  private static final int LIMITS_COUNT    = scaled(800);
  private static final int EXACT_COUNT     = scaled(1500);
  private static final int LARGE_INT_COUNT = scaled(800);
  private static final int DYADIC_COUNT    = scaled(200);
  private static final int TINY_COUNT      = scaled(300);

  /** The exponent of the minimum subnormal value */
  private static final long MIN_EXPONENT = 1L - EXPONENT_BIAS - 128;

  public static Stream<Arguments> arguments() {
    final List<Arguments> result = new ArrayList<>();
    final Random random = new Random(RandomGenerator.DEFAULT_RANDOM_SEED);

    for (int i = 0; i < GENERAL_COUNT; i++)
      add(result, abs(randomNormal(random, random.nextInt(81) - 40)), randomNormal(random, random.nextInt(27) - 20));

    for (int i = 0; i < NEAR_ONE_COUNT; i++) {
      final int k = 1 + random.nextInt(128);
      Quadruple x = Quadruple.add(Quadruple.one(), QuadMath.scalb(new Quadruple(random.nextDouble() - 0.5), -k));
      if (random.nextInt(8) == 0)
        x = random.nextBoolean() ? QuadMath.nextUp(Quadruple.one()) : QuadMath.nextDown(Quadruple.one());
      add(result, x, randomNormal(random, k + random.nextInt(56) - 30));
    }

    for (int i = 0; i < LIMITS_COUNT; i++) {
      Quadruple x = abs(randomNormal(random, random.nextInt(121) - 60));
      if (QuadMath.getExponent(x) == 0) x = Quadruple.two();
      final double target = (random.nextBoolean() ? 1 : -1) * (1.4885e9 + (random.nextDouble() - 0.5) * 2e7);
      add(result, x, new Quadruple(target).divide(QuadMath.log(x)));
    }

    for (int i = 0; i < LIMITS_COUNT; i++) {                  // Subnormal results and those close to MAX_VALUE
      Quadruple x = abs(randomNormal(random, random.nextInt(121) - 60));
      if (QuadMath.getExponent(x) == 0) x = Quadruple.two();
      final double exponent = random.nextBoolean() ? MIN_EXPONENT - 2 + random.nextDouble() * 132
                                                   : EXPONENT_BIAS - 2 + random.nextDouble() * 3;
      add(result, x, new Quadruple(exponent).multiply(QuadMath.LN2).divide(QuadMath.log(x)));
    }

    for (int i = 0; i < LIMITS_COUNT / 2; i++) {              // Exact subnormal results M^y * 2^(y e), some of them midpoints
      final int y = new int[] {2, 3, 4, 5, 15, 25}[random.nextInt(6)];
      final int bits = 2 + random.nextInt(130 / y - 1);
      final BigInteger m = new BigInteger(bits - 1, random).setBit(bits - 1).setBit(0);
      final long e = Math.floorDiv(MIN_EXPONENT - 1 + (random.nextBoolean() ? 0 : random.nextInt(129) - 2), y);
      final Quadruple x = QuadMath.scalb(new Quadruple(new BigDecimal(m)), (int)e);
      add(result, random.nextBoolean() ? x : negated(x), new Quadruple(y));
    }

    for (int i = 0; i < EXACT_COUNT; i++) {
      final int y = random.nextInt(3) == 0 ? 2 + random.nextInt(39) : 2 + random.nextInt(5);
      final int bits = Math.max(2, (130 + y - 1) / y + random.nextInt(4) - 2);
      final BigInteger m = new BigInteger(bits - 1, random).setBit(bits - 1).setBit(0);
      final long e = random.nextInt(3) == 0 ? random.nextInt(2_000_000_000 / y) - 1_000_000_000 / y : random.nextInt(201) - 100;
      final Quadruple x = QuadMath.scalb(new Quadruple(new BigDecimal(m)), (int)(e - bits));
      add(result, random.nextBoolean() ? x : negated(x), new Quadruple(y));
    }

    for (int i = 0; i < LARGE_INT_COUNT; i++) {
      final long n = random.nextLong() >> random.nextInt(64);
      final Quadruple x = random.nextBoolean() ? abs(randomNormal(random, random.nextInt(21) - 10))
                          : Quadruple.add(Quadruple.one(), QuadMath.scalb(new Quadruple(random.nextDouble() - 0.5), -1 - random.nextInt(64)));
      if (n != 0)
        add(result, random.nextBoolean() ? x : negated(x), new Quadruple(n));
    }

    for (int k = 1; k <= 7; k++) {                            // x = 2^±k, 2^(yk) around MIN_VALUE and MAX_VALUE
      for (final long target: new long[] {MIN_EXPONENT - 3, MIN_EXPONENT - 2, MIN_EXPONENT - 1, MIN_EXPONENT, MIN_EXPONENT + 1,
                                          MIN_EXPONENT + 127, MIN_EXPONENT + 128, MIN_EXPONENT + 129,
                                          EXPONENT_BIAS - 1, EXPONENT_BIAS, EXPONENT_BIAS + 1}) {
        if (target % k != 0) continue;
        for (final int sign: new int[] {1, -1}) {
          final Quadruple x = QuadMath.scalb(Quadruple.one(), sign * k);
          add(result, x, new Quadruple(sign * target / k));
          add(result, negated(x), new Quadruple(sign * target / k));
        }
      }
    }
    for (int i = 0; i < 100; i++) {                           // 3 * 2^k, a midpoint between subnormal values is impossible, but close
      final Quadruple x = QuadMath.scalb(new Quadruple(3), -1 - random.nextInt(1 << 20));
      add(result, x, new Quadruple((MIN_EXPONENT - random.nextInt(4)) / QuadMath.getExponent(x)));
    }

    for (int i = 0; i < DYADIC_COUNT; i++) {                  // (W^2)^(3/2) = W^3, (W^4)^(3/4) = W^3 etc.
      final int bits = 43 + random.nextInt(2);                // W^3 has ~130 bits
      final BigInteger w = new BigInteger(bits - 1, random).setBit(bits - 1).setBit(0);
      final Quadruple w2 = new Quadruple(new BigDecimal(w.pow(2)));
      add(result, QuadMath.scalb(w2, 2 * (random.nextInt(201) - 100)), new Quadruple(random.nextBoolean() ? 1.5 : 0.5));
      final BigInteger v = new BigInteger(31, random).setBit(31).setBit(0);
      add(result, new Quadruple(new BigDecimal(v.pow(4))), new Quadruple(random.nextBoolean() ? 0.75 : -0.25));
    }

    for (int i = 0; i < TINY_COUNT; i++) {
      final Quadruple x = abs(randomNormal(random, random.nextInt(2001) - 1000));
      add(result, x, randomNormal(random, -100 - random.nextInt(400)));
      add(result, x, randomNormal(random, -random.nextInt(EXPONENT_BIAS - 1)));
      add(result, x, new Quadruple(random.nextBoolean(), 0, random.nextLong() >>> random.nextInt(64), random.nextLong()));
      final Quadruple subnormal = new Quadruple(false, 0, random.nextLong() >>> random.nextInt(64), random.nextLong());
      add(result, subnormal, new Quadruple(random.nextDouble() * 2.4 - 1.2));
    }
    return result.stream();
  } // public static Stream<Arguments> arguments() {

  private static void add(List<Arguments> list, Quadruple x, Quadruple y) {
    if (x.isZero() || y.isZero() || x.isInfinite() || y.isInfinite())
      return;
    list.add(Arguments.of(new Quadruple(x), new Quadruple(y)));
  }

}
