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
 * versions for 3 words ({@code multiply}) and for 3 and 2 words ({@code multiplyFractions}, the upper half of the product).
 * Errors in the carries of the unrolled versions may be too small to be seen in the results of the functions.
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
