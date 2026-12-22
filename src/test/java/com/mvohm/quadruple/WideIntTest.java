package com.mvohm.quadruple;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;

import com.mvohm.quadruple.testdata.DataHelpers;

/**
 * Checks the multiplications of {@link WideInt} against {@code BigInteger}: the general loop and the unrolled
 * versions for 3 words ({@code multiply}) and for 3 and 2 words ({@code multiplyFractions}, the upper half of the product),
 * and {@code series} (Horner's scheme, unrolled for 3 and 4 words, with or without the steps with 3 and 2 words);
 * also {@code shifted}, and the relative errors of {@code divide} and {@code sqrt}.
 * Errors in the carries of the unrolled versions may be too small or too rare to be seen in the results of the functions.
 */
class WideIntTest {

  private static final long[] EDGE_WORDS = {
      0, 1, 2, -1, -2, Long.MIN_VALUE, Long.MAX_VALUE, Long.MIN_VALUE + 1, 0xFFFF_FFFFL, 0x1_0000_0000L,
      0x5555_5555_5555_5555L, 0xAAAA_AAAA_AAAA_AAAAL,
  };

  @Test
  void multiplyShouldGiveFullProduct() {
    final Random random = new Random(201);
    for (int length = 1; length <= 5; length++)
      for (final int otherLength : new int[] {1, 3, length, 8}) {
        final List<long[]> a = factors(random, length), b = factors(random, otherLength);
        for (final long[] x : a)
          for (int k = 0; k < 10; k++) {
            final long[] y = b.get(random.nextInt(b.size()));
            assertThat(WideInt.multiply(x, y)).as("%s * %s", Arrays.toString(x), Arrays.toString(y))
              .isEqualTo(words(value(x).multiply(value(y)), length + otherLength));
          }
      }
  }

  @Test
  void multiplyFractionsShouldGiveUpperHalfOfProduct() {
    final Random random = new Random(202);
    for (final int length : new int[] {2, 3}) {
      final List<long[]> factors = factors(random, length);
      for (final long[] x : factors)
        for (int k = 0; k < 20; k++) {
          final long[] y = factors.get(random.nextInt(factors.size()));
          assertThat(WideInt.multiplyFractions(x, y)).as("%s * %s", Arrays.toString(x), Arrays.toString(y))
            .isEqualTo(words(value(x).multiply(value(y)).shiftRight(64 * length), length));
        }
    }
  }

  /** The relative error of the quotient must be less than {@code 2^-200}: {@code |q b - a| < 2^-200 a} */
  @Test
  void divideShouldHaveRelativeErrorLessThan2ToMinus200() {
    final Random random = new Random(205);
    for (int k = DataHelpers.scaled(20_000); k > 0; k--) {
      final WideInt.Wide a = randomWide(random), b = randomWide(random);
      final WideInt.Wide q = WideInt.divide(a, b, false);
      final long lsb = Math.min(q.lsbExponent() + b.lsbExponent(), a.lsbExponent()) - 200;
      final BigInteger qb = scaled(value(q.words()).multiply(value(b.words())), q.lsbExponent() + b.lsbExponent() - lsb);
      final BigInteger exactA = scaled(value(a.words()), a.lsbExponent() - lsb);
      assertThat(qb.subtract(exactA).abs().shiftLeft(200)).as("%s / %s", a, b).isLessThan(exactA);
    }
  }

  /** The relative error of the root must be less than {@code 2^-200}, so that {@code |q^2 - a| < 2^-199 a} */
  @Test
  void sqrtShouldHaveRelativeErrorLessThan2ToMinus200() {
    final Random random = new Random(206);
    for (int k = DataHelpers.scaled(20_000); k > 0; k--) {
      WideInt.Wide a = randomWide(random);
      if (random.nextInt(8) == 0) {                            // An exact square
        final long[] s = words(randomValue(random, 64 + random.nextInt(128)), 3);
        a = new WideInt.Wide(false, WideInt.multiply(s, s), 2 * (random.nextInt(400) - 200L));
      }
      final WideInt.Wide q = WideInt.sqrt(a);
      final long lsb = Math.min(2 * q.lsbExponent(), a.lsbExponent()) - 200;
      final BigInteger q2 = scaled(value(q.words()).pow(2), 2 * q.lsbExponent() - lsb);
      final BigInteger exactA = scaled(value(a.words()), a.lsbExponent() - lsb);
      assertThat(q2.subtract(exactA).abs().shiftLeft(199)).as("sqrt(%s)", a).isLessThan(exactA);
    }
  }

  /** Positive values of 1 to 8 words with random exponents, including the powers of two and the values of all ones */
  private static WideInt.Wide randomWide(Random random) {
    final int length = 1 + random.nextInt(8);
    final long[] words = switch (random.nextInt(6)) {
      case 0 -> { final long[] w = new long[length]; w[random.nextInt(length)] = 1L << random.nextInt(64); yield w; }
      case 1 -> { final long[] w = new long[length]; Arrays.fill(w, -1); w[length - 1] >>>= random.nextInt(64); yield w; }
      case 2 -> factors(random, length).get(random.nextInt(24 * length));
      default -> words(randomValue(random, 64 * length).setBit(random.nextInt(64 * length)), length);
    };
    if (WideInt.bitLength(words) == 0)
      words[0] = 1;
    return new WideInt.Wide(false, words, random.nextInt(2001) - 1000);
  }

  /** {@code value * 2^shift}, {@code shift >= 0} */
  private static BigInteger scaled(BigInteger value, long shift) {
    return value.shiftLeft((int)shift);
  }

  @Test
  void shiftedShouldGiveFloorOfProductByPowerOfTwo() {
    final Random random = new Random(204);
    for (int k = DataHelpers.scaled(20_000); k > 0; k--) {
      final int length = random.nextInt(8) == 0 ? 24 : 1 + random.nextInt(8), resultLength = 1 + random.nextInt(8);   // 24: TWO_OVER_PI
      final long[] value = random.nextInt(4) == 0 ? factors(random, length).get(random.nextInt(24 * length))
                                                  : words(randomValue(random, 64 * length), length);
      final long shift = switch (random.nextInt(6)) {
        case 0 -> 64L * (random.nextInt(21) - 10);                                     // Whole words
        case 1 -> (random.nextBoolean() ? 1 : -1) * (1L << 40 + random.nextInt(20));   // Far beyond the value
        default -> random.nextInt(1201) - 600;
      };
      final BigInteger v = value(value);
      final BigInteger expected = shift >= 0 ? v.shiftLeft((int)Math.min(shift, 1 << 16)) : v.shiftRight((int)Math.min(-shift, 1 << 16));
      assertThat(WideInt.shifted(value, shift, resultLength)).as("%s * 2^%s", Arrays.toString(value), shift)
        .isEqualTo(words(expected, resultLength));
    }
  }

  /**
   * The coefficients are chosen during the computation of the expected value: {@code c(n) = p +- delta}, where {@code p}
   * is the product of the step, so that the sum of the step is {@code delta}; with the deltas like {@code 1},
   * {@code 2^64 - 1} or {@code 2^128}, the additions and subtractions go through chains of equal or extreme words
   */
  @Test
  void seriesShouldBeHornersScheme() {
    final Random random = new Random(203);
    for (int k = DataHelpers.scaled(3000); k > 0; k--) {
      final int w = random.nextInt(4) == 0 ? 4 : 3;
      final int step = 1 + random.nextInt(2), first = 2 + random.nextInt(2), last = first + step * random.nextInt(12);
      final boolean subtract = random.nextBoolean();
      final int threeFrom = w == 3 || random.nextBoolean() ? WideInt.NO_NARROW_STEPS : first + step * random.nextInt(6) - random.nextInt(2);
      final int twoFrom = random.nextBoolean() ? WideInt.NO_NARROW_STEPS
                        : Math.min(threeFrom, first + step * 6) + step * random.nextInt(6) - random.nextInt(2);
      final long[] x = random.nextInt(3) == 0 ? words(randomValue(random, 64 * w), w) : factors(random, w).get(random.nextInt(50));
      final long[] table = new long[w * (last + 1)];
      final BigInteger expected = expectedSeries(random, value(x), table, w, first, last, step, subtract, threeFrom, twoFrom);
      assertThat(WideInt.series(x, table, 0, first, last, step, subtract, threeFrom, twoFrom))
        .as("w = %s, %s..%s by %s, %s, 3 words from %s, 2 words from %s, x = %s",
            w, first, last, step, subtract ? "-" : "+", threeFrom, twoFrom, Arrays.toString(x))
        .isEqualTo(words(expected, w));
    }
  }

  /**
   * Horner's scheme with {@code BigInteger}, filling {@code table} with the coefficients, see {@link #seriesShouldBeHornersScheme()};
   * the steps with fewer words use the upper words of {@code x} and of the coefficients
   */
  private static BigInteger expectedSeries(Random random, BigInteger x, long[] table, int w, int first, int last, int step,
                                           boolean subtract, int threeFrom, int twoFrom) {
    int width = width(last, w, threeFrom, twoFrom);
    BigInteger c = randomValue(random, 64 * w);                // c(last), also the sum of the first step
    put(table, w, last, c);
    BigInteger sum = c.shiftRight(64 * (w - width));
    for (int n = last - step; n >= first; n -= step) {
      final int newWidth = width(n, w, threeFrom, twoFrom);
      sum = sum.shiftLeft(64 * (newWidth - width));
      width = newWidth;
      final int bits = 64 * width;
      final BigInteger p = x.shiftRight(64 * (w - width)).multiply(sum).shiftRight(bits);
      final BigInteger delta = delta(random, bits);
      c = (subtract ? p.add(delta) : delta.subtract(p)).mod(BigInteger.ONE.shiftLeft(bits));   // c -+ p = delta
      put(table, w, n, c.shiftLeft(64 * (w - width)).add(randomValue(random, 64 * (w - width))));
      sum = delta;
    }
    return sum.shiftLeft(64 * (w - width));
  }

  /** The number of words of the step {@code n} of a series of {@code w} words */
  private static int width(int n, int w, int threeFrom, int twoFrom) {
    if (w == 3)
      return n >= twoFrom ? 2 : 3;
    return n < threeFrom ? 4 : n >= twoFrom ? 2 : 3;
  }

  private static BigInteger delta(Random random, int bits) {
    return switch (random.nextInt(8)) {
      case 0 -> BigInteger.ONE;
      case 1 -> BigInteger.ONE.shiftLeft(64 * random.nextInt(bits / 64));                             // 2^64, 2^128, ...
      case 2 -> BigInteger.ONE.shiftLeft(64 * (1 + random.nextInt(bits / 64 - 1))).subtract(BigInteger.ONE);   // 2^64 - 1, ...
      case 3 -> BigInteger.ONE.shiftLeft(bits).subtract(BigInteger.ONE.shiftLeft(64 * random.nextInt(bits / 64)));  // -1, -2^64, ...
      case 4 -> BigInteger.valueOf(random.nextInt(1000));
      default -> randomValue(random, bits);
    };
  }

  private static BigInteger randomValue(Random random, int bits) {
    return new BigInteger(bits, random);
  }

  private static void put(long[] table, int w, int n, BigInteger value) {
    System.arraycopy(words(value, w), 0, table, w * n, w);
  }

  /** Edge patterns in each word (on the background of zeros and of ones), and random values */
  private static List<long[]> factors(Random random, int length) {
    final List<long[]> result = new ArrayList<>();
    for (final long w : EDGE_WORDS)
      for (int pos = 0; pos < length; pos++) {
        final long[] zeros = new long[length], ones = new long[length];
        Arrays.fill(ones, -1);
        zeros[pos] = w;
        ones[pos] = w;
        result.add(zeros);
        result.add(ones);
      }
    for (int i = DataHelpers.scaled(500); i > 0; i--) {
      final long[] f = new long[length];
      for (int j = 0; j < length; j++)
        f[j] = random.nextInt(4) == 0 ? EDGE_WORDS[random.nextInt(EDGE_WORDS.length)] : random.nextLong();
      result.add(f);
    }
    return result;
  }

  /** The unsigned value of the words, the least significant first */
  private static BigInteger value(long[] words) {
    BigInteger result = BigInteger.ZERO;
    for (int j = words.length - 1; j >= 0; j--)
      result = result.shiftLeft(64).add(new BigInteger(Long.toUnsignedString(words[j])));
    return result;
  }

  /** The lower {@code count} words of the value, the least significant first */
  private static long[] words(BigInteger value, int count) {
    final long[] result = new long[count];
    for (int j = 0; j < count; j++)
      result[j] = value.shiftRight(64 * j).longValue();
    return result;
  }

}
