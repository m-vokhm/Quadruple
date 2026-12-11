package com.mvohm.quadruple.tools;

import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Generates the sources of the tables of powers of ten in binary form: {@code com.mvohm.quadruple.PowersOfTen}
 * (256-bit mantissas, used for parsing strings and {@code toString()}) and {@code com.mvohm.quadruple.WidePowersOfTen}
 * (512-bit mantissas, used for the conversions from and to {@code BigDecimal}).
 *
 * <p>A table consists of levels; level {@code L} contains {@code 10^(i * 2^shift[L])}
 * (or {@code 10^-(i * 2^shift[L])} for the table of negative powers) for {@code i = 0..size[L] - 1},
 * so that {@code 10^k} is the product of at most one entry from each level, the index of the entry in level {@code L}
 * being the corresponding bit field of {@code |k|}. The highest level covers the whole range of exponents of {@code Quadruple}.
 *
 * <p>Each entry is {@code mantWords + 1} longs: the binary exponent {@code E} and the mantissa {@code M}
 * of {@code 64 * mantWords} bits (most significant word first), {@code 2^(bits - 1) <= M < 2^bits}, so that
 * {@code 10^j ~= M * 2^(E - bits + 1)}, i.e. {@code E = floor(log2(10^j))}.
 * The mantissa is rounded to the nearest, ties (possible only for exact values) are rounded up;
 * the entries with {@code 0 <= j} and {@code 5^j < 2^bits} are exact.
 *
 * <p>The values are computed with a floating-point arithmetic having a mantissa of {@link Layout#precision} bits,
 * which gives the error far below the half of the unit of the last bit of the entries; the generator verifies that
 * no value is too close to a rounding boundary to be rounded reliably.
 *
 * <p>Usage (from the project root, after {@code mvn test-compile}), writes both tables to the given directory:
 * <pre>java -cp target/test-classes com.mvohm.quadruple.tools.PowersOfTenGenerator src/main/java/com/mvohm/quadruple</pre>
 */
public final class PowersOfTenGenerator {

  /**
   * The layout of a table
   * @param className the name of the generated class
   * @param shifts the binary logarithms of the steps of the powers in the levels
   * @param sizes the numbers of entries in the levels
   * @param mantWords the number of 64-bit words in the mantissa of an entry
   * @param precision the number of bits in the mantissas of the interim values, much greater than {@code 64 * mantWords}
   * @param header the beginning of the source, up to the tables
   */
  public record Layout(String className, int[] shifts, int[] sizes, int mantWords, int precision, String header) {

    /** The number of longs in an entry: the exponent and the mantissa */
    public int entrySize() {
      return mantWords + 1;
    }

    /** The number of bits in the mantissa of an entry */
    public int mantBits() {
      return 64 * mantWords;
    }

    /** The index of the first entry of the given level, in entries */
    public int levelStart(int level) {
      int start = 0;
      for (int l = 0; l < level; l++) start += sizes[l];
      return start;
    }

    /** The exponent of ten of the i-th entry of the given level, positive */
    public long powerOfEntry(int level, int i) {
      return (long)i << shifts[level];
    }
  }

  /** The table for parsing and {@code toString()}: 4 levels of radix 256, 256-bit mantissas */
  public static final Layout NARROW = new Layout("PowersOfTen",
      new int[] {0, 8, 16, 24}, new int[] {256, 256, 256, 39}, 4, 512, narrowHeader());

  /**
   * The table for the conversions from and to {@code BigDecimal}: 256 entries in the lowest level (radix 256),
   * then levels of radix 16; 512-bit mantissas
   */
  public static final Layout WIDE = new Layout("WidePowersOfTen",
      new int[] {0, 8, 12, 16, 20, 24, 28}, new int[] {256, 16, 16, 16, 16, 16, 3}, 8, 1024, wideHeader());

  private PowersOfTenGenerator() {}

  public static void main(String[] args) throws IOException {
    final Path dir = Paths.get(args.length > 0 ? args[0] : "src/main/java/com/mvohm/quadruple");
    for (final Layout layout : new Layout[] {NARROW, WIDE}) {
      final Path path = dir.resolve(layout.className() + ".java");
      final String source = generateSource(layout).replace("\n", "\r\n");   // The main sources use CRLF
      Files.write(path, source.getBytes(StandardCharsets.UTF_8));
      System.out.println("Written " + path.toAbsolutePath());
    }
  }

  /**
   * Computes the table: all the levels one after another, {@code layout.entrySize()} longs per entry
   * @param layout the layout of the table
   * @param negative {@code true} for the table of negative powers
   * @param precision the number of bits of the interim values, much greater than {@code layout.mantBits()}
   */
  public static long[] generate(Layout layout, boolean negative, int precision) {
    final long[] table = new long[layout.levelStart(layout.sizes().length) * layout.entrySize()];
    int idx = 0;
    for (int level = 0; level < layout.sizes().length; level++)
      for (int i = 0; i < layout.sizes()[level]; i++) {
        final long j = layout.powerOfEntry(level, i);
        BinFloat p = BinFloat.pow10(j, precision);
        final boolean exact = !negative && BigInteger.valueOf(5).pow((int)Math.min(j, precision)).bitLength() <= precision;
        if (negative) p = p.reciprocal();
        p.roundTo(layout.mantBits(), exact, table, idx, (negative ? "10^-" : "10^") + j);
        idx += layout.entrySize();
      }
    return table;
  }

  static String generateSource(Layout layout) {
    final StringBuilder sb = new StringBuilder();
    sb.append(layout.header());
    sb.append("  /** The number of longs in an entry: the binary exponent and " + layout.mantWords() + " words of mantissa */\n");
    sb.append("  static final int ENTRY_SIZE = " + layout.entrySize() + ";\n\n");
    appendTable(sb, layout, false, "POS_POWERS_OF_10", "posPowers");
    appendTable(sb, layout, true, "NEG_POWERS_OF_10", "negPowers");
    sb.append("} // final class " + layout.className() + "\n");
    return sb.toString();
  }

  private static void appendTable(StringBuilder sb, Layout layout, boolean negative, String name, String method) {
    final long[] table = generate(layout, negative, layout.precision());
    final String sign = negative ? "-" : "";
    sb.append(String.format("  /** %s powers of ten, %d longs per entry: binary exponent and %d bits of mantissa */\n",
                            negative ? "Negative" : "Positive", layout.entrySize(), layout.mantBits()));
    sb.append(String.format("  static final long[] %s = %s();\n\n", name, method));
    sb.append(String.format("  private static long[] %s() {\n", method));
    sb.append("    return new long[] {\n");
    int idx = 0;
    for (int level = 0; level < layout.sizes().length; level++) {
      sb.append(String.format("      // Level %d: 10^%s(i * %d)\n", level, sign, 1L << layout.shifts()[level]));
      for (int i = 0; i < layout.sizes()[level]; i++) {
        sb.append(String.format("      %11dL,", table[idx]));
        for (int w = 1; w <= layout.mantWords(); w++) {
          if (w > 1 && w % 4 == 1)                 // At most 4 words in a line
            sb.append("\n                   ");
          sb.append(' ').append(hex(table[idx + w])).append(',');
        }
        sb.append(String.format(" // 10^%s%d\n", sign, layout.powerOfEntry(level, i)));
        idx += layout.entrySize();
      }
    }
    sb.append("    };\n");
    sb.append(String.format("  } // private static long[] %s() {\n\n", method));
  }

  private static String hex(long v) {
    return String.format("0x%04x_%04x_%04x_%04xL", v >>> 48, v >>> 32 & 0xFFFF, v >>> 16 & 0xFFFF, v & 0xFFFF);
  }

  /** A positive binary floating-point value {@code m * 2^(e - (bits(m) - 1))}, with a normalized mantissa */
  private static final class BinFloat {
    final BigInteger m;   // exactly 'precision' bits
    final long e;         // floor(log2(value))
    final int precision;

    BinFloat(BigInteger m, long e, int precision) {
      this.m = m; this.e = e; this.precision = precision;
    }

    /** 10^j, j >= 0 */
    static BinFloat pow10(long j, int precision) {
      BinFloat result = of(BigInteger.ONE, precision);
      BinFloat square = of(BigInteger.TEN, precision);
      while (j > 0) {                        // Exponentiation by squaring
        if ((j & 1) != 0) result = result.multiply(square);
        j >>>= 1;
        if (j > 0) square = square.multiply(square);
      }
      return result;
    }

    /** An exact value of a small integer */
    static BinFloat of(BigInteger n, int precision) {
      final int bits = n.bitLength();
      return new BinFloat(n.shiftLeft(precision - bits), bits - 1, precision);
    }

    BinFloat multiply(BinFloat other) {
      final BigInteger product = m.multiply(other.m);      // 2 * precision - 1 or 2 * precision bits
      final int extra = product.bitLength() - precision;
      final long e = this.e + other.e + (product.bitLength() - (2 * precision - 1));
      return normalized(roundShift(product, extra), e);
    }

    /** 1 / this, for values that are not powers of two */
    BinFloat reciprocal() {
      if (m.bitCount() == 1)                // An exact power of two (10^0 = 1)
        return new BinFloat(m, -e, precision);
      // 2^(2p - 1) / m is in (2^(p-1), 2^p); value = q * 2^(-e - p)
      final BigInteger[] qr = BigInteger.ONE.shiftLeft(2 * precision - 1).divideAndRemainder(m);
      BigInteger q = qr[0];
      if (qr[1].shiftLeft(1).compareTo(m) >= 0) q = q.add(BigInteger.ONE);
      return normalized(q, -e - 1);
    }

    private BinFloat normalized(BigInteger mant, long e) {
      if (mant.bitLength() > precision)     // Rounding carried to a new bit
        return new BinFloat(mant.shiftRight(1), e + 1, precision);
      return new BinFloat(mant, e, precision);
    }

    /**
     * Rounds to the given number of bits (half-up) and puts the exponent and the mantissa words into the table
     * @param exact {@code true} if the value is exact (no check of the distance from the rounding boundary is needed)
     */
    void roundTo(int bits, boolean exact, long[] table, int idx, String name) {
      final int words = bits / 64;
      final int shift = precision - bits;
      final BigInteger dropped = m.subtract(m.shiftRight(shift).shiftLeft(shift));
      final BigInteger half = BigInteger.ONE.shiftLeft(shift - 1);
      // The error of the interim value is a few units of its last bit; the boundary must be much farther
      if (!exact && dropped.subtract(half).abs().bitLength() < 16)
        throw new IllegalStateException(name + " is too close to a rounding boundary");
      BigInteger mant = roundShift(m, shift);
      long e = this.e;
      if (mant.bitLength() > bits) {
        mant = mant.shiftRight(1);
        e++;
      }
      table[idx] = e;
      for (int w = 0; w < words; w++)
        table[idx + 1 + w] = mant.shiftRight(64 * (words - 1 - w)).longValue();
    }

    /** Shifts right by the given number of bits, rounding half-up */
    private static BigInteger roundShift(BigInteger n, int shift) {
      if (shift <= 0) return n.shiftLeft(-shift);
      return n.shiftRight(shift - 1).add(BigInteger.ONE).shiftRight(1);
    }
  }

  private static final String LICENSE = """
/*

 Copyright 2021 M.Vokhmentsev

 Licensed under the Apache License, Version 2.0 (the "License");
 you may not use this file except in compliance with the License.
 You may obtain a copy of the License at

     http://www.apache.org/licenses/LICENSE-2.0

 Unless required by applicable law or agreed to in writing, software
 distributed under the License is distributed on an "AS IS" BASIS,
 WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 See the License for the specific language governing permissions and
 limitations under the License.

*/

// GENERATED by com.mvohm.quadruple.tools.PowersOfTenGenerator (src/test/java), do not edit by hand.

""";

  private static String narrowHeader() {
    return LICENSE + """
package com.mvohm.quadruple;

/**
 * Tables of powers of ten in binary form, used for parsing strings.
 *
 * <p>For an exponent {@code |k| = a * 2^24 + b * 2^16 + c * 2^8 + d}, {@code 10^k} is the product of
 * at most four entries, one from each level of the table. Level {@code L} (entries starting from {@code 256 * L})
 * contains {@code 10^(i * 256^L)} for {@code i = 0..255} (for {@code i = 0..38} in level 3),
 * or {@code 10^-(i * 256^L)} in the table of negative powers.
 *
 * <p>Each entry is {@link #ENTRY_SIZE} longs: the binary exponent {@code E} and 256 bits of the mantissa {@code M}
 * (most significant word first), {@code 2^255 <= M < 2^256}, so that {@code 10^j ~= M * 2^(E - 255)}.
 * The mantissas are rounded to the nearest; the entries for {@code 10^0 .. 10^110} are exact.
 * The parser uses the higher 192 bits of the mantissas (truncated), {@code toString()} uses all 256.
 */
final class PowersOfTen {

  private PowersOfTen() {}

""";
  }

  private static String wideHeader() {
    return LICENSE + """
package com.mvohm.quadruple;

/**
 * Tables of powers of ten in binary form with 512-bit mantissas,
 * used for the conversions from and to {@code BigDecimal}.
 *
 * <p>For an exponent {@code |k| = a * 2^28 + b * 2^24 + c * 2^20 + d * 2^16 + e * 2^12 + f * 2^8 + g},
 * {@code 10^k} is the product of at most seven entries, one from each level of the table.
 * Level 0 (entries {@code 0..255}) contains {@code 10^i} for {@code i = 0..255}; level {@code L = 1..5}
 * (entries starting from {@code 256 + 16 * (L - 1)}) contains {@code 10^(i * 2^(4 * L + 4))} for {@code i = 0..15},
 * level 6 (entries {@code 336..338}) contains {@code 10^(i * 2^28)} for {@code i = 0..2};
 * the table of negative powers contains the corresponding {@code 10^-j}.
 *
 * <p>Each entry is {@link #ENTRY_SIZE} longs: the binary exponent {@code E} and 512 bits of the mantissa {@code M}
 * (most significant word first), {@code 2^511 <= M < 2^512}, so that {@code 10^j ~= M * 2^(E - 511)}.
 * The mantissas are rounded to the nearest; the entries for {@code 10^0 .. 10^220} are exact.
 */
final class WidePowersOfTen {

  private WidePowersOfTen() {}

""";
  }


}
