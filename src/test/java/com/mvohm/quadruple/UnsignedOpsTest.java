package com.mvohm.quadruple;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;

import com.mvohm.quadruple.testdata.DataHelpers;

/** Checks {@link UnsignedOps} against computations with {@code BigInteger} */
class UnsignedOpsTest {

  private static final BigInteger TWO_64 = BigInteger.ONE.shiftLeft(64);

  private static final long[] EDGE_WORDS = {
      0, 1, 2, -1, -2, Long.MIN_VALUE, Long.MAX_VALUE, Long.MIN_VALUE + 1, 0xFFFF_FFFFL, 0x1_0000_0000L,
      0x5555_5555_5555_5555L, 0xAAAA_AAAA_AAAA_AAAAL,
  };

  @Test
  void unsignedMultiplyHighShouldGiveHigherBitsOfProduct() {
    final List<Long> words = words(new Random(101), DataHelpers.scaled(20_000));
    for (int i = 0; i + 1 < words.size(); i++) {
      final long x = words.get(i), y = words.get(i + 1);
      final BigInteger expected = unsigned(x).multiply(unsigned(y)).shiftRight(64);
      assertThat(unsigned(UnsignedOps.unsignedMultiplyHigh(x, y))).as("%x * %x", x, y).isEqualTo(expected);
    }
  }

  @Test
  void carryShouldDetectUnsignedOverflow() {
    final List<Long> words = words(new Random(102), DataHelpers.scaled(20_000));
    for (int i = 0; i + 1 < words.size(); i++) {
      final long x = words.get(i), y = words.get(i + 1);
      final long expected = unsigned(x).add(unsigned(y)).compareTo(TWO_64) >= 0 ? 1 : 0;
      assertThat(UnsignedOps.carry(x, y, x + y)).as("%x + %x", x, y).isEqualTo(expected);
    }
  }

  @Test
  void multiply192ShouldGiveNormalizedHigherBits() {
    final Random rand = new Random(103);
    final List<long[]> factors = new ArrayList<>();
    for (final long w : EDGE_WORDS)             // Edge patterns in each word, with the highest bit set
      for (int pos = 0; pos < 3; pos++) {
        final long[] f = { Long.MIN_VALUE, 0, 0 };
        f[pos] |= w;
        factors.add(f);
        final long[] g = { -1, -1, -1 };
        g[pos] = pos == 0 ? w | Long.MIN_VALUE : w;
        factors.add(g);
      }
    for (int i = DataHelpers.scaled(2000); i > 0; i--)
      factors.add(new long[] { randomWord(rand) | Long.MIN_VALUE, randomWord(rand), randomWord(rand) });
    for (int i = 0; i < PowersOfTen.POS_POWERS_OF_10.length; i += PowersOfTen.ENTRY_SIZE * 17) {  // Some entries of the tables
      factors.add(mantissa(PowersOfTen.POS_POWERS_OF_10, i));
      factors.add(mantissa(PowersOfTen.NEG_POWERS_OF_10, i));
    }

    for (final long[] a : factors)
      for (int k = 0; k < 20; k++) {
        final long[] b = factors.get(rand.nextInt(factors.size()));
        checkMultiply192(a, b);
      }
  }

  @Test
  void multiply256ShouldGiveNormalizedHigherBits() {
    final Random rand = new Random(104);
    final List<long[]> factors = new ArrayList<>();
    for (final long w : EDGE_WORDS)             // Edge patterns in each word, with the highest bit set
      for (int pos = 0; pos < 4; pos++) {
        final long[] f = { Long.MIN_VALUE, 0, 0, 0 };
        f[pos] |= w;
        factors.add(f);
        final long[] g = { -1, -1, -1, -1 };
        g[pos] = pos == 0 ? w | Long.MIN_VALUE : w;
        factors.add(g);
      }
    for (int i = DataHelpers.scaled(2000); i > 0; i--)
      factors.add(new long[] { randomWord(rand) | Long.MIN_VALUE, randomWord(rand), randomWord(rand), randomWord(rand) });
    for (int i = 0; i < PowersOfTen.POS_POWERS_OF_10.length; i += PowersOfTen.ENTRY_SIZE * 17) {  // Some entries of the tables
      factors.add(Arrays.copyOfRange(PowersOfTen.POS_POWERS_OF_10, i + 1, i + 5));
      factors.add(Arrays.copyOfRange(PowersOfTen.NEG_POWERS_OF_10, i + 1, i + 5));
    }

    for (final long[] a : factors)
      for (int k = 0; k < 20; k++) {
        final long[] b = factors.get(rand.nextInt(factors.size()));
        final BigInteger p = toBig(a).multiply(toBig(b));
        final int expectedShift = p.bitLength() == 512 ? 1 : 0;
        final long[] product = new long[4];
        final int shift = UnsignedOps.multiply256(a, 0, b, 0, product);
        assertThat(shift).as("shift for %s * %s", toBig(a).toString(16), toBig(b).toString(16)).isEqualTo(expectedShift);
        assertThat(toBig(product)).as("%s * %s", toBig(a).toString(16), toBig(b).toString(16))
          .isEqualTo(p.shiftRight(255 + expectedShift));        // The higher 256 bits, truncated
      }
  }

  @Test
  void multiply256ShouldAllowProductInPlaceOfFactor() {
    final long[] a = { 0xC000_0000_0000_0000L, 0x1234_5678_9ABC_DEF0L, 0x0FED_CBA9_8765_4321L, 0x1357_9BDF_2468_ACE0L };
    final long[] b = { 0x8765_4321_0FED_CBA9L, 0x1111_2222_3333_4444L, 0x5555_6666_7777_8888L, 0x9999_AAAA_BBBB_CCCCL };
    final long[] expected = new long[4];
    final int expectedShift = UnsignedOps.multiply256(a, 0, b, 0, expected);
    final long[] a2 = a.clone();
    assertThat(UnsignedOps.multiply256(a2, 0, b, 0, a2)).isEqualTo(expectedShift);
    assertThat(a2).isEqualTo(expected);
    final long[] withOffset = { 7, 7, b[0], b[1], b[2], b[3] };
    final long[] product = new long[4];
    assertThat(UnsignedOps.multiply256(a, 0, withOffset, 2, product)).isEqualTo(expectedShift);
    assertThat(product).isEqualTo(expected);
  }

  @Test
  void multiply192ShouldAllowProductInPlaceOfFactor() {
    final long[] a = { 0xC000_0000_0000_0000L, 0x1234_5678_9ABC_DEF0L, 0x0FED_CBA9_8765_4321L };
    final long[] b = { 0x8765_4321_0FED_CBA9L, 0x1111_2222_3333_4444L, 0x5555_6666_7777_8888L };
    final long[] expected = new long[3];
    final int expectedShift = UnsignedOps.multiply192(a, 0, b, 0, expected);
    final long[] a2 = a.clone();
    assertThat(UnsignedOps.multiply192(a2, 0, b, 0, a2)).isEqualTo(expectedShift);
    assertThat(a2).isEqualTo(expected);
    final long[] withOffset = { 7, 7, b[0], b[1], b[2] };
    final long[] product = new long[3];
    assertThat(UnsignedOps.multiply192(a, 0, withOffset, 2, product)).isEqualTo(expectedShift);
    assertThat(product).isEqualTo(expected);
  }

  private static void checkMultiply192(long[] a, long[] b) {
    final BigInteger p = toBig(a).multiply(toBig(b));
    final int expectedShift = p.bitLength() == 384 ? 1 : 0;
    final BigInteger expected = p.shiftRight(191 + expectedShift);   // The higher 192 bits, truncated
    final long[] product = new long[3];
    final int shift = UnsignedOps.multiply192(a, 0, b, 0, product);
    assertThat(shift).as("shift for %s * %s", toBig(a).toString(16), toBig(b).toString(16)).isEqualTo(expectedShift);
    assertThat(toBig(product)).as("%s * %s", toBig(a).toString(16), toBig(b).toString(16)).isEqualTo(expected);
  }

  private static List<Long> words(Random rand, int count) {
    final List<Long> words = new ArrayList<>();
    for (final long x : EDGE_WORDS)
      for (final long y : EDGE_WORDS) {
        words.add(x);
        words.add(y);
      }
    for (int i = 0; i < count; i++)
      words.add(randomWord(rand));
    return words;
  }

  /** A random word with a random number of set bits */
  private static long randomWord(Random rand) {
    switch (rand.nextInt(4)) {
      case 0:  return rand.nextLong() & rand.nextLong() & rand.nextLong();   // Sparse
      case 1:  return rand.nextLong() | rand.nextLong() | rand.nextLong();   // Dense
      case 2:  return rand.nextLong() >>> rand.nextInt(64);                  // Short
      default: return rand.nextLong();
    }
  }

  /** The higher 3 words of the mantissa of the entry */
  private static long[] mantissa(long[] table, int idx) {
    return new long[] { table[idx + 1], table[idx + 2], table[idx + 3] };
  }

  private static BigInteger unsigned(long x) {
    return new BigInteger(Long.toUnsignedString(x));
  }

  private static BigInteger toBig(long[] words) {
    BigInteger result = BigInteger.ZERO;
    for (final long w : words)
      result = result.shiftLeft(64).or(unsigned(w));
    return result;
  }

}
