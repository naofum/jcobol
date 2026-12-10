# JCL Job Runner

> **Status: phases 1 and 2 implemented** (parsing, procedure expansion, step execution,
> `COND`, `DISP`, datasets, GDG, job log, `IEFBR14`, `IEBGENER`). Phases 3 and 4 are planned.
> Sections marked *open* are still to be decided.

## Goals

- Run batch jobs written in **MVS-compatible JCL** on a development machine, using COBOL
  programs compiled by JCOBOL and a few standard utilities.
- Make the behavior that matters for testing faithful: statement parsing, procedure
  expansion, symbolic substitution, step sequencing, `COND` evaluation, return codes, and
  dataset disposition.
- Produce a job log that can be compared with the output of a real MVS system (MVS 3.8j on
  Hercules) for differential testing.

## Non-goals

- A production batch environment, job scheduler, or JES replacement.
- z/OS-only JCL: `IF`/`THEN`/`ELSE`/`ENDIF`, `SET`, `INCLUDE`, `JCLLIB`, `OUTPUT`, nested
  procedures, `JOBGROUP`, and system symbols are out of scope.
- Security (RACF), SMS, volume and unit allocation, tapes, `ENQ` serialization, job classes,
  priorities, and multi-system operation.
- EBCDIC datasets. Data uses the JCOBOL data profile (UTF-8 or CP932); see
  [Japanese text and encoding](japanese-encoding.md).

## Architecture

The runner is a new module in this repository.

```text
jcobol-jcl/          JCL engine
  com.github.naofum.jcobol.jcl           card reader, statements, symbolic substitution,
                                         procedure expansion, overrides
  com.github.naofum.jcobol.jcl.exec      step execution, COND, DISP, datasets, GDG, job log,
                                         COBOL program launcher
  com.github.naofum.jcobol.jcl.utility   IEFBR14, IEBGENER (later: IDCAMS and SORT subsets)
jcobol-cli/          `jcobol job run` and `jcobol job expand` subcommands
tools/mvs/           differential tests against MVS 3.8j (TK5 on Hercules), planned
```

`jcobol-jcl` depends only on `jcobol-runtime`, not on the compiler. Programs are found
through the `ProgramLauncher` interface; `CobolProgramLauncher` runs JCOBOL programs through
`CobolRuntime`, and `Utilities` provides the built-in utilities. This keeps the engine testable
and leaves the option of moving it to its own repository later.

## Input format

- JCL is read as text in the platform-neutral UTF-8 encoding. Only the characters valid in MVS
  JCL are meaningful; names must be upper case.
- Each line is a card of up to 80 columns. Columns 73-80 (sequence numbers) are ignored.
  Shorter lines are padded with spaces.
- Statement forms:

| Form | Meaning |
|---|---|
| `//name operation operands comments` | JCL statement |
| `//*comment` | Comment statement |
| `//` (columns 3-72 blank) | Null statement: end of job |
| `/*` | Delimiter: end of in-stream data |
| `/*JOBPARM`, `/*ROUTE`, other JES2 control statements | Accepted and ignored |

- **Continuation**: an operand field that ends with a comma continues on the next card, which
  starts with `//` and has its continued text in columns 4-16. A quoted string may run to
  column 71 and continue in column 16 of the next card. A nonblank column 72 without a
  trailing comma continues only the comment field; the next card is skipped.
- In-stream data that follows an `EXEC` or `DD` statement without a `DD *` statement gets an
  implicit `//SYSIN DD *`.
- Names are 1-8 characters, alphanumeric or national (`$`, `#`, `@`), starting with a letter or
  national character.

## Statements

### JOB

| Parameter | Support |
|---|---|
| Accounting information, programmer name | Parsed, shown in the job log |
| `COND=` | Supported: the job ends when a condition is true (see [COND](#cond-evaluation)) |
| `RESTART=stepname` | Supported: start at the named step |
| `TYPRUN=SCAN` | Supported: expand and check only, no execution |
| `CLASS`, `MSGCLASS`, `MSGLEVEL`, `PRTY`, `REGION`, `TIME`, `NOTIFY`, `USER`, `PASSWORD`, `ADDRSPC` | Accepted and ignored |

### EXEC

| Parameter | Support |
|---|---|
| `PGM=name` | Supported: program lookup in [program search order](#program-search-order) |
| `PROC=name`, positional `name` | Supported: procedure call |
| `PARM='...'` | Supported: up to 100 characters (see [PARM](#parm)) |
| `COND=` | Supported, including `EVEN` and `ONLY` |
| `PARM.procstep`, `COND.procstep` | Supported: override on a procedure step |
| `REGION`, `TIME`, `ACCT`, `DPRTY`, `RD` | Accepted and ignored |
| `PGM=*.stepname.ddname` | Not supported (error) |

A job may contain up to 255 steps after expansion.

### DD

| Parameter | Support |
|---|---|
| `DSN=` / `DSNAME=` | Supported: [dataset names](#dataset-mapping), PDS members, GDG relative generations, temporary names |
| `DISP=(status,normal,abnormal)` | Supported (see [DISP](#disp)) |
| `*` and `DATA[,DLM=xx]` | Supported: in-stream data |
| `DUMMY`, `DSN=NULLFILE` | Supported: empty input, discarded output |
| `SYSOUT=class` / `SYSOUT=*` | Supported: written to the job spool |
| `DSN=*.stepname.ddname`, `*.stepname.procstep.ddname` | Supported: backward reference |
| `DCB=(RECFM=..,LRECL=..,BLKSIZE=..)`, or `RECFM=` and `LRECL=` directly | Recorded as dataset attributes (see [Record formats](#record-formats)); used by utilities and for in-stream data. `BLKSIZE` is ignored |
| Concatenation (unnamed DD after a named DD) | Supported for input: the program reads a copy of all parts in order |
| `UNIT`, `VOL`, `SPACE`, `LABEL`, `RETPD`, `EXPDT` | Accepted and ignored, except that directory blocks in `SPACE=(TRK,(p,s,dir))` or `DSNTYPE=PDS`/`LIBRARY` make a new dataset a PDS |
| No `DSN`, `*`, `DUMMY`, or `SYSOUT` | A new temporary dataset |
| `SUBSYS`, `DDNAME`, `UNIT=AFF`, `VOL=REF` | Not supported (error) |

Special DD names: `STEPLIB` and `JOBLIB` (program libraries), `SYSIN` (standard input),
`SYSOUT` (standard output of COBOL `DISPLAY`).

### PROC and PEND

- In-stream procedures (`PROC` ... `PEND` inside the job, before their first use) and cataloged
  procedures (members of a procedure library directory) are supported.
- Procedures cannot call other procedures (MVS 3.8j rule). A nested call is an error.
- Overrides:
  - `PARM=` without a step name applies to the first procedure step and removes `PARM` from
    the other steps. `COND=` and the other EXEC parameters without a step name apply to all
    steps. `PARM.procstep=` applies to one step.
  - A keyword on the calling `EXEC` that is neither an EXEC parameter nor a symbolic parameter
    of the procedure is a JCL error.
  - `//procstep.ddname DD ...` modifies or adds a DD in a procedure step. Parameters given
    on the override replace those in the procedure; a parameter with an empty value
    (`UNIT=`) removes it. A new data source (`*`, `DUMMY`, `DSN=`, `SYSOUT=`) replaces the
    old one.
  - An unqualified `//ddname DD` applies to the step of the previous override, or to the
    first procedure step.
  - Unnamed DD statements after an override modify the concatenated DD statements by
    position; extra ones are added to the concatenation.
  - Overrides must follow the order of the procedure steps, and within a step the order of
    its DD statements. DD statements that are not in the step are added after its last DD.

## Symbolic parameters

- `&NAME` (1-7 characters) in a procedure is replaced by the value from the calling `EXEC`
  statement, or by the default on the `PROC` statement.
- A period ends a symbolic name: `&LIB..LOAD` becomes `MY.LOAD` when `LIB=MY`.
- `&&NAME` is a temporary dataset name, not a symbolic parameter.
- Text inside apostrophes is not substituted.
- Values containing special characters must be quoted on `EXEC`; the enclosing apostrophes
  are removed before substitution.
- A symbolic parameter without a value in `DSN=` names a temporary dataset (`DSN=&TEMP`).
  Anywhere else it is a JCL error.
- A substituted statement is listed with an `IEF653I SUBSTITUTION JCL` line.

## COND evaluation

`COND=(code,operator[,stepname])` lists up to eight tests. **A test is true when
`code operator RC` holds**, and a true test **bypasses** the step (on `EXEC`) or **ends the
job** (on `JOB`). This inverted reading is the most common source of JCL mistakes; a bypassed
step is logged with `IEF202I`.

| Operator | Bypass when |
|---|---|
| `GT` | code > RC |
| `GE` | code >= RC |
| `EQ` | code = RC |
| `LT` | code < RC |
| `LE` | code <= RC |
| `NE` | code != RC |

Example: `COND=(4,LT)` bypasses the step if any earlier step ended with RC greater than 4.

- Without `stepname`, a test is applied to every earlier step that ran.
- `stepname` names an earlier job step; `stepname.procstep` names a step of a procedure. In a
  procedure step, a plain name first refers to a step of the same procedure call. A name that
  is not an earlier step is a JCL error before the job starts.
- Steps that were bypassed or ended abnormally have no return code and are not tested.
- `EVEN`: run the step even if an earlier step ended abnormally. `ONLY`: run the step only if an
  earlier step ended abnormally.
- Without `EVEN` or `ONLY`, a step is bypassed after an abnormal end.
- `JOB COND` is checked after each step. When a test is true, the remaining steps are not
  executed, regardless of their own `COND`.
- `RESTART=stepname` or `RESTART=stepname.procstep` on `JOB` starts at that step; earlier
  steps are skipped and are not tested. `TYPRUN=SCAN` writes `JESJCL` and runs nothing.

## Program search order

For `EXEC PGM=name`:

1. `STEPLIB` datasets of the step, in concatenation order; otherwise `JOBLIB` datasets.
2. Program directories given on the command line (`--programs`).
3. Built-in utilities (`IEFBR14`, `IEBGENER`, ...).

A program library dataset maps to a directory of compiled JCOBOL classes or a JAR file. The
program name is the COBOL `PROGRAM-ID`. Programs called with `CALL` are looked up on the same
libraries. A name that cannot be found ends the step abnormally (`S806`, with `CSV003I`).

## Running a COBOL step

| JCL | JCOBOL runtime |
|---|---|
| DD statement `NAME` | `CobolRuntime.setFileName("NAME", path)` for `SELECT ... ASSIGN TO NAME` |
| `SYSIN` DD | input lines for `ACCEPT` |
| `SYSOUT` DD | output of `DISPLAY` and `DISPLAY UPON SYSERR`; without it, the spool file `<step>.SYSOUT` |
| `PARM` | see [PARM](#parm) |
| `RETURN-CODE` at `STOP RUN` / `GOBACK` | step return code (modulo 4096) |
| Uncaught runtime error | abnormal end, reported as `U4038`; the exception is written to the `DISPLAY` output |

MVS device prefixes on `ASSIGN` names (`UT-S-NAME`, `S-NAME`, `UT-NAME`, `DA-S-NAME`) are
resolved to the DD name `NAME` when that name is mapped and the full name is not.

`DISP=MOD` on an existing dataset makes `OPEN OUTPUT` append (`CobolRuntime.setAppendOutput`).

`EXTERNAL` items are reset for each step, as each step is a new run unit.

### PARM

- The text is available to `ACCEPT ... FROM COMMAND-LINE`.
- If the main program has `PROCEDURE DIVISION USING`, its first parameter receives the MVS
  layout: a binary halfword length followed by the text.
- `PARM=(A,B)` passes `A,B`. Enclosing apostrophes are removed. The limit is 100 characters.

## Dataset mapping

All datasets live under one **dataset root** directory (`--datasets`, default
`./datasets`). Names are case-sensitive upper case.

| JCL | Local path |
|---|---|
| `DSN=A.B.C` (sequential) | `<root>/A.B.C` (file) |
| `DSN=A.B.LIB` (PDS) | `<root>/A.B.LIB/` (directory) |
| `DSN=A.B.LIB(MEMBER)` | `<root>/A.B.LIB/MEMBER` |
| `DSN=A.B.GDG(+1)`, `(0)`, `(-1)` | `<root>/A.B.GDG.GnnnnV00`, generation resolved once per job |
| `DSN=A.B.GDG` (GDG base, input) | All generations, newest first, as a concatenation |
| `DSN=&&TEMP`, `DSN=&TEMP` | A file in the job's work directory, deleted at end of job |
| Procedure library | `--proclib` directories; member `NAME` is file `NAME` or `NAME.jcl` |

Flat names avoid conflicts between a dataset and a qualifier prefix (for example `A.B` and
`A.B.C` can both exist).

- The **catalog** is the set of datasets present under the root. `CATLG`, `KEEP`, and
  `UNCATLG` all keep the file. *(Open: whether to track catalog state separately.)*
- A GDG base is defined by a file `<root>/A.B.GDG.gdg` containing `LIMIT=n` (default 255).
  Relative generations are resolved once per job, as on MVS: `(+1)` in two steps of a job is
  the same dataset. When a new generation is cataloged, the oldest generations beyond the
  limit are deleted (`NOSCRATCH` is not modeled).

### Record formats

| `RECFM` | Local file |
|---|---|
| `F`, `FB` | Fixed-length records, no separators (JCOBOL fixed sequential) |
| `V`, `VB` | JCOBOL variable records with a 2-byte length prefix. **Differs from the MVS RDW (4 bytes).** |
| *(none)*, `U` | Text lines, as written by the program |

The record format and length of a dataset are kept in `<root>/.attributes/NAME`, as MVS keeps
them in the dataset label. They are set from `DCB` (or `RECFM=`/`LRECL=`) when the dataset is
created, or from the format a utility wrote, and are used when a later DD statement does not
code them.

In-stream data (`DD *`, `DD DATA`) is written to a temporary file of 80-byte fixed records
(`RECFM=FB,LRECL=80`) unless `DCB` gives another `LRECL`. `SYSIN` read by `ACCEPT` gets the
records as input lines. A dataset read by `ACCEPT` is split into records by its record format,
or read as text lines when it has none.

## DISP

`DISP=(status,normal,abnormal)`. The default status is `NEW`. The default normal disposition is
`DELETE` for a dataset created in the step and `KEEP` for an existing one. The default abnormal
disposition is the normal disposition.

| Status | Behavior |
|---|---|
| `NEW` | The dataset must not exist; it is created empty. A conflict is a JCL error (`IEF253I`). |
| `OLD` | Must exist (`IEF212I` otherwise). Exclusive use is not enforced. |
| `SHR` | Must exist. |
| `MOD` | Created if missing; output is appended. |

| Normal / abnormal | Behavior at step end |
|---|---|
| `KEEP`, `CATLG` | File kept |
| `DELETE` | File deleted |
| `UNCATLG` | File kept *(see the open catalog question)* |
| `PASS` | Kept for later steps |

- The abnormal disposition applies when the step ends abnormally.
- For a temporary dataset, `KEEP`, `CATLG`, and `UNCATLG` become `PASS`.
- At job end, passed datasets that no step received are deleted if they are temporary or were
  created in the job, and kept otherwise.
- A JCL error during allocation removes the datasets the step had already created, and ends the
  job (`IEF453I`).

## Utilities

| Program | Scope |
|---|---|
| `IEFBR14` | Does nothing; RC 0. Used for `DISP` processing. |
| `IEBGENER` | Copies `SYSUT1` to `SYSUT2` with `SYSIN DUMMY` (RC 12 if `SYSIN` has control statements or a DD is missing). Records are read in the format of `SYSUT1` and written in the format of `SYSUT2`, which defaults to that of `SYSUT1`. A SYSOUT `SYSUT2` receives text lines. `SYSPRINT` receives messages. Control statements (`GENERATE`, `RECORD`) are a later phase. |
| `IDCAMS` | Later phase: `DELETE`, `DEFINE CLUSTER` (mapped to JCOBOL indexed files), `REPRO`, `SET MAXCC`. |
| `SORT` / `ICEMAN` | Later phase: a DFSORT subset (`SORT FIELDS`, `INCLUDE`/`OMIT`, `OUTREC`) using `CobolSort`. |

## Job log and spool

Each run writes a job directory:

```text
<work>/<jobname>.<jobid>/
  JESJCL            expanded JCL with statement numbers
  JESMSGLG          job start and end, abnormal ends (with times)
  JESYSMSG          step allocation, completion, and disposition messages
  <step>.<ddname>   SYSOUT datasets; <step>.SYSOUT also receives DISPLAY without a SYSOUT DD
```

Job identifiers count up from the highest `JOBnnnnn` directory in the work directory. The
job's temporary datasets and in-stream data live in `temp/` and are deleted at job end.

Messages follow the MVS form so that they can be compared with MVS output. For a procedure
step, `stepname` is shown as `procstep stepname`, as on MVS.

| Message | Meaning |
|---|---|
| `IEF236I ALLOC. FOR jobname stepname` | Step allocation |
| `IEF142I jobname stepname - STEP WAS EXECUTED - COND CODE nnnn` | Normal step end |
| `IEF202I jobname stepname - STEP WAS NOT RUN BECAUSE OF CONDITION CODES` | Step bypassed by `COND` |
| `IEF272I jobname stepname - STEP WAS NOT EXECUTED.` | Step not run |
| `IEF285I   dsname disposition` | `KEPT`, `DELETED`, `CATALOGED`, `UNCATALOGED`, `PASSED` |
| `IEF450I jobname stepname - ABEND=Sxxx Uxxxx REASON=00000000` | Abnormal end |
| `CSV003I REQUESTED MODULE name NOT FOUND` | Program not found (`S806`) |
| `IEF212I jobname stepname ddname - DATA SET NOT FOUND` | `OLD`/`SHR` dataset missing |
| `IEF253I jobname stepname ddname - DUPLICATE NAME ON DIRECT ACCESS VOLUME` | `NEW` dataset exists |
| `IEF453I jobname - JOB FAILED - JCL ERROR` | The job ended because of a JCL error |

Temporary datasets are shown with MVS-style names: `SYSyyddd.Thhmmss.RA000.jobname.name`.
Other JCL errors are reported as `JCL ERROR - text`; they are not modeled on MVS `IEFC`
messages. Errors found by `expand` (and invalid `COND` or `RESTART`) stop the job before it
starts.

## Command line

```text
jcobol job run    JOB.jcl [--datasets DIR] [--work DIR] [--proclib DIR]... [--programs DIR]... [--legacy]
jcobol job expand JOB.jcl [--proclib DIR]...
```

- `run` prints `JESMSGLG` and `JESYSMSG` and exits with the highest step return code (capped
  at 254), or 255 for a JCL error or an abnormal end. The full codes are in the job log.
  Defaults: `--datasets datasets`, `--work work`. `--legacy` writes in-stream data in CP932.
- `expand` prints the expanded JCL, like `TYPRUN=SCAN`.

## Testing strategy

There is no standard conformance suite for JCL, because JCL is an IBM product interface, not a
standardized language. Tests come from three sources:

1. **Golden tests** written from the IBM JCL reference: parsing and continuation rules,
   symbolic substitution, procedure overrides, and a complete `COND` truth table.
2. **Differential tests** against MVS 3.8j (TK5 on Hercules, for example in a container): the
   same job is submitted to both, and the expanded JCL, step condition codes, dataset
   dispositions, and dataset contents are compared. Jobs use utilities (`IEFBR14`, `IEBGENER`)
   so that they do not depend on the COBOL compilers. MVS 3.8j implements the whole target
   language, so this covers it fully.
3. **Corpus tests**: public JCL collections are parsed and expanded without errors (no
   execution).

## Known differences from MVS

- Data is not EBCDIC, and variable records do not use the 4-byte RDW.
- Dataset allocation never fails for space, volume, or unit reasons; these parameters are
  ignored.
- Exclusive use of `OLD` datasets is not enforced.
- Abnormal ends of COBOL programs are reported as `U4038`; system completion codes such as
  `S0C7` are not reproduced.
- Message texts outside the table above are not modeled; `IEF237I`, `IEF373I`, and `IEF374I`
  (unit allocation and step times) are not written.
- A SYSOUT dataset written by a COBOL program through an `FD` holds the records as the
  program wrote them; only utilities write SYSOUT as text lines.
- Concatenated DD statements are copied into one file before the step; output to a
  concatenation goes to that copy.
- GDG bases have only `LIMIT`; `NOSCRATCH`, `EMPTY`, and model DSCBs are not modeled.

## Phases

1. Parser, symbolic substitution, procedure expansion, `jcobol job expand`. *(Done.)*
2. Step execution with JCOBOL programs, `COND`, `DISP`, catalog, temporary datasets, GDG, job
   log, `IEFBR14`, `IEBGENER`. *(Done.)*
3. Differential test harness against MVS 3.8j.
4. `IDCAMS` and `SORT` subsets.
