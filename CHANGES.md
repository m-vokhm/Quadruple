# Changes

The numbers `BUG-xx` refer to [KNOWN_ISSUES.md](KNOWN_ISSUES.md), which describes each bug in detail:
how to reproduce it, its cause, the fix, and the tests that cover it.

## 1.7.1 (2026-12)

`QuadMath.fma`, `hypot` and `cbrt` are faster; their results are the same, bit for bit (Java 21):

| Function | 1.7.0 | 1.7.1 |
|---|---|---|
| `fma` | 80 ns | 50 ns |
| `hypot` | 182 ns | 133 ns |
| `cbrt` | 437 ns | 289 ns |

The cube root is estimated with one step of Halley's method instead of two steps of Newton's. For both roots,
the exact square (cube) of the candidate is computed once, and the correction is found from the difference
in `double`; the exact search among the neighbors remains only for the cases where the root is too close to a midpoint.
`hypot` computes the radicand directly from the squares of the significands; `fma` uses a 320-bit window instead
of a 512-bit one and computes the product and the sum in local variables, without branches on carries.

The tests of these functions include values whose mantissas are runs of ones and zeros, and the cases, found by search,
that make the rarest carries in the new code.

## 1.7.0 (2026-12)

The jar is a multi-release one: on Java 21 and later, the higher half of the unsigned product of 64-bit values
is computed by `Math.unsignedMultiplyHigh()`, an intrinsic of the JIT compiler (a single instruction on x86-64),
instead of its emulation with `Math.multiplyHigh()`. The results are the same, bit for bit; the API is the same,
Java 17 is still enough. On Java 21 the operations that rely on such products are faster:

| Operation | 1.6.1 | 1.7.0 |
|---|---|---|
| `multiply` | 18.1 ns | 16.7 ns |
| `divide` | 27.4 ns | 25.7 ns |
| `toString()` | 161 ns | 150 ns |
| `exp`, `log` | 301, 379 ns | 280, 359 ns |
| `pow` | 1.49 µs | 1.34 µs |
| `sin`, `cos`, `tan` | 561, 573, 777 ns | 486, 496, 669 ns |
| `atan`, `asin` | 585, 946 ns | 506, 862 ns |

The other operations (addition, subtraction, square root, parsing) are the same.
Only one small package-private class differs between the versions; the tests run on both
(`mvn verify` runs them again on the jar, where Java 21 uses the classes of `META-INF/versions/21`).
The sources jar contains the sources for Java 21 in `META-INF/versions/21`, as the main jar contains their classes.

## 1.6.1 (2026-12)

The functions of `QuadMath` are faster, most of them about twice. Their results are the same, bit for bit;
the API and the other classes are the same.

| Function | 1.6.0 | 1.6.1 |
|---|---|---|
| `exp`, `expm1` | 610–750 ns | 350 ns |
| `log`, `log1p`, `log2`, `log10` | 0.9–1 µs | 450–500 ns |
| `pow` | 3.4 µs | 1.5 µs |
| `sin`, `cos` | 1.3 µs | 650 ns |
| `tan` | 1.6 µs | 850 ns |
| `atan`, `atan2` | 1.4 µs | 650 ns |
| `asin`, `acos` | 2.2 µs | 1.05 µs |
| `sinh`, `cosh`, `tanh` | 1.1–1.2 µs | 550–700 ns |
| `asinh`, `acosh`, `atanh` | 1.5–1.6 µs | 650–800 ns |

`fma`, `hypot`, `cbrt` and `pow` with the exponents 2 and 3 are the same as before.

- The series (Horner's scheme) are unrolled, in local variables, without arrays and without branches on the carries;
  their last steps, whose errors are multiplied by high powers of the argument, are computed with fewer words.
- The series of `sin` and `cos` are used for smaller arguments and are shorter; only the needed one of `sin r` and `cos r`
  is computed.
- The internal division and square root use Newton's steps of the precision they need.

## 1.6.0 (2026-12)

Trigonometric and hyperbolic functions in `QuadMath`. The existing methods and their speed are the same.

- `sin`, `cos`, `tan`: like those of `Math`, the argument is reduced exactly (by the Payne-Hanek method) for any
  `|x| < 2^1024`, i.e. for any value of `double`; for greater arguments the result is NaN.
- `sinChecked`, `cosChecked`, `tanChecked`: the same, but throw an `ArithmeticException` for `|x| >= 2^128`.
  For such arguments, the ulp of `x` is greater than `pi/4`, so that adjacent values of `x` give unrelated results,
  and the result, though defined mathematically for the exact value of `x`, is meaningless.
- `asin`, `acos`, `atan`, `atan2(y, x)`; the special values are the same as for `Math`.
- `sinh`, `cosh`, `tanh` (like those of `Math`) and their inverses `asinh`, `acosh`, `atanh`.
- All of them are almost correctly rounded, like `exp` and `log`: the error is less than `0.5 + 1e-15` ulp.
  They keep the relative precision where the result is small: `sin x` near multiples of `pi`, `acos x` near 1,
  `sinh x`, `asinh x` and `atanh x` for small `x`, `acosh x` near 1, etc.
- Each function has a version for `Quadruple` and a version for `QuadValue`.
- The approximate times are: `sin` and `cos` 1.3 µs, `tan` 1.6 µs, `atan` and `atan2` 1.4 µs, `asin` and `acos` 2.2 µs,
  the hyperbolic functions and their inverses 1.1–1.6 µs.

## 1.5.0 (2026-12)

A new class, `QuadMath`, with mathematical functions of `Quadruple` and `QuadValue` values, like those of `java.lang.Math`.
The existing methods of `Quadruple` and `QuadValue` and their speed are the same.

- Each function has a version for `Quadruple` and a version for `QuadValue`; it returns a new instance of the same type
  and doesn't change its arguments. The special values (NaN, infinities, -0) are treated the same way as by `Math`.
- Constants: `E`, `PI`, `LN2`, `LN10` (`QuadValue`, correctly rounded).
- Rounding to integers: `floor`, `ceil`, `rint` (ties to even), `round` (ties away from zero; unlike `Math.round`,
  it returns a value of the same type, not a `long`).
- Functions of the binary representation: `ulp`, `nextUp`, `nextDown`, `nextAfter`, `copySign`, `scalb`, `getExponent`
  (it returns a `long`, like `unbiasedExponent()`).
- Correctly rounded functions (to the nearest, ties away from zero, like the arithmetic): `fma(a, b, c)` (`a * b + c`
  with a single rounding), `hypot(x, y)` (without intermediate overflow or underflow), `cbrt(x)`.
- Almost correctly rounded functions: `exp`, `expm1`, `log`, `log2`, `log10`, `log1p`, `pow(x, y)` and `pow(x, long n)`.
  The result is the nearest value, unless the exact value is closer than `1e-15` ulp to the midpoint between two
  adjacent values, in which case it may be either of them; i.e. the error is less than `0.5 + 1e-15` ulp.
  `log2(2^n)` and `log10(10^n)` are exactly `n`; for an integer exponent, `pow` finds exact results and midpoints
  exactly and rounds them correctly.
- The approximate times are: `fma` 85 ns, `hypot` 190 ns, `cbrt` 490 ns, `exp` 600 ns, `expm1` 850 ns, the logarithms 1 µs,
  `pow` 3.4 µs, `pow(x, 2)` and `pow(x, 3)` 140 ns.

## 1.4.0 (2026-12)

An immutable class, `QuadValue`; the existing methods of `Quadruple` and their speed are the same.

- `QuadValue` is an immutable counterpart of `Quadruple`, with the same representation, range, precision and rounding.
  It has arithmetic operations and the square root, comparisons, conversions from and to other types, and constants
  (`ZERO`, `ONE`, `TWO`, `TEN`, `PI`, `MAX_VALUE`, `NaN` etc.). Each arithmetic operation returns a new value.
  Instances can be freely shared between threads, used as constants and as keys of maps.
- The arithmetic methods of `QuadValue` accept `QuadValue`, `Quadruple`, `long` and `double` arguments
  and return a `QuadValue`.
- `Quadruple` has got a constructor, `assign()`, `add()`, `subtract()`, `multiply()`, `divide()` and `compareTo()`
  with `QuadValue` arguments. Like the other instance methods, the arithmetic ones change the instance they are called on.
- `equals()` never considers a `Quadruple` and a `QuadValue` equal, like `Integer` and `Long`;
  `compareTo()` of both classes compares the values.

## 1.3.1 (2026-12)

Faster arithmetic on data that don't repeat; no changes in the API, the results are the same bit for bit.

In the previous versions the arithmetic contained conditional jumps that depend on the operands.
The benchmarks processed the same 4096 pairs of operands over and over, so the branch predictor of the processor
memorized them all, and the jumps seemed to cost nothing. On new data, as in most of real calculations,
the operations were 1.4 - 2.7 times slower than the benchmarks showed. Now there are almost no such jumps.

- On new data, addition and subtraction take about 30% less time, division 45% less, the square root more than 60% less.
  Solving a system of linear equations with a matrix of 400 x 400 takes about 45% less time.
- The speed of multiplication no longer depends on what the program did before: after any use of division,
  the square root, `toString()` or parsing it used to become about 1.5 times slower (29 ns instead of 18.5 in our measurements),
  since the JIT compiler compiled a method shared by all of them in a less suitable way. Without that, multiplication
  is only slightly faster than it was.
- If the same few thousands of operands are processed repeatedly, addition, subtraction and multiplication
  are now slower than in 1.3.0: about 9.5 ns instead of 6.5 for the first two, 16 instead of 12 for multiplication.
  Addition and subtraction of subnormal values and of values with very different exponents
  take 10 - 13 ns instead of 3 - 4 in this case.
- The other operations (conversions, parsing, `toString()`) are the same.

## 1.3.0 (2026-12)

Strings: more forms are accepted, and the output of `toHexString()` can be read back. All the known issues
are closed, no tests are disabled.

- `Quadruple(String)` and `assign(String)` accept a sign before any designation of a special value,
  e.g. `"-MAX_VALUE"`, `"-NaN"` (the sign of NaN is ignored) (BUG-18).
- They also accept and ignore the type suffixes `d`, `D`, `f`, `F` after a number, like `Double.parseDouble()`,
  and hexadecimal floating-point literals, e.g. `"0x1.8p1"`, which are always rounded exactly (BUG-19).
- `toHexString()` no longer puts a space after `e`, its output is now as described in its javadoc:
  `-8000_0000_0000_0000 0000_0000_0000_0000 e7fff_ffff`. `Quadruple(String)` and `assign(String)` accept such strings
  (the old form with the space as well) and restore exactly the same value (BUG-22).
- The javadoc of `signum()` describes its results for NaN and -0; the behavior is the same (BUG-08).
- Parsing of short numbers is about 10% faster; the speed of other operations is the same.

## 1.2.4 (2026-12)

Faster arithmetic and conversions from and to `BigDecimal`; no changes in the API,
the results of the arithmetic are the same bit for bit.

- Multiplication is about 5 times faster, division almost 4 times, the square root about 16 times.
  They now operate on 64-bit words in local variables instead of arrays of 32-bit words,
  and no longer use thread-local buffers. Division computes the quotient by multiplying by the reciprocal
  of the divisor, and the square root starts from `Math.sqrt()`; both are corrected by the exact remainder,
  so that the results remain correctly rounded.
- Addition is a few percent faster in the common case of two normal operands.
- `bigDecimalValue()` is about 25 times faster, `assign(BigDecimal)` and `Quadruple(BigDecimal)`
  about 10 times faster for long values and about 80 times for short ones. Instead of `BigDecimal` arithmetic
  with great powers of two, they now multiply by powers of ten from a new table with 512-bit mantissas.
  The results of `bigDecimalValue()` are the same; `assign(BigDecimal)` now rounds down some values
  that are below the midpoint between two adjacent `Quadruple` values by less than `1e-40` of the unit
  of the last bit, which were rounded up (either is allowed by the documentation).
- The library is compiled with `--release 17`, which guarantees that it uses only the API of Java 17.

## 1.2.3 (2026-12)

Faster conversions between strings and `Quadruple`; no changes in the API or in the syntax of strings.

- Parsing strings (`Quadruple(String)`, `assign(String)`) is about 10 times faster and allocates no memory.
  The string is now analyzed in a single pass without regular expressions, and the decimal value is converted
  to binary with a table of powers of ten. The results stay within the documented accuracy and are closer
  to the correctly rounded values: the values below the midpoint between two adjacent `Quadruple` values
  by less than 1e-17 ulp may still be rounded up, but now only those closer to it than ~3.5e-18 ulp (formerly ~8e-18).
  The message of the `NumberFormatException` now quotes the string as it was passed.
- `toString()` is about 4 times faster and allocates about a third of the memory it used to.
  Values that are exactly halfway between two 40-digit decimals are now always rounded up, as documented
  (formerly some of them were rounded down); otherwise the results are the same.

## 1.2.2 (2026-12)

Internal refactoring: no changes in the behavior, the results or the speed.
The implementation has been moved from `Quadruple` into package-private classes of the same package
(arithmetic, square root, conversions, `toString()` and string parsing); `Quadruple` keeps the public API
and the serialized form.

- Removed the empty `protected` methods that served as section markers in the source code
  (e.g. `____Constructors____()`); they did nothing and were not documented, but were visible to subclasses.
- README: the performance data have been updated. `BigDecimal` is now measured with the operands rounded to 38 digits,
  as intended; the figures published after the release of 1.2.1 used exact operands up to 100 digits long,
  which made `BigDecimal` about twice as slow.

## 1.2.1 (2026-11)

A bug-fix release: no changes in the API or in the syntax of strings.
All arithmetic operations and the square root are now correctly rounded,
and the conversions to `double`, `float` and IEEE-754 quadruple are correctly rounded
in the whole range, including subnormal results.

### Arithmetic

- Subtraction (and addition of values of different signs) could round a result that was a half of the ulp
  plus a little away from a representable value as a tie, if the exponents of the operands differed
  by more than 64 (BUG-11).
- Subtraction whose result was just below a power of 2 could be rounded up to the power of 2 (BUG-27).
- Adding a subnormal value to a value with a biased exponent of `0x8000_0001` or greater gave a wrong result (BUG-12).
- Subtracting a subnormal value with the highest bit of the mantissa set from a value with the exponent 130
  gave a wrong result (BUG-13).
- Subnormal products were rounded twice and could differ from the correctly rounded value by one ulp (BUG-14).
- `sqrt()`: roots slightly above the midpoint between two adjacent values (by less than ~2^-31 ulp)
  could be rounded down; now the rounding near the midpoint is decided exactly (BUG-15).
- `sqrt(-0)` returned NaN instead of -0, unlike `Math.sqrt()` (BUG-10).

### Conversions

- `doubleValue()` rounded exact ties half-up instead of half-even in the subnormal range of `double` (BUG-03).
- `floatValue()` rounded the value twice, via `double`, and could give a wrong result for values
  very close to the midpoint between two adjacent floats; now it rounds directly to `float` (BUG-04).
- `toIeee754Longs()` and `toIeee754Bytes()` gave 0 for values not less than a half of the minimum
  IEEE-754 subnormal value; now they give the minimum subnormal value (BUG-05).
- `assign(double)` with `±Double.MIN_VALUE` kept a part of the previous mantissa of the instance (BUG-01).
- `Quadruple(BigDecimal)` and `assign(BigDecimal)` threw `ArithmeticException` for values not less than
  `10^(2^31)`; now they give Infinity (BUG-25).

### Parsing of strings

- An exponent of more than 18 digits combined with a fractional or a multi-digit mantissa (e.g. `"0.01e-99999999999999999999"`)
  overflowed, so that huge values gave 0 and tiny ones gave Infinity (BUG-16).
- Values from `2^(2^31 + 1)` (~3.52e646456993) up to `1e646456994` gave wrong finite values instead of Infinity (BUG-20).

### Comparisons and other operations

- `equals()` returned `false` for two different instances of NaN; now all NaNs are equal,
  like with `Double.equals()`, which is consistent with `compareTo()` and `hashCode()` (BUG-06).
- `min()` and `assignMin()` ignored a NaN operand; now the result is NaN, like with `Math.min()` (BUG-07).
- `nextRandom()` filled the free low bits of the mantissa wrongly if its 64 high bits were zero
  (probability ~2^-64) (BUG-24).

### Documentation

- The class description has a new section "Accuracy", referred to from the arithmetic operations
  and `sqrt()` (BUG-26).
- Fixed and completed: the description of the rounding of `toString()` and `bigDecimalValue()` (BUG-17),
  the order of comparisons and the handling of special values by the comparison methods, `equals()`,
  `min()`, `max()` (BUG-09), the separator `_` in strings (BUG-21), the biased exponent of the constructors
  and `assign()` methods from parts, and the words of the array in `assign(long[])` (BUG-02, BUG-23),
  the conditional thread safety of the class.

### Tests

- The old test utility (`QuadTest`, `QuadJUnitTest` and the rest of the `com.mvohm.quadruple.test` package)
  is replaced by a new set of JUnit 5 tests, which check the results against exact values computed with
  `BigInteger` and require correct rounding. The tests jar is no longer built.

## 1.2.0 (2025-06-19)

- The class is conditionally thread-safe: different instances may be used concurrently in different threads.

## 1.1.3 (2025-06-12)

- `sqrt(0)` threw an exception.

## 1.1.2 (2025-06-11)

- Division by `MIN_VALUE` might give a wrong result.

## 1.1.1 (2025-06-09)

- Addition and subtraction could give a wrong result if the difference of the exponents of the operands
  exceeded 646456993.
- The benchmarks are moved to a [separate project](https://github.com/m-vokhm/Quadruple_benchmarks).
