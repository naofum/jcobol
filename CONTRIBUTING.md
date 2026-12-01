# Contributing to JCOBOL

JCOBOL is an experimental COBOL-85 subset compiler for the JVM. Contributions
are welcome, especially small fixes with tests.

## Before you start

- Search existing issues and pull requests.
- For a large change, open an issue first so the approach can be discussed.
- For security problems, follow [SECURITY.md](SECURITY.md) instead of opening a
  public issue.
- By participating, you agree to follow [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md).

## Requirements

- JDK 21. A JDK is required because the compiler uses the JDK compiler API; a
  JRE is not enough.
- The Gradle Wrapper is included. Do not add a local Gradle installation
  requirement.
- Optional: PowerShell 7+ for the NIST runner.
- Optional: GnuCOBOL 3.x and Podman for differential tests.

## Build and test

```bash
./gradlew build
```

Windows:

```powershell
.\gradlew.bat build
```

`build` compiles all modules, runs the unit tests, and runs Checkstyle.

Useful commands:

| Command | Purpose |
|---|---|
| `./gradlew test` | Unit tests only |
| `./gradlew checkstyleMain checkstyleTest` | Java style checks |
| `./gradlew :jcobol-cli:installDist` | Build the CLI distribution |
| `./gradlew -p examples/cics build` | Build and style-check the CICS demo |
| `./gradlew :jcobol-benchmarks:jmh` | Run JMH benchmarks |
| `./gradlew -p examples/cics run` | Run the browser demo on `127.0.0.1:8080` |

## Code style

The project uses [`.editorconfig`](.editorconfig) and Checkstyle.

- UTF-8, LF line endings, a final newline, and no trailing whitespace. Markdown
  may keep intentional trailing spaces.
- Java and Kotlin DSL use 4-space indentation.
- Java is limited to 120 columns. Star imports, unused imports, and redundant
  imports are rejected. Braces are required, and each line may contain only one
  statement.
- Keep the surrounding style. No automatic formatter is enforced.
- Add the Apache License 2.0 header to new source files. Match the existing
  header in the same module.
- Do not commit generated output, build directories, logs, or IDE files.

Run these before pushing:

```bash
./gradlew build
./gradlew -p examples/cics build
```

Checkstyle is configured in
[`config/checkstyle/checkstyle.xml`](config/checkstyle/checkstyle.xml). Reports
are written under each module's `build/reports/checkstyle/`.

## Tests

- Add unit tests under `src/test/java` for Java changes.
- For compiler and runtime behavior, add a COBOL fixture or a focused test that
  compiles and runs a small program.
- For CICS changes, exercise the servlet adapter and the demo path.
- NIST and GnuCOBOL differential tests are optional locally. CI runs NIST on a
  schedule; see [docs/nist.md](docs/nist.md).
- Do not weaken a test to make a change pass. Explain intentional behavior
  changes in the pull request.

## Pull requests

- Keep the change focused; separate refactoring from behavior changes.
- Describe the problem, the approach, and the tests you ran.
- Update public documentation when behavior or configuration changes.
- Confirm that `./gradlew build` and `./gradlew -p examples/cics build` pass.
- Do not include secrets, credentials, or private data.

## Commit messages

Use a concise imperative subject, optionally followed by a body:

```text
Fix COMP-3 overflow handling

Explain the cause and the tests added.
```

## License

JCOBOL is licensed under the Apache License 2.0. By contributing, you agree
that your contributions are licensed under the same terms. See
[LICENSE](LICENSE).
