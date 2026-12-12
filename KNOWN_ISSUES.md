# Known issues

Confirmed bugs found while writing the new tests. Each entry has an ID (`BUG-xx`)
that is referenced from `@Disabled("BUG-xx ...")` annotations of the tests that reproduce it.

Status: **open** — confirmed, not fixed; **fixed** — fixed, tests re-enabled;
**closed** — the behavior is kept and documented.

---

## BUG-01 — `assign(double)` with ±`Double.MIN_VALUE` keeps stale mantissa

**Status:** fixed (2026-11-22)
**Found:** 2026-11-16
**Where:** `Quadruple.makeQuadOfSubnormDoubleAsLong(long)`, called from `assign(double)`

**Reproduction:**
```java
Quadruple q = new Quadruple(1.75);
q.assign(Double.MIN_VALUE);
q.doubleValue();   // 9.9E-324, expected 4.9E-324
```

**Cause:** for `±Double.MIN_VALUE` the number of leading zeros is 63, and the branch
`if (numOfZeros < 63) mantHi = ...` leaves `mantHi` unassigned, so it keeps the value
of the previous contents of the instance. Constructors are not affected,
since a new instance has `mantHi == 0`.

**Fix:** `mantHi = 0` in the `numOfZeros == 63` case.

**Tests:** `AssignTest.shouldAssignDoubleToDirtyInstance` (all the data, including 17 cases of `±Double.MIN_VALUE`).

---

## BUG-02 — javadoc errors in low-level constructors and `assign` methods (documentation only)

**Status:** fixed in the javadoc (2026-11-21); item 1 is the same as BUG-23
**Found:** 2026-11-17
**Where:** javadoc of `Quadruple`; the code behaves consistently, only the descriptions are wrong.

1. `Quadruple(boolean negative, int exponent, long mantHi, long mantLo)` and
   `Quadruple(int exponent, long mantHi, long mantLo)`: `@param exponent` says
   "the binary exponent (unbiased)", but the value is stored as is, i.e. it is the **biased** exponent
   (like in `assign(boolean, int, long, long)`).
2. `assign(boolean, int, long, long)` and `assign(int, long, long)`: the description says
   "its value equal to `EXPONENT_OF_ONE` (`0xFFFF_FFFEL`) corresponds to 1.0",
   but `EXPONENT_OF_ONE == 0x7FFF_FFFF` (`0xFFFF_FFFE` is `EXPONENT_OF_MAX_VALUE`).
   The `@param exponent` of the same methods gives the correct value `0x7FFF_FFFF`.
3. `assign(long[])`: `value[2]` is described as "The most significant 64 bits of the fractional part
   of the mantissa", should be "the least significant" (as in `toLongWords()`).

**Fix (proposed):** correct the javadoc.

**Tests:** not applicable (the behavior is tested by `CreationTest.shouldCreateFromParts`,
`AssignTest.shouldAssignPartsToDirtyInstance`, `AssignTest.shouldAssignLongArrayToDirtyInstance`).

---

## BUG-03 — `doubleValue()` rounds ties half-up in the subnormal range of `double`

**Status:** fixed (2026-11-22)
**Found:** 2026-11-19
**Where:** `Quadruple.doubleValue()`, the branch for subnormal results (`expD < -(EXP_0D - 1)`)

**Reproduction:**
```java
Quadruple min = new Quadruple(Double.MIN_VALUE);
Quadruple.divide(min, 2.0).doubleValue();       // 4.9E-324 (MIN_VALUE), expected 0.0
Quadruple.multiply(min, 2.5).doubleValue();     // 1.5E-323 (3 * MIN_VALUE), expected 9.9E-324 (2 * MIN_VALUE)
```

**Cause:** for normal results `doubleValue()` rounds half-even, as documented
("like `BigDecimal.doubleValue()`"), but the subnormal branch adds a half of the LSB and shifts,
which rounds exact ties up (away from zero). Only exact ties are affected.

**Fix:** the subnormal branch rounds half-even: it rounds up if the highest shifted-out bit is 1 and either any
of the lower bits (of the 53-bit significand, the lower 12 bits of `mantHi`, `mantLo`) is 1, or the result is odd.
A carry gives `Double.MIN_NORMAL`; `MIN_VALUE / 2` gives 0, like the standard conversions.

**Tests:** `ConversionTest.shouldConvertToDouble` (all the data, including 1006 ties in the subnormal range,
498 of which failed before the fix).

---

## BUG-04 — `floatValue()` may be rounded incorrectly (double rounding)

**Status:** fixed (2026-11-22)
**Found:** 2026-11-19
**Where:** `Quadruple.floatValue()`, implemented as `(float)doubleValue()`

**Reproduction:**
```java
Quadruple q = new Quadruple(1.0).add(Math.scalb(1.0, -24)).add(Math.scalb(1.0, -60));  // 1 + 2^-24 + 2^-60
q.floatValue();    // 1.0, expected 1.0000001 (1 + 2^-23): the value is above the midpoint 1 + 2^-24
```

**Cause:** the value is rounded twice: first to double, then to float. If the value is slightly off the midpoint
between two adjacent floats (closer to it than a half ulp of double, i.e. 2^-30 ulp of float),
the first rounding gives exactly the midpoint, and the second one (half-even) may go the wrong way.

**Fix:** `floatValue()` rounds the mantissa directly to 24 bits (to fewer bits for subnormal floats), half-even,
taking into account all the lower bits, the same way as `doubleValue()` does it for 53 bits; the common step is
`shiftAndRoundHalfEven()`, which `doubleValue()` uses now as well.

**Tests:** `ConversionTest.shouldConvertToFloat` (all the data, including 5780 cases that failed before the fix);
also passes with `-Dtest.volume=20`.

---

## BUG-05 — `toIeee754Longs()`/`toIeee754Bytes()` give 0 for values in `[MIN_VALUE/2, MIN_VALUE)` of IEEE-754

**Status:** fixed (2026-11-22)
**Found:** 2026-11-19
**Where:** `Quadruple.toIeee754Longs()` (and `toIeee754Bytes()`, which uses it):
`unbiasedExponent < IEEE754_MIN_EXPONENT` (-16494) returns zero

**Reproduction:**
```java
// 2^-16495 = a half of the minimum IEEE-754 subnormal value (a tie), and 1.5 * 2^-16495
Quadruple tie   = new Quadruple(false, Quadruple.EXPONENT_BIAS - 16495, 0, 0);
Quadruple above = new Quadruple(false, Quadruple.EXPONENT_BIAS - 16495, 0x8000_0000_0000_0000L, 0);
tie.toIeee754Longs();     // {0, 0}, expected {0, 1} (the minimum subnormal; half-up)
above.toIeee754Longs();   // {0, 0}, expected {0, 1} (it is closer to the minimum subnormal than to 0)
```

**Cause:** the values with the exponent -16495 (i.e. in the range `[MIN_VALUE/2, MIN_VALUE)`) are converted to zero
without rounding. The javadoc describes this behavior ("the values whose magnitude is less than ...
(minimum positive value of IEEE-754 Quadruple) are converted to 0"), but it contradicts the beginning
of the same javadoc ("the IEEE-754 quadruple precision number nearest to the value", "the rounding mode is half-up").

**Fix:** zero is returned only for exponents less than -16495; the values with the exponent -16495 go to
the subnormal branch, which handles the shift by 113 bits correctly (the highest shifted-out bit is the implicit unity,
so the result is rounded up to the minimum subnormal). The javadoc of both methods says now that the values less than
a half of the minimum IEEE-754 value become zero.

**Tests:** `ConversionTest.shouldConvertToIeee754Longs/Bytes` (all the data, including the 8 cases that failed
before the fix, and the values just below `MIN_VALUE / 2`, which give 0).

---

## BUG-06 — `equals()` returns `false` for two different instances of NaN

**Status:** fixed (2026-11-22)
**Found:** 2026-11-19
**Where:** `Quadruple.equals(Object)`: `if (isNaN() && other.isNaN()) return false;`

**Reproduction:**
```java
Quadruple.nan().equals(Quadruple.nan());   // false, expected true (like Double.valueOf(Double.NaN).equals(Double.NaN))
```

**Cause:** the code treats all NaNs as different (only an instance is equal to itself), while
`compareTo()` considers all NaNs equal, `hashCode()` returns the same value for all NaNs
("Since NaNs are considered equal"), and `Double.equals()` considers all NaNs equal
(it compares `doubleToLongBits()`, which collapses all NaNs to the canonical one).
As a result, `equals()` is inconsistent with `compareTo()`, and e.g. a `HashSet` may contain any number of NaNs.

**Fix (proposed):** return `true` if both are NaN (regardless of the sign and the mantissa bits).

**Tests:** `ComparisonTest.shouldTestEquality` (all pairs, including 25 pairs of NaNs with different bit patterns;
before the fix, all of them failed).

---

## BUG-07 — `min()` and `assignMin()` ignore a NaN operand

**Status:** fixed (2026-11-22)
**Found:** 2026-11-19
**Where:** `Quadruple.min(Quadruple, Quadruple)`, `Quadruple.assignMin(Quadruple)`

**Reproduction:**
```java
Quadruple.min(Quadruple.nan(), Quadruple.one());    // 1.0, expected NaN (like Math.min(Double.NaN, 1.0))
Quadruple.min(Quadruple.one(), Quadruple.nan());    // 1.0, expected NaN
Quadruple.one().assignMin(Quadruple.nan());         // 1.0, expected NaN
Quadruple.nan().assignMin(Quadruple.one());         // 1.0, expected NaN
```

**Cause:** the methods rely on `compareTo()`, which considers NaN greater than any other value
(like `Double.compare()`), so the other operand is always the lesser one. `Math.min()` returns NaN
if any of the operands is NaN. `max()` and `assignMax()` give NaN anyway, since NaN is the greatest.

**Fix (proposed):** return (assign) NaN if any of the operands is NaN; mention it in the javadoc.

**Tests:** `ComparisonTest.shouldFindMin`, `ComparisonTest.shouldAssignMin` (all pairs, including 900 pairs
with exactly one NaN; before the fix, all of them failed).

---

## BUG-08 — `signum()` differs from `Math.signum()` for NaN and -0 (documentation only)

**Status:** closed (2026-12-12): the behavior is kept, described in the javadoc
**Found:** 2026-11-19
**Where:** `Quadruple.signum()`

**Reproduction:**
```java
Quadruple.nan().signum();                        // 1, Math.signum(double) gives NaN
new Quadruple(true, 0, 0, 0).signum();           // -1, Math.signum(double) gives -0.0
```

**Cause:** `signum()` returns `int`, so it can't return NaN for NaN and -0.0 for -0, like `Math.signum(double)`.
The result for NaN was not documented.

**Decision:** changing the return type to `double` was considered and rejected: it would be an incompatible change
of the API (`int s = q.signum()` would not compile, the code compiled earlier would fail with `NoSuchMethodError`),
while `BigDecimal.signum()` and `BigInteger.signum()` return `int`, too. The javadoc now says that the result for NaN
is meaningless, and `isNaN()` should be used.

**Tests:** `ComparisonTest.shouldReturnSignum` (including -0 and NaNs of both signs).

---

## BUG-09 — javadoc of comparison methods does not describe special values (documentation only)

**Status:** fixed in the javadoc (2026-11-21); for `equals()` and `min()` it describes the intended behavior (until BUG-06, BUG-07 are fixed)
**Found:** 2026-11-19
**Where:** javadoc of `Quadruple`; the code behaves like `Double` (except BUG-06, BUG-07, BUG-08).

1. `compareTo(Quadruple)`, `compareTo(long)`, `compareTo(double)`, `compare()`: should state that the order is
   that of `Double.compare()`: NaN is greater than any other value (including +Infinity), all NaNs are equal
   to each other, -0 is less than +0.
2. `compareMagnitudeTo()`, `compareMagnitudes()`: should state that NaN is greater in magnitude than any
   other value, all NaNs are equal, Infinity is greater than any finite value, -0 and +0 are equal in magnitude.
   `compareMagnitudeTo()` promises -1, 0, 1, while `compareMagnitudes()` promises
   "a negative integer, zero, or a positive integer" — make them consistent (the code returns -1, 0, 1).
3. `equals()`: should state that, like `Double.equals()`, all NaNs are equal to each other (after BUG-06 is fixed),
   and -0 is not equal to +0.
4. `max()`, `min()`, `assignMax()`, `assignMin()`: should state that the result is NaN if any of the operands is NaN
   (after BUG-07 is fixed), and that -0 is considered less than +0. In `max()` and `min()`, the description of `q2`
   says "first operand to compare".

**Fix (proposed):** correct the javadoc.

**Tests:** not applicable (the behavior is tested by `ComparisonTest`).

---

## BUG-10 — `sqrt(-0)` returns NaN instead of -0

**Status:** fixed (2026-11-22)
**Found:** 2026-11-20
**Where:** `Quadruple.sqrt()`: `if (negative) return assignNaN();` precedes the check for zero

**Reproduction:**
```java
new Quadruple(true, 0, 0, 0).sqrt();     // NaN, expected -0 (like Math.sqrt(-0.0) == -0.0, IEEE-754)
Quadruple.sqrt(new Quadruple(-0.0));     // NaN, expected -0
```

**Cause:** the sign is checked before the special values, so -0 is treated as a negative number.

**Fix (proposed):** check `isZero()` (and NaN) before the sign: `sqrt(±0) = ±0`, `sqrt(NaN) = NaN`,
`sqrt(x < 0) = NaN`; mention it in the javadoc.

**Tests:** `SpecialValuesTest.shouldComputeSqrtOfSpecialValuesLikeMathSqrt` (all special and negative values,
including -0, which failed before the fix).

---

## BUG-11 — subtraction may round "a half of the ulp plus a little" as a tie

**Status:** fixed (2026-11-22)
**Found:** 2026-11-20
**Where:** `Quadruple.subtractDifferentExp()` and `Quadruple.subtractSubnormalFromNormal()`
(called from `subtract()`, and from `add()` for operands of different signs)

**Reproduction:**
```java
// b = 2^-100 + 2^-129 + 2^-200: its bits below the LSB of 1.5 (2^-128) are a half of the ulp plus 2^-200
Quadruple b = new Quadruple(false, Quadruple.EXPONENT_OF_ONE - 100, 0x0000_0008_0000_0000L, 0x0000_0000_1000_0000L);
Quadruple.subtract(new Quadruple(1.5), b);
// mantLo = 0xFFFF_FFFF_F000_0000, expected 0xFFFF_FFFF_EFFF_FFFF:
// the exact difference is below the midpoint, it must be rounded down (in magnitude)
```

**Cause:** the mantissa of the subtrahend is shifted right by the difference of the exponents, and only
the highest 64 of the shifted-out bits are kept (`shiftedOutBits`). The borrow (rounding down) is decided by
`shiftedOutBits > HIGH_BIT`, i.e. "more than a half of the ulp". When the shift exceeds 64, the lower shifted-out bits
are lost, so that a half of the ulp plus a value less than 2^-64 ulp is treated as an exact half (a tie),
and the result is rounded up instead of down. In addition it is not a problem, since rounding half-up
needs only the highest shifted-out bit. If the result goes down to the lower binade, the result is correct.

**Fix:** `shiftMantissaRight()` sets the lowest bit of the returned shifted-out bits (a sticky bit)
if any of the bits beyond the 64 kept ones is 1 (shifts from 65 to 128). All the thresholds the shifted-out bits
are compared with (1/2, 1/4, 3/4 of the LSB) have the lowest bit 0, so the comparisons become exact.

**Tests:** `AddSubTest.shouldBeCorrectlyRounded` (all the data, including 62 cases that failed before the fix).
A probe of 300 000 subtractions with shifts from 65 to 128 and the shifted-out bits near 1/4, 1/2, 3/4 of the LSB
(with and without the sticky bits): 13 607 failures before the fix, none with shifts from 65 to 127 after it;
the remaining failures are BUG-27.

---

## BUG-12 — adding a subnormal value to a value with the exponent >= `0x8000_0001` gives a wrong result

**Status:** fixed (2026-11-22)
**Found:** 2026-11-20
**Where:** `Quadruple.addNormalAndSubnormal()`: `final int shift = exponent - 1;`

**Reproduction:**
```java
Quadruple.add(new Quadruple(4), Quadruple.minValue());   // 4 + 2^-128 ulp (mantLo = 1), expected 4
```
(the exponent of 4 is `0x8000_0001`). In other cases the result may differ from the correct one in any bits.

**Cause:** for exponents `0x8000_0001` and greater, `shift` is negative as `int`, so the check
`shift + lz > 128` ("the subnormal is too small to affect the result") does not work, and the mantissa
of the subnormal value is shifted by a negative distance (that Java takes modulo 64).
`subtractSubnormalFromNormal()` checks `(shift & 0xFFFF_FF00) != 0` and is not affected.

**Fix:** the same check as in `subtractSubnormalFromNormal()`: `(shift & 0xFFFF_FF00) != 0 || shift + lz > 128`.
It also prevents the overflow of `shift + lz` for exponents near `0x7FFF_FFFF`; that overflow did not affect
the results (it requires more leading zeros than the shift taken modulo 64 leaves, so the shifted mantissa was 0),
but the check did not work as intended.

**Tests:** `AddSubTest.shouldBeCorrectlyRounded` (all the data, including 182 cases with exponents >= `0x8000_0001`,
158 of which failed before the fix); the edge cases also include exponents `0x7FFF_FF7F`, `0x7FFF_FF80`, `0x7FFF_FFC0`.

---

## BUG-13 — subtracting a subnormal value from a value with the exponent 130 may give a wrong result

**Status:** fixed (2026-11-22)
**Found:** 2026-11-20
**Where:** `Quadruple.subtractSubnormalFromNormal()`: the check `shift + lz > 129` lets `shift == 129`
pass when the highest bit of the subnormal mantissa is set (`lz == 0`), and `shiftMantissaRight(129)`
is not designed for shifts greater than 128.

**Reproduction:**
```java
Quadruple a = new Quadruple(false, 130, 0, 0);                         // 2^-2147483517
Quadruple b = new Quadruple(false, 0, 0x8000_0000_0000_0000L, 0);      // a half of MIN_NORMAL, = a * 2^-130
Quadruple.subtract(a, b);
// exp = 0x81, mantHi = 0xFFFF_FFFF_FFFF_FFFF, mantLo = 0x8000_0000_0000_0000 (not even a neighbor of the exact value);
// expected a (exp = 0x82, mantissa = 0): a - a * 2^-130 is the tie between a and the next lower value
// (a - a * 2^-129), rounded half-up
```

**Cause:** see above; the subtraction of normal values handles the shifts of 129 and 130 bits by special methods
(`subtract_1e_129()`, `subtract_1e_130()`), the subtraction of a subnormal value has no such special cases.

**Fix:** a special case for `shift == 129`, `subtractSubnormal_1e_129()` (only `lz == 0` gets there):
the subtrahend is in `[1/4, 1/2)` of the LSB of the minuend, so the result is the minuend, except a power of 2
minus more than 1/4 of its LSB, which gives the minuend minus a half of the LSB (in the lower binade);
exactly 1/4 of the LSB is a tie, rounded up to the minuend.

**Tests:** `AddSubTest.shouldBeCorrectlyRounded` (all the data, including 48 cases that failed before the fix).

---

## BUG-14 — subnormal products are rounded twice

**Status:** fixed (2026-11-22)
**Found:** 2026-11-20
**Where:** `Quadruple.multUnsigned()`: `roundBuffer()`, then `normalizeSubnormal()` / `makeSubnormal()`

**Reproduction:**
```java
Quadruple a = new Quadruple(false, 0x4000_00E9, 0xCBEC_F7B0_0000_0000L, 0);
Quadruple b = new Quadruple(false, 0x3FFF_FEF6, 0x0464_3416_BA2D_68B1L, 0xD5A3_9A42_6800_0000L);
Quadruple.multiply(a, b);
// exp = 0, mantHi = 0x0000_0000_E9E8_58DA, mantLo = 0x3BF4_64EA_969C_6BE6,
// expected mantLo = 0x3BF4_64EA_969C_6BE5: the exact product is below the midpoint by 5.8e-11 ulp
```

**Cause:** the product is first rounded half-up to 128 fractional bits, as for a normal result (`roundBuffer()`),
and then, if the result is subnormal, it is shifted right and rounded half-up again (`makeSubnormal()`).
If the first rounding turns a tail like `0111..11|1..` into `1000..00`, the second rounding sees a tie and rounds up,
though the exact value is below the midpoint. To compensate the first rounding, `normalizeSubnormal()` clears
the LSB of the rounded value if it was rounded up, which in turn sometimes makes the result rounded down,
though the exact value is above the midpoint (2 of the cases). Normal results are not affected.

**Fix:** if the product is going to be subnormal (the preliminary exponent, plus 1 if the product of the mantissas
is 2 or more, is 0 or less), `multUnsigned()` calls `makeSubnormalProduct()`, which takes the bits of the subnormal
mantissa directly from the full unrounded 258-bit product and rounds it once, half-up by the highest shifted-out bit
(a carry gives `MIN_NORMAL`). `normalizeSubnormal()`, with its compensation of the first rounding, is removed.

**Tests:** `MultiplyTest.shouldBeCorrectlyRounded` (all the data, including 370 cases that failed before the fix);
also passes with `-Dtest.volume=20` (426 290 cases).

## BUG-15 — square roots slightly above the midpoint may be rounded down

**Status:** fixed (2026-11-22)
**Found:** 2026-11-20
**Where:** `Quadruple.sqrt()`: `sqrtMant()` (and `multBySqrt2()` for odd exponents), rounding by the highest bit of `thirdWord`

**Reproduction:**
```java
Quadruple q = new Quadruple(false, 0x8000_095C, 0x4254_054A_B753_15E2L, 0x6C31_4590_EFB6_D3BFL);
Quadruple.sqrt(q);
// exp = 0x8000_04AD, mantHi = 0x963D_C9AB_69F5_9CDD, mantLo = 0x37B1_B4B0_EF34_DE3B,
// expected mantLo = 0x37B1_B4B0_EF34_DE3C: the exact root is above the midpoint by 3.3e-28 ulp
```

**Cause:** the root is computed with 64 extra bits (`thirdWord`) and rounded half-up by the highest of them,
but only about 31 of the extra bits are correct, and the computed root is slightly less than the exact one.
So if the exact root is above the midpoint by less than ~2^-31.5 ulp, the result may be rounded down.
The error is always in this direction; roots farther from the midpoint are always rounded correctly.
`Math.sqrt()` is correctly rounded (IEEE-754), and so is `Quadruple.divide()`.

**Fix:** `rootRoundsUp()`: if the extra bits are within 2^40 of `0x8000...` (2^-24 ulp from the midpoint),
the rounding is decided exactly: `(2R + 1)^2` is compared with the argument's significand shifted by 130 bits
(131 for odd exponents), `R` being the 129-bit truncated root (on `BigInteger`; such roots are rare, ~2^-23
of random arguments). The root computed by `sqrtMant()` is truncated to 160 bits (an error < 2^-32 ulp,
times sqrt(2) for odd exponents); the tests fail with the zone narrowed to 2^32 (2^-32 ulp) and pass with 2^33,
so 2^40 gives a margin of 2^7. The javadoc says now that the root is correctly rounded.

**Tests:** `SqrtTest.shouldBeCorrectlyRounded` (all the data, including 4234 cases closer to the midpoint
than 2^-31 ulp, 1635 of which failed before the fix); also passes with `-Dtest.volume=20` (180 024 cases).

## BUG-16 — an exponent of more than 18 digits may overflow and give 0 instead of Infinity, or vice versa

**Status:** fixed (2026-11-22)
**Found:** 2026-11-20
**Where:** `NumberParser.NumberParts.parseLong()` and `NumberParser.buildQuadruple()`: `exp10 += exp10Corr`

**Reproduction:**
```java
new Quadruple("123e999999999999999999999");     // 0.0, expected Infinity
new Quadruple("10e9223372036854775807");        // 0.0, expected Infinity
new Quadruple("0.01e-99999999999999999999");    // Infinity, expected 0.0
```

**Cause:** an exponent of more than 18 digits is replaced by `Long.MAX_VALUE` (with the sign, `-Long.MAX_VALUE`),
and then the correction for the position of the decimal point is added to it (+2 for "123e...", -2 for "0.01e..."),
which overflows `long`. Strings with the correction 0 (e.g. "1e999...") or -1 (e.g. "0.1e-999...") are not affected.

**Fix:** `parseLong()` replaces an exponent of more than 18 digits with `Long.MAX_VALUE / 2` (with the sign,
`-Long.MAX_VALUE / 2`), which is still far beyond the range of exponents and can't overflow when the correction
(an `int`) is added to it. A minimal fix, since the parser is to be rewritten (task 3).

**Tests:** `StringParsingTest.shouldParseNumbersWithDeclaredAccuracy` (the 7 cases that failed before the fix
are now among the extreme exponents in `StringParsingData.numbers()`).

## BUG-17 — javadoc of `toString()` does not match its output (documentation only)

**Status:** fixed in the javadoc (2026-11-21)
**Found:** 2026-11-20
**Where:** javadoc of `Quadruple.toString()`; `SIGNIFICANT_DIGITS = 40`

`new Quadruple(1).toString()` gives `1.000000000000000000000000000000000000000e+00`: 40 significant digits,
39 after the point. 40 digits are enough for the string to identify the value unambiguously (129 bits need
`ceil(129 * log10(2)) + 1 = 40` digits), so the javadoc should be corrected.

The javadoc should also state the rounding: half-up, but within ~3e-18 of the unit of the last digit from the midpoint
between two adjacent 40-digit decimals (including exact midpoints, e.g. `2^-58`, which has 41 digits ending in 5)
the direction is unpredictable (`ToStringTest` accepts both within 1e-17); and that the string is always read back
exactly by `Quadruple(String)`.

## BUG-18 — a sign before a designation of a special value is not accepted (except INFINITY)

**Status:** fixed (2026-12-12)
**Found:** 2026-11-20
**Where:** `NumberParser.parse()`: the whole string is looked up in `QUADRUPLE_CONSTS`

**Reproduction:**
```java
new Quadruple("-NaN");          // NumberFormatException, Double.parseDouble("-NaN") gives NaN
new Quadruple("-MAX_VALUE");    // NumberFormatException (the message shows "-maxvalue", without '_')
```

**Expected:** an optional sign before any designation (`MIN_VALUE`, `Quadruple.MAX_VALUE`, `NaN`,
`POSITIVE_INFINITY`, etc.) negates the value; for NaN the sign is ignored, like in `Double.parseDouble()`.
So `"-NEGATIVE_INFINITY"` gives +Infinity. The javadoc of `assign(String)` should describe it.
The message of the exception should show the original string (with the separators '_').

**Fix:** `StringParser.assignConstant()` strips the sign, looks up the designation, and negates the value if needed.

**Tests:** `StringParsingTest.shouldAcceptSignBeforeDesignations` (15 cases);
invalid combinations (`"--NaN"`, `"- NaN"`, etc.) are in `StringParsingTest.shouldRejectInvalidStrings`.

## BUG-19 — the suffixes `d`, `D`, `f`, `F` and hexadecimal literals are not accepted

**Status:** fixed (2026-12-12)
**Found:** 2026-11-20
**Where:** `NumberParser.NumberParts.FP_STRING_PTRN` (`StringParser.decompose()` since 1.2.3)

**Reproduction:**
```java
new Quadruple("1d");            // NumberFormatException, Double.parseDouble("1d") gives 1.0
new Quadruple("0x1.8p1");       // NumberFormatException, Double.parseDouble("0x1.8p1") gives 3.0
```

**Expected:** the syntax of `Double.parseDouble()` (extended): the type suffixes are allowed and ignored;
hexadecimal literals (`0x<hex digits>[.<hex digits>]p<binary exponent>`, with an optional suffix)
are converted exactly, or rounded half-up if they have more than 129 significant bits.

**Fix:** `StringParser.parse()` skips the suffix; `StringParser.parseHexLiteral()` parses hexadecimal literals.

**Tests:** `StringParsingTest.shouldIgnoreTypeSuffixes`;
`StringParsingTest.shouldParseHexadecimalLiteralsExactly` (hand-written, random, and near-midpoint literals,
the result must be rounded exactly) and `StringParsingTest.shouldParseHexStringsOfDoubles`.

## BUG-20 — values from `2^(2^31 + 1)` (~3.52e646456993) up to `1e646456994` give wrong finite values instead of Infinity

**Status:** fixed (2026-11-22)
**Found:** 2026-11-20
**Where:** `NumberParser.findBinaryMantissa()`: `owner.exponent = (int)exp2;`

**Reproduction:**
```java
new Quadruple("3.6e646456993");   // exp = 0x0000_0000, mantHi = 0x0594_14DE_81E0_BCAF, mantLo = 0x378B_0BAE_B7EA_4339
new Quadruple("9.99e646456993");  // exp = 0x0000_0001, ...: a value near MIN_NORMAL
// expected Infinity in both cases; "1.77e646456993" and "3.5e646456993" correctly give Infinity
```

**Cause:** strings with decimal exponents greater than that of `MAX_VALUE` (646456993) are recognized as overflowing
before the computation (`exceedsAcceptableExponentRange()`). For the others, the biased binary exponent is computed
as a `long` and then cast to `int`; only the exponent equal to `EXPONENT_OF_INFINITY` is recognized as infinity,
greater ones wrap around.

**Fix:** `findBinaryMantissa()` assigns Infinity if the biased binary exponent (a `long`) is greater than
`EXPONENT_OF_MAX_VALUE`, before casting it to `int`.

**Tests:** `StringParsingTest.shouldParseNumbersWithDeclaredAccuracy` (all the data; the disabled test had 46 cases,
44 of which failed before the fix; the other two, ±1.23456e2147483648 added later from the old tests, got into it
because of an `int` overflow in the criterion, and were parsed correctly). The criterion is removed;
"3.6e646456993" and "-9.99e646456993" are among the extreme exponents in `StringParsingData.numbers()`.

## BUG-21 — javadoc of `assign(String)` does not mention the separator `_` (documentation only)

**Status:** fixed in the javadoc (2026-11-21): `_` is described as ignored wherever it is (the current behavior)
**Found:** 2026-11-20
**Where:** javadoc of `Quadruple.assign(String)` and `Quadruple(String)`; `NumberParser.parse()`: `source.replaceAll("\\_", "")`

The parser removes all the characters `_` from a numeric string before parsing it, wherever they are:
`"1_000"` gives 1000, but `"_1_"`, `"1e1_0"` (1e10) and `"1_._5"` are accepted too. `Double.parseDouble()`
does not accept `_` at all. The javadoc should describe the separator, and where it is allowed;
if it should be allowed only between digits (like in Java literals), it's a change of behavior.
Currently tested (`StringParsingTest`) only between digits of the mantissa.

## BUG-22 — `toHexString()` puts a space after `e`, and its output can't be parsed back

**Status:** fixed (2026-12-12)
**Found:** 2026-11-21
**Where:** `Quadruple.hexString()`: `"%s%s %s e %s"`; `NumberParser`

**Reproduction:**
```java
new Quadruple(-1.5).toHexString();   // "-8000_0000_0000_0000 0000_0000_0000_0000 e 7fff_ffff"
// the javadoc gives "-8000_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff"
new Quadruple(new Quadruple(-1.5).toHexString());   // NumberFormatException
```

**Expected:** the format of the javadoc, without the space: `±hhhh_hhhh_hhhh_hhhh hhhh_hhhh_hhhh_hhhh ehhhh_hhhh`
(mantHi, mantLo, the biased exponent, as they are). `assign(String)` should accept this format and set the fields
as they are, so that `new Quadruple(q.toHexString())` has the same fields as `q` for all values
(for NaN, at least a NaN).

**Fix:** `Formatter.hexString()` gives the format of the javadoc; `StringParser.parseHexFields()` reads it.
The old format, with the space after `e`, is accepted, too. The number of the digits must be exact.

**Tests:** `ToStringTest.shouldGiveFieldsInHexString` and `ToStringTest.shouldBeReadBackFromHexString`;
strings with errors are in `StringParsingTest.shouldRejectInvalidStrings`.

## BUG-23 — javadoc of the constructors from parts says the exponent is unbiased, but it is biased (documentation only)

**Status:** fixed in the javadoc (2026-11-21)
**Found:** 2026-11-21
**Where:** javadoc of `Quadruple(boolean negative, int exponent, long mantHi, long mantLo)` and
`Quadruple(int exponent, long mantHi, long mantLo)`: "@param exponent the binary exponent (unbiased)"

The constructors set the field `exponent` as it is, i.e. the biased exponent: `new Quadruple(false, 0x7FFF_FFFF, 0, 0)`
is 1.0 (`EXPONENT_OF_ONE`), `new Quadruple(false, 0, 0, 1)` is `MIN_VALUE`. The javadoc should say
"the binary exponent (biased), as returned by `exponent()`", and refer to `EXPONENT_BIAS`.

## BUG-24 — `nextRandom()` fills the free low bits wrongly if the 64 high bits of the mantissa are zero (low priority)

**Status:** fixed (2026-11-22); was low priority (probability ~2^-64 per call)
**Found:** 2026-11-21
**Where:** `Quadruple.nextRandom(Random)`: `randQ.mantLo |= rand.nextLong() >>> 64 - expDiff;`

After `1.f - 1` is normalized, its lowest `expDiff` bits are zero and are to be filled with random bits.
If `expDiff > 64` (i.e. the 64 high bits of the random fraction are zero), the shift `64 - expDiff` is negative
and taken modulo 64, so a wrong number of bits is filled, and the free bits of `mantHi` are not filled at all.

**Fix:** if `expDiff > 64`, all of `mantLo` and `expDiff - 64` low bits of `mantHi` are filled with random bits
(for `expDiff <= 64` the sequence of values for a given `Random` is the same as before). Also, if both random words
are 0 (probability 2^-128), the result is 0; before, the free bits of the zero were filled, giving a subnormal value.

**Tests:** `RandomValuesTest.shouldFillFreeBitsWhenHighWordOfFractionIsZero` (a `Random` with a given sequence
of `nextLong()` values: 2^-64, 2^-65, 2^-96, 2^-128 and 0; fails before the fix).

## BUG-25 — `assign(BigDecimal)` throws `ArithmeticException` for values not less than `10^(2^31)`

**Status:** fixed (2026-11-22)
**Found:** 2026-11-21
**Where:** `Quadruple.assign(BigDecimal)`: `findBinaryExponent()`: `int exp10 = value.precision() - value.scale() - 1`,
`raise10toPower(exp10)`; also `value.stripTrailingZeros()` for scales near `Integer.MIN_VALUE`

**Reproduction:**
```java
new Quadruple(new BigDecimal(BigInteger.valueOf(123), Integer.MIN_VALUE));   // 123e2147483648
// ArithmeticException: Underflow (from BigDecimal.divide()), expected Infinity
```

**Cause:** the decimal exponent of the leading digit, `precision - scale - 1`, is computed as `int` and overflows
if it is not less than 2^31 (the scale is close to `Integer.MIN_VALUE`); then BigDecimal operations with the
resulting scales throw `ArithmeticException` (`Underflow` or `Overflow`). Values with smaller exponents
(e.g. 1e2147483647) correctly give Infinity, tiny values (scales near `Integer.MAX_VALUE`) correctly give 0.

**Fix:** before `stripTrailingZeros()` and any BigDecimal arithmetic, `assign(BigDecimal)` computes the exponent
of the leading digit as `long`; if it exceeds `MAX_EXP10` (646456993), the value is not less than 1e646456994,
which is greater than `MAX_VALUE`, and Infinity with the sign of the value is assigned.

**Tests:** `BigDecimalConversionTest.shouldConvertBigDecimalWithDeclaredAccuracy` (all the data, including the 55 cases
that failed before the fix).

## BUG-26 — javadoc should state the accuracy of operations and conversions, as confirmed by the tests (documentation only)

**Status:** fixed in the javadoc (2026-11-21): the section "Accuracy" in the class description, a reference to it in all forms of the arithmetic operations and `sqrt()`, and the details in `toString()`, `bigDecimalValue()`
**Found:** 2026-11-21

What the tests have confirmed (besides the bugs listed above), to be described where appropriate (done):

| Method | Accuracy (half-up, ties away from zero, unless stated otherwise) | Test |
|---|---|---|
| `add`, `subtract`, `multiply` (all forms) | correctly rounded (except BUG-11..14, BUG-27) | `AddSubTest`, `MultiplyTest` |
| `divide` (all forms) | correctly rounded | `DivideTest` |
| `sqrt` | correctly rounded, except roots above the midpoint by less than ~2^-31.5 ulp (BUG-15) | `SqrtTest` |
| `Quadruple(String)`, `assign(String)` | below the midpoint by less than 1e-17 ulp: either (measured max 5.8e-18); the midpoint and above: up (already in the javadoc) | `StringParsingTest` |
| `Quadruple(BigDecimal)`, `assign(BigDecimal)` | below the midpoint by less than 1e-40 ulp: either (measured max 1.4e-41) (already in the javadoc) | `BigDecimalConversionTest` |
| `toString()` | 40 digits; within ~3e-18 of the unit of the last digit from the midpoint (including exact midpoints): either; always read back exactly (BUG-17) | `ToStringTest` |
| `bigDecimalValue()` | 100 digits HALF_EVEN; within ~3.7e-21 of the unit of the last digit from the midpoint: either, exact midpoints: to even; always read back exactly | `BigDecimalConversionTest` |
| conversions to `double`, `float`, IEEE-754 quad, `long`, `int` | see `ConversionTest` | `ConversionTest` |

Also fixed with it: the class description said that the class is not thread safe, even with different instances;
it is conditionally thread safe (confirmed by `ThreadSafetyTest`), and the description says so now.

---

## BUG-27 — subtraction whose result is just below a power of 2 may be rounded up to the power of 2

**Status:** fixed (2026-11-22)
**Found:** 2026-11-22 (by a probe for BUG-11)
**Where:** `Quadruple.subtractDifferentExp()` (called from `subtract()`, and from `add()` for operands of different signs)

**Reproduction:**
```java
// a = 2^e + 1 ulp, b = 1.498 ulp(a): a - b = 2^e - 0.498 ulp(a), in the lower binade, where the ulp is a half as much
Quadruple a = new Quadruple(false, 0x800A_227B, 0, 1);
Quadruple b = new Quadruple(false, 0x800A_21FB, 0x7F85_A0CA_E001_3E42L, 0);
Quadruple.subtract(a, b);
// 2^e (exp = 0x800A_227B, mantissa 0), expected 2^e - ulp(a)/2 (exp = 0x800A_227A, mantissa 0xFFFF...FFFF)
```

**Cause:** when the integer part of the shifted subtrahend (in units of the LSB of the minuend) is subtracted
and the mantissa becomes 0 without a borrow from the implicit unity, the result before the rounding is exactly
the power of 2 at the lower bound of the binade, and the rest of the subtrahend `r` (the shifted-out bits) must
still be subtracted. In the lower binade, the ulp is a half as much, so the result is `2^e - ulp/2` if
`1/4 < r <= 1/2` LSB. The code handled only `r == 1/2` (`shiftedOutBits == HIGH_BIT`), so for `1/4 < r < 1/2`
it gave `2^e`. (`r > 1/2` is handled by the borrow, `r <= 1/4` correctly gives `2^e`.)
The same branch in `subtractSubnormalFromNormal()` has the correct condition.

**Fix:** the same condition as in `subtractSubnormalFromNormal()`:
`shiftedOutBits == HIGH_BIT || shiftedOutBits > 0x4000_0000_0000_0000L` (a signed comparison: `1/4 < r < 1/2`).

**Tests:** `AddSubTest.shouldBeCorrectlyRounded`, with the new data `AddSubData.binadeBoundary()`
(1000 pairs: shifts from 1 to 128, `r` random or equal or close to 1/4, 1/2, 3/4 of the LSB;
482 cases failed before the fix). The former data never had the difference exactly at a power of 2 before the rounding.
