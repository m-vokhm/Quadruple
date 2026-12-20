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
 * <p>
 * {@code log(x)}: {@code x = 2^e * m}, {@code 0.75 <= m < 1.5}, {@code ln(m) = 2 atanh((m - 1) / (m + 1))};
 * the series keeps the relative precision for {@code m} close to 1. {@code log1p(x)} is {@code log(1 + x)}, {@code 1 + x}
 * being exact; for tiny {@code x}, it's {@code x - x^2/2}, for huge ones, {@code log(x)}.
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

  /** @return the natural logarithm of a finite positive {@code x} */
  public static ExactValue log(Quadruple x) {
    return toExact(ln(ExactValue.of(x)));
  }

  /** @return the binary logarithm of a finite positive {@code x} */
  public static ExactValue log2(Quadruple x) {
    return toExact(ln(ExactValue.of(x)).divide(LN2, MC));
  }

  /** @return the decimal logarithm of a finite positive {@code x} */
  public static ExactValue log10(Quadruple x) {
    return toExact(ln(ExactValue.of(x)).divide(LN10, MC));
  }

  /** @return {@code log(1 + x)} for a finite {@code x > -1} */
  public static ExactValue log1p(Quadruple x) {
    if (x.isZero()) return ExactValue.of(x);
    final ExactValue ex = ExactValue.of(x);
    final long exponent = ex.binaryExponent();
    if (exponent < NEGLIGIBLE_SQUARE_EXPONENT)
      return ex;
    if (exponent < TINY_EXPONENT)
      return ex.subtract(ex.multiply(ex).multiply(HALF));
    if (exponent > LOG1P_NEGLIGIBLE_ONE_EXPONENT)         // 1/x is negligible
      return toExact(ln(ex));
    return toExact(ln(ONE.add(ex)));
  }

  /** For greater exponents, {@code log1p(x)} is taken equal to {@code log(x)}: the difference, {@code ~1/x}, is negligible */
  private static final long LOG1P_NEGLIGIBLE_ONE_EXPONENT = 400;
  private static final BigDecimal LN10 = LN2.multiply(BigDecimal.valueOf(3)).add(lnOfReduced(new BigDecimal("1.25")), MC);

  /** @return {@code ln(v)} for an exact positive {@code v}: {@code e ln(2) + ln(m)}, {@code 0.75 <= m < 1.5} */
  private static BigDecimal ln(ExactValue v) {
    long e = v.binaryExponent();
    BigDecimal m = v.multiply(ExactValue.of(false, BigInteger.ONE, -e)).toBigDecimal();   // [1, 2), exact
    if (m.compareTo(new BigDecimal("1.5")) >= 0) {
      m = m.divide(BigDecimal.valueOf(2));
      e++;
    }
    return LN2.multiply(BigDecimal.valueOf(e), MC).add(lnOfReduced(m), MC);
  }

  /** @return {@code ln(m) = 2 atanh((m - 1) / (m + 1))} for {@code 0.75 <= m < 1.5}, with the relative precision of MC */
  private static BigDecimal lnOfReduced(BigDecimal m) {
    final BigDecimal u = m.subtract(BigDecimal.ONE).divide(m.add(BigDecimal.ONE), MC), u2 = u.multiply(u, MC);
    if (u.signum() == 0) return BigDecimal.ZERO;
    final BigDecimal limit = u.abs().multiply(new BigDecimal("1e-210"));
    BigDecimal sum = BigDecimal.ZERO, power = u;
    for (int i = 0; power.abs().compareTo(limit) > 0; i++) {
      sum = sum.add(power.divide(BigDecimal.valueOf(2 * i + 1), MC), MC);
      power = power.multiply(u2, MC);
    }
    return sum.multiply(BigDecimal.valueOf(2), MC);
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
