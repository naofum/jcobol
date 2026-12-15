# JCOBOL

**JCOBOL** is an experimental COBOL-85 subset compiler that targets the JVM. It translates COBOL source into Java source, compiles it with the JDK compiler API, and runs the resulting classes on JDK 21.

The project is aimed at practical migration of batch and CICS-style workloads, not at complete COBOL or CICS compatibility. It is an early-stage implementation and should not be treated as production-ready.

> JCOBOL is published to Maven Central as `io.github.naofum:jcobol-<module>` (latest: `0.1.0`), with the Gradle plugin `io.github.naofum.jcobol`. The CLI is attached to the [GitHub releases](https://github.com/naofum/jcobol/releases). See [Installation](#installation).
>
> This is an independent project and is not affiliated with IBM or Oracle. CICS, DB2, and Oracle are trademarks of their respective owners; COBOL is a standardized language name.

## Highlights

| Area | What is available |
|---|---|
| COBOL | COBOL-85 batch subset, fixed/free format, copybooks, nested programs, `CALL`, file I/O, Report Writer basics, Japanese `PIC N` support |
| Runtime | Generated Java + JVM bytecode, `CobolRuntime` program loader, COBOL `CALL`/`CANCEL` |
| SQL | Embedded `EXEC SQL` through JDBC (SELECT, DML, cursors, dynamic SQL, SQLCA, `WHENEVER`, DB2/Oracle SQLCODE dialects) |
| CICS | `EXEC CICS` JSON request handler on Jakarta Servlet, containers, `LINK`/`XCTL`, TS queues, ABEND handling, `SYNCPOINT`, sessions |
| JCL | Local MVS-compatible job runner: procedures, symbolic parameters, `COND`, `DISP`, GDG, `IEBGENER`, `IDCAMS` and `DFSORT` subsets, external commands and `BPXBATCH`, checked against MVS 3.8j |
| Tooling | CLI, Gradle plugin, incremental builds, build cache, source maps, JSR-45 SMAP, text/HTML listings, cross-references |
| Verification | NIST COBOL85 subset tests, GnuCOBOL differential tests, JMH benchmarks |

Japanese text follows byte-oriented `PIC X` and UTF-16 code-unit `PIC N` rules. See [Japanese text and encoding](docs/japanese-encoding.md) for details and limitations.

## What it looks like

Embedded SQL:

```cobol
EXEC SQL
    SELECT NAME INTO :WS-NAME
    FROM CUSTOMER
    WHERE ID = :WS-ID
END-EXEC.

EXEC SQL COMMIT END-EXEC.
```

CICS JSON handler:

```cobol
EXEC CICS
    GET CONTAINER('name') INTO(WS-NAME)
END-EXEC.

EXEC CICS
    PUT CONTAINER('message') FROM(WS-MESSAGE)
END-EXEC.

EXEC CICS RETURN END-EXEC.
```

See the [EXEC SQL guide](docs/sql.md) and [CICS guide](docs/cics.md) for the full profiles.

## Installation

Gradle, with the plugin compiling the COBOL sources in `src/main/cobol`:

```kotlin
// settings.gradle.kts
pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

// build.gradle.kts
plugins {
    java
    id("io.github.naofum.jcobol") version "0.1.0"
}

repositories {
    mavenCentral()
}

dependencies {
    implementation("io.github.naofum:jcobol-runtime:0.1.0")
}
```

Maven, for the runtime of programs compiled elsewhere:

```xml
<dependency>
    <groupId>io.github.naofum</groupId>
    <artifactId>jcobol-runtime</artifactId>
    <version>0.1.0</version>
</dependency>
```

Use the same version for the plugin (or compiler) and the runtime: a program runs only with the
runtime of the JCOBOL version that compiled it. The other modules are `jcobol-compiler`,
`jcobol-encoding`, `jcobol-cics-servlet`, and `jcobol-jcl`; see
[API and compatibility](docs/api.md).

The command-line tool is the `jcobol-<version>.zip` of a
[GitHub release](https://github.com/naofum/jcobol/releases): unzip it and run `bin/jcobol`.

## Requirements

- JDK 21 (`javac` and the JDK compiler API are required; a JRE is not enough)
- Gradle Wrapper (the repository includes Gradle 9.8)
- Optional: PowerShell 7+ for the NIST runner
- Optional: GnuCOBOL 3.x and Podman for differential tests

## Quick start

Build and test:

```bash
./gradlew build
```

Windows:

```powershell
.\gradlew.bat build
```

Run a COBOL program through the CLI:

```bash
./gradlew :jcobol-cli:run --args="run examples/HELLO.cob"
```

Compile a program and inspect compiler artifacts:

```bash
./gradlew :jcobol-cli:run --args="compile examples/HELLO.cob \
    -d build/hello \
    --source-map build/hello/HELLO.map.json \
    --listing build/hello/HELLO.lst \
    --xref build/hello/HELLO.xref"
```

Run a JCL job (procedures from `--proclib`, compiled programs from `--programs`):

```bash
./gradlew :jcobol-cli:run --args="job run JOB.jcl --datasets datasets --work work \
    --programs build/hello"
./gradlew :jcobol-cli:run --args="job expand JOB.jcl"
```

Each run writes `JESJCL`, `JESMSGLG`, `JESYSMSG`, and SYSOUT files under `work/<job>.<jobid>/`.
See the [JCL job runner](docs/jcl.md) for the supported JCL, dataset mapping, utilities, and
external commands.

### CICS browser demo

A self-contained Jetty demo is available in [`examples/cics`](examples/cics/README.md):

```bash
./gradlew -p examples/cics run
```

Windows:

```powershell
.\gradlew.bat -p examples\cics run
```

Open <http://localhost:8080/>. The demo calls a COBOL `EXEC CICS` program from the browser and keeps a per-session counter in a TS queue. It binds to `127.0.0.1` by default and has no authentication or TLS; use `-PdemoHost=0.0.0.0` only in a trusted environment.

## NIST COBOL85 results

The NIST CCVS85 suite is used as an external conformance check. The numbers below are tests reported by the suite; **0 tests were reported as failed in all modules**. Some denominators include checks that are not exercised by the selected run, and diagnostic/data-generation-only programs or tests removed from the suite are excluded.

| Module | Tests passed | Pass rate | Notes |
|---|---:|---:|---|
| NC | 4288 / 4299 | 99.7% | 11 tests removed from the suite |
| IF | 732 / 732 | 100% | 3 diagnostic-only programs excluded |
| SM | 290 / 294 | 98.6% | 4 tests removed from the suite |
| ST | 274 / 274 | 100% | 7 data-generation-only programs excluded |
| SQ | 510 / 605 | 84.3% | 3 diagnostic-only programs excluded |
| RL | 1827 / 1832 | 99.7% | 3 diagnostic-only programs excluded |
| IX | 506 / 507 | 99.8% | 3 diagnostic-only programs excluded |
| SG | 302 / 302 | 100% | 1 data-generation-only program excluded |
| DB | 386 / 417 | 92.6% | 5 dummy procedures and 1 communication dependency excluded |
| OB | 31 / 31 | 100% | 2 old-syntax diagnostic programs excluded |
| RW | 40 / 40 | 100% | 2 diagnostic programs excluded |
| IC | 246 / 250 | 98.4% | 22 subprograms and 1 diagnostic program excluded |
| **Total** | **9432 / 9583** | **98.4%** | 12 modules, 0 failures |

See [`docs/nist.md`](docs/nist.md) for methodology and reproduction commands. A scheduled/manual GitHub Actions workflow ([`.github/workflows/nist.yml`](.github/workflows/nist.yml)) runs the 12 modules on Windows and uploads the reports.

## Documentation

- [EXEC SQL guide](docs/sql.md)
- [EXEC CICS JSON profile guide](docs/cics.md)
- [NIST COBOL85 results](docs/nist.md)
- [Compiler and Gradle tools](docs/compiler-tools.md)
- [Japanese text and encoding](docs/japanese-encoding.md)
- [JCL job runner](docs/jcl.md) and its [MVS 3.8j differential tests](tools/mvs/README.md)
- [API and compatibility](docs/api.md)
- [Releasing](docs/releasing.md) and the [change log](CHANGELOG.md)
- [CICS browser demo](examples/cics/README.md)

## Build and test

Full build (compile, unit tests, packaging):

```bash
./gradlew build --no-daemon
```

Run only tests:

```bash
./gradlew test
```

CLI distribution:

```bash
./gradlew :jcobol-cli:installDist
./jcobol-cli/build/install/jcobol/bin/jcobol run examples/HELLO.cob
```

On Windows, use `jcobol.bat` instead of `jcobol`.

### NIST tests

The NIST suite itself is not vendored. Fetch it once, then run a module:

```bash
git clone --depth 1 https://github.com/z390development/nistcobol85 build/nist-suite
./gradlew :jcobol-cli:installDist
pwsh ./tools/nist/run.ps1 -Module NC -SkipBuild
```

On Windows PowerShell:

```powershell
.\tools\nist\run.ps1 -Module NC -SkipBuild
```

### GnuCOBOL differential tests

With Podman and the GnuCOBOL image available:

```powershell
.\tools\gnucobol\difftest.ps1 -SkipBuild
```

macOS / Linux:

```bash
pwsh ./tools/gnucobol/difftest.ps1 -SkipBuild
```

## Gradle plugin

The Gradle plugin `io.github.naofum.jcobol` (module `jcobol-gradle-plugin`) is published with the other modules; see [Installation](#installation). Inside this repository, the examples use it through a composite build (see [`examples/cics/settings.gradle.kts`](examples/cics/settings.gradle.kts)). Use the same version for the plugin and the `jcobol-runtime` dependency; programs check it when they are loaded.

Main features:

- `compileCobol` task and per-source-set `compile<Name>Cobol` tasks
- Generated classes added to Java source-set output
- `cobolRun` / `cobolRun<Name>` tasks
- `jcobol.sourceSets` DSL for source dirs, copybooks, encoding, output, listings and XREF
- Source-level incremental compilation and copybook dependency tracking
- Build-cache support when reports are disabled

```kotlin
plugins {
    java
    id("io.github.naofum.jcobol") version "0.1.0"
}

configure<io.github.naofum.jcobol.gradle.JcobolExtension> {
    programId.set("HELLO")
    args.add("arg1")
}
```

## Project layout

```text
jcobol-compiler/       COBOL lexer/parser/analyzer/code generator
jcobol-runtime/        JVM runtime (COBOL programs, SQL, CICS JSON profile)
jcobol-encoding/       UTF-8 / CP932 / national character support
jcobol-cics-servlet/   Jakarta Servlet adapter
jcobol-jcl/            JCL job runner and utilities (IEBGENER, IDCAMS, SORT)
jcobol-cli/            Command-line compiler, runner, and JCL job commands
jcobol-gradle-plugin/  Gradle integration
jcobol-benchmarks/     JMH benchmarks
examples/              COBOL and CICS examples
config/checkstyle/     Checkstyle configuration
tools/nist/            NIST test runner
tools/gnucobol/        GnuCOBOL differential test runner
tools/mvs/             JCL differential tests recorded on MVS 3.8j (TK5)
```

## Current limitations

- Not a complete COBOL-85 or COBOL 2002+ implementation.
- Screen Section, BMS/3270, and full CICS command compatibility are out of scope.
- CICS support is a JSON request/response profile, not a CICS transaction manager.
- `COMMAREA` uses a reserved container rather than a real `DFHCOMMAREA`/`LINKAGE` binding.
- No multi-row fetch/rowset or exhaustive vendor-specific SQL support.
- NIST results are not an official certification; excluded tests are documented in [`docs/nist.md`](docs/nist.md).
- Production concerns such as distributed transactions, clustering, and a full observability stack remain future work.
- The JCL runner is for local development and testing: MVS-compatible JCL only (no z/OS `IF`, `SET`, `INCLUDE`, `JCLLIB`), no EBCDIC, and no dataset locking between jobs that run at the same time. See [Known differences from MVS](docs/jcl.md#known-differences-from-mvs).

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md) for build, test, and style requirements.
Please follow [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md). Report security issues
according to [SECURITY.md](SECURITY.md).

## License

Apache License 2.0. See [LICENSE](LICENSE) and [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md).
