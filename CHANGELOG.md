# Changelog

All notable changes to JCOBOL are documented here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and versions follow
[semantic versioning](https://semver.org/) (see [API and compatibility](docs/api.md)).

## [Unreleased]

## [0.2.0] - 2026-12-16

### Added

- SYSOUT writers: after a job, SYSOUT datasets are passed by output class to writers found
  with `ServiceLoader` (`SysoutWriter`, `SysoutDataset`, `SysoutSettings`,
  `SysoutOutput`), configured with `jcobol job run --sysout FILE`. The `pdf` writer of
  lineprinter-pdf prints them as line printer PDF.

### Fixed

- `WRITE ... AFTER ADVANCING` moved the paper after the record instead of before it, and
  `BEFORE ADVANCING` the other way round.
- Properties files (`--commands`, `--sysout`) that start with a UTF-8 byte order mark.
- A job failed when Windows still held files of a just-stopped process at job end; deleting
  the temporary files is now retried and never fails the job.

## [0.1.0] - 2026-12-15

### Added

- Compiler for a COBOL-85 subset to Java source and JVM classes: fixed and free format,
  copybooks, nested programs, `CALL`/`CANCEL`, sequential, relative, and indexed files,
  `SORT`/`MERGE`, Report Writer basics, intrinsic functions, debugging lines, source maps,
  JSR-45 SMAP, listings, and cross-references.
- Runtime with the `CobolRuntime` program loader, `CobolRunUnit` for running programs on
  several threads, and the check that a program runs with the runtime of the JCOBOL version
  that compiled it (`CobolVersionException`).
- Japanese text: byte-oriented `PIC X` and UTF-16 code-unit `PIC N` in the UTF-8 or CP932 data
  encoding, with conversion errors mapped to COBOL conditions.
- Embedded `EXEC SQL` through JDBC: queries, DML, cursors, dynamic SQL, SQLCA, `WHENEVER`,
  and DB2/Oracle SQLCODE dialects.
- `EXEC CICS` JSON request handler on Jakarta Servlet (`jcobol-cics-servlet`): containers,
  `LINK`/`XCTL`, TS queues, ABEND handling, `SYNCPOINT`, and sessions.
- JCL job runner (`jcobol-jcl`, `jcobol job run`/`expand`): MVS-compatible JCL with
  procedures, symbolic parameters, overrides, `COND`, `DISP`, GDG, an MVS-style job log,
  `IEFBR14`, `IEBGENER`, `IDCAMS` and DFSORT subsets, registered external commands, and
  `BPXBATCH`; checked by differential tests against MVS 3.8j.
- Large data: COBOL sequential files are read record by record, and COBOL `SORT`/`MERGE`
  and the JCL `SORT` utility use work files beyond a memory limit (`jcobol.sort.memory`).
- Command-line interface (`jcobol compile`, `run`, `migrate`, `job`) and the Gradle plugin
  `io.github.naofum.jcobol` with incremental compilation and build cache support.
- Verification: NIST COBOL85 subset tests, GnuCOBOL differential tests, and JMH benchmarks.
- Publishing to Maven Central under the group `io.github.naofum`.

[0.2.0]: https://github.com/naofum/jcobol/releases/tag/v0.2.0
[0.1.0]: https://github.com/naofum/jcobol/releases/tag/v0.1.0
