# Compiler and Gradle Tools

This guide covers the CLI compiler options and the Gradle plugin. For language-level details, see the [EXEC SQL guide](sql.md) and the [EXEC CICS guide](cics.md).

## CLI

Compile one COBOL source file:

```bash
./gradlew :jcobol-cli:installDist
./jcobol-cli/build/install/jcobol/bin/jcobol compile examples/HELLO.cob \
    -d build/hello
```

On Windows, use `jcobol.bat`.

Compile and run:

```bash
./gradlew :jcobol-cli:run --args="run examples/HELLO.cob"
```

The CLI also supports subprograms and SQL configuration:

```bash
./gradlew :jcobol-cli:run --args="run \
    --sub examples/SUBPROG.cob \
    --sql-url jdbc:h2:mem:demo \
    --sql-driver org.h2.Driver \
    examples/MAIN.cob"
```

## Compiler artifacts

### Source map

```bash
./gradlew :jcobol-cli:run --args="compile examples/HELLO.cob \
    -d build/hello \
    --source-map build/hello/HELLO.map.json"
```

The JSON source map relates generated Java lines to COBOL source files and lines. Copybook lines retain their original file information.

### Listing

```bash
./gradlew :jcobol-cli:run --args="compile examples/HELLO.cob \
    -d build/hello \
    --listing build/hello/HELLO.lst"
```

A listing contains the program ID, source listing, data-division map, and paragraph summary. Use `--listing-format text|html` to force a format; `.html` / `.htm` extensions also select HTML automatically.

### Cross-reference

```bash
./gradlew :jcobol-cli:run --args="compile examples/HELLO.cob \
    -d build/hello \
    --xref build/hello/HELLO.xref"
```

The cross-reference reports data-item usage (`READ` / `WRITE` / `UPDATE`), file operations, `CALL` targets, paragraph references, and copybook origins. `--xref-format text|html` selects the output format.

### JSR-45 SMAP

Generated class files include a `SourceDebugExtension` SMAP. IDEs that support JSR-45 can step from generated Java bytecode into the corresponding COBOL source.

### Encoding

`--legacy` selects the CP932 legacy data profile for runtime data items. The source text itself is read as UTF-8. In the Gradle DSL, `encoding = "CP932"` (or `"MS932"`) selects the same legacy profile; `"UTF-8"` is the default, and any other value fails the build. See [Japanese text and encoding](japanese-encoding.md) for `PIC X` / `PIC N` byte and code-unit rules.

## Gradle plugin

The plugin lives in `jcobol-gradle-plugin`. It is published as `io.github.naofum.jcobol` (see the [installation](../README.md#installation) in the README); its plugin marker is also on Maven Central, so `mavenCentral()` in `pluginManagement` repositories is enough. Within this repository, use a composite build. The [CICS demo](../examples/cics/settings.gradle.kts) is a working example.

```kotlin
plugins {
    java
    id("io.github.naofum.jcobol")
}
```

`compileCobol` compiles `src/main/cobol` by default and adds generated classes to the Java main source-set output. With the Java plugin, each source set gets a corresponding task:

| Source set | Task | Default source directory | Default output |
|---|---|---|---|
| `main` | `compileCobol` | `src/main/cobol` | `build/classes/cobol` |
| `test` | `compileTestCobol` | `src/test/cobol` | `build/classes/cobol/test` |
| any | `compile<Name>Cobol` | `src/<name>/cobol` | `build/classes/cobol/<name>` |

`cobolRun` and `cobolRun<Name>` run generated programs with the source set's runtime classpath.

### Global DSL

```kotlin
import io.github.naofum.jcobol.gradle.JcobolExtension

configure<JcobolExtension> {
    programId.set("HELLO")
    args.add("arg1")
    environment.put("MY_ENV", "VALUE")
    encoding.set("UTF-8")
    legacy.set(false)
}
```

### Per-source-set DSL

```kotlin
configure<JcobolExtension> {
    sourceSets.getByName("test").apply {
        sourceDirs.setFrom("cobol/test")
        copybookDirs.setFrom("copybooks/test")
        outputDirectory.set(layout.buildDirectory.dir("cobol-out/test"))
        encoding.set("CP932")
        legacy.set(true)
        listingFile.set(layout.buildDirectory.file("reports/test.lst"))
        xrefFile.set(layout.buildDirectory.file("reports/test.xref"))
    }
}
```

`sourceDirs` / `copybookDirs` use `setFrom` to replace defaults. `from` adds one or more explicit paths; once explicit paths are added, the convention default is not used.

### Incremental compilation

- Changed or added COBOL sources are recompiled individually.
- Removed sources and changed `PROGRAM-ID` values have their stale classes removed.
- Copybook content changes recompile only the sources that `COPY` the changed copybook.
- Adding or removing a copybook rebuilds the source set, because search-order resolution may change.
- Listings and XREF are rebuilt from per-source fragments.
- Incremental state is stored under `build/tmp/<task>/jcobol`.

No-change builds are skipped by Gradle's up-to-date checks. With `--build-cache`, generated classes can be restored from the Gradle build cache when reports are not enabled.

## Running programs from Java

`CobolRuntime.load(classPath, "PROGRAM")` loads a compiled program; `run()` runs it and
`returnCode()` gives its `RETURN-CODE`. To run programs on several threads at the same time,
run each one in a `CobolRunUnit`:

```java
try (CobolRunUnit unit = CobolRunUnit.begin()) {
    CobolRuntime.setFileName("INFILE", "data/in.dat");   // ASSIGN TO INFILE (or UT-S-INFILE)
    CobolRuntime.setOut(new PrintStream(out, true, StandardCharsets.UTF_8));
    try (CobolProgram program = CobolRuntime.load(classPath, "PROGRAM")) {
        program.run();
    }
}
```

Inside a run unit, file name mappings, `DISP=MOD` append settings, `DISPLAY`/`ACCEPT` streams,
programs cached by `CALL`, switches, and `EXTERNAL` storage belong to the current thread's run
unit and are released by `close()`. Outside a run unit they are JVM-wide, as for the CLI. CICS
requests and JCL steps use run units automatically. Registered programs and handlers
(`CobolRuntime.register`) and the batch `EXEC SQL` connection stay JVM-wide.

### SORT and MERGE work files

The COBOL `SORT` and `MERGE` statements keep records in memory up to a limit and then write
sorted runs to work files, which are merged into one sorted work file before `RETURN` or
`GIVING`. Two system properties control this, for example in `JAVA_OPTS`:

| Property | Default |
|---|---|
| `jcobol.sort.memory` | 64 MiB or a quarter of the maximum heap, whichever is smaller (`K`, `M`, `G` suffixes) |
| `jcobol.sort.work` | The system temporary directory |

The sort is stable, so records with equal keys keep their release order, and `MERGE` returns
equal keys in the order of its `USING` files. Work files are deleted at the end of the statement,
or at JVM exit when the statement does not reach its end (for example `STOP RUN` in an output
procedure).

## Version check

Generated classes call internal runtime methods that can change between versions, so a program
must run with the runtime of the JCOBOL version that compiled it. The compiler records its
version in each generated class (`__JCOBOL_VERSION`), and the class checks it against
`CobolVersion.RUNTIME` when it is loaded. A mismatch fails with `CobolVersionException`:

```text
COBOL program HELLO was compiled by JCOBOL 0.1.0 but the runtime is JCOBOL 0.2.0;
recompile it, or use the runtime of the same version
```

Use the same version for the Gradle plugin (or compiler) and the `jcobol-runtime` dependency.
A new plugin version recompiles every source, because the incremental state records the
compiler version.

## Limitations

- Development versions (`-SNAPSHOT`) are not published; use `gradlew publishToMavenLocal` or a composite build to try them.
- Incremental compilation is at COBOL-source granularity; copybook changes use the dependency data recorded during the previous compilation.
- The build cache is disabled when listing/XREF outputs are enabled, because those reports contain output paths.
- The compiler is a COBOL-85 subset; see the main [README](../README.md) for scope.
