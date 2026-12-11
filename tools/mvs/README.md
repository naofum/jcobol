# Differential tests against MVS 3.8j

The jobs in [`cases`](cases) run on both MVS 3.8j (TK5 on Hercules) and the JCOBOL JCL runner.
Each `NAME.jcl` has a committed `NAME.expected`: the normalized transcript of the job as MVS
printed it. `MvsDifferentialTest` (in `jcobol-jcl`) runs every job locally and compares its
transcript with the expected one, so the comparison runs in every build without TK5.

A transcript keeps what the runner models and drops what depends on the system:

| Section | Kept |
|---|---|
| `JESMSGLG` | `IEF4nnI` and `IEA703I` messages, without times |
| `JESJCL` | The numbered JCL listing, without the job number |
| `JESYSMSG` | `IEF653I` statement messages; `IEF236I`, `IEF142I`, `IEF202I`, `IEF272I`, `IEF285I`, `IEF212I`, `IEF253I`, `IEF472I`, `IEA703I` |
| `SYSOUT n` | Each SYSOUT dataset in allocation order, without trailing blanks |

Temporary dataset names become `&&NAME`. Catalog volume (`SYS1.UCAT.*`), JES dataset, and
system temporary (`R0000001`) disposition lines are dropped. In IDCAMS listings, page headers,
blank lines, space allocation and generated component names (`IDC0508I`, `IDC0509I`,
`IDC0512I`, `IDC0550I (D)`/`(I)`), and hexadecimal keys (EBCDIC on MVS) are dropped or masked.
See `Transcript.java`.

## Writing a case

- Use the job card of the existing cases: `CLASS=A,MSGCLASS=A,MSGLEVEL=(1,1)` and
  `USER=HERC01,PASSWORD=CUL8TR` (the TK5 default user).
- Use datasets under `HERC01.JCOBOL.` and make the job self-contained: delete them first with
  `DISP=(MOD,DELETE)` and at the end, so that the job can run again.
- Use only `IEFBR14`, `IEBGENER` (with `SYSIN DD DUMMY`), `IDCAMS`, and `SORT`, so that the job
  does not need a COBOL compiler. For `SORT`, add `//SORTLIB DD DSN=SYS1.SORTLIB,DISP=SHR` and
  `//SYSOUT DD DUMMY` (MVS 3.8j writes `IER` messages, the runner `ICE` messages), and give
  `SORTOUT` a `DCB`. The test creates the system libraries `SYS1.SORTLIB` and `SYS1.MACLIB`
  locally.
- Avoid what the runner does differently on purpose; see "Known differences from MVS" in
  [docs/jcl.md](../../docs/jcl.md).

## Recording with TK5

1. Download MVS-TK5 from <https://www.prince-webdesign.nl/tk5> and unzip it (about 450 MB).
2. Start it in the TK5 directory. On Windows, start Hercules in the background:

   ```powershell
   $env:HERCULES_RC = 'scripts\ipl.rc'; $env:TK5CRLF = 'CRLF'
   Start-Process hercules\windows\64\hercules.exe -ArgumentList '-d','-f','conf\tk5.cnf' -WindowStyle Hidden
   ```

   On Linux, run `./mvs`. Wait until the IPL finishes (about a minute).
3. Record the transcripts. Jobs go to the ASCII card reader on port 3505; output is read from
   the class A printer file `prt/prt00e.txt`:

   ```text
   gradlew :jcobol-jcl:recordMvs -Ptk5Dir=PATH/TO/mvs-tk5
   ```

   This rewrites every `NAME.expected` and writes the raw printout to `NAME.mvs.txt` (ignored
   by git). Review the changes to `*.expected` before committing them.
4. Run `gradlew :jcobol-jcl:test`. The local transcripts are written to
   `jcobol-jcl/build/mvs/NAME.actual` for comparison with `git diff --no-index`.
5. Shut TK5 down from the Hercules console (`/s shutdown`, then `quit`), or stop the process.
