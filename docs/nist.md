# NIST COBOL85 Test Results

JCOBOL is checked against the NIST CCVS85 COBOL85 test suite. The suite is used as an external conformance signal; it is not part of the repository and is not an official certification.

Results below are from the **2026-12-01 verification run**. **0 tests were reported as failed in all 12 modules.** Some denominators include checks that are not exercised by the selected run, and diagnostic/data-generation-only programs are excluded as noted.

## Summary

| Module | Programs passed | Tests passed | Pass rate | Notes |
|---|---:|---:|---:|---|
| NC | 86 | 4288 / 4299 | 99.7% | 11 tests removed from the suite |
| IF | 42 | 732 / 732 | 100% | 3 diagnostic-only programs excluded |
| SM | 15 | 290 / 294 | 98.6% | 4 tests removed from the suite |
| ST | 32 | 274 / 274 | 100% | 7 data-generation-only programs produce no report |
| SQ | 82 | 510 / 605 | 84.3% | 3 diagnostic-only programs excluded |
| RL | 32 | 1827 / 1832 | 99.7% | 3 diagnostic-only programs excluded |
| IX | 39 | 506 / 507 | 99.8% | 3 diagnostic-only programs excluded |
| SG | 9 | 302 / 302 | 100% | 1 data-generation-only program excluded |
| DB | 9 | 386 / 417 | 92.6% | 5 dummy procedures and 1 communication dependency excluded |
| OB | 5 | 31 / 31 | 100% | 2 old-syntax diagnostic programs excluded |
| RW | 4 | 40 / 40 | 100% | 2 diagnostic programs excluded |
| IC | 24 | 246 / 250 | 98.4% | 22 subprograms and 1 diagnostic program excluded |
| **Total** | **379** | **9432 / 9583** | **98.4%** | 12 modules, 0 failures |

The denominator is the number of tests reported by the suite. Some module totals are larger than the number of checks exercised by the selected execution path, and some programs are diagnostic/data-generation-only. The absence of reported failures is the primary signal; pass rates are included for context.

## What the NIST suite covers

The selected modules exercise a broad part of the COBOL-85 batch language:

- **NC** — nucleus, language fundamentals
- **IF** — intrinsic functions
- **SM** — source text manipulation / COPY
- **ST** — sequential file processing and sorting
- **SQ** — sequential I/O
- **RL** — relative I/O
- **IX** — indexed I/O
- **SG** — segments and program control
- **DB** — debugging and declarative facilities
- **OB** — obsolete syntax and multiple-program compilation
- **RW** — Report Writer
- **IC** — inter-program communication and CALL

## Reproducing

Fetch the suite once at the revision used for the results:

```bash
git clone https://github.com/z390development/nistcobol85 build/nist-suite
git -C build/nist-suite checkout 272a401985c66dfca4302ff9bb037def167bc5f3
```

The commit and the expected per-module counts are recorded in
[`tools/nist/baseline.psd1`](../tools/nist/baseline.psd1). Pinning the revision
keeps the reported denominators stable.

Build the CLI and run a module:

```powershell
.\gradlew.bat :jcobol-cli:installDist
.\tools\nist\run.ps1 -Module NC -SkipBuild
```

The runner is PowerShell-based. CI uses Windows; on macOS / Linux, invoke it
with `pwsh`:

```bash
./gradlew :jcobol-cli:installDist
pwsh ./tools/nist/run.ps1 -Module NC -SkipBuild
```

Useful options:

| Option | Meaning |
|---|---|
| `-Module NC` | Select the module |
| `-Filter "NC1*"` | Run matching programs |
| `-Max 20` | Limit the number of programs |
| `-TimeoutSec 30` | Per-program timeout |
| `-SkipBuild` | Reuse the existing CLI distribution |
| `-CompileOnly` | Compile without running |

Reports are written to `build/nist/<module>/report.md`.

## CI

The workflow [`.github/workflows/nist.yml`](../.github/workflows/nist.yml) runs all
12 modules on a Windows runner. It can be started manually with
`workflow_dispatch` and also runs weekly. The workflow:

- checks out the pinned suite revision from `tools/nist/baseline.psd1`,
- builds the CLI,
- runs the 12 modules sequentially,
- compares each module's passed/total counts with the baseline and fails on any
  failed test or count mismatch,
- writes `build/nist/summary.md` and uploads the module reports, summary, and
  suite revision as the `nist-reports` artifact.

Actions must be enabled for the repository. NIST is kept out of the normal
push build because it is a long-running external suite.

`tools/nist/baseline.psd1` is the source of truth for CI. If a deliberate change
alters a module's counts, update the baseline and the table above together.

## How the runner works

- Converts sources to fixed format and assigns X-card file names.
- Shares `XXXXPnnn` / `XXXXDnnn` data sets as `XXXXnnn.DAT`; other X-cards use separate files.
- Reads `REPORT.LOG` from each program and parses `N OF M TESTS WERE` / `TEST(S) FAILED`.
- Classifies programs as `PASS`, `FAIL`, `COMPILE`, `TIMEOUT`, or `NO-OUTPUT`.
- Excludes diagnostic-only programs that inspect compiler listings, margins, or screen layouts.

## Scope and caveats

- NIST results are a subset of COBOL-85, not a complete certification.
- CICS-specific and communication modules (`CM`) are not part of this run.
- Programs that require unsupported communication facilities, or that only generate data/diagnostics, are excluded.
- The suite is run through the CLI; the CICS JSON profile is tested separately by the project's unit and E2E tests.
- Results can vary slightly when the NIST suite itself changes; the count above reflects the suite checkout used for this run.
