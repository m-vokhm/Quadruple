# Quadruple
## A 128-bit floating-point arithmetic for Java

**Quadruple** is a Java class for quadruple-precision floating-point arithmetic
(actually, a little more precise than the standard IEEE-754 quadruple).

An instance of the class has a value that is internally represented as a sign,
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

***Instances are mutable***, instance operations change the values, for example, `q1.add(q2)`
replaces the old value of `q1` with the sum of the old value of `q1` and the value of `q2`.
Static methods that take two instances and create a new instance with
the value of the operation result, such as `q3 = Quadruple.add(q1, q2)`,
are also implemented.

A set of `assign(v)` instance methods replace the old value of the instance
with a new one. The new value can be passed in as an argument of type `Quadruple`,
either as a value of another numeric type, or as a `String` representing a decimal number
in standard notation. Some special notations, such as "Quadruple.NaN", are also admittable.

***The class is conditionally thread-safe.***
While instances are mutable, concurrent use of the same instance is unsafe when performing
operations that modify its internal state. Read-only operations
(such as toString() or bigDecimalValue()) can be safely called from multiple threads,
provided no thread is modifying the instance at the same time.
Using different instances in different threads is always safe.

For more details, see the
[Quadruple class documentation](https://m-vokhm.github.io/Quadruple/src/main/javadoc/index.html)

#### Getting Quadruple
The library has no dependencies; its whole API is the class `Quadruple`
(package `com.mvohm.quadruple`). It requires Java 17 or later.
The jar files (the library, its sources and its documentation) of each version
can be downloaded from the [Releases](https://github.com/m-vokhm/Quadruple/releases) page.
Alternatively, you can build it from the sources with Maven:

    mvn package

The changes made in each version are listed in [CHANGES.md](CHANGES.md),
the known bugs (both fixed and not yet fixed) are described in [KNOWN_ISSUES.md](KNOWN_ISSUES.md).

#### Motivation
The main goal of the project was to provide the ability to perform calculations
more accurately than the standard `double` allows, and at the same time
to do them faster than the standard `BigDecimal` can do. This ability may be important
for some resource-intensive scientific computing and simulations.

The results below were obtained with version 1.2.1 on an AMD Ryzen 7 170 with OpenJDK 21.0.13,
using the [benchmarks project](https://github.com/m-vokhm/Quadruple_benchmarks), which describes
the benchmarks and the data in detail. `BigDecimal` is limited to 38 decimal digits
(`MathContext(38, HALF_EVEN)`) to make the precision comparable. The operands are random values
with full 128-bit mantissas and close exponents.

The times are in nanoseconds per operation. The instance methods of `Quadruple` (`a.add(b)`) change the value
of an existing instance, the static ones (`Quadruple.add(a, b)`) create a new instance with the result.
The last column shows how many times the instance methods are faster than `BigDecimal`.

| Operation      | Quadruple, instance | Quadruple, static | BigDecimal | Ratio |
|----------------|--------------------:|------------------:|-----------:|------:|
| Addition       |                7.00 |              8.07 |        407 |    58 |
| Subtraction    |                7.10 |              8.03 |        425 |    60 |
| Multiplication |                65.2 |              65.5 |        515 |   7.9 |
| Division       |                98.3 |               100 |        444 |   4.5 |
| Square root    |                 510 |               512 |       3941 |   7.7 |

![Time per operation, ns: Quadruple versus BigDecimal](images/Arithmetic_time.svg)

Conversions from and to strings are currently slower than those of `BigDecimal`:
`toString()` takes 788 ns versus 445 ns, and parsing a string with a 40-digit mantissa takes 2554 ns versus 263 ns.
Speeding up the parsing is planned for one of the next releases.

The immutable nature of `BigDecimal` means that each arithmetic operation creates new objects:
in these benchmarks, from 600 to 800 bytes per operation for the four basic operations, and about 6800 bytes
for the square root. In intensive calculations on large amounts of data this puts a high load
on the garbage collector, which takes the time of other processor cores as well,
so that the performance of other tasks running on the computer decreases.

Unlike `BigDecimal`, the instance methods of `Quadruple` do not use heap memory in these operations,
and the static ones allocate only the resulting instance (40 bytes). The mutable nature of `Quadruple`
in many cases allows most or even all of the computations to be performed without creating new object instances,
which gives additional benefits on large amounts of data.

The following results were obtained on the same machine when calculating over arrays of 4,194,304 elements
with a heap of 4 GB. *Clock* is the elapsed time, *CPU* is the CPU time of all the threads of the JVM,
including the garbage collector, both in nanoseconds per operation. The ratios are those of `BigDecimal`
to the instance methods.

| Operation      | Quadruple, instance:<br>clock / CPU | Quadruple, static:<br>clock / CPU | BigDecimal:<br>clock / CPU | Ratio:<br>clock / CPU |
|----------------|------------:|------------:|-----------:|---------:|
| Addition       | 18.9 / 18.9 | 22.2 / 27.7 | 450 / 1061 |  24 / 56 |
| Subtraction    | 18.7 / 18.7 | 22.3 / 27.8 | 469 / 1037 |  25 / 55 |
| Multiplication | 67.6 / 67.7 | 77.1 / 81.1 | 562 / 1170 | 8.3 / 17 |
| Division       |   107 / 107 |   119 / 129 |  500 / 999 | 4.7 / 9.3 |

![Total CPU time per operation on arrays of 4M elements, ns: Quadruple versus BigDecimal](images/Large_arrays_CPU_time.svg)

Here `BigDecimal` keeps from 2 to 2.4 processor cores busy on average because of the garbage collection,
while the instance methods of `Quadruple` use only one.

These numbers are not comparable with those published for the versions up to 1.2.1: the older ones were obtained
on a different machine with a previous version of the benchmarks, which had a considerable measurement overhead.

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

- The amount of random data can be scaled with the `test.volume` property,
  e.g. `mvn test -Dtest.volume=10` (10 times as much as by default).
- The thread-safety test is slow and is excluded by default; to run it, use
  `mvn test -Dtest.excludedGroups=none -Dgroups=slow` (only the slow tests)
  or `mvn test -Dtest.excludedGroups=none` (all tests).

The tests of the bugs that are not fixed yet are disabled, with a reference to [KNOWN_ISSUES.md](KNOWN_ISSUES.md).
