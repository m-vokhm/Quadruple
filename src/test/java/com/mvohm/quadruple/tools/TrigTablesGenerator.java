package com.mvohm.quadruple.tools;

import static com.mvohm.quadruple.tools.ExpTablesGenerator.*;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Generates the source of {@code com.mvohm.quadruple.TrigTables}, the constants and tables for the trigonometric functions
 * of {@code QuadMath}. All values are unsigned fixed-point numbers, least significant word first:
 * <ul>
 *   <li>{@code TWO_OVER_PI}: {@code floor(2/pi * 2^1536)}, 24 words, for the argument reduction (Payne-Hanek):
 *       for {@code |x| < 2^1024}, the fractional part of {@code x * 2/pi} is needed down to {@code 2^-340}
 *       (the reduced argument is at least {@code 2^-140}, see {@code ReductionWorstCases}), i.e. the bits of {@code 2/pi}
 *       down to {@code 2^-1365}; the rest is a margin;</li>
 *   <li>{@code PI_OVER_2}: {@code round(pi/2 * 2^256)}, 5 words;</li>
 *   <li>{@code SINES}: {@code round(sin(j/128) * 2^192)}, {@code j = 0..LAST_ENTRY}, 3 words per entry;</li>
 *   <li>{@code COSINES}: {@code round(cos(j/128) * 2^192)}, {@code j = 0..LAST_ENTRY}, 4 words per entry
 *       (the last one is the integer part, 1 only for {@code j = 0});</li>
 *   <li>{@code ARCTANGENTS}: {@code round(atan(j/128) * 2^192)}, {@code j = 0..128}, 3 words per entry.</li>
 * </ul>
 * {@code LAST_ENTRY = 101 = round(128 * pi/4)}, so that any {@code |r| <= pi/4} is within {@code 1/256} of an entry.
 * <p>
 * {@code pi} is computed with integers by Machin's formula, {@code pi/4 = 4 atan(1/5) - atan(1/239)}, with a guard
 * of 64 bits, which must not look like a boundary of the truncation or rounding. {@code sin(j/128)} and {@code cos(j/128)}
 * are computed with 130 decimal digits as the powers of {@code exp(i/128)} (rotations by the angle {@code 1/128}),
 * {@code atan(j/128)} by Euler's series {@code atan x = sum(2^2n (n!)^2 / (2n+1)! * x^(2n+1) / (1 + x^2)^(n+1))}.
 * {@code TrigTablesTest} checks the values by other formulas.
 *
 * <p>Usage (from the project root, after {@code mvn test-compile}):
 * <pre>java -cp target/test-classes com.mvohm.quadruple.tools.TrigTablesGenerator src/main/java/com/mvohm/quadruple</pre>
 */
public final class TrigTablesGenerator {

  private TrigTablesGenerator() {}

  public static final int TWO_OVER_PI_WORDS = 24;
  public static final int LAST_ENTRY = 101;
  /** The last {@code j} of {@code ARCTANGENTS} */
  public static final int LAST_ARCTANGENT = 128;
  /** The number of fractional bits of {@code SINES} and {@code COSINES} */
  public static final int FRACTION_BITS = 192;
  private static final int GUARD = 64;
  private static final MathContext MC = new MathContext(130);

  public static void main(String[] args) throws IOException {
    final Path dir = Paths.get(args.length > 0 ? args[0] : "src/main/java/com/mvohm/quadruple");
    final Path path = dir.resolve("TrigTables.java");
    Files.write(path, generateSource().replace("\n", "\r\n").getBytes(StandardCharsets.UTF_8));   // The main sources use CRLF
    System.out.println("Written " + path.toAbsolutePath());
  }

  /** @return {@code floor(2/pi * 2^(64 * TWO_OVER_PI_WORDS))} */
  public static long[] twoOverPi() {
    final int bits = 64 * TWO_OVER_PI_WORDS;
    final BigInteger pi = pi(bits + GUARD);                                  // pi * 2^(bits + GUARD)
    final BigInteger scaled = BigInteger.ONE.shiftLeft(2 * (bits + GUARD) + 1).divide(pi);   // 2/pi * 2^(bits + GUARD)
    checkGuard(scaled, "2/pi", false);
    return words(scaled.shiftRight(GUARD), TWO_OVER_PI_WORDS);
  }

  /** @return {@code round(pi/2 * 2^256)}, 5 words */
  public static long[] piOverTwo() {
    final BigInteger scaled = pi(256 + GUARD).shiftRight(1);                // pi/2 * 2^(256 + GUARD)
    checkGuard(scaled, "pi/2", true);
    return words(scaled.shiftRight(GUARD - 1).add(BigInteger.ONE).shiftRight(1), 5);
  }

  /** @return {@code round(sin(j/128) * 2^192)}, {@code j = 0..LAST_ENTRY}, 3 words per entry */
  public static long[] sines() {
    final long[] table = new long[(LAST_ENTRY + 1) * 3];
    final BigDecimal[][] values = rotations();
    for (int j = 0; j <= LAST_ENTRY; j++)
      System.arraycopy(words(rounded(values[j][1], "sin(" + j + "/128)"), 3), 0, table, 3 * j, 3);
    return table;
  }

  /** @return {@code round(cos(j/128) * 2^192)}, {@code j = 0..LAST_ENTRY}, 4 words per entry */
  public static long[] cosines() {
    final long[] table = new long[(LAST_ENTRY + 1) * 4];
    final BigDecimal[][] values = rotations();
    for (int j = 0; j <= LAST_ENTRY; j++)
      System.arraycopy(words(rounded(values[j][0], "cos(" + j + "/128)"), 4), 0, table, 4 * j, 4);
    return table;
  }

  /** @return {@code round(atan(j/128) * 2^192)}, {@code j = 0..LAST_ARCTANGENT}, 3 words per entry */
  public static long[] arctangents() {
    final long[] table = new long[(LAST_ARCTANGENT + 1) * 3];
    for (int j = 0; j <= LAST_ARCTANGENT; j++) {
      final BigDecimal x = BigDecimal.valueOf(j).divide(BigDecimal.valueOf(128));
      final BigDecimal x2 = x.multiply(x), ratio = x2.divide(BigDecimal.ONE.add(x2), MC);   // x^2 / (1 + x^2) <= 1/2
      BigDecimal term = x.divide(BigDecimal.ONE.add(x2), MC), sum = BigDecimal.ZERO;
      for (int n = 1; term.signum() != 0 && term.compareTo(new BigDecimal("1e-140")) > 0; n++) {
        sum = sum.add(term, MC);
        term = term.multiply(ratio, MC).multiply(BigDecimal.valueOf(2 * n)).divide(BigDecimal.valueOf(2 * n + 1), MC);
      }
      System.arraycopy(words(rounded(sum, "atan(" + j + "/128)"), 3), 0, table, 3 * j, 3);
    }
    return table;
  }

  /** @return {@code {cos(j/128), sin(j/128)}}, {@code j = 0..LAST_ENTRY}, as the powers of {@code exp(i/128)} */
  private static BigDecimal[][] rotations() {
    final BigDecimal angle = BigDecimal.ONE.divide(BigDecimal.valueOf(128), MC);
    BigDecimal c = BigDecimal.ZERO, s = BigDecimal.ZERO, term = BigDecimal.ONE;   // Taylor series of cos and sin of 1/128
    for (int n = 0; n < 60; n++) {
      if (n % 4 == 0) c = c.add(term, MC);
      else if (n % 4 == 1) s = s.add(term, MC);
      else if (n % 4 == 2) c = c.subtract(term, MC);
      else s = s.subtract(term, MC);
      term = term.multiply(angle, MC).divide(BigDecimal.valueOf(n + 1), MC);
    }
    final BigDecimal[][] result = new BigDecimal[LAST_ENTRY + 1][];
    BigDecimal re = BigDecimal.ONE, im = BigDecimal.ZERO;
    for (int j = 0; j <= LAST_ENTRY; j++) {
      result[j] = new BigDecimal[] {re, im};
      final BigDecimal nextRe = re.multiply(c, MC).subtract(im.multiply(s, MC), MC);
      im = re.multiply(s, MC).add(im.multiply(c, MC), MC);
      re = nextRe;
    }
    return result;
  }

  /** @return {@code pi * 2^bits}, with an error of a few units, by Machin's formula */
  public static BigInteger pi(int bits) {
    final int g = bits + 32;
    final BigInteger piG = atanOfInverse(5, g).shiftLeft(2).subtract(atanOfInverse(239, g)).shiftLeft(2);
    return piG.shiftRight(32);
  }

  /** @return {@code atan(1/n) * 2^bits}, with an error of less than the number of terms */
  private static BigInteger atanOfInverse(int n, int bits) {
    final BigInteger n2 = BigInteger.valueOf((long)n * n);
    BigInteger power = BigInteger.ONE.shiftLeft(bits).divide(BigInteger.valueOf(n)), sum = power;
    for (int k = 3; power.signum() != 0; k += 2) {
      power = power.divide(n2);
      final BigInteger term = power.divide(BigInteger.valueOf(k));
      sum = (k & 2) != 0 ? sum.subtract(term) : sum.add(term);
    }
    return sum;
  }

  /**
   * Checks that the guard bits of the value (with an error of a few units) don't look like a boundary:
   * of the truncation (all zeros or all ones), or of the rounding (10000... or 01111...)
   */
  private static void checkGuard(BigInteger scaled, String name, boolean rounding) {
    long guard = scaled.longValue();
    if (rounding) guard ^= Long.MIN_VALUE;
    if (Long.compareUnsigned(guard, 1 << 16) < 0 || Long.compareUnsigned(guard, -(1L << 16)) > 0)
      throw new IllegalStateException(name + " is too close to a boundary of the " + (rounding ? "rounding" : "truncation"));
  }

  /** @return {@code round(v * 2^192)}, checking that it's not too close to a rounding boundary */
  private static BigInteger rounded(BigDecimal v, String name) {
    final BigDecimal scaled = v.multiply(new BigDecimal(BigInteger.ONE.shiftLeft(FRACTION_BITS)));
    final BigDecimal fraction = scaled.subtract(new BigDecimal(scaled.toBigInteger())).abs();
    if (fraction.subtract(new BigDecimal("0.5")).abs().compareTo(new BigDecimal("1e-30")) < 0)
      throw new IllegalStateException(name + " is too close to a rounding boundary");
    return scaled.setScale(0, RoundingMode.HALF_UP).toBigInteger();
  }

  static String generateSource() {
    final StringBuilder sb = new StringBuilder();
    sb.append(LICENSE).append("""
        // GENERATED by com.mvohm.quadruple.tools.TrigTablesGenerator (src/test/java), do not edit by hand.

        package com.mvohm.quadruple;

        /**
         * Constants and tables for the trigonometric functions of {@link QuadMath}. All values are unsigned fixed-point
         * numbers, least significant word first.
         */
        final class TrigTables {

          private TrigTables() {}

          /** {@code floor(2/pi * 2^%d)}, %d words, for the argument reduction */
          static final long[] TWO_OVER_PI = {
        """.formatted(64 * TWO_OVER_PI_WORDS, TWO_OVER_PI_WORDS));
    appendWords(sb, twoOverPi(), 4, i -> "");
    sb.append("""
          };

          /** {@code pi/2} with 256 fractional bits (5 words), rounded */
          static final long[] PI_OVER_2 = {
        """);
    appendWords(sb, piOverTwo(), 5, i -> "");
    sb.append("""
          };

          /** The last {@code j} of {@link #SINES} and {@link #COSINES}, {@code round(128 * pi/4)} */
          static final int LAST_ENTRY = %d;

          /** {@code sin(j/128)} for {@code j = 0..LAST_ENTRY}, with 192 fractional bits (3 words per entry), rounded */
          static final long[] SINES = {
        """.formatted(LAST_ENTRY));
    appendWords(sb, sines(), 3, i -> "sin(" + i + "/128)");
    sb.append("""
          };

          /**
           * {@code cos(j/128)} for {@code j = 0..LAST_ENTRY}, with 192 fractional bits (4 words per entry,
           * the last one is the integer part), rounded
           */
          static final long[] COSINES = {
        """);
    appendWords(sb, cosines(), 4, i -> "cos(" + i + "/128)");
    sb.append("""
          };

          /** The last {@code j} of {@link #ARCTANGENTS} */
          static final int LAST_ARCTANGENT = %d;

          /** {@code atan(j/128)} for {@code j = 0..LAST_ARCTANGENT}, with 192 fractional bits (3 words per entry), rounded */
          static final long[] ARCTANGENTS = {
        """.formatted(LAST_ARCTANGENT));
    appendWords(sb, arctangents(), 3, i -> "atan(" + i + "/128)");
    sb.append("""
          };

        }
        """);
    return sb.toString();
  } // static String generateSource() {

}
