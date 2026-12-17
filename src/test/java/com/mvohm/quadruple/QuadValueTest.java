package com.mvohm.quadruple;

import static com.mvohm.quadruple.testutil.QuadAssert.assertSameFields;
import static com.mvohm.quadruple.testutil.QuadAssert.fieldsOf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.util.Random;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import com.mvohm.quadruple.testdata.QuadParts;

/**
 * Tests for {@link QuadValue}, except its arithmetic, tested together with
 * that of {@code Quadruple} ({@code AddSubTest}, {@code SqrtTest} etc.): the constants, the constructors, the conversions, the comparisons.
 * {@code QuadValue} delegates them to {@link Quadruple}, whose methods are tested against independent references
 * by their own tests, so here the results are compared with those of {@code Quadruple}, on the same data.
 */
public class QuadValueTest {

  private static final String DATA = "com.mvohm.quadruple.testdata.";

  /* ************************************************************************
   * Immutability
   */

  @Test
  void shouldBeImmutable() {
    assertThat(Modifier.isFinal(QuadValue.class.getModifiers())).as("QuadValue is final").isTrue();
    for (final Field field : QuadValue.class.getDeclaredFields())
      assertThat(Modifier.isFinal(field.getModifiers())).as("the field " + field.getName() + " is final").isTrue();
  }

  @Test
  void shouldNotShareStateWithQuadruple() {
    final Quadruple source = new Quadruple(1.5);
    final QuadValue quad = new QuadValue(source);
    source.add(1);
    assertThat(quad.doubleValue()).as("the value after changing the source").isEqualTo(1.5);

    final Quadruple copy = new Quadruple(quad);
    copy.add(1);
    new Quadruple().assign(quad).multiply(3);
    assertThat(quad.doubleValue()).as("the value after changing its copies").isEqualTo(1.5);
  }

  /* ************************************************************************
   * Constants
   */

  static Stream<Arguments> constants() {
    return Stream.of(
        Arguments.of("ZERO",              QuadValue.ZERO,              new Quadruple()),
        Arguments.of("ONE",               QuadValue.ONE,               Quadruple.one()),
        Arguments.of("TWO",               QuadValue.TWO,               Quadruple.two()),
        Arguments.of("TEN",               QuadValue.TEN,               Quadruple.ten()),
        Arguments.of("PI",                QuadValue.PI,                Quadruple.pi()),
        Arguments.of("MIN_VALUE",         QuadValue.MIN_VALUE,         Quadruple.minValue()),
        Arguments.of("MIN_NORMAL",        QuadValue.MIN_NORMAL,        Quadruple.minNormal()),
        Arguments.of("MAX_VALUE",         QuadValue.MAX_VALUE,         Quadruple.maxValue()),
        Arguments.of("POSITIVE_INFINITY", QuadValue.POSITIVE_INFINITY, Quadruple.positiveInfinity()),
        Arguments.of("NEGATIVE_INFINITY", QuadValue.NEGATIVE_INFINITY, Quadruple.negativeInfinity()),
        Arguments.of("NaN",               QuadValue.NaN,               Quadruple.nan()));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("constants")
  void constantsShouldHaveTheirValues(String name, QuadValue constant, Quadruple expected) {
    check(constant, expected, name);
  }

  /* ************************************************************************
   * Constructors, conversions to and from Quadruple
   */

  @ParameterizedTest
  @MethodSource(DATA + "AssignData#rawPartsForAssign")
  void shouldKeepParts(QuadParts p) {
    final QuadValue quad = new QuadValue(p.negative(), p.exponent(), p.mantHi(), p.mantLo());
    final Quadruple expected = new Quadruple(p.negative(), p.exponent(), p.mantHi(), p.mantLo());
    check(quad, expected, "new QuadValue(parts)");
    check(new QuadValue(expected), expected, "new QuadValue(Quadruple)");
    assertSameFields(new Quadruple(quad), expected, "new Quadruple(QuadValue)");

    final Quadruple target = new Quadruple(true, -5, -7, 11);       // not empty
    assertThat(target.assign(quad)).as("assign(QuadValue) must return this").isSameAs(target);
    assertSameFields(target, expected, "assign(QuadValue)");

    assertThat(quad.unbiasedExponent()).isEqualTo(expected.unbiasedExponent());
    assertThat(quad.isInfinite()).as("isInfinite() of " + fieldsOf(expected)).isEqualTo(expected.isInfinite());
    assertThat(quad.isNaN()).as("isNaN() of " + fieldsOf(expected)).isEqualTo(expected.isNaN());
    assertThat(quad.isZero()).as("isZero() of " + fieldsOf(expected)).isEqualTo(expected.isZero());
    assertThat(quad.signum()).as("signum() of " + fieldsOf(expected)).isEqualTo(expected.signum());
  }

  @ParameterizedTest
  @MethodSource(DATA + "CreationData#doubleValuesForCreation")
  void shouldCreateFromDouble(double value) {
    check(new QuadValue(value), new Quadruple(value), "new QuadValue(" + value + ")");
  }

  @ParameterizedTest
  @MethodSource(DATA + "CreationData#longValuesForCreation")
  void shouldCreateFromLong(long value) {
    check(new QuadValue(value), new Quadruple(value), "new QuadValue(" + value + "L)");
  }

  @Test
  void shouldCreateFromStringAndBigDecimal() {
    for (final String s : new String[] {"0", "-0.0", "1.1", "-123.456e-789", "1e700000000", "NaN", "-Infinity", "MAX_VALUE", "0x1.8p1"})
      check(new QuadValue(s), new Quadruple(s), "new QuadValue(\"" + s + "\")");
    assertThatThrownBy(() -> new QuadValue("abc")).isInstanceOf(NumberFormatException.class);

    for (final String s : new String[] {"0", "1.1", "-123.456e-789", "3.14159265358979323846264338327950288419716939937510582"})
      check(new QuadValue(new BigDecimal(s)), new Quadruple(new BigDecimal(s)), "new QuadValue(BigDecimal " + s + ")");
  }

  /* ************************************************************************
   * Conversions to other types
   */

  @ParameterizedTest
  @MethodSource({DATA + "ConversionData#valuesForIntegerConversion", DATA + "ConversionData#valuesForDoubleConversion",
                 DATA + "ConversionData#valuesForFloatConversion",   DATA + "ConversionData#valuesForIeee754Conversion"})
  void shouldConvertLikeQuadruple(Quadruple q) {
    final QuadValue quad = new QuadValue(q);
    final String of = " of " + fieldsOf(q);
    assertThat(quad.intValue()).as("intValue()" + of).isEqualTo(q.intValue());
    assertThat(quad.longValue()).as("longValue()" + of).isEqualTo(q.longValue());
    assertThat(Float.floatToIntBits(quad.floatValue())).as("floatValue()" + of).isEqualTo(Float.floatToIntBits(q.floatValue()));
    assertThat(Double.doubleToLongBits(quad.doubleValue())).as("doubleValue()" + of)
      .isEqualTo(Double.doubleToLongBits(q.doubleValue()));
    assertThat(quad.toString()).as("toString()" + of).isEqualTo(q.toString());
    assertThat(quad.toHexString()).as("toHexString()" + of).isEqualTo(q.toHexString());
    assertThat(quad.toLongWords()).as("toLongWords()" + of).isEqualTo(q.toLongWords());
    assertThat(quad.toIeee754Longs()).as("toIeee754Longs()" + of).isEqualTo(q.toIeee754Longs());
    assertThat(quad.toIeee754Bytes()).as("toIeee754Bytes()" + of).isEqualTo(q.toIeee754Bytes());
    check(quad, q, "the instance after the conversions");
  }

  @Test
  void shouldConvertToBigDecimalAndFormat() {
    final Quadruple q = new Quadruple("-1234.5678901234567890123456789");
    assertThat(new QuadValue(q).bigDecimalValue()).isEqualTo(q.bigDecimalValue());
    assertThat(new QuadValue(q).format("%12.3f")).isEqualTo(q.format("%12.3f"));
    assertThat(QuadValue.NaN.format("%12.3f")).isEqualTo("NaN");
    assertThatThrownBy(QuadValue.NaN::bigDecimalValue).isInstanceOf(NumberFormatException.class);
  }

  /* ************************************************************************
   * Comparisons
   */

  @ParameterizedTest
  @MethodSource(DATA + "ComparisonData#pairs")
  void shouldCompareLikeQuadruple(Quadruple a, Quadruple b) {
    final QuadValue qa = new QuadValue(a), qb = new QuadValue(b);
    final String context = fieldsOf(a) + " and " + fieldsOf(b);
    final int expected = Integer.signum(a.compareTo(b));
    assertThat(Integer.signum(qa.compareTo(qb))).as("compareTo(QuadValue), " + context).isEqualTo(expected);
    assertThat(Integer.signum(qa.compareTo(b))).as("compareTo(Quadruple), " + context).isEqualTo(expected);
    assertThat(Integer.signum(a.compareTo(qb))).as("Quadruple.compareTo(QuadValue), " + context).isEqualTo(expected);
    assertThat(qa.compareMagnitudeTo(qb)).as("compareMagnitudeTo(), " + context).isEqualTo(a.compareMagnitudeTo(b));

    assertThat(qa.equals(qb)).as("equals(), " + context).isEqualTo(a.equals(b));
    assertThat(qa.hashCode()).as("hashCode() of " + fieldsOf(a)).isEqualTo(a.hashCode());

    check(QuadValue.max(qa, qb), Quadruple.max(a, b), "max, " + context);
    check(QuadValue.min(qa, qb), Quadruple.min(a, b), "min, " + context);
    assertThat(QuadValue.max(qa, qb)).as("max returns one of the operands").isIn(qa, qb);
  }

  @ParameterizedTest
  @MethodSource(DATA + "ComparisonData#quadrupleAndLongPairs")
  void shouldCompareToLong(Quadruple a, long b) {
    assertThat(Integer.signum(new QuadValue(a).compareTo(b))).isEqualTo(Integer.signum(a.compareTo(b)));
  }

  @ParameterizedTest
  @MethodSource(DATA + "ComparisonData#quadrupleAndDoublePairs")
  void shouldCompareToDouble(Quadruple a, double b) {
    assertThat(Integer.signum(new QuadValue(a).compareTo(b))).isEqualTo(Integer.signum(a.compareTo(b)));
  }

  @Test
  void shouldNotBeEqualToOtherClasses() {
    assertThat(QuadValue.ONE.equals(Quadruple.one())).as("QuadValue equals Quadruple").isFalse();
    assertThat(Quadruple.one().equals(QuadValue.ONE)).as("Quadruple equals QuadValue").isFalse();
    assertThat(QuadValue.ONE.equals(1.0)).as("QuadValue equals Double").isFalse();
    assertThat(QuadValue.ONE.equals(null)).as("QuadValue equals null").isFalse();
  }

  /* ************************************************************************
   * Miscellaneous
   */

  @Test
  void shouldNegateAndFindAbsoluteValue() {
    for (final QuadValue q : new QuadValue[] {QuadValue.ZERO, QuadValue.ONE, QuadValue.PI, QuadValue.MIN_VALUE, QuadValue.POSITIVE_INFINITY, QuadValue.NaN}) {
      check(q.negate(), new Quadruple(q).negate(), "negate() of " + q);
      check(q.negate().negate(), new Quadruple(q), "negate() twice of " + q);
      check(q.negate().abs(), new Quadruple(q), "abs() of -" + q);
      assertThat(q.abs()).as("abs() of a non-negative value returns the same instance").isSameAs(q);
    }
  }

  @Test
  void shouldFindSquareRootOfSpecialValues() {
    for (final QuadValue q : new QuadValue[] {QuadValue.ZERO, QuadValue.ZERO.negate(), QuadValue.POSITIVE_INFINITY,
                                              QuadValue.NEGATIVE_INFINITY, QuadValue.ONE.negate(), QuadValue.NaN})
      check(q.sqrt(), Quadruple.sqrt(new Quadruple(q)), "sqrt() of " + q);
  }

  /** The method references must be unambiguous, the operations must be usable in chains and with the same operand twice */
  @Test
  void shouldBeUsableInExpressions() {
    final QuadValue sum = Stream.of(QuadValue.ONE, QuadValue.TWO, QuadValue.TEN).reduce(QuadValue.ZERO, QuadValue::add);
    assertThat(sum).as("1 + 2 + 10").isEqualTo(new QuadValue(13));
    assertThat(sum.add(3).multiply(0.5).subtract(Quadruple.two()).divide(QuadValue.TWO)).isEqualTo(new QuadValue(3));
    assertThat(sum.subtract(sum)).isEqualTo(QuadValue.ZERO);
    assertThat(sum.divide(sum)).isEqualTo(QuadValue.ONE);
    assertThat(sum).as("the operand").isEqualTo(new QuadValue(13));

    final Quadruple accumulator = new Quadruple();
    for (final QuadValue x : new QuadValue[] {QuadValue.ONE, QuadValue.TWO, QuadValue.TEN})
      accumulator.add(x);
    assertThat(new QuadValue(accumulator)).as("the accumulated sum").isEqualTo(sum);
  }

  @Test
  void shouldGenerateSameRandomValuesAsQuadruple() {
    final Random random1 = new Random(123), random2 = new Random(123);
    for (int i = 0; i < 1000; i++)
      check(QuadValue.nextRandom(random1), Quadruple.nextRandom(random2), "nextRandom(Random)");
    final QuadValue q = QuadValue.nextRandom();
    assertThat(q.isNegative() || q.compareTo(QuadValue.ONE) >= 0).as("nextRandom() is out of [0, 1): " + q).isFalse();
  }

  @Test
  void shouldBeSerializable() throws Exception {
    for (final QuadValue q : new QuadValue[] {QuadValue.PI.negate(), QuadValue.ZERO, QuadValue.NaN, QuadValue.MIN_VALUE, QuadValue.NEGATIVE_INFINITY}) {
      final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
      try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
        out.writeObject(q);
      }
      try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
        check((QuadValue)in.readObject(), new Quadruple(q), "deserialized " + q);
      }
    }
  }

  private static void check(QuadValue actual, Quadruple expected, String context) {
    assertSameFields(new Quadruple(actual.isNegative(), actual.exponent(), actual.mantHi(), actual.mantLo()), expected, context);
  }

}
