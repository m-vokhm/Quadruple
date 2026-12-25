# Quadruple
## A 128-bit floating-point arithmetic for Java

**Quadruple** gives Java floating-point numbers with 38–39 significant decimal digits instead of the 16 of `double`:

- **fast:** addition, subtraction and multiplication take 13–15 ns, 13–14 times less than with `BigDecimal`
  limited to 38 digits; division takes 25 ns, the square root 18 ns (130 times faster than `BigDecimal`);
- **accurate:** the results of the arithmetic, the square root, `fma`, `hypot` and `cbrt` are correctly rounded,
  those of `exp`, `log`, `pow`, `sin`, `atan` and the other functions of `QuadMath` are almost correctly rounded
  (the error is less than 0.5 + 1e-15 ulp), and all of it is verified by tests against exact values;
- **no garbage:** the mutable `Quadruple` computes without allocating memory, the immutable `QuadValue` is there
  when convenience matters more;
- **easy to use:** no dependencies, Java 17 or later, available from [Maven Central](#getting-quadruple).

```java
QuadValue r = new QuadValue(5.5);
QuadValue area = QuadValue.PI.multiply(r).multiply(r);
System.out.println(area);   // 9.503317777109124546349496234420496224688e+01
```

In more detail, it is a quadruple-precision floating-point arithmetic
(actually, a little more precise than the standard IEEE-754 quadruple). The library consists of three classes:

- `Quadruple`, whose instances are mutable, which allows to perform long calculations without creating new objects;
- `QuadValue`, its immutable counterpart, with the same range, precision and results
  (see [Quadruple and QuadValue](#quadruple-and-quadvalue));
- `QuadMath`, mathematical functions of their values, such as `exp`, `log` and `pow`, like those of `java.lang.Math`
  (see [Mathematical functions](#mathematical-functions)).

An instance of either of them has a value that is internally represented as a sign,
128 bits of the fractional part of the mantissa, and 32 bits of the exponent.
Values range from approximately `6.673e-646457032` to `1.761e+646456993`
and include `NaN`, `-Infinity`, and `Infinity`.
A set of constructors with different types of arguments, including `String`
and `BigDecimal`, is provided to create instances with corresponding values.

A value of an instance may be converted to other numeric types
(namely, `int`, `long`, `float`, `double`, and `BigDecimal`), to the representation
of the IEEE-754 quadruple-precision number, and to a string representation.
Conversions to primitive numeric types semantically are similar to standard narrowing conversions.

Implements four arithmetic operations and square root calculation.
The results of all of them are correctly rounded: the result is the exact value rounded
to the nearest `Quadruple` value (ties away from zero), so that the relative error
does not exceed half of the least significant bit of the mantissa, i.e. `2^-129`,
which approximately corresponds to `1.47e-39`.
The accuracy of all operations and conversions is described in the section
[Accuracy](https://m-vokhm.github.io/Quadruple/src/main/javadoc/com/mvohm/quadruple/Quadruple.html#accuracy)
of the class documentation.

***Instances of `Quadruple` are mutable***, instance operations change the values, for example, `q1.add(q2)`
replaces the old value of `q1` with the sum of the old value of `q1` and the value of `q2`.
Static methods that take two instances and create a new instance with
the value of the operation result, such as `q3 = Quadruple.add(q1, q2)`,
are also implemented.

A set of `assign(v)` instance methods replace the old value of the instance
with a new one. The new value can be passed in as an argument of type `Quadruple`,
either as a value of another numeric type, or as a `String` representing a decimal number
in standard notation. Strings may also contain hexadecimal floating-point literals, such as "0x1.8p1",
the output of `toHexString()`, and designations of special values, such as "Quadruple.NaN" or "-MAX_VALUE".

***`Quadruple` is conditionally thread-safe.***
While instances are mutable, concurrent use of the same instance is unsafe when performing
operations that modify its internal state. Read-only operations
(such as toString() or bigDecimalValue()) can be safely called from multiple threads,
provided no thread is modifying the instance at the same time.
Using different instances in different threads is always safe. Instances of `QuadValue` are immutable
and can be used by any number of threads without any restrictions.

For more details, see the
[documentation](https://m-vokhm.github.io/Quadruple/src/main/javadoc/index.html) of the classes.

#### Quadruple and QuadValue
Use `QuadValue` where the value itself matters: for constants, fields of objects, keys of maps, elements of collections,
data shared between threads. No one can change it, so it never needs to be copied. Its operations are similar to those
of `BigDecimal`, each of them returns a new value:

       QuadValue radius = new QuadValue(5.5);
       QuadValue area = radius.multiply(radius).multiply(QuadValue.PI); // radius remains the same

Use `Quadruple` for long calculations, such as sums and products in loops, where the instance methods
don't allocate memory. The classes can be used together, the arithmetic methods of both accept arguments of both types
(as well as `long` and `double`), and the result has the type of the first operand:

       Quadruple sum = new Quadruple();            // 0
       for (QuadValue x : values)
         sum.add(x);                               // changes sum, creates no objects
       QuadValue result = new QuadValue(sum);

The conversions between them are exact. The method `equals()` never considers instances of different classes equal,
like `Integer` and `Long`; to compare their values, use `compareTo()`.

#### Mathematical functions
The class `QuadMath` contains static methods similar to those of `java.lang.Math`. Each of them has a version
for `Quadruple` and a version for `QuadValue`, returns a new instance of the same type and doesn't change its arguments:

       QuadValue rate = new QuadValue("0.05");
       QuadValue growth = QuadMath.exp(rate.multiply(10));                   // e^0.5
       Quadruple root = QuadMath.pow(new Quadruple(1.5), new Quadruple("0.25"));
       System.out.println(growth + "\n" + root);
       // prints 1.648721270700128146848650787814163571654e+00
       //        1.106681919700321592408790273440331648554e+00

- Constants: `E`, `PI`, `LN2`, `LN10`.
- Rounding to integers: `floor`, `ceil`, `rint`, `round`; functions of the binary representation: `ulp`, `nextUp`,
  `nextDown`, `nextAfter`, `copySign`, `scalb`, `getExponent`. They are exact.
- `fma` (`a * b + c` with a single rounding), `hypot`, `cbrt`: correctly rounded, like the arithmetic operations.
- `exp`, `expm1`, `log`, `log2`, `log10`, `log1p`, `pow`: almost correctly rounded. The result is the nearest value,
  unless the exact value is closer than `1e-15` ulp to the midpoint between two adjacent values, in which case
  it may be either of them (the internal computations are done with 192 bits, 256 for `pow`).
  For an integer exponent, `pow` rounds exact results and midpoints correctly.
- `sin`, `cos`, `tan`, `asin`, `acos`, `atan`, `atan2`, `sinh`, `cosh`, `tanh`, `asinh`, `acosh`, `atanh`:
  almost correctly rounded as well. The argument of `sin`, `cos` and `tan` is reduced exactly for any `|x| < 2^1024`,
  like in `Math`. Since for `|x| >= 2^128` the ulp of `x` exceeds `pi/4` and the result is meaningless,
  there are also `sinChecked`, `cosChecked` and `tanChecked`, which throw an `ArithmeticException` for such arguments.

Approximate times (on Java 21): `fma` 50 ns, `hypot` 135 ns, `cbrt` 290 ns, `exp` 270 ns, `expm1` 330 ns, `log` 350 ns,
`log1p`, `log2` and `log10` 380–420 ns, `pow` 1.3 µs (but only 100 ns for the exponents from 2 to 4), `sin` and `cos` 480 ns,
`tan` 650 ns, `atan` and `atan2` 500–550 ns, `asin` and `acos` 850–950 ns, the hyperbolic functions and their inverses
500–700 ns.

#### Getting Quadruple
The library has no dependencies; its whole API is the classes `Quadruple`, `QuadValue` and `QuadMath`
(package `com.mvohm.quadruple`). It requires Java 17 or later; on Java 21 and later it works on average 5–10% faster.

The same jar serves both: it is a multi-release one, and on Java 21+ the JVM itself takes from it
(from `META-INF/versions/21`) a version of an internal class that uses `Math.unsignedMultiplyHigh()`,
an intrinsic of the JIT compiler, instead of its emulation needed for Java 17. Nothing has to be configured:
put the jar on the class path or the module path, as with any library. Just two things to keep in mind on Java 21+:
if you repackage the library into a "fat" jar together with your application (e.g. with the Maven Shade plugin),
keep the line `Multi-Release: true` in the manifest of that jar; if you unpack its classes into a directory,
the faster version is not used (the code still works, as on Java 17).
The library is available from Maven Central:

```xml
<dependency>
  <groupId>io.github.m-vokhm</groupId>
  <artifactId>quadruple</artifactId>
  <version>1.7.1</version>
</dependency>
```

or, with Gradle, `implementation 'io.github.m-vokhm:quadruple:1.7.1'`.

The jar files (the library, its sources and its documentation) of each version
can also be downloaded from the [Releases](https://github.com/m-vokhm/Quadruple/releases) page.
Alternatively, you can build it from the sources with Maven:

    mvn package

The changes made in each version are listed in [CHANGES.md](CHANGES.md),
the known bugs (all of them are fixed or closed by now) are described in [KNOWN_ISSUES.md](KNOWN_ISSUES.md).

#### Motivation
The main goal of the project was to provide the ability to perform calculations
more accurately than the standard `double` allows, and at the same time
to do them faster than the standard `BigDecimal` can do. This ability may be important
for some resource-intensive scientific computing and simulations.

The results below were obtained with version 1.7.0 on an AMD Ryzen 7 170 with OpenJDK 21.0.13
(on Java 17 the multiplication, the division and `toString()` take 6–8% more time, the functions of `QuadMath` 5–14% more),
using the [benchmarks project](https://github.com/m-vokhm/Quadruple_benchmarks), which describes
the benchmarks and the data in detail. `BigDecimal` is limited to 38 decimal digits
(`MathContext(38, HALF_EVEN)`, both the operands and the results) to make the precision comparable.
The operands are random values with full 128-bit mantissas and close exponents. In the arithmetic operations
they are new each time, as in most of real calculations, so that the branch predictor of the processor can't memorize them.

The times are in nanoseconds per operation. The instance methods of `Quadruple` (`a.add(b)`) change the value
of an existing instance, the static ones (`Quadruple.add(a, b)`) and the methods of `QuadValue` create a new instance
with the result.
The last column shows how many times the instance methods are faster than `BigDecimal`.

| Operation          | Quadruple, instance | Quadruple, static | QuadValue | BigDecimal | Ratio |
|--------------------|--------------------:|------------------:|----------:|-----------:|------:|
| Addition           |                12.9 |              12.8 |      13.7 |        185 |    14 |
| Subtraction        |                13.3 |              13.0 |      13.9 |        189 |    14 |
| Multiplication     |                14.8 |              15.4 |      15.2 |        186 |    13 |
| Division           |                25.0 |              26.0 |      27.8 |        187 |   7.5 |
| Square root        |                18.0 |              17.7 |      20.9 |       2357 |   131 |
| Parsing, 40 digits |                 177 |                 — |         — |        252 |   1.4 |
| `toString()`       |                 144 |                 — |         — |        431 |   3.0 |

![Time per operation, ns: Quadruple versus BigDecimal](images/Arithmetic_time.svg)

When the same 4096 pairs of operands are processed over and over, the instance methods take 9.9 ns for addition,
10.2 for subtraction, 14.2 for multiplication, 25.4 for division, and 15.6 for the square root.

Conversions from and to strings are faster than those of `BigDecimal`, although, unlike `BigDecimal`,
`Quadruple` converts the value between the decimal and the binary forms. Parsing is done by the instance method
`assign(String)` and does not use heap memory. The conversion of a `BigDecimal` to `Quadruple` takes about 53 ns
for values of up to 19 digits and about 235 ns for 100-digit ones, the conversion back (`bigDecimalValue()`,
100 digits) about 189 ns.

The immutable nature of `BigDecimal` means that each arithmetic operation creates new objects:
in these benchmarks, from 410 to 580 bytes per operation for the four basic operations, and about 6000 bytes
for the square root. In intensive calculations on large amounts of data this puts a high load
on the garbage collector, which takes the time of other processor cores as well,
so that the performance of other tasks running on the computer decreases.

Unlike `BigDecimal`, the instance methods of `Quadruple` do not use heap memory in these operations,
and the static ones allocate only the resulting instance (40 bytes). The operations of `QuadValue` allocate 40 bytes, too,
except for the division and the square root, which allocate 80. The mutable nature of `Quadruple`
in many cases allows most or even all of the computations to be performed without creating new object instances,
which gives additional benefits on large amounts of data.

The following results were obtained on the same machine when calculating over arrays of 4,194,304 elements
with a heap of 4 GB. *Clock* is the elapsed time, *CPU* is the CPU time of all the threads of the JVM,
including the garbage collector, both in nanoseconds per operation. The ratios are those of `BigDecimal`
to the instance methods.

| Operation      | Quadruple, instance:<br>clock / CPU | Quadruple, static:<br>clock / CPU | BigDecimal:<br>clock / CPU | Ratio:<br>clock / CPU |
|----------------|------------:|------------:|-----------:|---------:|
| Addition       | 14.1 / 14.2 | 14.8 / 19.9 |  212 / 619 |  15 / 44 |
| Subtraction    | 14.2 / 14.2 | 14.8 / 20.0 |  220 / 673 |  15 / 47 |
| Multiplication | 15.4 / 15.4 | 17.6 / 22.9 |  212 / 625 |  14 / 41 |
| Division       | 26.2 / 26.2 | 29.3 / 35.5 |  221 / 658 | 8.4 / 25 |

![Total CPU time per operation on arrays of 4M elements, ns: Quadruple versus BigDecimal](images/Large_arrays_CPU_time.svg)

Here `BigDecimal` keeps about 3 processor cores busy on average because of the garbage collection,
while the instance methods of `Quadruple` use only one.

These numbers are not comparable with those published earlier. The ones for the versions up to 1.2.0 were obtained
on a different machine with a previous version of the benchmarks, which had a considerable measurement overhead.
The ones published after the release of 1.2.1 used the exact values of the operands for `BigDecimal`, up to 100 digits
long instead of 38, which made `BigDecimal` about twice as slow. The ones in the releases from 1.2.2 to 1.3.0
still overstated most of the times of `BigDecimal`, by up to 37%, because of the way its operands were prepared (see the
[explanation](https://github.com/m-vokhm/Quadruple_benchmarks/blob/master/results/1.3.0/SOURCES.md) in the benchmarks project). The times of the arithmetic of `Quadruple` published for the versions up to 1.3.0
were obtained with the same 4096 pairs of operands processed repeatedly; on new data these versions were considerably slower
(e.g. 1.3.0 took 17.8 ns for addition and 45.9 ns for division).

#### Usage
A simple example:

       Quadruple radius = new Quadruple(5.5);  // Constructors accept doubles
       System.out.println("Radius of the circle: " + radius);
       // prints "Radius of the circle: 5.500000000000000000000000000000000000000e+00"
       radius.multiply(radius);                // r^2
       System.out.println("Area of the circle:   " +
                          radius.multiply(Quadruple.pi())); // pi*r^2
       // prints "Area of the circle:   9.503317777109124546349496234420496224688e+01"

There exists a [simple matrix library](https://github.com/m-vokhm/QuadMatrix) that utilizes the `Quadruple` type. This library offers three distinct matrix classes, enabling basic operations on square matrices in three modes: a fast but less accurate mode using standard `double` arithmetic, a relatively fast and fairly accurate mode using `Quadruple`, and a highly accurate but slower mode using `BigDecimal`.

#### Testing
The tests are JUnit 5 tests in the `src/test/java` folder; run them with

    mvn test

The results of the operations are checked against their exact values, computed with `BigInteger`,
and must be correctly rounded, as described in the
[Accuracy](https://m-vokhm.github.io/Quadruple/src/main/javadoc/com/mvohm/quadruple/Quadruple.html#accuracy)
section of the class documentation. Besides random data, the test data include the cases
where an error is most likely: values close to the midpoints between adjacent representable values,
subnormal values, extreme exponents, special values. All random data use fixed seeds,
so that the tests are reproducible.

The reference values of the transcendental functions of `QuadMath` are computed with `BigDecimal` with 200 to 600 digits.
The tests of the trigonometric functions include the arguments that are the closest to multiples of `pi/2`
for each binary order up to `2^1024` (found with continued fractions), where the argument reduction is the most difficult.
Besides the rounded results, the tests check the values before the final rounding: their error must be less
than `2^-50` ulp (the measured errors are below `2^-53` ulp). The tests of the tables of constants used by these functions
check them independently of the program that generated them.

- The amount of random data can be scaled with the `test.volume` property,
  e.g. `mvn test -Dtest.volume=10` (10 times as much as by default).
- The thread-safety test is slow and is excluded by default; to run it, use
  `mvn test -Dtest.excludedGroups=none -Dgroups=slow` (only the slow tests)
  or `mvn test -Dtest.excludedGroups=none` (all tests).

If a known bug is not fixed yet, its tests are disabled, with a reference to [KNOWN_ISSUES.md](KNOWN_ISSUES.md);
there are no such tests now.
