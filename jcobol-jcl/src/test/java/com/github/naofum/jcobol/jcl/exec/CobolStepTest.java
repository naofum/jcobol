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
package com.github.naofum.jcobol.jcl.exec;

import com.github.naofum.jcobol.compiler.CompilationResult;
import com.github.naofum.jcobol.compiler.JcobolCompiler;
import com.github.naofum.jcobol.jcl.JclExpander;
import com.github.naofum.jcobol.jcl.ProcedureLibrary;
import com.github.naofum.jcobol.jcl.utility.Utilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class CobolStepTest {

    private static final String PROGRAM = String.join("\n",
            "       IDENTIFICATION DIVISION.",
            "       PROGRAM-ID. JCLTEST.",
            "       ENVIRONMENT DIVISION.",
            "       INPUT-OUTPUT SECTION.",
            "       FILE-CONTROL.",
            "           SELECT IN-FILE ASSIGN TO UT-S-INFILE.",
            "           SELECT OUT-FILE ASSIGN TO OUTFILE.",
            "       DATA DIVISION.",
            "       FILE SECTION.",
            "       FD  IN-FILE.",
            "       01  IN-REC             PIC X(80).",
            "       FD  OUT-FILE.",
            "       01  OUT-REC            PIC X(20).",
            "       WORKING-STORAGE SECTION.",
            "       01  WS-EOF             PIC X VALUE 'N'.",
            "       01  WS-COUNT           PIC 9(4) VALUE 0.",
            "       01  WS-CARD            PIC X(80).",
            "       LINKAGE SECTION.",
            "       01  PARM-AREA.",
            "           05  PARM-LEN       PIC S9(4) COMP.",
            "           05  PARM-TEXT      PIC X(100).",
            "       PROCEDURE DIVISION USING PARM-AREA.",
            "           ACCEPT WS-CARD.",
            "           DISPLAY 'CARD=' WS-CARD(1:5).",
            "           DISPLAY 'PARM=' PARM-TEXT(1:PARM-LEN).",
            "           OPEN INPUT IN-FILE OUTPUT OUT-FILE.",
            "           PERFORM UNTIL WS-EOF = 'Y'",
            "               READ IN-FILE",
            "                   AT END MOVE 'Y' TO WS-EOF",
            "                   NOT AT END",
            "                       ADD 1 TO WS-COUNT",
            "                       MOVE IN-REC(1:20) TO OUT-REC",
            "                       WRITE OUT-REC",
            "               END-READ",
            "           END-PERFORM.",
            "           CLOSE IN-FILE OUT-FILE.",
            "           DISPLAY 'COUNT=' WS-COUNT.",
            "           MOVE 4 TO RETURN-CODE.",
            "           GOBACK.",
            "");

    @TempDir
    private Path directory;

    @Test
    void runsCompiledCobolProgram() throws Exception {
        Path source = directory.resolve("JCLTEST.cbl");
        Files.writeString(source, PROGRAM, StandardCharsets.UTF_8);
        CompilationResult compiled = new JcobolCompiler().compile(source, directory.resolve("classes"));
        Path datasets = directory.resolve("datasets");
        String jcl = String.join("\n",
                "//MYJOB    JOB",
                "//STEP1    EXEC PGM=JCLTEST,PARM='HELLO, JCL'",
                "//INFILE   DD *",
                "AAAA",
                "BBBB",
                "/*",
                "//OUTFILE  DD DSN=MY.OUT,DISP=(NEW,CATLG),DCB=(RECFM=FB,LRECL=20)",
                "//SYSOUT   DD SYSOUT=*",
                "//SYSIN    DD *",
                "CARD1",
                "/*",
                "//STEP2    EXEC PGM=IEBGENER,COND=(4,LT)",
                "//SYSIN    DD DUMMY",
                "//SYSUT1   DD DSN=MY.OUT,DISP=SHR",
                "//SYSUT2   DD SYSOUT=*",
                "");

        JobResult result = new JobRunner(
                JobRunner.Options.of(datasets, directory.resolve("work"), List.of(compiled.classesDir())),
                List.of(new CobolProgramLauncher(), new Utilities()))
                .run(new JclExpander(ProcedureLibrary.none()).expand(jcl, "JOB"));

        assertThat(result.steps()).extracting(StepResult::returnCode).containsExactly(4, 0);
        assertThat(Files.readAllLines(result.directory().resolve("STEP1.SYSOUT")))
                .containsExactly("CARD=CARD1", "PARM=HELLO, JCL", "COUNT=0002");
        assertThat(Files.readAllBytes(datasets.resolve("MY.OUT"))).hasSize(40);
        assertThat(Files.readAllLines(result.directory().resolve("STEP2.SYSUT2")))
                .containsExactly("AAAA", "BBBB");
    }

    @Test
    void runsJobsConcurrentlyInOneJvm() throws Exception {
        Path source = directory.resolve("JCLTEST.cbl");
        Files.writeString(source, PROGRAM, StandardCharsets.UTF_8);
        CompilationResult compiled = new JcobolCompiler().compile(source, directory.resolve("classes"));
        Path datasets = directory.resolve("datasets");
        JobRunner runner = new JobRunner(
                JobRunner.Options.of(datasets, directory.resolve("work"), List.of(compiled.classesDir())),
                List.of(new CobolProgramLauncher(), new Utilities()));
        int jobs = 6;
        ExecutorService executor = Executors.newFixedThreadPool(jobs);
        try {
            List<Future<JobResult>> results = new ArrayList<>();
            for (int number = 0; number < jobs; number++) {
                int records = number + 1;
                String jcl = String.join("\n",
                        "//JOB" + number + "     JOB",
                        "//STEP1    EXEC PGM=JCLTEST,PARM='JOB " + number + "'",
                        "//INFILE   DD *",
                        String.join("\n", java.util.Collections.nCopies(records, "J" + number)),
                        "/*",
                        "//OUTFILE  DD DSN=MY.OUT" + number + ",DISP=(NEW,CATLG),DCB=(RECFM=FB,LRECL=20)",
                        "//SYSOUT   DD SYSOUT=*",
                        "//SYSIN    DD *",
                        "CARD" + number,
                        "/*",
                        "");
                results.add(executor.submit(() ->
                        runner.run(new JclExpander(ProcedureLibrary.none()).expand(jcl, "JOB"))));
            }
            Set<String> ids = new HashSet<>();
            for (int number = 0; number < jobs; number++) {
                JobResult result = results.get(number).get(2, TimeUnit.MINUTES);
                ids.add(result.jobId());
                assertThat(result.steps()).extracting(StepResult::returnCode).containsExactly(4);
                assertThat(Files.readAllLines(result.directory().resolve("STEP1.SYSOUT"))).containsExactly(
                        "CARD=CARD" + number, "PARM=JOB " + number, String.format("COUNT=%04d", number + 1));
                assertThat(Files.size(datasets.resolve("MY.OUT" + number))).isEqualTo(20L * (number + 1));
            }
            assertThat(ids).hasSize(jobs);
        } finally {
            executor.shutdownNow();
        }
    }
}
