package com.mvohm.quadruple.testutil;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;

import com.mvohm.quadruple.Quadruple;

/**
 * Reference values of transcendental functions of Quadruple arguments, computed with {@code BigDecimal}
 * with 200 decimal digits and returned as {@code ExactValue}s with 600-bit mantissas
 * (their relative error, ~1e-190, is negligible for the tests; they are marked as exact).
 * <p>
 * {@code exp(x)}: {@code x = k ln(2) + r}, {@code |r| <= ln(2)/2}; {@code exp(r) = exp(r / 2^20)^(2^20)},
 * the former by its series, the latter by 20 squarings. Arguments less than {@code 2^-200} by magnitude
 * are handled by the series {@code 1 + x + x^2/2}, which is exact enough for them
 * ({@code x^2/2} is omitted below {@code 2^-380}).
 */
public final class ReferenceFunctions {

  private ReferenceFunctions() {}

  private static final MathContext MC = new MathContext(200);
  private static final int BITS = 600;
  private static final int HALVINGS = 20;
  /** Arguments with smaller binary exponents are handled by short series */
  private static final long TINY_EXPONENT = -200;
  /** For arguments with smaller binary exponents, {@code x^2/2} is negligible ({@code < 2^-250} ulp) */
  private static final long NEGLIGIBLE_SQUARE_EXPONENT = -380;
  /** For {@code k} greater than this, {@code expm1(x)} is taken equal to {@code exp(x)}: the difference is negligible */
  private static final long EXPM1_MAX_K = 300;
  private static final BigDecimal LN2 = ln2();
  private static final ExactValue ONE = ExactValue.of(1), HALF = ExactValue.of(false, BigInteger.ONE, -1);

  /** @return {@code exp(x)} for a finite {@code x} */
  public static ExactValue exp(Quadruple x) {
    if (x.isZero()) return ONE;
    final ExactValue ex = ExactValue.of(x);
    if (ex.binaryExponent() < NEGLIGIBLE_SQUARE_EXPONENT)
      return ONE.add(ex);
    if (ex.binaryExponent() < TINY_EXPONENT)
      return ONE.add(ex.add(ex.multiply(ex).multiply(HALF)));
    final Reduced r = reduce(ex.toBigDecimal());
    return toExact(expOfReduced(r.r)).multiply(ExactValue.of(false, BigInteger.ONE, r.k));
  }

  /** @return {@code exp(x) - 1} for a finite {@code x} */
  public static ExactValue expm1(Quadruple x) {
    if (x.isZero()) return ExactValue.of(x);
    final ExactValue ex = ExactValue.of(x);
    if (ex.binaryExponent() < NEGLIGIBLE_SQUARE_EXPONENT)
      return ex;
    if (ex.binaryExponent() < TINY_EXPONENT)
      return ex.add(ex.multiply(ex).multiply(HALF));
    final Reduced r = reduce(ex.toBigDecimal());
    final BigDecimal e = expOfReduced(r.r);
    if (r.k == 0)
      return toExact(e.subtract(BigDecimal.ONE, MC));
    final ExactValue result = toExact(e).multiply(ExactValue.of(false, BigInteger.ONE, r.k));
    return r.k > EXPM1_MAX_K ? result : result.subtract(ONE);
  }

  private record Reduced(long k, BigDecimal r) {}

  /** @return {@code k, r}: {@code x = k ln(2) + r}, {@code |r| <= ~ln(2)/2} */
  private static Reduced reduce(BigDecimal x) {
    final long k = x.divide(LN2, MC).setScale(0, RoundingMode.HALF_EVEN).longValueExact();
    return new Reduced(k, x.subtract(LN2.multiply(BigDecimal.valueOf(k), MC), MC));
  }

  /** @return {@code exp(r)} for {@code |r| < 1} */
  private static BigDecimal expOfReduced(BigDecimal r) {
    final BigDecimal small = r.divide(new BigDecimal(BigInteger.ONE.shiftLeft(HALVINGS)), MC);
    BigDecimal sum = BigDecimal.ONE, term = BigDecimal.ONE;
    final BigDecimal limit = new BigDecimal("1e-215");
    for (int n = 1; term.abs().compareTo(limit) > 0; n++) {
      term = term.multiply(small, MC).divide(BigDecimal.valueOf(n), MC);
      sum = sum.add(term, MC);
    }
    for (int i = 0; i < HALVINGS; i++)
      sum = sum.multiply(sum, MC);
    return sum;
  }

  /** @return the value with a mantissa of {@code BITS} bits (rounded) */
  public static ExactValue toExact(BigDecimal v) {
    if (v.signum() == 0) return ExactValue.of(0);
    final boolean negative = v.signum() < 0;
    v = v.abs();
    final long e2 = (long)Math.floor(v.unscaledValue().bitLength() - v.scale() * 3.321928094887362);   // ~ log2(v)
    final long shift = BITS - e2;
    final BigDecimal scaled = shift >= 0 ? v.multiply(new BigDecimal(BigInteger.ONE.shiftLeft((int)shift)))
                                         : v.divide(new BigDecimal(BigInteger.ONE.shiftLeft((int)-shift)), MC);
    return ExactValue.of(negative, scaled.setScale(0, RoundingMode.HALF_EVEN).toBigInteger(), -shift);
  }

  /** ln 2 = 2 atanh(1/3) */
  private static BigDecimal ln2() {
    final MathContext mc = new MathContext(220);
    final BigDecimal third = BigDecimal.ONE.divide(BigDecimal.valueOf(3), mc), ninth = third.multiply(third, mc);
    BigDecimal sum = BigDecimal.ZERO, power = third;
    for (int i = 0; i < 240; i++) {
      sum = sum.add(power.divide(BigDecimal.valueOf(2 * i + 1), mc), mc);
      power = power.multiply(ninth, mc);
    }
    return sum.multiply(BigDecimal.valueOf(2), MC);
  }

}
