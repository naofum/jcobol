/*
 * Copyright 2026 Naofumi Fukue
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.naofum.jcobol.jcl.exec;

import io.github.naofum.jcobol.jcl.JclException;
import io.github.naofum.jcobol.jcl.JclExpander;
import io.github.naofum.jcobol.jcl.JclReader;
import io.github.naofum.jcobol.jcl.ProcedureLibrary;
import io.github.naofum.jcobol.jcl.utility.Utilities;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JobRunnerTest {

    @TempDir
    private Path directory;

    private Path datasets;
    private final Map<String, StepProgram> programs = new HashMap<>();
    private final List<String> calls = new ArrayList<>();

    @BeforeEach
    void setUp() {
        datasets = directory.resolve("datasets");
        for (int code : new int[] {0, 4, 8, 12}) {
            programs.put("RC" + code, context -> {
                calls.add(context.stepName() + ":" + context.parm());
                return code;
            });
        }
        programs.put("FAIL", context -> {
            calls.add(context.stepName());
            throw new IllegalStateException("boom");
        });
        programs.put("ABEND", context -> {
            throw new StepAbendException("U0100", "user abend");
        });
    }

    private JobResult run(String... lines) throws IOException {
        return run(ProcedureLibrary.none(), lines);
    }

    private JobResult run(ProcedureLibrary library, String... lines) throws IOException {
        String text = String.join("\n", lines) + "\n";
        ProgramLauncher fake = (name, libraries) -> Optional.ofNullable(programs.get(name));
        JobRunner.Options options = new JobRunner.Options(
                datasets, directory.resolve("work"), List.of(), StandardCharsets.UTF_8,
                Clock.fixed(Instant.parse("2026-12-11T01:02:03Z"), ZoneOffset.UTC));
        return new JobRunner(options, List.of(fake, new Utilities()))
                .run(new JclExpander(library).expand(text, "JOB"));
    }

    private static List<String> systemMessages(JobResult result) throws IOException {
        return Files.readAllLines(result.directory().resolve("JESYSMSG"), StandardCharsets.UTF_8);
    }

    private static List<StepResult.Status> statuses(JobResult result) {
        return result.steps().stream().map(StepResult::status).toList();
    }

    @Test
    void evaluatesStepConditions() throws IOException {
        JobResult result = run(
                "//MYJOB JOB",
                "//S1 EXEC PGM=RC8",
                "//S2 EXEC PGM=RC0,COND=(4,LT)",
                "//S3 EXEC PGM=RC4,COND=(8,LT)",
                "//S4 EXEC PGM=RC0,COND=((8,EQ,S1),(0,NE,S3))",
                "//S5 EXEC PGM=RC0,COND=(4,EQ,S3)",
                "//S6 EXEC PGM=RC0,COND=ONLY");

        assertThat(statuses(result)).containsExactly(
                StepResult.Status.EXECUTED, StepResult.Status.BYPASSED, StepResult.Status.EXECUTED,
                StepResult.Status.BYPASSED, StepResult.Status.BYPASSED,
                StepResult.Status.NOT_EXECUTED);
        assertThat(result.maxReturnCode()).isEqualTo(8);
        assertThat(result.exitCode()).isEqualTo(8);
        assertThat(systemMessages(result)).containsExactly(
                "IEF236I ALLOC. FOR MYJOB S1",
                "IEF142I MYJOB S1 - STEP WAS EXECUTED - COND CODE 0008",
                "IEF202I MYJOB S2 - STEP WAS NOT RUN BECAUSE OF CONDITION CODES",
                "IEF272I MYJOB S2 - STEP WAS NOT EXECUTED.",
                "IEF236I ALLOC. FOR MYJOB S3",
                "IEF142I MYJOB S3 - STEP WAS EXECUTED - COND CODE 0004",
                "IEF202I MYJOB S4 - STEP WAS NOT RUN BECAUSE OF CONDITION CODES",
                "IEF272I MYJOB S4 - STEP WAS NOT EXECUTED.",
                "IEF202I MYJOB S5 - STEP WAS NOT RUN BECAUSE OF CONDITION CODES",
                "IEF272I MYJOB S5 - STEP WAS NOT EXECUTED.",
                "IEF202I MYJOB S6 - STEP WAS NOT RUN BECAUSE OF COND=ONLY",
                "IEF272I MYJOB S6 - STEP WAS NOT EXECUTED.");
    }

    @Test
    void handlesAbnormalEndsWithEvenAndOnly() throws IOException {
        JobResult result = run(
                "//MYJOB JOB",
                "//S1 EXEC PGM=FAIL",
                "//S2 EXEC PGM=RC0",
                "//S3 EXEC PGM=RC0,COND=EVEN",
                "//S4 EXEC PGM=RC4,COND=ONLY",
                "//S5 EXEC PGM=NOSUCH,COND=EVEN",
                "//S6 EXEC PGM=ABEND,COND=((0,NE,S4),ONLY)");

        assertThat(statuses(result)).containsExactly(
                StepResult.Status.ABENDED, StepResult.Status.NOT_EXECUTED, StepResult.Status.EXECUTED,
                StepResult.Status.EXECUTED, StepResult.Status.ABENDED, StepResult.Status.BYPASSED);
        assertThat(result.steps().get(0).abendCode()).isEqualTo("U4038");
        assertThat(result.steps().get(4).abendCode()).isEqualTo("S806");
        assertThat(result.exitCode()).isEqualTo(JobResult.FAILURE_EXIT_CODE);
        assertThat(systemMessages(result)).contains(
                "IEF472I MYJOB S1 - COMPLETION CODE - SYSTEM=000 USER=4038",
                "IEA703I 806- 4 MYJOB    S5       MODULE ACCESSED NOSUCH",
                "IEF472I MYJOB S5 - COMPLETION CODE - SYSTEM=806 USER=0000");
        assertThat(Files.readAllLines(result.directory().resolve("JESMSGLG"))).contains(
                " 1.02.03 JOB    1  IEF450I MYJOB S1 - ABEND S000 U4038 - TIME=01.02.03");
        assertThat(Files.readString(result.directory().resolve("S1.SYSOUT")))
                .contains("java.lang.IllegalStateException: boom");
    }

    @Test
    void endsJobOnJobCondition() throws IOException {
        JobResult result = run(
                "//MYJOB JOB COND=(8,LE)",
                "//S1 EXEC PGM=RC4",
                "//S2 EXEC PGM=RC8",
                "//S3 EXEC PGM=RC0,COND=EVEN");

        assertThat(statuses(result)).containsExactly(
                StepResult.Status.EXECUTED, StepResult.Status.EXECUTED,
                StepResult.Status.NOT_EXECUTED);
    }

    @Test
    void restartsAtStepAndSupportsScan() throws IOException {
        JobResult restarted = run(
                "//MYJOB JOB RESTART=S2",
                "//S1 EXEC PGM=RC8",
                "//S2 EXEC PGM=RC0,PARM='A,B'",
                "//S3 EXEC PGM=RC0,COND=(4,LT,S1)");

        assertThat(restarted.steps()).extracting(StepResult::stepName).containsExactly("S2", "S3");
        assertThat(statuses(restarted)).containsOnly(StepResult.Status.EXECUTED);
        assertThat(calls).containsExactly("S2:A,B", "S3:");

        calls.clear();
        JobResult scan = run("//MYJOB JOB TYPRUN=SCAN", "//S1 EXEC PGM=RC0");
        assertThat(scan.steps()).isEmpty();
        assertThat(calls).isEmpty();
        assertThat(scan.jobId()).isEqualTo("JOB00002");
        assertThat(Files.readAllLines(scan.directory().resolve("JESJCL")))
                .containsExactly(String.format("%-82sJOB%5d", "    1     //MYJOB JOB TYPRUN=SCAN", 2),
                        "    2     //S1 EXEC PGM=RC0");
    }

    @Test
    void rejectsInvalidConditionsBeforeTheJobStarts() {
        assertThatThrownBy(() -> run("//MYJOB JOB", "//S1 EXEC PGM=RC0,COND=(4,LT,NOSTEP)"))
                .isInstanceOf(JclException.class)
                .hasMessageContaining("not an earlier step");
        assertThatThrownBy(() -> run("//MYJOB JOB", "//S1 EXEC PGM=RC0,COND=(4,XX)"))
                .isInstanceOf(JclException.class)
                .hasMessageContaining("Invalid COND operator");
        assertThatThrownBy(() -> run("//MYJOB JOB RESTART=S9", "//S1 EXEC PGM=RC0"))
                .isInstanceOf(JclException.class)
                .hasMessageContaining("RESTART step S9");
    }

    @Test
    void appliesDispositions() throws IOException {
        JobResult created = run(
                "//MYJOB JOB",
                "//S1 EXEC PGM=IEFBR14",
                "//NEW DD DSN=MY.DATA,DISP=(NEW,CATLG),SPACE=(TRK,1)",
                "//LIB DD DSN=MY.PDS,DISP=(NEW,CATLG),SPACE=(TRK,(1,1,5))",
                "//WORK DD DSN=MY.WORK,DISP=NEW");

        assertThat(datasets.resolve("MY.DATA")).isRegularFile();
        assertThat(datasets.resolve("MY.PDS")).isDirectory();
        assertThat(datasets.resolve("MY.WORK")).doesNotExist();
        assertThat(systemMessages(created)).contains(
                "IEF285I   MY.DATA                                      CATALOGED",
                "IEF285I   MY.PDS                                       CATALOGED",
                "IEF285I   MY.WORK                                      DELETED");

        JobResult duplicate = run(
                "//MYJOB JOB",
                "//S1 EXEC PGM=IEFBR14",
                "//NEW DD DSN=MY.DATA,DISP=(NEW,CATLG)",
                "//S2 EXEC PGM=RC0,COND=EVEN");
        assertThat(duplicate.jclError()).isTrue();
        assertThat(statuses(duplicate)).containsExactly(
                StepResult.Status.JCL_ERROR, StepResult.Status.JCL_ERROR);
        assertThat(systemMessages(duplicate)).contains(
                "IEF253I MYJOB S1 NEW - DUPLICATE NAME ON DIRECT ACCESS VOLUME");

        JobResult missing = run(
                "//MYJOB JOB",
                "//S1 EXEC PGM=IEFBR14",
                "//NEW DD DSN=MY.NEW,DISP=(NEW,CATLG)",
                "//OLD DD DSN=MY.MISSING,DISP=SHR");
        assertThat(missing.jclError()).isTrue();
        assertThat(datasets.resolve("MY.NEW")).doesNotExist();
        assertThat(systemMessages(missing)).contains("IEF212I MYJOB S1 OLD - DATA SET NOT FOUND");

        run("//MYJOB JOB", "//S1 EXEC PGM=IEFBR14", "//OLD DD DSN=MY.DATA,DISP=(OLD,DELETE)");
        assertThat(datasets.resolve("MY.DATA")).doesNotExist();
    }

    @Test
    void usesAbnormalDispositionAfterAbend() throws IOException {
        run("//MYJOB JOB",
                "//S1 EXEC PGM=FAIL",
                "//OUT DD DSN=MY.OUT,DISP=(NEW,CATLG,DELETE)",
                "//KEEP DD DSN=MY.KEEP,DISP=(NEW,CATLG)");

        assertThat(datasets.resolve("MY.OUT")).doesNotExist();
        assertThat(datasets.resolve("MY.KEEP")).isRegularFile();
    }

    @Test
    void passesTemporaryDatasetsAndCopiesWithIebgener() throws IOException {
        JobResult result = run(
                "//MYJOB JOB",
                "//S1 EXEC PGM=IEBGENER",
                "//SYSPRINT DD SYSOUT=*",
                "//SYSIN DD DUMMY",
                "//SYSUT1 DD *",
                "LINE ONE",
                "LINE TWO",
                "/*",
                "//SYSUT2 DD DSN=&&COPY,DISP=(NEW,PASS)",
                "//S2 EXEC PGM=IEBGENER",
                "//SYSPRINT DD SYSOUT=*",
                "//SYSIN DD DUMMY",
                "//SYSUT1 DD DSN=*.S1.SYSUT2,DISP=(OLD,PASS)",
                "//SYSUT2 DD SYSOUT=*",
                "//S3 EXEC PGM=IEBGENER",
                "//SYSIN DD DUMMY",
                "//SYSUT1 DD DSN=&&COPY,DISP=(OLD,DELETE)",
                "//SYSUT2 DD DSN=MY.COPY,DISP=(NEW,CATLG),DCB=(RECFM=FB,LRECL=10)");

        assertThat(result.maxReturnCode()).isZero();
        assertThat(Files.readAllLines(result.directory().resolve("S2.SYSUT2")))
                .containsExactly("LINE ONE", "LINE TWO");
        assertThat(Files.readAllLines(result.directory().resolve("S1.SYSPRINT")))
                .containsExactly(String.format("%-98sPAGE 0001", "DATA SET UTILITY - GENERATE"), "", "",
                        "IEB352I WARNING : OUTPUT RECFM/LRECL/BLKSIZE COPIED FROM INPUT", "",
                        "PROCESSING ENDED AT EOD");
        assertThat(Files.readString(datasets.resolve("MY.COPY"))).isEqualTo("LINE ONE  LINE TWO  ");
        assertThat(systemMessages(result)).contains(
                "IEF285I   SYS26345.T010203.RA000.MYJOB.COPY            PASSED",
                "IEF285I   SYS26345.T010203.RA000.MYJOB.COPY            DELETED");
        assertThat(result.directory().resolve("temp")).doesNotExist();
    }

    @Test
    void appendsWithModAndConcatenatesInput() throws IOException {
        Files.createDirectories(datasets);
        Files.writeString(datasets.resolve("MY.LOG"), "OLD\n");

        run("//MYJOB JOB",
                "//S1 EXEC PGM=IEBGENER",
                "//SYSIN DD DUMMY",
                "//SYSUT1 DD *",
                "A",
                "//    DD *",
                "B",
                "/*",
                "//SYSUT2 DD DSN=MY.LOG,DISP=MOD,RECFM=U");

        assertThat(Files.readAllLines(datasets.resolve("MY.LOG"))).containsExactly(
                "OLD", "A" + " ".repeat(79), "B" + " ".repeat(79));
    }

    @Test
    void createsAndRollsOffGenerations() throws IOException {
        Files.createDirectories(datasets);
        Files.writeString(datasets.resolve("MY.GDG.gdg"), "LIMIT=2\n");
        for (String text : List.of("FIRST", "SECOND", "THIRD")) {
            run("//MYJOB JOB",
                    "//S1 EXEC PGM=IEBGENER",
                    "//SYSIN DD DUMMY",
                    "//SYSUT1 DD *",
                    text,
                    "/*",
                    "//SYSUT2 DD DSN=MY.GDG(+1),DISP=(NEW,CATLG),RECFM=U");
        }

        assertThat(datasets.resolve("MY.GDG.G0001V00")).doesNotExist();
        assertThat(Files.readString(datasets.resolve("MY.GDG.G0003V00")).trim()).isEqualTo("THIRD");

        JobResult result = run(
                "//MYJOB JOB",
                "//S1 EXEC PGM=IEBGENER",
                "//SYSIN DD DUMMY",
                "//SYSUT1 DD DSN=MY.GDG(-1),DISP=SHR",
                "//SYSUT2 DD DSN=MY.GDG(+1),DISP=(NEW,CATLG)",
                "//S2 EXEC PGM=IEBGENER",
                "//SYSIN DD DUMMY",
                "//SYSUT1 DD DSN=MY.GDG(+1),DISP=SHR",
                "//SYSUT2 DD SYSOUT=*",
                "//S3 EXEC PGM=IEBGENER",
                "//SYSIN DD DUMMY",
                "//SYSUT1 DD DSN=MY.GDG,DISP=SHR",
                "//SYSUT2 DD SYSOUT=*");

        assertThat(Files.readAllLines(result.directory().resolve("S2.SYSUT2"))).containsExactly("SECOND");
        assertThat(Files.readAllLines(result.directory().resolve("S3.SYSUT2")))
                .containsExactly("SECOND", "THIRD");
        assertThat(systemMessages(result)).contains(
                "IEF285I   MY.GDG.G0004V00                              CATALOGED",
                "IEF285I   MY.GDG.G0002V00                              DELETED");
    }

    @Test
    void acceptsPrinterParametersAndPassesThemToPrograms() throws IOException {
        Map<String, AllocatedDd> seen = new HashMap<>();
        programs.put("SHOWDD", context -> {
            seen.putAll(context.dds());
            return 0;
        });

        JobResult result = run(
                "//MYJOB JOB",
                "//S1 EXEC PGM=SHOWDD",
                "//SYSPRINT DD SYSOUT=(A,,STD1),FCB=STD3,FORMS=GREEN,COPIES=2,",
                "//            DEST=LOCAL,UCS=PN,CHARS=GT15",
                "//IN DD DUMMY",
                "//   DD DUMMY,LRECL=80");

        assertThat(result.steps()).extracting(StepResult::status).containsExactly(StepResult.Status.EXECUTED);
        AllocatedDd sysprint = seen.get("SYSPRINT");
        assertThat(sysprint.kind()).isEqualTo(AllocatedDd.Kind.SYSOUT);
        assertThat(sysprint.sysoutClass()).hasValue("A");
        assertThat(sysprint.parameter("FCB")).hasValue("STD3");
        assertThat(sysprint.parameter("FORMS")).hasValue("GREEN");
        assertThat(sysprint.parameter("COPIES")).hasValue("2");
        assertThat(sysprint.parameter("DEST")).hasValue("LOCAL");
        assertThat(sysprint.parameter("CHARS")).hasValue("GT15");
        assertThat(sysprint.parameter("NOSUCH")).isEmpty();
        assertThat(seen.get("IN").sysoutClass()).isEmpty();
        assertThat(seen.get("IN").parameters().positional()).containsExactly("DUMMY");
    }

    @Test
    void labelsProcedureStepsAndPassesDdsToPrograms() throws IOException {
        Map<String, List<String>> seen = new HashMap<>();
        programs.put("SHOW", context -> {
            seen.put(context.stepName(), List.copyOf(context.dds().keySet()));
            return 0;
        });
        ProcedureLibrary library = name -> Optional.of(JclReader.forProcedure().read(
                "//P PROC\n//S1 EXEC PGM=SHOW\n//IN DD DUMMY\n", name));

        JobResult result = run(library, "//MYJOB JOB", "//RUN EXEC P", "//S1.OUT DD SYSOUT=*");

        assertThat(seen).containsEntry("RUN.S1", List.of("IN", "OUT"));
        assertThat(systemMessages(result)).contains(
                "IEF236I ALLOC. FOR MYJOB S1 RUN",
                "IEF142I MYJOB S1 RUN - STEP WAS EXECUTED - COND CODE 0000");
    }
}
