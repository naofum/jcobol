# JCL Job Runner

> **Status: implemented** (parsing, procedure expansion, step execution, `COND`, `DISP`,
> datasets, GDG, job log, `IEFBR14`, `IEBGENER`, `IDCAMS` and `SORT` subsets), with differential
> tests against MVS 3.8j. Sections marked *open* are still to be decided.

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
  io.github.naofum.jcobol.jcl           card reader, statements, symbolic substitution,
                                         procedure expansion, overrides
  io.github.naofum.jcobol.jcl.exec      step execution, COND, DISP, datasets, GDG, job log,
                                         COBOL program launcher
  io.github.naofum.jcobol.jcl.utility   IEFBR14, IEBGENER (later: IDCAMS and SORT subsets)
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
| `TIME=minutes` or `TIME=(minutes,seconds)` | Time limit of [external commands](#external-commands); ignored for other programs |
| `REGION`, `ACCT`, `DPRTY`, `RD` | Accepted and ignored |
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
| Concatenation (unnamed DD after a named DD) | Supported for input: the parts are copied, streaming, into one work file in the order of the DD statements. Parts with another record format are converted to the format of the first DD, as the access method presents them. |
| `UNIT`, `VOL`, `SPACE`, `LABEL`, `RETPD`, `EXPDT` | Accepted and ignored, except that directory blocks in `SPACE=(TRK,(p,s,dir))` or `DSNTYPE=PDS`/`LIBRARY` make a new dataset a PDS |
| No `DSN`, `*`, `DUMMY`, or `SYSOUT` | A new temporary dataset |
| `FCB`, `FORMS`, `COPIES`, `DEST`, `UCS`, `CHARS`, `OUTLIM`, and other output parameters | Accepted and not interpreted by the runner; programs and output writers read them from `AllocatedDd.parameters()` (or `parameter(key)`, `sysoutClass()`) |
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
- Symbols are substituted inside apostrophes too, as on MVS: `PARM='&A&B'` with `A=1,B=3`
  becomes `PARM='13'`.
- Values containing special characters must be quoted on `EXEC`; the enclosing apostrophes
  are removed before substitution.
- A symbolic parameter without a value in `DSN=` names a temporary dataset (`DSN=&TEMP`).
  Anywhere else it is a JCL error.
- A substituted statement is reported as `nnnnn     IEF653I SUBSTITUTION JCL - text` at the
  top of `JESYSMSG`, with its statement number.
- Lenient where MVS 3.8j is strict (as z/OS is): unquoted values may contain periods,
  parentheses, and other special characters (MVS 3.8j: `IEF623I`), and a `PROC` default that is
  not used in the procedure is accepted (MVS 3.8j: `IEF657I`).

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
3. Registered external commands (`--commands`; see [External commands](#external-commands)).
   They come before the built-in utilities, so that a utility such as `SORT` can be replaced.
4. Built-in utilities (`IEFBR14`, `IEBGENER`, `IDCAMS`, `SORT`, ...).

A program library dataset maps to a directory of compiled JCOBOL classes or a JAR file. The
program name is the COBOL `PROGRAM-ID`. Programs called with `CALL` are looked up on the same
libraries. A name that cannot be found ends the step abnormally (`S806`, with `IEA703I`).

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

Each COBOL step runs in its own `CobolRunUnit` on the thread of its job: file name mappings,
`DISP=MOD` settings, `DISPLAY`/`ACCEPT` streams, programs cached by `CALL`, switches, and
`EXTERNAL` items belong to the step and are dropped when it ends. Jobs can therefore run at the
same time in one JVM, for example from tests or an embedding application that calls
`JobRunner.run` on several threads. Job identifiers are reserved atomically in
`<work>/.jobid/`, so concurrent jobs with the same work directory get different ones.
Datasets are not locked: concurrent jobs must not write the same dataset.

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

## External commands

A step can run an external program (a script, a tool, another language) in a separate process.
The runner waits for the process to end and continues with the next step. Only commands
registered in a properties file given with `--commands FILE` can run; JCL cannot name an
arbitrary command line.

```properties
# PGM=PYRPT runs: python scripts/report.py <PARM> <path of DD OUT>
PYRPT.command  = python
PYRPT.args     = scripts/report.py ${PARM} ${DD:OUT}
PYRPT.timeout  = 600
PYRPT.records  = text
PYRPT.env.LANG = C.UTF-8
# Shell commands with BPXBATCH, as on z/OS
BPXBATCH.enabled = true
```

| Key | Meaning |
|---|---|
| `NAME.command` | The program to start, found on `PATH`; a path with a directory part is relative to the registry file. It is started directly, not through a shell. |
| `NAME.args` | Arguments, split at blanks (`"..."` or `'...'` group). `${PARM}` (one argument, omitted when empty), `${DD:ddname}` (the file of a DD), `${JOBNAME}`, `${STEPNAME}`, `${JOBID}`. Without `args`, a non-empty PARM is the only argument. |
| `NAME.workdir` | Working directory, relative to the registry file (default: the current directory). |
| `NAME.timeout` | Time limit in seconds. `EXEC TIME=` also applies; the shorter one wins. |
| `NAME.records` | `fixed` (default): in-stream data DD files are 80-byte records without line separators, as for COBOL. `text`: the process gets a copy as text lines. |
| `NAME.encoding` | Character encoding of the process: standard input, `records=text` copies, and standard output and error (default: the data encoding of the job, UTF-8 or CP932 with `--legacy`). Output is converted to UTF-8 for SYSOUT and spool files, and to the data encoding for datasets. On Windows, `cmd.exe` and many tools write the console code page, for example `NAME.encoding.windows = MS932`. |
| `NAME.log` | `full` (default): the job log shows the command line; `command`: only the program; `none`: nothing. |
| `NAME.env.VAR` | An environment variable. |
| `KEY.windows`, `KEY.unix` | An operating-system variant of any key, used instead of the plain key. |

The program name must be a valid MVS name (1-8 characters). A `command` that is a Windows
batch file (`.bat`, `.cmd`) is rejected: Windows runs batch files through `cmd.exe`, which
would interpret characters such as `&` and `|` in PARM as further commands. Register
`cmd.exe` with `/c` instead to run a batch file on purpose. Tools installed as `.cmd`
wrappers (for example `npm`) therefore need `cmd.exe /c` too.

| Job log message | Meaning |
|---|---|
| `JCB001I name STARTED - command line` | The process was started |
| `JCB002I name ENDED - EXIT CODE n` | The process ended; the return code is `n` modulo 4096 |
| `JCB003I name STOPPED - TIME LIMIT n SECONDS EXCEEDED` | The process was stopped (`S322`) |

| Step | Process |
|---|---|
| Each DD statement | Environment variable `DD_<ddname>` with the absolute path of its file (the JCOBOL runtime convention) |
| `STDIN` DD, or `SYSIN` | Standard input, as text lines |
| `STDOUT`, `STDERR` DD | Standard output and error (`DUMMY` discards). Without them, the spool files `<step>.STDOUT` and `<step>.STDERR` (written only when not empty) |
| Job | `JCOBOL_JOBNAME`, `JCOBOL_STEPNAME`, `JCOBOL_JOBID` |
| Exit code | The step return code (modulo 4096) |
| Program cannot be started | Abnormal end `S806` |
| Time limit exceeded | The process and its children are stopped; abnormal end `S322` |
| `${DD:name}` without that DD | `IEC130I`, abnormal end `U0016` |

`DISP` processing happens after the process ends, as for other programs. `EXEC TIME=` is
enforced only for external commands. When the runner itself is stopped (for example with
Ctrl+C), running processes and their children are stopped too.

### BPXBATCH

With `BPXBATCH.enabled = true`, `EXEC PGM=BPXBATCH` works as on z/OS:

| PARM | Runs |
|---|---|
| `SH command` | The command with the shell: `BPXBATCH.shell` (default `/bin/sh`, or `cmd.exe` on Windows) with `BPXBATCH.shellArgs` (default `-c`, or `/c`) |
| `PGM program args` | The program directly |
| none | The shell, reading commands from `STDIN` |

`STDPARM` DD replaces PARM (its lines are joined with blanks), and `STDENV` DD adds
`VAR=value` environment variables. `STDIN`, `STDOUT`, and `STDERR` are DD statements
(`DSN=`, `SYSOUT=`, in-stream data); z/OS `PATH=` DD statements are not supported. The other
`BPXBATCH.` keys (`workdir`, `timeout`, `records`, `encoding`, `log`, `env.VAR`) work as for
registered commands.
`BPXBATCH` can run any command, so enable it only for trusted JCL.

## Utilities

| Program | Scope |
|---|---|
| `IEFBR14` | Does nothing; RC 0. Used for `DISP` processing. |
| `IEBGENER` | Copies `SYSUT1` to `SYSUT2` with `SYSIN DUMMY` (RC 12 if `SYSIN` has control statements or a DD is missing). Records are read in the format of `SYSUT1` and written in the format of `SYSUT2`, which defaults to that of `SYSUT1`. A SYSOUT `SYSUT2` receives text lines. `SYSPRINT` receives messages. Control statements (`GENERATE`, `RECORD`) are a later phase. |
| `IDCAMS` | See [IDCAMS](#idcams). |
| `SORT` / `ICEMAN` / `DFSORT` | See [SORT](#sort). |

### IDCAMS

Commands are read from `SYSIN` (columns 1-72, continued with `-` or `+`, `/* */` comments) and
listed in `SYSPRINT` with MVS 3.8j messages. The step return code is the highest condition code
(`MAXCC`).

| Command | Support |
|---|---|
| `DELETE name [CLUSTER\|NONVSAM\|GDG] [PURGE] [FORCE]`, `DELETE (n1 n2)`, `*` in a qualifier | Deletes datasets, clusters (with their index files), and GDG bases. A GDG with generations needs `FORCE`, which deletes them too. Not found: `IDC3012I`, CC 8. |
| `DEFINE CLUSTER (NAME() INDEXED\|NONINDEXED KEYS(len off) RECORDSIZE(avg max) ...) [DATA(...)]` | A KSDS is a JCOBOL indexed file (`ORGANIZATION INDEXED` in COBOL); an ESDS is a fixed-length sequential file of `max` bytes. Space, volume, and other parameters are ignored. Duplicate: `IDC3013I`, CC 12. |
| `DEFINE GDG (NAME() LIMIT(n) [SCRATCH\|NOSCRATCH])` | Writes the GDG base file `NAME.gdg`. |
| `REPRO INFILE()\|INDATASET() OUTFILE()\|OUTDATASET() [FROMKEY() TOKEY() SKIP() COUNT() REPLACE]` | Copies between sequential datasets and clusters. Into a KSDS, keys must ascend (`IDC3314I`, CC 8); existing keys are replaced with `REPLACE` (`IDC3308I` otherwise). |
| `PRINT INFILE()\|INDATASET() [CHARACTER\|HEX\|DUMP] [SKIP() COUNT() FROMKEY() TOKEY()]` | Lists records with `KEY OF RECORD`, `RBA OF RECORD`, or `RECORD SEQUENCE NUMBER`. |
| `SET MAXCC\|LASTCC = n`, `IF LASTCC\|MAXCC op n THEN ... [ELSE ...]`, `DO ... END` | As on MVS; `MAXCC` 16 ends the command stream (`IDC3207I`). |
| Other verbs (`LISTCAT`, `ALTER`, `VERIFY`, ...) | CC 12 with `JCOBOL IDCAMS DOES NOT SUPPORT verb`; unknown verbs give `IDC3219I`. |

The cluster organization and key are kept with the dataset attributes
(`<root>/.attributes/NAME`). `DUMP` and `HEX` show the local (ASCII or CP932) bytes, not EBCDIC.

### SORT

A DFSORT subset, for programs named `SORT`, `ICEMAN`, or `DFSORT`. Messages are DFSORT-style
`ICE` messages in `SYSOUT`; errors end with RC 16. `SORTWKnn` and `SORTLIB` are allocated but
not used.

Records are processed as a stream. A sort keeps at most a fixed amount of record data in
memory (system property `jcobol.sort.memory`, such as `-Djcobol.sort.memory=256M`; default
64 MiB or a quarter of the maximum heap, whichever is smaller) and writes sorted runs to work
files in the job's work directory, which are merged at the end (in several passes beyond 64
runs) and deleted. `JCB010I SORT USED n WORK FILES` reports this. `COPY`, `MERGE`, `SUM`,
`OUTREC`, and `OUTFIL` stream without work files. Only a reformatted fixed-length output
without `LRECL` goes through a work file, to find the record length. `STOPAFT` counts the
records accepted after `INCLUDE`/`OMIT`, as in DFSORT.

| Statement | Support |
|---|---|
| `SORT FIELDS=(p,l,f,o,...)` / `FIELDS=(p,l,o,...),FORMAT=f` / `FIELDS=COPY` | Formats `CH`, `BI`, `FI`, `ZD`, `PD`; order `A`/`D`. The sort is stable. |
| `MERGE FIELDS=(...)` | Merges `SORTIN01`-`SORTIN99`. |
| `OPTION COPY,SKIPREC=n,STOPAFT=n` | |
| `INCLUDE COND=(...)`, `OMIT COND=(...)` | `p,l,f,op,constant` (`C'..'`, `X'..'`, or a number for numeric formats) or `p,l,f,op,p,l,f`, with `AND`/`&`, `OR`/`\|`, and parentheses. |
| `INREC`/`OUTREC FIELDS=` or `BUILD=` | `p,l`, `p` (to the end), `c:` (column), `nX`, `nZ`, `nC'..'`, `X'..'`. Editing (`EDIT=`, conversions) is not supported. |
| `SUM FIELDS=(p,l,f,...)`, `SUM FIELDS=NONE` | Keeps the first record of each key. |
| `OUTFIL FNAMES=,INCLUDE=,OMIT=,SAVE,BUILD=` | Writes groups to other DD statements. |
| `RECORD`, `END`, `ALTSEQ`, `DEBUG` | Accepted and ignored. |

Records are read in the format of `SORTIN`; `SORTOUT` defaults to the same format (with the
length of reformatted records). Variable records have the 4-byte RDW positions, as in DFSORT.
Character data is compared byte by byte in the data encoding, so the collating order is ASCII
or CP932, not EBCDIC.

## Job log and spool

Each run writes a job directory:

```text
<work>/<jobname>.<jobid>/
  JESJCL            expanded JCL with statement numbers
  JESMSGLG          job start and end, abnormal ends (with times)
  JESYSMSG          step allocation, completion, and disposition messages
  <step>.<ddname>   SYSOUT datasets; <step>.SYSOUT also receives DISPLAY without a SYSOUT DD
  <step>.<ddname>.pdf  (for example) output of a SYSOUT writer; see SYSOUT writers
```

Job identifiers count up from the highest `JOBnnnnn` directory in the work directory. The
job's temporary datasets and in-stream data live in `temp/` and are deleted at job end.

Messages follow MVS 3.8j (checked against TK5) so that they can be compared with MVS output.
For a procedure step, `stepname` is shown as `procstep stepname`, as on MVS.

The JCL listing (`JESJCL`) uses the MVS layout: statement numbers in columns 1-5, the card
from column 11, the job number after the `JOB` statement, and the password masked. In-stream
procedure definitions are listed unnumbered as written; comment statements are listed as
`***`. In an expansion, `++`/`XX` mark procedure statements, an overriding statement is listed
(numbered) before the overridden one, which is marked `+/`/`X/` and not numbered, and `PEND`
is not listed. The generated statement for in-stream data without a DD is
`//SYSIN     DD *               GENERATED STATEMENT`.

`JESMSGLG` lines have the form ` h.mm.ss JOB nnnn  message`.

| Message | Log | Meaning |
|---|---|---|
| `IEF403I jobname - STARTED - TIME=hh.mm.ss` | JESMSGLG | Job start |
| `IEF404I jobname - ENDED - TIME=hh.mm.ss` | JESMSGLG | Job end |
| `IEF450I jobname stepname - ABEND Sxxx Uxxxx - TIME=hh.mm.ss` | JESMSGLG | Abnormal end |
| `IEF451I jobname stepname - ENDED BY CC nnnn - TIME=hh.mm.ss` | JESMSGLG | Job ended by `JOB COND` (no `IEF404I`) |
| `IEF453I jobname - JOB FAILED - JCL ERROR - TIME=hh.mm.ss` | JESMSGLG | The job ended because of a JCL error |
| `IEA703I 806- 4 jobname stepname MODULE ACCESSED name` | both | Program not found (`S806`) |
| `IEF236I ALLOC. FOR jobname stepname` | JESYSMSG | Step allocation (not written when allocation fails) |
| `IEF142I jobname stepname - STEP WAS EXECUTED - COND CODE nnnn` | JESYSMSG | Normal step end |
| `IEF472I jobname stepname - COMPLETION CODE - SYSTEM=xxx USER=nnnn` | JESYSMSG | Abnormal end |
| `IEF202I jobname stepname - STEP WAS NOT RUN BECAUSE OF CONDITION CODES` | JESYSMSG | Step bypassed by a `COND` test |
| `IEF202I jobname stepname - STEP WAS NOT RUN BECAUSE OF COND=ONLY` | JESYSMSG | `ONLY` step without an earlier abnormal end |
| `IEF272I jobname stepname - STEP WAS NOT EXECUTED.` | JESYSMSG | Step not run (after `IEF202I`, or after an abnormal end) |
| `IEF285I   dsname disposition` | JESYSMSG | `KEPT`, `DELETED`, `CATALOGED`, `UNCATALOGED`, `PASSED`; deleting an existing dataset gives `UNCATALOGED` then `DELETED` |
| `IEF212I jobname stepname ddname - DATA SET NOT FOUND` | JESYSMSG | `OLD`/`SHR` dataset missing |
| `IEF253I jobname stepname ddname - DUPLICATE NAME ON DIRECT ACCESS VOLUME` | JESYSMSG | `NEW` dataset exists |
| `JCB010I spool CLASS c - WRITTEN BY writer TO file` | JESYSMSG | A SYSOUT writer wrote the dataset |
| `JCB011E spool CLASS c - NOT WRITTEN BY writer: reason` | JESYSMSG | A SYSOUT writer failed; the job result does not change |

Steps after a true `JOB COND` test are not listed in `JESYSMSG`. With `DISP=(NEW,PASS,DELETE)`
the dataset is passed even when the step ends abnormally, as on MVS 3.8j.

Temporary datasets are shown with MVS-style names: `SYSyyddd.Thhmmss.RA000.jobname.name`.
Other JCL errors are reported as `JCL ERROR - text`; they are not modeled on MVS `IEFC`
messages. Errors found by `expand` (and invalid `COND` or `RESTART`) stop the job before it
starts.

### SYSOUT writers

After a job ends, SYSOUT datasets can be passed to writers by output class, as JES passes them
to printers: for example, the `pdf` writer of
[lineprinter-pdf](https://github.com/naofum/lineprinter-pdf) prints them as line printer PDF
on green bar or custom forms. The routing file is given with `--sysout FILE`:

```properties
# Jars or directories with writers, separated by commas, relative to this file
classpath  = tools/lineprinter-pdf-0.1.0-all.jar
# Output class A is printed as PDF, with a Japanese font and the channels of FCB=STD1
A.writer   = pdf
A.font     = fonts/ipag.ttf
A.fcb.STD1 = 1:1,12:60
# Settings for every class with a writer
*.paper    = 15x11in
```

| Key | Meaning |
|---|---|
| `classpath` | Jars or directories with writers, found with `java.util.ServiceLoader` |
| `CLASS.writer` | The writer of an output class (`A`-`Z`, `0`-`9`); classes without one stay in the spool only |
| `CLASS.key`, `*.key` | Settings of the writer for one class, or for all classes unless the class sets them; paths are relative to the routing file |

- `SYSOUT=*` and output without a DD statement (`<step>.SYSOUT`, `STDOUT`, `STDERR`)
  have the class of `MSGCLASS` on the `JOB` statement (default `A`). `JESJCL`,
  `JESMSGLG`, and `JESYSMSG` are not passed to writers.
- Empty datasets are skipped. The spool files are kept; writers write files of their own,
  usually `<spool file>.<extension>`.
- Writers get the DD parameters (`FCB`, `FORMS`, `COPIES`, ...), the record format and
  length of the DD statement, and the charset of the records. A writer implements
  `io.github.naofum.jcobol.jcl.exec.SysoutWriter`; embedding code passes a `SysoutOutput`
  to the `JobRunner` constructor.

## Command line

```text
jcobol job run    JOB.jcl [--datasets DIR] [--work DIR] [--proclib DIR]... [--programs DIR]...
                  [--commands FILE] [--sysout FILE] [--legacy]
jcobol job expand JOB.jcl [--proclib DIR]...
```

- `run` prints `JESMSGLG` and `JESYSMSG` and exits with the highest step return code (capped
  at 254), or 255 for a JCL error or an abnormal end. The full codes are in the job log.
  Defaults: `--datasets datasets`, `--work work`. `--commands` registers external commands. `--sysout` routes SYSOUT to writers.
  `--legacy` writes in-stream data in CP932.
- `expand` prints the expanded JCL, like `TYPRUN=SCAN`.

## Testing strategy

There is no standard conformance suite for JCL, because JCL is an IBM product interface, not a
standardized language. Tests come from three sources:

1. **Golden tests** written from the IBM JCL reference: parsing and continuation rules,
   symbolic substitution, procedure overrides, and a complete `COND` truth table.
2. **Differential tests** against MVS 3.8j (TK5 on Hercules): the jobs in `tools/mvs/cases`
   were run on TK5, and their normalized transcripts (job log messages, JCL listing, step and
   disposition messages, SYSOUT datasets) are committed as `*.expected`.
   `MvsDifferentialTest` runs each job with the JCOBOL runner and compares, so the check runs
   in every build without TK5. Jobs use utilities (`IEFBR14`, `IEBGENER`) so that they do not
   depend on the COBOL compilers. See [tools/mvs/README.md](../tools/mvs/README.md).
3. **Corpus tests**: public JCL collections are parsed and expanded without errors (no
   execution).

## Known differences from MVS

- Data is not EBCDIC, and variable records do not use the 4-byte RDW.
- Dataset allocation never fails for space, volume, or unit reasons; these parameters are
  ignored.
- Exclusive use of `OLD` datasets is not enforced, also between jobs running at the same time.
- `EXEC SQL` in batch steps uses the shared JDBC connection of the JVM (`SqlRuntime`); only CICS
  requests have their own connection.
- Abnormal ends of COBOL programs are reported as `U4038`; system completion codes such as
  `S0C7` are not reproduced.
- Message texts outside the table above are not modeled; `IEF237I`, `IEF373I`-`IEF376I`
  (unit allocation and times), `$HASP` details, and JES `SYSIN`/`SYSOUT` dataset lines are not
  written.
- `DISP=(NEW,CATLG)` for a dataset that already exists is a JCL error (`IEF253I`). MVS with
  several volumes may instead allocate it on another volume and report `NOT CATLGD 2`.
- `IEBGENER` supports only `SYSIN DD DUMMY`; control statements end with RC 12 and a JCOBOL
  message instead of the MVS `IEB` messages.
- A SYSOUT dataset written by a COBOL program through an `FD` holds the records as the
  program wrote them; only utilities write SYSOUT as text lines.
- Concatenated DD statements are copied into one work file before the step (streaming, so
  this costs disk space, not memory); output to a concatenation goes to that copy.
- Datasets are streamed by `IEBGENER`, `IDCAMS` (`REPRO`, `PRINT`), `SORT`, `SYSIN` for
  `ACCEPT`, external commands, and COBOL sequential files; the COBOL `SORT` and `MERGE`
  statements use work files beyond a memory limit (`jcobol.sort.memory`, `jcobol.sort.work`).
  In-stream data (`DD *`) is held in memory with the JCL.
- GDG bases have only `LIMIT`; `NOSCRATCH`, `EMPTY`, and model DSCBs are not modeled. (MVS 3.8j
  needs a model DSCB in `DCB=` to create a generation; the runner does not.)
- `SORT` follows DFSORT, not the OS/360 Sort/Merge of MVS 3.8j (which has no `INCLUDE`,
  `OUTREC`, `SUM`, or `COPY`, and writes `IER` messages). The differential tests compare only the
  sorted data.
- IDCAMS on MVS also lists the generated data and index component names (`IDC0512I`,
  `IDC0550I (D)`/`(I)`) and space allocation (`IDC0508I`, `IDC0509I`); the runner lists
  `NAME.DATA` and `NAME.INDEX` and no space messages.

## Phases

1. Parser, symbolic substitution, procedure expansion, `jcobol job expand`. *(Done.)*
2. Step execution with JCOBOL programs, `COND`, `DISP`, catalog, temporary datasets, GDG, job
   log, `IEFBR14`, `IEBGENER`. *(Done.)*
3. Differential test harness against MVS 3.8j. *(Done: `tools/mvs`, `MvsDifferentialTest`.)*
4. `IDCAMS` and `SORT` subsets. *(Done.)*
