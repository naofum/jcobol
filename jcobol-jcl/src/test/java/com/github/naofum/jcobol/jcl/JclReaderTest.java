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

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JclReaderTest {

    private static List<JclStatement> read(String... lines) {
        return JclReader.forJob().read(String.join("\n", lines) + "\n", "TEST");
    }

    @Test
    void readsStatementsCommentsAndJes2Statements() {
        List<JclStatement> statements = read(
                "//MYJOB    JOB (ACCT),'PROGRAMMER',CLASS=A",
                "/*JOBPARM LINES=10",
                "//* a comment",
                "//STEP1    EXEC PGM=IEFBR14",
                "//DD1      DD   DSN=A.B.C,DISP=SHR");

        assertThat(statements).extracting(JclStatement::kind).containsExactly(
                JclStatement.Kind.JOB, JclStatement.Kind.JES2, JclStatement.Kind.COMMENT,
                JclStatement.Kind.EXEC, JclStatement.Kind.DD);
        assertThat(statements.get(0).name()).isEqualTo("MYJOB");
        assertThat(statements.get(0).operands().positional())
                .containsExactly("(ACCT)", "'PROGRAMMER'");
        assertThat(statements.get(0).operands().value("CLASS")).hasValue("A");
        assertThat(statements.get(4).operands().value("DSN")).hasValue("A.B.C");
    }

    @Test
    void stopsAtNullStatement() {
        List<JclStatement> statements = read(
                "//MYJOB JOB",
                "//S1 EXEC PGM=IEFBR14",
                "//",
                "//S2 EXEC PGM=IEFBR14");

        assertThat(statements).hasSize(2);
    }

    @Test
    void ignoresSequenceColumnsAndComments() {
        String card = String.format("%-72s%s", "//DD1 DD DSN=A.B,DISP=SHR   THE COMMENT", "00000100");

        List<JclStatement> statements = read("//MYJOB JOB", "//S1 EXEC PGM=X", card);

        assertThat(statements.get(2).operandText()).isEqualTo("DSN=A.B,DISP=SHR");
    }

    @Test
    void joinsContinuationCards() {
        List<JclStatement> statements = read(
                "//MYJOB JOB",
                "//S1 EXEC PGM=X",
                "//IN       DD DSN=A.B.C,         FIRST COMMENT",
                "//             DISP=(OLD,KEEP),",
                "//   DCB=(RECFM=FB,LRECL=80)     LAST COMMENT");

        JclStatement dd = statements.get(2);
        assertThat(dd.operandText())
                .isEqualTo("DSN=A.B.C,DISP=(OLD,KEEP),DCB=(RECFM=FB,LRECL=80)");
        assertThat(dd.cards()).hasSize(3);
    }

    @Test
    void rejectsContinuationOutsideColumns4To16() {
        assertThatThrownBy(() -> read(
                "//MYJOB JOB",
                "//S1 EXEC PGM=X,",
                "//                DISP=SHR"))
                .isInstanceOf(JclException.class)
                .hasMessageContaining("columns 4 through 16");
    }

    @Test
    void continuesApostropheStringsInColumn16() {
        String first = "//S1 EXEC PGM=X,PARM='ABCDEFGHIJ";
        first = first + "K".repeat(71 - first.length());
        String second = "//" + " ".repeat(13) + "LMN'";

        List<JclStatement> statements = read("//MYJOB JOB", first, second);

        String parm = statements.get(1).operands().value("PARM").orElseThrow();
        assertThat(parm).startsWith("'ABCDEFGHIJK").endsWith("KLMN'");
        assertThat(parm).hasSize(71 - "//S1 EXEC PGM=X,PARM=".length() + 4);
    }

    @Test
    void skipsCommentContinuationMarkedInColumn72() {
        String card = String.format("%-71sX", "//S1 EXEC PGM=X   COMMENT");

        List<JclStatement> statements = read(
                "//MYJOB JOB",
                card,
                "//             MORE COMMENT",
                "//DD1 DD DUMMY");

        assertThat(statements).hasSize(3);
        assertThat(statements.get(1).cards()).hasSize(2);
        assertThat(statements.get(2).name()).isEqualTo("DD1");
    }

    @Test
    void readsInStreamData() {
        List<JclStatement> statements = read(
                "//MYJOB JOB",
                "//S1 EXEC PGM=X",
                "//SYSIN DD *",
                "LINE 1",
                "LINE 2",
                "/*",
                "//IN2 DD *",
                "DATA A",
                "//IN3 DD DATA,DLM=@@",
                "//NOT A STATEMENT",
                "@@",
                "//OUT DD SYSOUT=*");

        assertThat(statements.get(2).data()).containsExactly("LINE 1", "LINE 2");
        assertThat(statements.get(3).data()).containsExactly("DATA A");
        assertThat(statements.get(4).data()).containsExactly("//NOT A STATEMENT");
        assertThat(statements.get(5).name()).isEqualTo("OUT");
    }

    @Test
    void generatesSysinForDataWithoutDd() {
        List<JclStatement> statements = read(
                "//MYJOB JOB",
                "//S1 EXEC PGM=X",
                "RECORD 1",
                "/*");

        JclStatement sysin = statements.get(2);
        assertThat(sysin.generated()).isTrue();
        assertThat(sysin.name()).isEqualTo("SYSIN");
        assertThat(sysin.data()).containsExactly("RECORD 1");
    }

    @Test
    void rejectsZosOnlyStatements() {
        assertThatThrownBy(() -> read(
                "//MYJOB JOB",
                "// IF (S1.RC = 0) THEN"))
                .isInstanceOf(JclException.class)
                .hasMessageContaining("IF statement is not supported");
    }

    @Test
    void rejectsInStreamDataInProcedures() {
        assertThatThrownBy(() -> JclReader.forProcedure().read(
                "//P PROC\n//S1 EXEC PGM=X\n//SYSIN DD *\nDATA\n", "P"))
                .isInstanceOf(JclException.class)
                .hasMessageContaining("not allowed in a procedure");
    }
}
