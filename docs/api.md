# API and compatibility

This page lists what applications can rely on, and what is internal.

## Versions

- JCOBOL follows [semantic versioning](https://semver.org/). Before 1.0, a minor release
  (0.x.0) may change the API; such changes are listed in the [change log](../CHANGELOG.md).
- All modules share one version. Use the same version for every JCOBOL artifact, and for the
  Gradle plugin.
- Generated programs run only with the runtime of the JCOBOL version that compiled them (see
  [Version check](compiler-tools.md#version-check)). Recompile COBOL sources when you upgrade.

## Public API

| Module | API |
|---|---|
| `jcobol-runtime` | `CobolRuntime` (loading and calling programs, file name mappings, streams, switches, `register`), `CobolProgram`, `CobolCall`, `CobolCallHandler`, `CobolCallException`, `CobolFileException`, `CobolStopRunException`, `CobolRunUnit`, `CobolVersion`, `CobolVersionException`, `SqlRuntime` (configuration and request scopes) |
| `jcobol-runtime` (`runtime.cics`) | `CicsApplication`, `CicsRequest`, `CicsResponse`, `CicsSession`, `CicsSessionStore`, `InMemoryCicsSessionStore`, `JdbcCicsSessionStore`, `CicsMetrics` |
| `jcobol-encoding` | `EncodingContext`, `CharacterConversionException`, the national codecs |
| `jcobol-compiler` | `JcobolCompiler`, `CompilationResult`, `CompilerException`, the report types (`SourceMap`, `CompilerListing`, `CrossReference`), `migrate.CharsetMigrator` |
| `jcobol-cics-servlet` | `CicsServlet`, `CicsRequests`, `CicsResponses` |
| `jcobol-jcl` | `JclExpander`, `JclReader`, `ProcedureLibrary`, the job model (`JclJob`, `JclStep`, `JclDd`, `JclStatement`, `JclOperands`, `JclCard`, `JclException`); `exec`: `JobRunner`, `JobResult`, `StepResult`, `ProgramLauncher`, `StepProgram`, `StepContext`, `AllocatedDd`, `Records`, `DatasetStore`, `CobolProgramLauncher`, `CommandLauncher`, `StepAbendException`; `utility.Utilities` |
| `jcobol-gradle-plugin` | Plugin `io.github.naofum.jcobol`, `JcobolExtension`, `JcobolSourceSet`, `CompileCobolTask` |

The [Javadoc](https://javadoc.io/doc/io.github.naofum) of each module documents exactly these
types.

## Internal

Everything else is internal, even when it is `public`:

- Classes and members annotated `@io.github.naofum.jcobol.runtime.Internal`. They are public
  only so that generated programs and other JCOBOL modules can call them: the data and file
  classes (`CobolField`, `CobolRecord`, `Picture`, `CobolSequentialFile`, `CobolIndexedFile`,
  `CobolSort`, ...), control-flow exceptions, `CicsRuntime`, `CicsTransaction`, and helper
  methods of `CobolRuntime` and `SqlRuntime`.
- The compiler packages other than `io.github.naofum.jcobol.compiler` and `.compiler.migrate`
  (`ast`, `lexer`, `parser`, `semantics`, `codegen`, ...).
- The Java source that the compiler generates, its class members, and the package
  `io.github.naofum.jcobol.generated`. Only the program name (`CobolRuntime.load`) and the
  `CobolProgram` interface are API.

Internal code can change in any release without notice. It is not documented in the Javadoc.
