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
package com.github.naofum.jcobol.jcl;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JclExpanderTest {

    private static String jcl(String... lines) {
        return String.join("\n", lines) + "\n";
    }

    private static ProcedureLibrary library(Map<String, String> members) {
        return name -> Optional.ofNullable(members.get(name))
                .map(text -> JclReader.forProcedure().read(text, name));
    }

    private static JclJob expand(ProcedureLibrary library, String... lines) {
        return new JclExpander(library).expand(jcl(lines), "JOB");
    }

    @Test
    void expandsProgramStepsWithConcatenationAndJobLib() {
        JclJob job = expand(ProcedureLibrary.none(),
                "//MYJOB    JOB (ACCT),'ME'",
                "//JOBLIB   DD DSN=MY.LOAD,DISP=SHR",
                "//         DD DSN=MY.LOAD2,DISP=SHR",
                "//* comment",
                "//STEP1    EXEC PGM=PROG1,PARM='A,B'",
                "//IN       DD DSN=A.ONE,DISP=SHR",
                "//         DD DSN=A.TWO,DISP=SHR",
                "//SYSIN    DD *",
                "DATA",
                "/*",
                "//STEP2    EXEC PGM=IEFBR14,COND=(4,LT)");

        assertThat(job.name()).isEqualTo("MYJOB");
        assertThat(job.jobLib().parts()).hasSize(2);
        assertThat(job.steps()).hasSize(2);
        JclStep step1 = job.steps().get(0);
        assertThat(step1.program()).isEqualTo("PROG1");
        assertThat(step1.dd("IN").orElseThrow().parts())
                .extracting(part -> part.parameters().value("DSN").orElseThrow())
                .containsExactly("A.ONE", "A.TWO");
        assertThat(step1.dd("SYSIN").orElseThrow().data()).containsExactly("DATA");
        assertThat(job.steps().get(1).parameters().value("COND")).hasValue("(4,LT)");
        assertThat(job.listing()).containsExactly(
                "    1     //MYJOB    JOB (ACCT),'ME'",
                "    2     //JOBLIB   DD DSN=MY.LOAD,DISP=SHR",
                "    3     //         DD DSN=MY.LOAD2,DISP=SHR",
                "          *** comment",
                "    4     //STEP1    EXEC PGM=PROG1,PARM='A,B'",
                "    5     //IN       DD DSN=A.ONE,DISP=SHR",
                "    6     //         DD DSN=A.TWO,DISP=SHR",
                "    7     //SYSIN    DD *",
                "    8     //STEP2    EXEC PGM=IEFBR14,COND=(4,LT)");
    }

    @Test
    void expandsInStreamProcedureWithSymbolicParameters() {
        JclJob job = expand(ProcedureLibrary.none(),
                "//MYJOB    JOB",
                "//COPY     PROC HLQ=TEST,OUT=OUTPUT",
                "//GEN      EXEC PGM=IEBGENER",
                "//SYSUT1   DD DSN=&HLQ..INPUT,DISP=SHR",
                "//SYSUT2   DD DSN=&HLQ..&OUT,DISP=(NEW,CATLG)",
                "//SYSIN    DD DUMMY",
                "//         PEND",
                "//RUN      EXEC COPY,HLQ=PROD");

        JclStep step = job.steps().get(0);
        assertThat(step.name()).isEqualTo("RUN");
        assertThat(step.procStepName()).isEqualTo("GEN");
        assertThat(step.procName()).isEqualTo("COPY");
        assertThat(step.displayName()).isEqualTo("RUN.GEN");
        assertThat(step.dd("SYSUT1").orElseThrow().parameters().value("DSN"))
                .hasValue("PROD.INPUT");
        assertThat(step.dd("SYSUT2").orElseThrow().parameters().value("DSN"))
                .hasValue("PROD.OUTPUT");
        assertThat(job.listing()).containsExactly(
                "    1     //MYJOB    JOB",
                "          //COPY     PROC HLQ=TEST,OUT=OUTPUT",
                "          //GEN      EXEC PGM=IEBGENER",
                "          //SYSUT1   DD DSN=&HLQ..INPUT,DISP=SHR",
                "          //SYSUT2   DD DSN=&HLQ..&OUT,DISP=(NEW,CATLG)",
                "          //SYSIN    DD DUMMY",
                "          //         PEND",
                "    2     //RUN      EXEC COPY,HLQ=PROD",
                "    3     ++COPY     PROC HLQ=TEST,OUT=OUTPUT",
                "    4     ++GEN      EXEC PGM=IEBGENER",
                "    5     ++SYSUT1   DD DSN=&HLQ..INPUT,DISP=SHR",
                "    6     ++SYSUT2   DD DSN=&HLQ..&OUT,DISP=(NEW,CATLG)",
                "    7     ++SYSIN    DD DUMMY");
        assertThat(job.messages()).containsExactly(
                "    5     IEF653I SUBSTITUTION JCL - DSN=PROD.INPUT,DISP=SHR",
                "    6     IEF653I SUBSTITUTION JCL - DSN=PROD.OUTPUT,DISP=(NEW,CATLG)");
    }

    @Test
    void appliesExecAndDdOverridesToCatalogedProcedure() {
        ProcedureLibrary library = library(Map.of("TWOSTEP", jcl(
                "//TWOSTEP  PROC",
                "//S1       EXEC PGM=PROG1,PARM=ONE",
                "//IN       DD DSN=A.IN,DISP=SHR",
                "//OUT      DD DSN=A.OUT,DISP=(NEW,CATLG),UNIT=SYSDA",
                "//S2       EXEC PGM=PROG2,PARM=TWO",
                "//REPORT   DD SYSOUT=A")));

        JclJob job = expand(library,
                "//MYJOB    JOB",
                "//RUN      EXEC TWOSTEP,PARM=NEW,COND=(8,LT),PARM.S2='X,Y'",
                "//S1.OUT   DD DSN=B.OUT,UNIT=",
                "//S1.EXTRA DD DUMMY",
                "//S2.REPORT DD *",
                "LINE",
                "/*");

        JclStep s1 = job.steps().get(0);
        JclStep s2 = job.steps().get(1);
        assertThat(s1.parameters().value("PARM")).hasValue("NEW");
        assertThat(s2.parameters().value("PARM")).hasValue("'X,Y'");
        assertThat(s1.parameters().value("COND")).hasValue("(8,LT)");
        assertThat(s2.parameters().value("COND")).hasValue("(8,LT)");
        assertThat(s1.dd("OUT").orElseThrow().parameters().toText())
                .isEqualTo("DISP=(NEW,CATLG),DSN=B.OUT");
        assertThat(s1.dds()).extracting(JclDd::name).containsExactly("IN", "OUT", "EXTRA");
        JclDd report = s2.dd("REPORT").orElseThrow();
        assertThat(report.parameters().toText()).isEqualTo("*");
        assertThat(report.data()).containsExactly("LINE");
        assertThat(job.listing()).containsExactly(
                "    1     //MYJOB    JOB",
                "    2     //RUN      EXEC TWOSTEP,PARM=NEW,COND=(8,LT),PARM.S2='X,Y'",
                "    3     XXTWOSTEP  PROC",
                "    4     XXS1       EXEC PGM=PROG1,PARM=ONE",
                "    5     XXIN       DD DSN=A.IN,DISP=SHR",
                "    6     //S1.OUT   DD DSN=B.OUT,UNIT=",
                "          X/OUT      DD DSN=A.OUT,DISP=(NEW,CATLG),UNIT=SYSDA",
                "    7     //S1.EXTRA DD DUMMY",
                "    8     XXS2       EXEC PGM=PROG2,PARM=TWO",
                "    9     //S2.REPORT DD *",
                "          X/REPORT   DD SYSOUT=A");
    }

    @Test
    void appliesUnqualifiedDdOverrideToFirstStepAndConcatenationsByPosition() {
        ProcedureLibrary library = library(Map.of("P", jcl(
                "//S1       EXEC PGM=PROG1",
                "//IN       DD DSN=A.ONE,DISP=SHR",
                "//         DD DSN=A.TWO,DISP=SHR",
                "//S2       EXEC PGM=PROG2",
                "//IN       DD DSN=B.ONE,DISP=SHR")));

        JclJob job = expand(library,
                "//MYJOB    JOB",
                "//RUN      EXEC P",
                "//IN       DD",
                "//         DD DSN=A.NEW",
                "//         DD DSN=A.THREE,DISP=SHR");

        assertThat(job.steps().get(0).dd("IN").orElseThrow().parts())
                .extracting(part -> part.parameters().toText())
                .containsExactly("DSN=A.ONE,DISP=SHR", "DISP=SHR,DSN=A.NEW",
                        "DSN=A.THREE,DISP=SHR");
        assertThat(job.steps().get(1).dd("IN").orElseThrow().parameters().value("DSN"))
                .hasValue("B.ONE");
    }

    @Test
    void readsProceduresFromLibraryDirectories(@TempDir Path directory) throws Exception {
        Files.writeString(directory.resolve("MYPROC.jcl"),
                jcl("//MYPROC PROC", "//S1 EXEC PGM=X"), StandardCharsets.UTF_8);

        JclJob job = expand(ProcedureLibrary.directories(List.of(directory)),
                "//MYJOB JOB",
                "//RUN EXEC PROC=MYPROC");

        assertThat(job.steps()).extracting(JclStep::program).containsExactly("X");
    }

    @Test
    void stripsEnclosingApostrophesFromSymbolicValues() {
        ProcedureLibrary library = library(Map.of("P", jcl(
                "//P PROC",
                "//S1 EXEC PGM=X,PARM='&LIB'",
                "//IN DD DSN=&LIB..DATA,DISP=SHR")));

        JclJob job = expand(library, "//MYJOB JOB", "//RUN EXEC P,LIB='MY.HLQ'");

        assertThat(job.steps().get(0).dd("IN").orElseThrow().parameters().value("DSN"))
                .hasValue("MY.HLQ.DATA");
        assertThat(job.steps().get(0).parameters().value("PARM")).hasValue("'MY.HLQ'");
    }

    @Test
    void treatsUnassignedSymbolInDsnAsTemporaryDataset() {
        ProcedureLibrary library = library(Map.of("P", jcl(
                "//S1 EXEC PGM=X",
                "//WORK DD DSN=&TEMP,DISP=(NEW,PASS)")));

        JclJob job = expand(library, "//MYJOB JOB", "//RUN EXEC P");

        assertThat(job.steps().get(0).dd("WORK").orElseThrow().parameters().value("DSN"))
                .hasValue("&TEMP");
    }

    @Test
    void rejectsSymbolWithoutValueOutsideDsn() {
        ProcedureLibrary library = library(Map.of("P", jcl("//S1 EXEC PGM=X,PARM=&OPT")));

        assertThatThrownBy(() -> expand(library, "//MYJOB JOB", "//RUN EXEC P"))
                .isInstanceOf(JclException.class)
                .hasMessageContaining("&OPT has no value");
    }

    @Test
    void rejectsSymbolNotDefinedInProcedure() {
        ProcedureLibrary library = library(Map.of("P", jcl("//S1 EXEC PGM=X")));

        assertThatThrownBy(() -> expand(library, "//MYJOB JOB", "//RUN EXEC P,UNKNOWN=1"))
                .isInstanceOf(JclException.class)
                .hasMessageContaining("UNKNOWN is not defined in procedure P");
    }

    @Test
    void rejectsOverridesOutOfOrder() {
        ProcedureLibrary library = library(Map.of("P", jcl(
                "//S1 EXEC PGM=X",
                "//A DD DUMMY",
                "//B DD DUMMY",
                "//S2 EXEC PGM=Y",
                "//C DD DUMMY")));

        assertThatThrownBy(() -> expand(library,
                "//MYJOB JOB", "//RUN EXEC P", "//S2.C DD DUMMY", "//S1.A DD DUMMY"))
                .isInstanceOf(JclException.class)
                .hasMessageContaining("order of the procedure steps");
        assertThatThrownBy(() -> expand(library,
                "//MYJOB JOB", "//RUN EXEC P", "//S1.B DD DUMMY", "//S1.A DD DUMMY"))
                .isInstanceOf(JclException.class)
                .hasMessageContaining("order of the DD statements");
    }

    @Test
    void rejectsNestedAndMissingProcedures() {
        ProcedureLibrary library = library(Map.of(
                "OUTER", jcl("//S1 EXEC INNER"),
                "INNER", jcl("//S1 EXEC PGM=X")));

        assertThatThrownBy(() -> expand(library, "//MYJOB JOB", "//RUN EXEC OUTER"))
                .isInstanceOf(JclException.class)
                .hasMessageContaining("nested procedures are not supported");
        assertThatThrownBy(() -> expand(library, "//MYJOB JOB", "//RUN EXEC NOSUCH"))
                .isInstanceOf(JclException.class)
                .hasMessageContaining("Procedure NOSUCH was not found");
        assertThatThrownBy(() -> expand(library, "//MYJOB JOB", "//RUN EXEC OUTER,PARM.ZZ=1"))
                .isInstanceOf(JclException.class);
    }

    @Test
    void rejectsJobsWithoutJobStatementOrSteps() {
        assertThatThrownBy(() -> expand(ProcedureLibrary.none(), "//S1 EXEC PGM=X"))
                .isInstanceOf(JclException.class)
                .hasMessageContaining("must start with a JOB statement");
        assertThatThrownBy(() -> expand(ProcedureLibrary.none(), "//MYJOB JOB"))
                .isInstanceOf(JclException.class)
                .hasMessageContaining("no steps");
        assertThatThrownBy(() -> expand(ProcedureLibrary.none(),
                "//MYJOB JOB", "//S1 EXEC PGM=X", "//S1.DD1 DD DUMMY"))
                .isInstanceOf(JclException.class)
                .hasMessageContaining("only valid after a procedure call");
    }

    @Test
    void reportsSourceAndLineOfErrors() {
        assertThatThrownBy(() -> expand(ProcedureLibrary.none(),
                "//MYJOB JOB", "//S1 EXEC PGM=X", "//DD1 DD DSN=A.B,"))
                .isInstanceOf(JclException.class)
                .satisfies(error -> {
                    JclException exception = (JclException) error;
                    assertThat(exception.source()).isEqualTo("JOB");
                    assertThat(exception.line()).isEqualTo(3);
                });
    }
}
