# Third-Party Notices

JCOBOL is licensed under the Apache License 2.0 (see [LICENSE](LICENSE)).
It depends on the following third-party components. This file is provided for
informational purposes; the license shipped with each artifact is authoritative.

## Runtime and distribution

| Component | Version | License | Used by |
|---|---|---|---|
| Eclipse Jetty (`jetty-server`, `jetty-http`, `jetty-io`, `jetty-util`, `jetty-security`, `jetty-session`, `jetty-ee11-servlet`) | 12.1.15 | EPL-2.0 OR Apache-2.0 (Apache-2.0 option) | CICS browser demo |
| SLF4J API | 2.0.17 | MIT | Jetty transitive dependency |
| H2 Database Engine | 2.3.232 | MPL-2.0 OR EPL-1.0 (MPL-2.0 option) | CLI runtime SQL support, tests |
| Picocli | 4.7.6 | Apache-2.0 | CLI |
| ASM | 9.7.1 | BSD-3-Clause | Compiler class-file metadata |
| Jakarta Servlet API | 6.1.0 | EPL-2.0 OR GPL-2.0-only WITH Classpath-exception-2.0 (EPL-2.0 option) | CICS Servlet adapter |
| Gradle Wrapper (`gradle-wrapper.jar`) | 9.8.0 | Apache-2.0 | Build wrapper |

## Build, test, and benchmark dependencies

These are not part of the normal COBOL runtime distribution, but they are used
to build and verify the repository.

| Component | Version | License | Used by |
|---|---|---|---|
| JUnit Jupiter / JUnit Platform | 5.11.3 / 1.11.3 | EPL-2.0 | Tests |
| OpenTest4J | 1.3.0 | Apache-2.0 | JUnit transitive dependency |
| AssertJ Core | 3.26.3 | Apache-2.0 | Tests |
| Byte Buddy | 1.14.18 | Apache-2.0 | AssertJ transitive dependency |
| JMH Core / JMH Generator | 1.37 | GPL-2.0-only WITH Classpath-exception-2.0 | Benchmarks |
| jopt-simple | 5.0.4 | MIT | JMH transitive dependency |
| Apache Commons Math | 3.6.1 | Apache-2.0 | JMH transitive dependency |
| Gradle TestKit / Gradle API | 9.8.0 | Apache-2.0 | Gradle plugin tests |
| Checkstyle | 14.5.0 | LGPL-2.1-or-later | Java style checks |

## External test suites and tools

The following are fetched or invoked by optional developer workflows. They are
not vendored or redistributed by this repository.

| Item | License / terms | Use |
|---|---|---|
| NIST CCVS85 COBOL85 test suite | See the upstream NIST suite distribution | Conformance testing |
| GnuCOBOL 3.x | GPL-3.0-or-later | Differential testing oracle |
| Podman / container runtime | Apache-2.0 (Podman) | GnuCOBOL differential test environment |

## Notes

- This project does not vendor third-party source code, except for the Gradle
  Wrapper JAR required to bootstrap the build.
- If you redistribute a built distribution, include this file and the license
  files from the bundled dependencies.
- License names and versions reflect the dependency declarations at the time
  of this notice. Check the resolved dependency graph and upstream licenses
  before publishing a release.

## Upstream license references

- Jetty: <https://github.com/jetty/jetty.project/blob/jetty-12.1.x/LICENSE>
- SLF4J: <https://www.slf4j.org/license.html>
- H2: <https://github.com/h2database/h2database/blob/master/LICENSE.txt>
- Picocli: <https://github.com/remkop/picocli/blob/main/LICENSE>
- ASM: <https://asm.ow2.io/license.html>
- Jakarta Servlet: <https://github.com/jakartaee/servlet/blob/6.1.0/LICENSE.md>
- JUnit 5: <https://junit.org/junit5/>
- AssertJ: <https://assertj.github.io/doc/>
- JMH: <https://github.com/openjdk/jmh/blob/master/LICENSE>
- Checkstyle: <https://github.com/checkstyle/checkstyle/blob/master/LICENSE>
- Gradle: <https://gradle.org/license/>
