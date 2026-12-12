package com.mvohm.quadruple;

import static com.mvohm.quadruple.testutil.QuadAssert.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Locale;

import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import com.mvohm.quadruple.testdata.AssignData;
import com.mvohm.quadruple.testutil.ExactValue;

/**
 * Tests for parsing strings: {@code new Quadruple(String)} and {@code assign(String)}
 * (on "dirty" instances, holding various values; must return this).
 * <p>
 * The reference for numeric strings is the model ({@link ExactValue#ofDecimal}): the result must be the exact value
 * correctly rounded to the nearest Quadruple value, ties away from zero (half-up), with the tolerance
 * described in the javadoc of {@link Quadruple#assign(String)}: if the exact value is below the midpoint
 * between two adjacent Quadruple values by less than {@link #EPSILON} = 1e-17 ulp, either of them is accepted;
 * the midpoint itself and the values above it must be rounded up. Values exceeding {@code MAX_VALUE} by a half
 * of its ulp or more give Infinity, values less than a half of {@code MIN_VALUE} give zero (keeping the sign).
 * <p>
 * The designations of special values and the strings with no valid value are tested separately.
 */
public class StringParsingTest {

  private static final String DATA = "com.mvohm.quadruple.testdata.StringParsingData#";

  /** The tolerance below the midpoint, in ulps, as declared in the javadoc of {@link Quadruple#assign(String)} */
  static final double EPSILON = 1e-17;

  @ParameterizedTest(name = "{0}")
  @MethodSource(DATA + "numbers")
  void shouldParseNumbersWithDeclaredAccuracy(String s, ExactValue exact) {
    checkParsing(s, exact);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(DATA + "namedValues")
  void shouldParseDesignationsOfSpecialValues(String s, Quadruple expected) {
    checkParsing(s, expected);
  }

  @ParameterizedTest(name = "\"{0}\"")
  @MethodSource(DATA + "invalidStrings")
  void shouldRejectInvalidStrings(String s) {
    assertThatThrownBy(() -> new Quadruple(s)).as("new Quadruple(\"%s\")", s)
      .isInstanceOf(NumberFormatException.class);
    for (final Named<Quadruple> dirty : AssignData.dirtyInstances())
      assertThatThrownBy(() -> dirty.getPayload().assign(s)).as("(%s).assign(\"%s\")", dirty.getName(), s)
        .isInstanceOf(NumberFormatException.class);
  }

  @Test
  void shouldRejectNull() {
    assertThatThrownBy(() -> new Quadruple((String)null)).isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> new Quadruple(1).assign((String)null)).isInstanceOf(NullPointerException.class);
  }

  @Test
  void shouldIgnoreLeadingZerosOfExponent() {    // Before 1.2.3, more than 18 digits with leading zeros gave Infinity or 0
    assertThat(new Quadruple("1e+0000000000000000000005")).isEqualTo(new Quadruple(100_000));
    assertThat(new Quadruple("1e-0000000000000000000001")).isEqualTo(new Quadruple("0.1"));
  }

  @Test
  void shouldNotDependOnDefaultLocale() {        // Before 1.2.3, "INFINITY" was rejected with the Turkish locale
    final Locale saved = Locale.getDefault();
    try {
      Locale.setDefault(Locale.forLanguageTag("tr"));
      assertThat(new Quadruple("INFINITY")).isEqualTo(Quadruple.POSITIVE_INFINITY);
      assertThat(new Quadruple("MIN_VALUE")).isEqualTo(Quadruple.MIN_VALUE);
      assertThat(new Quadruple("1E5")).isEqualTo(new Quadruple(100_000));
    } finally {
      Locale.setDefault(saved);
    }
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(DATA + "signedNames")
  void shouldAcceptSignBeforeDesignations(String s, Quadruple expected) {
    checkParsing(s, expected);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(DATA + "numbersWithSuffixes")
  void shouldIgnoreTypeSuffixes(String s, ExactValue exact) {
    checkParsing(s, exact);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(DATA + "hexLiterals")
  void shouldParseHexadecimalLiteralsExactly(String s, ExactValue exact) {
    checkParsing(s, exact, 0);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource(DATA + "doubles")
  void shouldParseHexStringsOfDoubles(double d) {
    checkParsing(Double.toHexString(d), new Quadruple(d));
  }

  /* ************************************************************************
   * Helpers
   */

  private static void checkParsing(String s, ExactValue exact) {
    final ExactValue.Rounding<Quadruple> r = exact.round();
    checkParsing(s, exact, r.offsetFromMidpoint() < 0? EPSILON : 0);  // the midpoint and above must be rounded up
  }

  private static void checkParsing(String s, ExactValue exact, double epsilon) {
    assertCorrectlyRounded(new Quadruple(s), exact, epsilon, "new Quadruple(\"" + s + "\")");
    for (final Named<Quadruple> dirty : AssignData.dirtyInstances()) {
      final Quadruple q = dirty.getPayload();
      assertThat(q.assign(s)).as("assign(String) must return this").isSameAs(q);
      assertCorrectlyRounded(q, exact, epsilon, "(" + dirty.getName() + ").assign(\"" + s + "\")");
    }
  }

  private static void checkParsing(String s, Quadruple expected) {
    assertSameFields(new Quadruple(s), expected, "new Quadruple(\"" + s + "\")");
    for (final Named<Quadruple> dirty : AssignData.dirtyInstances()) {
      final Quadruple q = dirty.getPayload();
      assertThat(q.assign(s)).as("assign(String) must return this").isSameAs(q);
      assertSameFields(q, expected, "(" + dirty.getName() + ").assign(\"" + s + "\")");
    }
  }

}
