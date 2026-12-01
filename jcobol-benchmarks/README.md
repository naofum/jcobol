# jcobol-benchmarks

JMH benchmarks for the jcobol runtime and generated programs.

## Run

```powershell
# whole generated programs
.\gradlew.bat :jcobol-benchmarks:jmh `
    -PjmhArgs="-wi 5 -i 10 -f 2 WholeProgramBenchmark"

# numeric field read/write microbenchmarks
.\gradlew.bat :jcobol-benchmarks:jmh `
    -PjmhArgs="-wi 5 -i 10 -f 2 NumericFieldBenchmark"

# numeric-to-string / numeric-edited formatting
.\gradlew.bat :jcobol-benchmarks:jmh `
    -PjmhArgs="-wi 5 -i 10 -f 2 FormattingBenchmark"
```

The benchmark sources are compiled by `JcobolCompiler` once in `@Setup`, then a fresh
program instance is created for each measured invocation.

## Benchmarks

### WholeProgramBenchmark

| Benchmark | Workload |
|---|---|
| `aggregate` | 200,000 rows of `COMPUTE` / `ADD` on `COMP` fields |
| `report` | 100,000 rows of `COMPUTE` / numeric-edited `MOVE` / `STRING` |

`@OperationsPerInvocation` makes the reported `ns/op` the cost per row, not per
whole program run.

### NumericFieldBenchmark

- `COMP` `9(9)` / `9(18)` read/write
- `COMP-3` read/write
- `DISPLAY` read/write
- `getLong` / `setLong` paths

### FormattingBenchmark

- `formatEdited`: `CobolEdited.format` for `Z(9)9`
- `moveToEdited`: `MOVE numeric → edited`
- `displayComp`: `COMP 9(9)` → string
- `displayDisplay`: signed `DISPLAY 9(9)` → string

## Results

Measured on 2026-11-30, Windows, JDK 21, single thread, 3 forks, 3 warmup and
8 measurement iterations of 1 second. These are indicative numbers; rerun on the
target machine before making decisions.

| Benchmark | Before fast path | After fast path |
|---|---:|---:|
| `aggregate` | 約 290 ns/op | 121 ns/op |
| `report` | 約 1,520 ns/op | 約 1,367 ns/op |

The aggregate benchmark improved by about 2.4x. The report benchmark improved by
about 1.1x; its remaining cost is dominated by numeric-edited formatting and
`STRING`.

Formatting microbenchmarks:

| Benchmark | Before | After |
|---|---:|---:|
| `formatEdited` (`Z(9)9`) | 262 ns/op | 107 ns/op |
| `displayComp` (`COMP 9(9)`) | 17.3 ns/op | 16.4 ns/op |
| `displayDisplay` (`DISPLAY 9(9)`) | 24.4 ns/op | 24.0 ns/op |

`formatEdited` improved by about 2.4x through the `long` + `char[]` fast path.

## Interpretation

- `long` fast path is effective for integer `COMP` / `COMP-3` / `DISPLAY`
  arithmetic.
- Merely changing `int` to `long` does not help; avoiding `BigDecimal` and
  `BigInteger` in the hot path is the main win.
- Scale, edited fields, 19+ digits, `ROUNDED`, and `SIZE ERROR` fall back to the
  existing arbitrary-precision path.
- Simple integer edited pictures now use `CobolEdited.formatLong`; complex
  patterns (currency, sign insertion, `CR`/`DB`, decimals) still use the
  arbitrary-precision formatter.
- Report-heavy workloads can be improved further by precompiling edit patterns
  and avoiding intermediate strings in `STRING`.

## Guardrails

- `CobolField` fast-path tests compare against `BigDecimal` for random values.
- NIST COBOL85 modules and the GnuCOBOL differential suite are used as regression
  checks.
- Benchmarks are not part of the normal `test` task.
