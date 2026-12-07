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
package com.github.naofum.jcobol.compiler;

import com.github.naofum.jcobol.encoding.EncodingContext;
import com.github.naofum.jcobol.runtime.CobolCall;
import com.github.naofum.jcobol.runtime.CobolExternalStorage;
import com.github.naofum.jcobol.runtime.CobolFileException;
import com.github.naofum.jcobol.runtime.CobolProgram;
import com.github.naofum.jcobol.runtime.CobolRuntime;
import com.github.naofum.jcobol.runtime.SqlRuntime;
import com.github.naofum.jcobol.runtime.cics.CicsApplication;
import com.github.naofum.jcobol.runtime.cics.CicsRequest;
import com.github.naofum.jcobol.runtime.cics.CicsResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.ByteArrayInputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CompilerEndToEndTest {

    @TempDir
    Path tempDirectory;

    @Test
    void displaysGroupItemsAsAlphanumeric() throws Exception {
        Path source = tempDirectory.resolve("DISPGROUP.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. DISPGROUP.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 GRP.
                   05 GRP-A PIC X(2) VALUE "AB".
                   05 GRP-B PIC 9(2) VALUE 12.
                PROCEDURE DIVISION.
                MAIN.
                    DISPLAY "G=[" GRP "]".
                    DISPLAY "A=" GRP-A.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-display-group"));

        assertThat(run(result)).isEqualTo(
                "G=[AB12]\n"
                        + "A=AB\n");
    }

    @Test
    void supportsLocalStorageSection() throws Exception {
        Path source = tempDirectory.resolve("LOCALSTOR.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. LOCALSTOR.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-A PIC 9(2) VALUE 1.
                LOCAL-STORAGE SECTION.
                01 LS-NUM PIC 9(2) VALUE 5.
                PROCEDURE DIVISION.
                MAIN.
                    ADD 1 TO LS-NUM.
                    ADD 2 TO WS-A.
                    DISPLAY "LS=" LS-NUM "WS=" WS-A.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-local-storage"));

        assertThat(run(result)).isEqualTo("LS=06WS=03\n");
    }

    @Test
    void displaysUponSyserrAndConsole() throws Exception {
        Path source = tempDirectory.resolve("DISPUPPON.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. DISPUPPON.
                PROCEDURE DIVISION.
                MAIN.
                    DISPLAY "OUT".
                    DISPLAY "ERR1" UPON SYSERR.
                    DISPLAY "ERR2" UPON SYSERR WITH NO ADVANCING.
                    DISPLAY "OUT2" UPON CONSOLE.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-display-upon"));

        assertThat(run(result)).isEqualTo("OUT\nOUT2\n");
        assertThat(runError(result)).isEqualTo("ERR1\nERR2");
    }

    @Test
    void compilesAndRunsHelloWorldWithJapaneseNationalField() throws Exception {
        Path source = tempDirectory.resolve("HELLO.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. HELLO.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-NAME PIC X(5) VALUE "WORLD".
                01 WS-NUM PIC 9(3) VALUE 41.
                01 WS-JPN PIC N(3) VALUE "日本語".
                PROCEDURE DIVISION.
                MAIN.
                    DISPLAY "HELLO" WS-NAME.
                    ADD 1 TO WS-NUM.
                    IF WS-NUM = 42 THEN
                        DISPLAY "ANSWER" WS-NUM
                    END-IF.
                    DISPLAY "JAPANESE" WS-JPN.
                    PERFORM SAY-BY.
                    STOP RUN.
                SAY-BY.
                    DISPLAY "BYE".
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(source, tempDirectory.resolve("out"));

        assertThat(run(result)).isEqualTo(
                "HELLOWORLD\n"
                        + "ANSWER042\n"
                        + "JAPANESE日本語\n"
                        + "BYE\n");
    }

    @Test
    void compilesWithLegacyCp932NationalCodec() throws Exception {
        Path source = tempDirectory.resolve("LEGACY.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. LEGACY.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-NAME PIC X(5) VALUE "WORLD".
                01 WS-JPN PIC N(3) VALUE "日本語".
                PROCEDURE DIVISION.
                MAIN.
                    DISPLAY "HELLO" WS-NAME.
                    DISPLAY "JAPANESE" WS-JPN.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-legacy"), EncodingContext.legacyCp932());

        assertThat(run(result)).isEqualTo(
                "HELLOWORLD\n"
                        + "JAPANESE日本語\n");
    }

    @Test
    void supportsFixedFormatSource() throws Exception {
        Path source = tempDirectory.resolve("FIXED.cob");
        String sourceText = String.join("\n",
                ">>SOURCE FORMAT FIXED",
                "       IDENTIFICATION DIVISION.",
                "       PROGRAM-ID. FIXED.",
                "       DATA DIVISION.",
                "       WORKING-STORAGE SECTION.",
                "       01 WS-N PIC 9(2) VALUE 7.",
                "       PROCEDURE DIVISION.",
                "       MAIN.",
                "           DISPLAY \"N=\" WS-N.",
                "           STOP RUN.",
                "");
        Files.writeString(source, sourceText, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(source, tempDirectory.resolve("out-fixed"));

        assertThat(run(result)).isEqualTo("N=07\n");
    }

    @Test
    void evaluatesArithmeticPrecedence() throws Exception {
        Path source = tempDirectory.resolve("COMPUTE.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. COMPUTEP.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 A PIC 9(3) VALUE 10.
                01 B PIC 9(3) VALUE 5.
                01 C PIC 9(3) VALUE 0.
                PROCEDURE DIVISION.
                MAIN.
                    COMPUTE C = A + B * 2.
                    DISPLAY "C=" C.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(source, tempDirectory.resolve("out-compute"));

        assertThat(run(result)).isEqualTo("C=020\n");
    }

    @Test
    void evaluatesExponentiation() throws Exception {
        Path source = tempDirectory.resolve("POWER.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. POWER.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 A PIC 9(5) VALUE 0.
                01 B PIC 9(5) VALUE 0.
                01 C PIC 9(5) VALUE 0.
                PROCEDURE DIVISION.
                MAIN.
                    COMPUTE A = 2 ** 10.
                    DISPLAY "A=" A.
                    COMPUTE B = 2 ** 3 ** 2.
                    DISPLAY "B=" B.
                    COMPUTE C = 2 * 3 ** 2.
                    DISPLAY "C=" C.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-power"));

        assertThat(run(result)).isEqualTo(
                "A=01024\n"
                        + "B=00512\n"
                        + "C=00018\n");
    }

    @Test
    void stringSupportsOnOverflow() throws Exception {
        Path source = tempDirectory.resolve("STRINGOVF.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. STRINGOVF.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 SRC PIC X(4) VALUE "ABCD".
                01 T PIC X(3).
                01 P PIC 9(1) VALUE 1.
                PROCEDURE DIVISION.
                MAIN.
                    STRING SRC DELIMITED BY SIZE INTO T WITH POINTER P
                        ON OVERFLOW DISPLAY "OVF"
                        NOT ON OVERFLOW DISPLAY "OK"
                    END-STRING.
                    DISPLAY "T=" T " P=" P.
                    MOVE SPACES TO T.
                    MOVE 1 TO P.
                    STRING "XY" DELIMITED BY SIZE INTO T WITH POINTER P
                        ON OVERFLOW DISPLAY "OVF2"
                        NOT ON OVERFLOW DISPLAY "OK2"
                    END-STRING.
                    DISPLAY "T=" T " P=" P.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-string-overflow"));

        assertThat(run(result)).isEqualTo(
                "OVF\n"
                        + "T=ABC P=4\n"
                        + "OK2\n"
                        + "T=XY  P=3\n");
    }

    @Test
    void stringsAndUnstrings() throws Exception {
        Path source = tempDirectory.resolve("STRINGS.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. STRINGS.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 A PIC X(2) VALUE "AB".
                01 B PIC X(2) VALUE "CD".
                01 C PIC X(4) VALUE SPACES.
                01 LINE PIC X(5) VALUE "X,Y,Z".
                01 P1 PIC X(1).
                01 P2 PIC X(1).
                01 P3 PIC X(1).
                PROCEDURE DIVISION.
                MAIN.
                    STRING A DELIMITED BY SIZE B DELIMITED BY SIZE INTO C.
                    DISPLAY "C=" C.
                    UNSTRING LINE DELIMITED BY "," INTO P1 P2 P3 END-UNSTRING.
                    DISPLAY "P=" P1 P2 P3.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-strings"));

        assertThat(run(result)).isEqualTo(
                "C=ABCD\n"
                        + "P=XYZ\n");
    }

    @Test
    void unstringTallyingCountsTargets() throws Exception {
        Path source = tempDirectory.resolve("UNSTRTALLY.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. UNSTRTALLY.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 LINE PIC X(30) VALUE "AA,BB,CC".
                01 T1 PIC X(2).
                01 T2 PIC X(2).
                01 T3 PIC X(2).
                01 TALLY-X PIC 9(2) VALUE 10.
                01 D PIC X(1).
                01 CNT PIC 9(2).
                PROCEDURE DIVISION.
                MAIN.
                    UNSTRING LINE DELIMITED BY ","
                        INTO T1 DELIMITER IN D COUNT IN CNT
                             T2
                             T3
                        TALLYING IN TALLY-X
                        END-UNSTRING.
                    DISPLAY "T=" TALLY-X " D=" D " C=" CNT.
                    DISPLAY "1=" T1 " 2=" T2 " 3=" T3.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-unstring-tally"));

        assertThat(run(result)).isEqualTo(
                "T=13 D=, C=02\n"
                        + "1=AA 2=BB 3=CC\n");
    }

    @Test
    void stringAndUnstringSupportTableElements() throws Exception {
        Path source = tempDirectory.resolve("STRTABLE.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. STRTABLE.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 LINE PIC X(30) VALUE "A,B,C".
                01 CH OCCURS 3 TIMES PIC X.
                01 OUT2 OCCURS 2 TIMES PIC X(4).
                PROCEDURE DIVISION.
                MAIN.
                    UNSTRING LINE DELIMITED BY ","
                        INTO CH(1) CH(2) CH(3)
                    END-UNSTRING.
                    DISPLAY "U=" CH(1) CH(2) CH(3).
                    STRING "AB" "CD" DELIMITED BY SIZE
                        INTO OUT2(2)
                    END-STRING.
                    DISPLAY "S=" OUT2(2).
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-string-table"));

        assertThat(run(result)).isEqualTo(
                "U=ABC\n"
                        + "S=ABCD\n");
    }

    @Test
    void stringAndUnstringSupportTableControlItems() throws Exception {
        Path source = tempDirectory.resolve("STRCTRL.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. STRCTRL.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 LINE PIC X(10) VALUE "A,B,C".
                01 CH OCCURS 3 TIMES PIC X.
                01 PTR-O OCCURS 2 TIMES PIC 9(2).
                01 TALLY-O OCCURS 2 TIMES PIC 9(2).
                01 DL OCCURS 3 TIMES PIC X.
                01 CNT OCCURS 3 TIMES PIC 9(2).
                01 OUTP OCCURS 2 TIMES PIC X(4).
                PROCEDURE DIVISION.
                MAIN.
                    MOVE 1 TO PTR-O(1).
                    STRING "AB" "CD" DELIMITED BY SIZE
                        INTO OUTP(1)
                        WITH POINTER PTR-O(1)
                    END-STRING.
                    DISPLAY "S=" OUTP(1) "P=" PTR-O(1).
                    UNSTRING LINE DELIMITED BY ","
                        INTO CH(1) DELIMITER IN DL(1) COUNT IN CNT(1)
                             CH(2)
                             CH(3)
                        TALLYING IN TALLY-O(1)
                    END-UNSTRING.
                    DISPLAY "U=" CH(1) CH(2) CH(3)
                        "D=" DL(1) "C=" CNT(1) "T=" TALLY-O(1).
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-string-control"));

        assertThat(run(result)).isEqualTo(
                "S=ABCDP=05\n"
                        + "U=ABCD=,C=01T=03\n");
    }

    @Test
    void stringAndUnstringSupportDelimiterFields() throws Exception {
        Path source = tempDirectory.resolve("STRDELIM.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. STRDELIM.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 DELIM PIC X(1) VALUE ",".
                01 LINE PIC X(5) VALUE "A,B,C".
                01 SRC PIC X(5) VALUE "P,Q,R".
                01 C1 PIC X.
                01 C2 PIC X.
                01 C3 PIC X.
                01 OUT PIC X(2).
                PROCEDURE DIVISION.
                MAIN.
                    UNSTRING LINE DELIMITED BY DELIM
                        INTO C1 C2 C3
                    END-UNSTRING.
                    DISPLAY "U=" C1 C2 C3.
                    STRING SRC DELIMITED BY DELIM
                           "Z" DELIMITED BY SIZE
                        INTO OUT
                    END-STRING.
                    DISPLAY "S=" OUT.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-string-delimiter"));

        assertThat(run(result)).isEqualTo(
                "U=ABC\n"
                        + "S=PZ\n");
    }

    @Test
    void inspectTallyAndReplace() throws Exception {
        Path source = tempDirectory.resolve("INSPECT.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. INSPECT.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 TEXT PIC X(5) VALUE "ABACA".
                01 COUNT-A PIC 9(3) VALUE 0.
                01 COUNTS OCCURS 2 TIMES PIC 9(3).
                PROCEDURE DIVISION.
                MAIN.
                    INSPECT TEXT TALLYING COUNT-A FOR ALL "A".
                    DISPLAY "COUNT=" COUNT-A.
                    INSPECT TEXT TALLYING COUNTS(2) FOR ALL "A".
                    DISPLAY "C2=" COUNTS(2).
                    INSPECT TEXT REPLACING ALL "A" BY "X".
                    DISPLAY "TEXT=" TEXT.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-inspect"));

        assertThat(run(result)).isEqualTo(
                "COUNT=003\n"
                        + "C2=003\n"
                        + "TEXT=XBXCX\n");
    }

    @Test
    void inspectTallyMultipleCounters() throws Exception {
        Path source = tempDirectory.resolve("INSPECTMULTI.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. INSPECTMULTI.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 TEXT PIC X(5) VALUE "ABACA".
                01 COUNT-A PIC 9(3) VALUE 0.
                01 COUNT-B PIC 9(3) VALUE 0.
                01 COUNT-ALL PIC 9(3) VALUE 0.
                PROCEDURE DIVISION.
                MAIN.
                    INSPECT TEXT
                        TALLYING COUNT-A FOR ALL "A"
                        TALLYING COUNT-B FOR ALL "B"
                        TALLYING COUNT-ALL FOR CHARACTERS.
                    DISPLAY "A=" COUNT-A " B=" COUNT-B " ALL=" COUNT-ALL.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-inspect-multi"));

        assertThat(run(result)).isEqualTo("A=003 B=001 ALL=001\n");
    }

    @Test
    void inspectAndTransformSupportGroupItems() throws Exception {
        Path source = tempDirectory.resolve("GROUPINSPECT.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. GROUPINSPECT.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-G.
                   05 WS-A PIC X(4) VALUE "ABCA".
                   05 WS-B PIC X VALUE "A".
                01 WS-C PIC 9.
                PROCEDURE DIVISION.
                MAIN.
                    INSPECT WS-G TALLYING WS-C FOR ALL "A".
                    DISPLAY "C=" WS-C.
                    TRANSFORM WS-G FROM "AB" TO "XY".
                    DISPLAY WS-G.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-group-inspect"));

        assertThat(run(result)).isEqualTo(
                "C=3\n"
                        + "XYCXX\n");
    }

    @Test
    void transformReplacesCharacters() throws Exception {
        Path source = tempDirectory.resolve("TRANSFORM.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. TRANSFORM.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-TEXT PIC X(5) VALUE "ABCBA".
                01 WS-SPACE PIC X(3) VALUE "A B".
                PROCEDURE DIVISION.
                MAIN.
                    TRANSFORM WS-TEXT FROM "AB" TO "XY".
                    DISPLAY WS-TEXT.
                    TRANSFORM WS-SPACE FROM SPACE TO "*".
                    DISPLAY WS-SPACE.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-transform"));

        assertThat(run(result)).isEqualTo("XYCYX\nA*B\n");
    }

    @Test
    void inspectTallyAndReplaceInOneStatement() throws Exception {
        Path source = tempDirectory.resolve("INSPECTBOTH.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. INSPECTBOTH.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 TEXT PIC X(5) VALUE "ABACA".
                01 COUNT-A PIC 9(3) VALUE 0.
                PROCEDURE DIVISION.
                MAIN.
                    INSPECT TEXT
                        TALLYING COUNT-A FOR ALL "A"
                        REPLACING ALL "A" BY "X".
                    DISPLAY "C=" COUNT-A.
                    DISPLAY "T=" TEXT.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-inspect-both"));

        assertThat(run(result)).isEqualTo(
                "C=003\n"
                        + "T=XBXCX\n");
    }

    @Test
    void inspectReplaceSupportsMultipleClauses() throws Exception {
        Path source = tempDirectory.resolve("INSPECTREPMULTI.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. INSPECTREPMULTI.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 TEXT PIC X(5) VALUE "ABACA".
                01 TEXT2 PIC X(6) VALUE "ABABAB".
                PROCEDURE DIVISION.
                MAIN.
                    INSPECT TEXT REPLACING
                        ALL "A" BY "X"
                        ALL "B" BY "Y".
                    DISPLAY "T=" TEXT.
                    INSPECT TEXT2 REPLACING
                        LEADING "AB" BY "XY"
                        TRAILING "AB" BY "ZZ".
                    DISPLAY "U=" TEXT2.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-inspect-rep-multi"));

        assertThat(run(result)).isEqualTo(
                "T=XYXCX\n"
                        + "U=XYXYXY\n");
    }

    @Test
    void inspectBeforeAfterInitial() throws Exception {
        Path source = tempDirectory.resolve("INSPECTINITIAL.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. INSPECTINITIAL.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 TEXT PIC X(8) VALUE "A1A2A3A4".
                01 COUNT-BEFORE PIC 9(1).
                01 COUNT-AFTER PIC 9(1).
                PROCEDURE DIVISION.
                MAIN.
                    INSPECT TEXT
                        TALLYING COUNT-BEFORE FOR ALL "A" BEFORE INITIAL "3"
                        TALLYING COUNT-AFTER FOR ALL "A" AFTER INITIAL "3".
                    DISPLAY "CB=" COUNT-BEFORE " CA=" COUNT-AFTER.
                    INSPECT TEXT REPLACING ALL "A" BY "X" AFTER INITIAL "3".
                    DISPLAY "R1=" TEXT.
                    MOVE "A1A2A3A4" TO TEXT.
                    INSPECT TEXT CONVERTING "1234" TO "ABCD" BEFORE INITIAL "3".
                    DISPLAY "R2=" TEXT.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-inspect-initial"));

        assertThat(run(result)).isEqualTo(
                "CB=3 CA=1\n"
                        + "R1=A1A2A3X4\n"
                        + "R2=AAABA3A4\n");
    }

    @Test
    void inspectHonoursBothBoundariesAndSignedDigits() throws Exception {
        Path source = tempDirectory.resolve("INSPECTRANGE.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. INSPECTRANGE.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 TEXT PIC X(12) VALUE "AB C DE F GH".
                01 COUNT-CHARS PIC 9(3) VALUE 0.
                01 SIGNED-NUM PIC S9(5) VALUE -12345.
                01 COUNT-MINUS PIC 9(3) VALUE 0.
                01 COUNT-FIVE PIC 9(3) VALUE 0.
                PROCEDURE DIVISION.
                MAIN.
                    INSPECT TEXT
                        TALLYING COUNT-CHARS FOR CHARACTERS
                            AFTER "B" BEFORE "F"
                        REPLACING ALL " " BY "_" AFTER "B" BEFORE "F".
                    DISPLAY "C=" COUNT-CHARS.
                    DISPLAY "T=" TEXT.
                    INSPECT SIGNED-NUM
                        TALLYING COUNT-MINUS FOR ALL "-"
                                 COUNT-FIVE FOR ALL "5".
                    DISPLAY "M=" COUNT-MINUS "," COUNT-FIVE.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-inspect-range"));

        assertThat(run(result)).isEqualTo(
                "C=006\n"
                        + "T=AB_C_DE_F GH\n"
                        + "M=000,001\n");
    }

    @Test
    void unstringWithDelimiterCountAndPointer() throws Exception {
        Path source = tempDirectory.resolve("UNSTRINGEXTRA.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. UNSTRINGEXTRA.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 LINE PIC X(5) VALUE "A,B,C".
                01 P1 PIC X(1).
                01 P2 PIC X(1).
                01 P3 PIC X(1).
                01 D1 PIC X(1).
                01 C1 PIC 9(1).
                PROCEDURE DIVISION.
                MAIN.
                    UNSTRING LINE DELIMITED BY ","
                        INTO P1 DELIMITER IN D1 COUNT IN C1
                             P2
                             P3
                    END-UNSTRING.
                    DISPLAY "P1=" P1 "D1=" D1 "C1=" C1 "P2=" P2 "P3=" P3.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-unstring-extra"));

        assertThat(run(result)).isEqualTo("P1=AD1=,C1=1P2=BP3=C\n");
    }

    @Test
    void unstringSupportsMultipleDelimitersAndOverflow() throws Exception {
        Path source = tempDirectory.resolve("UNSTRINGMULTI.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. UNSTRINGMULTI.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 SRC PIC X(9) VALUE "A,B;C,D".
                01 ALLSRC PIC X(4) VALUE "A,,B".
                01 P1 PIC X(1).
                01 P2 PIC X(1).
                01 P3 PIC X(1).
                01 P4 PIC X(1).
                01 P5 PIC X(1).
                PROCEDURE DIVISION.
                MAIN.
                    UNSTRING SRC DELIMITED BY "," OR ";"
                        INTO P1 P2 P3 P4
                        ON OVERFLOW DISPLAY "OVF-1"
                        NOT ON OVERFLOW DISPLAY "OK-1"
                    END-UNSTRING.
                    DISPLAY "R1=" P1 P2 P3 P4.
                    UNSTRING SRC DELIMITED BY "," OR ";"
                        INTO P1 P2 P3 P4 P5
                        ON OVERFLOW DISPLAY "OVF-2"
                    END-UNSTRING.
                    DISPLAY "R2=" P5.
                    UNSTRING ALLSRC DELIMITED BY ALL ","
                        INTO P1 P2
                        ON OVERFLOW DISPLAY "OVF-3"
                        NOT ON OVERFLOW DISPLAY "OK-3"
                    END-UNSTRING.
                    DISPLAY "R3=" P1 P2.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-unstring-multi"));

        assertThat(run(result)).isEqualTo(
                "OK-1\n"
                        + "R1=ABCD\n"
                        + "R2= \n"
                        + "OK-3\n"
                        + "R3=AB\n");
    }

    @Test
    void inspectConvertingMapsCharacters() throws Exception {
        Path source = tempDirectory.resolve("INSPECTCONV.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. INSPECTCONV.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 TEXT PIC X(5) VALUE "ABACA".
                PROCEDURE DIVISION.
                MAIN.
                    INSPECT TEXT CONVERTING "A" TO "X".
                    DISPLAY "TEXT=" TEXT.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-inspect-conv"));

        assertThat(run(result)).isEqualTo("TEXT=XBXCX\n");
    }

    @Test
    void supportsCompoundConditions() throws Exception {
        Path source = tempDirectory.resolve("CONDITIONS.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. CONDITIONS.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 A PIC 9(2) VALUE 10.
                01 B PIC 9(2) VALUE 5.
                01 C PIC 9(2) VALUE 3.
                PROCEDURE DIVISION.
                MAIN.
                    IF A > B AND B > C THEN
                        DISPLAY "AND"
                    END-IF.
                    IF NOT A = B THEN
                        DISPLAY "NOT"
                    END-IF.
                    EVALUATE TRUE
                        WHEN A > B AND B > C
                            DISPLAY "ALL"
                        WHEN OTHER
                            DISPLAY "NO"
                    END-EVALUATE.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-conditions"));

        assertThat(run(result)).isEqualTo("AND\nNOT\nALL\n");
    }

    @Test
    void evaluateTrueUsesConditions() throws Exception {
        Path source = tempDirectory.resolve("EVALUATETRUE.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. EVALUATETRUE.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 A PIC 9(2) VALUE 10.
                01 B PIC 9(2) VALUE 5.
                PROCEDURE DIVISION.
                MAIN.
                    EVALUATE TRUE
                        WHEN A > B
                            DISPLAY "GT"
                        WHEN A = B
                            DISPLAY "EQ"
                        WHEN OTHER
                            DISPLAY "LT"
                    END-EVALUATE.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-evaluate-true"));

        assertThat(run(result)).isEqualTo("GT\n");
    }

    @Test
    void alterChangesTheTargetOfAGoTo() throws Exception {
        Path source = tempDirectory.resolve("ALTER.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. ALTERDEMO.
                PROCEDURE DIVISION.
                MAIN.
                    ALTER SKIP TO PROCEED TO TARGET-B.
                    GO TO SKIP.
                SKIP.
                    GO TO TARGET-A.
                TARGET-A.
                    DISPLAY "A".
                    STOP RUN.
                TARGET-B.
                    DISPLAY "B".
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-alter"));

        assertThat(run(result)).isEqualTo("B\n");
    }

    @Test
    void alterSupportsMultipleClauses() throws Exception {
        Path source = tempDirectory.resolve("ALTERMULTI.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. ALTERMULTI.
                PROCEDURE DIVISION.
                MAIN.
                    ALTER SKIP-A TO PROCEED TO TARGET-B,
                          SKIP-B TO PROCEED TO TARGET-C.
                    GO TO SKIP-A.
                SKIP-A.
                    GO TO TARGET-A.
                TARGET-A.
                    DISPLAY "A".
                    STOP RUN.
                TARGET-B.
                    DISPLAY "B".
                    GO TO SKIP-B.
                SKIP-B.
                    GO TO TARGET-D.
                TARGET-C.
                    DISPLAY "C".
                    STOP RUN.
                TARGET-D.
                    DISPLAY "D".
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-alter-multi"));

        assertThat(run(result)).isEqualTo("B\nC\n");
    }

    @Test
    void goToDependingOnSelectsTarget() throws Exception {
        Path source = tempDirectory.resolve("GOTODEP.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. GOTODEP.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 I PIC 9(1) VALUE 2.
                PROCEDURE DIVISION.
                MAIN.
                    GO TO A B DEPENDING ON I.
                A.
                    DISPLAY "A".
                    STOP RUN.
                B.
                    DISPLAY "B".
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-goto-dep"));

        assertThat(run(result)).isEqualTo("B\n");
    }

    @Test
    void goToDependingOnFallsThroughWhenOutOfRange() throws Exception {
        Path source = tempDirectory.resolve("GOTODEP2.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. GOTODEP2.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 I PIC 9(1) VALUE 9.
                PROCEDURE DIVISION.
                MAIN.
                    GO TO A B DEPENDING ON I.
                A.
                    DISPLAY "A".
                    STOP RUN.
                B.
                    DISPLAY "B".
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-goto-dep2"));

        assertThat(run(result)).isEqualTo("A\n");
    }

    @Test
    void evaluateDispatchesOnAValue() throws Exception {
        Path source = tempDirectory.resolve("EVALUATE.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. EVALUATEDEMO.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 GRADE PIC X(1) VALUE "B".
                PROCEDURE DIVISION.
                MAIN.
                    EVALUATE GRADE
                        WHEN "A"
                            DISPLAY "EXCELLENT"
                        WHEN "B"
                            DISPLAY "GOOD"
                        WHEN OTHER
                            DISPLAY "UNKNOWN"
                    END-EVALUATE.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-evaluate"));

        assertThat(run(result)).isEqualTo("GOOD\n");
    }

    @Test
    void evaluateSupportsRanges() throws Exception {
        Path source = tempDirectory.resolve("EVALUATERANGE.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. EVALUATERANGE.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 N PIC 9(1) VALUE 5.
                PROCEDURE DIVISION.
                MAIN.
                    EVALUATE N
                        WHEN 1 THRU 3
                            DISPLAY "LOW"
                        WHEN 4 THRU 6
                            DISPLAY "MID"
                        WHEN OTHER
                            DISPLAY "HIGH"
                    END-EVALUATE.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-evaluate-range"));

        assertThat(run(result)).isEqualTo("MID\n");
    }

    @Test
    void performVaryingInlineLoop() throws Exception {
        Path source = tempDirectory.resolve("PERFORMVARYING.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. PERFORMVARYING.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 I PIC 9(1).
                PROCEDURE DIVISION.
                MAIN.
                    PERFORM VARYING I FROM 1 BY 1 UNTIL I > 3
                        DISPLAY I
                    END-PERFORM.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-perform-varying"));

        assertThat(run(result)).isEqualTo("1\n2\n3\n");
    }

    @Test
    void performVaryingWithAfterCreatesNestedLoops() throws Exception {
        Path source = tempDirectory.resolve("PERFORMAFTER.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. PERFORMAFTER.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 I PIC 9(1).
                01 J PIC 9(1).
                PROCEDURE DIVISION.
                MAIN.
                    PERFORM VARYING I FROM 1 BY 1 UNTIL I > 2
                        AFTER J FROM 1 BY 1 UNTIL J > 2
                        DISPLAY I J
                    END-PERFORM.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-perform-after"));

        assertThat(run(result)).isEqualTo(
                "11\n"
                        + "12\n"
                        + "21\n"
                        + "22\n");
    }

    @Test
    void performTestAfterRunsBodyOnce() throws Exception {
        Path source = tempDirectory.resolve("PERFORMTESTAFTER.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. PERFORMTESTAFTER.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 I PIC 9(1).
                PROCEDURE DIVISION.
                MAIN.
                    PERFORM TEST AFTER VARYING I FROM 1 BY 1 UNTIL I > 0
                        DISPLAY I
                    END-PERFORM.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-perform-test-after"));

        assertThat(run(result)).isEqualTo("1\n");
    }

    @Test
    void performTestAfterRepeatsUntilConditionHolds() throws Exception {
        Path source = tempDirectory.resolve("PERFORMTESTAFTER2.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. PERFORMTESTAFTER2.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 I PIC 9(1).
                PROCEDURE DIVISION.
                MAIN.
                    PERFORM TEST AFTER VARYING I FROM 1 BY 1 UNTIL I > 3
                        DISPLAY I
                    END-PERFORM.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-perform-test-after2"));

        assertThat(run(result)).isEqualTo("1\n2\n3\n4\n");
    }

    @Test
    void performVaryingAfterKeepsInnerFromValue() throws Exception {
        Path source = tempDirectory.resolve("PERFORMAFTERFROM.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. PERFORMAFTERFROM.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 I PIC S9(3) COMP.
                01 J PIC S9(3) COMP.
                01 TOTAL PIC 9(3) VALUE 0.
                PROCEDURE DIVISION.
                MAIN.
                    PERFORM ADD-ROW
                        VARYING I FROM 3 BY -1 UNTIL I = 1
                        AFTER J FROM 2 BY 6 UNTIL J > 20.
                    DISPLAY I " " J " " TOTAL.
                    STOP RUN.
                ADD-ROW.
                    ADD 1 TO TOTAL.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-perform-after-from"));

        assertThat(run(result)).isEqualTo("001 002 008\n");
    }

    @Test
    void performVaryingSubscriptedTarget() throws Exception {
        Path source = tempDirectory.resolve("PERFORMVARYINGSUB.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. PERFORMVARYINGSUB.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-TABLE.
                   05 WS-VALUE PIC 9(3) OCCURS 3 TIMES.
                01 TOTAL PIC 9(3) VALUE 0.
                PROCEDURE DIVISION.
                MAIN.
                    PERFORM ADD-VALUE
                        VARYING WS-VALUE(2) FROM 5 BY 5
                        UNTIL WS-VALUE(2) > 10.
                    DISPLAY WS-VALUE(2) " " TOTAL.
                    STOP RUN.
                ADD-VALUE.
                    ADD 1 TO TOTAL.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-perform-varying-sub"));

        assertThat(run(result)).isEqualTo("015 002\n");
    }

    @Test
    void setAcceptsIndexedTargetAndIndexSource() throws Exception {
        Path source = tempDirectory.resolve("SETINDEXED.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. SETINDEXED.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-TABLE.
                   05 WS-ENTRY OCCURS 3 TIMES INDEXED BY WS-IX.
                      10 WS-VALUE PIC 9(3).
                01 WS-COPY PIC 9(3).
                PROCEDURE DIVISION.
                MAIN.
                    SET WS-IX TO 2.
                    SET WS-COPY TO WS-IX.
                    SET WS-VALUE(WS-IX) TO WS-IX.
                    DISPLAY WS-COPY " " WS-VALUE(2) " " WS-IX.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-set-indexed"));

        assertThat(run(result)).isEqualTo("002 002 2\n");
    }

    @Test
    void performVaryingOutOfLine() throws Exception {
        Path source = tempDirectory.resolve("PERFORMVARYING2.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. PERFORMVARYING2.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 I PIC 9(1).
                PROCEDURE DIVISION.
                MAIN.
                    PERFORM SHOW VARYING I FROM 1 BY 1 UNTIL I > 2.
                    STOP RUN.
                SHOW.
                    DISPLAY I.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-perform-varying2"));

        assertThat(run(result)).isEqualTo("1\n2\n");
    }

    @Test
    void evaluateFalseAndNotSelectCorrectly() throws Exception {
        Path source = tempDirectory.resolve("EVALUATEFALSE.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. EVALUATEFALSE.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 N PIC 9(1) VALUE 1.
                01 R PIC X VALUE " ".
                PROCEDURE DIVISION.
                MAIN.
                    EVALUATE FALSE
                        WHEN N = 1
                            MOVE "A" TO R
                    END-EVALUATE.
                    EVALUATE N
                        WHEN NOT 2
                            MOVE "B" TO R
                    END-EVALUATE.
                    DISPLAY R.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-evaluate-false"));

        assertThat(run(result)).isEqualTo("B\n");
    }

    @Test
    void evaluateAlsoSupportsNotAndAny() throws Exception {
        Path source = tempDirectory.resolve("EVALUATEALSOCOND.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. EVALUATEALSOCOND.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 A PIC 9(1) VALUE 1.
                01 B PIC 9(1) VALUE 2.
                01 R PIC X VALUE " ".
                PROCEDURE DIVISION.
                MAIN.
                    EVALUATE A ALSO B
                        WHEN NOT 2 ALSO ANY
                            MOVE "A" TO R
                        WHEN OTHER
                            MOVE "Z" TO R
                    END-EVALUATE.
                    DISPLAY R.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-evaluate-also-cond"));

        assertThat(run(result)).isEqualTo("A\n");
    }

    @Test
    void referenceModificationAllowsOmittedLength() throws Exception {
        Path source = tempDirectory.resolve("REFMODOPEN.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. REFMODOPEN.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 T PIC X(6) VALUE "ABCDEF".
                01 N PIC 9(6) VALUE 123456.
                PROCEDURE DIVISION.
                MAIN.
                    DISPLAY T(3:).
                    DISPLAY N(3:).
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-refmod-open"));

        assertThat(run(result)).isEqualTo("CDEF\n3456\n");
    }

    @Test
    void userDefinedClassCondition() throws Exception {
        Path source = tempDirectory.resolve("USERCLASS.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. USERCLASS.
                ENVIRONMENT DIVISION.
                CONFIGURATION SECTION.
                SPECIAL-NAMES.
                    CLASS LETTER-A IS "A".
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 X PIC X VALUE "A".
                01 Y PIC X VALUE "B".
                PROCEDURE DIVISION.
                MAIN.
                    IF X LETTER-A
                        DISPLAY "X"
                    END-IF.
                    IF Y NOT LETTER-A
                        DISPLAY "Y"
                    END-IF.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-user-class"));

        assertThat(run(result)).isEqualTo("X\nY\n");
    }

    @Test
    void divideByZeroRunsSizeErrorAndSkipsRemainder() throws Exception {
        Path source = tempDirectory.resolve("DIVIDEZERO.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. DIVIDEZERO.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 ZERO-DIVISOR PIC 9 VALUE 0.
                01 ANSWER PIC 9(3) VALUE 0.
                01 REMAINDER-VALUE PIC 9(3) VALUE 0.
                PROCEDURE DIVISION.
                MAIN.
                    DIVIDE ZERO-DIVISOR INTO 100
                        GIVING ANSWER REMAINDER REMAINDER-VALUE
                        ON SIZE ERROR
                            DISPLAY "SIZE"
                    END-DIVIDE.
                    DISPLAY ANSWER " " REMAINDER-VALUE.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-divide-zero"));

        assertThat(run(result)).isEqualTo("SIZE\n000 000\n");
    }

    @Test
    void currencySignDecimalCommaAndGroupUsage() throws Exception {
        Path source = tempDirectory.resolve("CURRCOM.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. CURRCOM.
                ENVIRONMENT DIVISION.
                CONFIGURATION SECTION.
                SPECIAL-NAMES.
                    CURRENCY SIGN IS "W"
                    DECIMAL-POINT IS COMMA.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 CURRENCY-FIELD PIC WWWWW.
                01 DECIMAL-SOURCE PIC 9(7)V99 VALUE 1234567,89.
                01 DECIMAL-EDITED PIC 9.999.999,99.
                01 SOURCE-GROUP USAGE COMPUTATIONAL.
                   05 SOURCE-NUM PIC 9 VALUE 5.
                01 TARGET-GROUP USAGE COMPUTATIONAL.
                   05 TARGET-NUM PIC 9.
                PROCEDURE DIVISION.
                MAIN.
                    MOVE 12 TO CURRENCY-FIELD.
                    DISPLAY "C=[" CURRENCY-FIELD "]".
                    MOVE DECIMAL-SOURCE TO DECIMAL-EDITED.
                    DISPLAY "D=[" DECIMAL-EDITED "]".
                    MOVE SOURCE-GROUP TO TARGET-GROUP.
                    DISPLAY "U=" TARGET-NUM.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-currcom"));

        assertThat(run(result)).isEqualTo(
                "C=[  W12]\n"
                        + "D=[1.234.567,89]\n"
                        + "U=5\n");
    }

    @Test
    void signedGroupsConditionNamesAndMultipleMultiply() throws Exception {
        Path source = tempDirectory.resolve("SIGNCOND.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. SIGNCOND.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 SIGNED-GROUP SIGN IS LEADING SEPARATE.
                   05 SIGNED-NUM PIC S9(4).
                   05 FILLER REDEFINES SIGNED-NUM.
                      07 SIGNED-SIGN PIC X.
                      07 FILLER PIC X(4).
                01 TRAILING-NUM PIC S9(4) SIGN IS TRAILING SEPARATE.
                01 ALPHA-OUT PIC X(5).
                01 COND-FIELD PIC X(4).
                   88 IS-QUOTE VALUE QUOTE.
                   88 IS-SPACE VALUE SPACE.
                   88 IS-ALL-BAC VALUE ALL "BAC".
                01 M1 PIC 99 VALUE 05.
                01 M2 PIC 99 VALUE 07.
                PROCEDURE DIVISION.
                MAIN.
                    MOVE 1234 TO SIGNED-NUM.
                    DISPLAY "SIGN=[" SIGNED-SIGN "]".
                    MOVE -123 TO TRAILING-NUM.
                    MOVE TRAILING-NUM TO ALPHA-OUT.
                    DISPLAY "ALPHA=[" ALPHA-OUT "]".
                    MOVE QUOTE TO COND-FIELD.
                    IF IS-QUOTE DISPLAY "QUOTE" END-IF.
                    MOVE SPACE TO COND-FIELD.
                    IF IS-SPACE DISPLAY "SPACE" END-IF.
                    MOVE "BACB" TO COND-FIELD.
                    IF IS-ALL-BAC DISPLAY "ALLBAC" END-IF.
                    MULTIPLY 3 BY M1 M2.
                    DISPLAY "M=" M1 "," M2.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-signcond"));

        assertThat(run(result)).isEqualTo(
                "SIGN=[+]\n"
                        + "ALPHA=[0123 ]\n"
                        + "QUOTE\n"
                        + "SPACE\n"
                        + "ALLBAC\n"
                        + "M=15,21\n");
    }

    @Test
    void programCollatingSequenceUsesAlphabetPositions() throws Exception {
        Path source = tempDirectory.resolve("COLLATING.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. COLLATING.
                ENVIRONMENT DIVISION.
                CONFIGURATION SECTION.
                OBJECT-COMPUTER. X86
                    PROGRAM COLLATING SEQUENCE IS WILD.
                SPECIAL-NAMES.
                    ALPHABET WILD IS
                        "A" THRU "H" "I" ALSO "J", ALSO "K", ALSO "L"
                        ALSO "M" ALSO "N" "O" THROUGH "Z" "0" THRU "9".
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 A-VAL PIC X VALUE "A".
                01 H-VAL PIC X VALUE "H".
                01 I-VAL PIC X VALUE "I".
                01 J-VAL PIC X VALUE "J".
                01 B-VAL PIC X VALUE "B".
                01 NINE-VAL PIC 9 VALUE 9.
                01 ZERO-VAL PIC 9 VALUE 0.
                PROCEDURE DIVISION.
                MAIN.
                    IF A-VAL = LOW-VALUE
                        DISPLAY "A=LOW"
                    END-IF.
                    IF H-VAL < I-VAL AND J-VAL > B-VAL
                        DISPLAY "ORDER"
                    END-IF.
                    IF I-VAL = J-VAL
                        DISPLAY "IJEQ"
                    END-IF.
                    IF A-VAL < ZERO-VAL
                        DISPLAY "A<ZERO"
                    END-IF.
                    IF NINE-VAL < SPACE
                        DISPLAY "9<SPACE"
                    END-IF.
                    IF NINE-VAL < QUOTE
                        DISPLAY "9<QUOTE"
                    END-IF.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-collating"));

        assertThat(run(result)).isEqualTo(
                "A=LOW\n"
                        + "ORDER\n"
                        + "IJEQ\n"
                        + "A<ZERO\n"
                        + "9<SPACE\n"
                        + "9<QUOTE\n");
    }

    @Test
    void divideRemainderUsesTruncatedQuotient() throws Exception {
        Path source = tempDirectory.resolve("DIVREM.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. DIVREM.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 DIVIDEND PIC 9(3) VALUE 174.
                01 QUOT PIC ****.9.
                01 REM PIC S9(5).
                01 Q2 PIC 99.
                01 R2 PIC 99.
                PROCEDURE DIVISION.
                MAIN.
                    DIVIDE 16 INTO DIVIDEND GIVING QUOT REMAINDER REM.
                    DISPLAY "Q1=[" QUOT "] R1=" REM.
                    DIVIDE 3 INTO 100 GIVING Q2 REMAINDER R2.
                    DISPLAY "Q2=" Q2 " R2=" R2.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-divide-remainder"));

        assertThat(run(result)).isEqualTo(
                "Q1=[**10.8] R1=00001\n"
                        + "Q2=33 R2=01\n");
    }

    @Test
    void performResolvesParagraphBySection() throws Exception {
        Path source = tempDirectory.resolve("PERFORMSECTION.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. PERFORMSECTION.
                PROCEDURE DIVISION.
                MAIN.
                    PERFORM PAR-1 OF SEC-1.
                    PERFORM PAR-1 OF SEC-2.
                    STOP RUN.
                SEC-1 SECTION.
                PAR-1.
                    DISPLAY "ONE".
                SEC-2 SECTION.
                PAR-1.
                    DISPLAY "TWO".
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-perform-section"));

        assertThat(run(result)).isEqualTo("ONE\nTWO\n");
    }

    @Test
    void performThruAllowsThruBeforeFrom() throws Exception {
        Path source = tempDirectory.resolve("PERFORMREVERSED.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. PERFORMREVERSED.
                PROCEDURE DIVISION.
                MAIN.
                    PERFORM AFTER-STEP THRU BEFORE-STEP.
                    DISPLAY "DONE".
                    STOP RUN.
                BEFORE-STEP.
                    DISPLAY "BEFORE".
                AFTER-STEP.
                    DISPLAY "AFTER".
                    GO TO BEFORE-STEP.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-perform-reversed"));

        assertThat(run(result)).isEqualTo("AFTER\nBEFORE\nDONE\n");
    }

    @Test
    void goToJumpsAndFallsThrough() throws Exception {
        Path source = tempDirectory.resolve("GOTO.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. GOTODEMO.
                PROCEDURE DIVISION.
                MAIN.
                    DISPLAY "A".
                    GO TO SKIP.
                    DISPLAY "B".
                SKIP.
                    DISPLAY "C".
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-goto"));

        assertThat(run(result)).isEqualTo("A\nC\n");
    }

    @Test
    void goToCanBuildALoop() throws Exception {
        Path source = tempDirectory.resolve("GOTOLOOP.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. GOTOLOOP.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 N PIC 9(1) VALUE 0.
                PROCEDURE DIVISION.
                MAIN.
                    ADD 1 TO N.
                    DISPLAY N.
                    IF N < 3 THEN
                        GO TO MAIN
                    END-IF.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-goto-loop"));

        assertThat(run(result)).isEqualTo("1\n2\n3\n");
    }

    @Test
    void performThruExecutesTheParagraphRange() throws Exception {
        Path source = tempDirectory.resolve("PERFORMTHRU.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. PERFORMTHRU.
                PROCEDURE DIVISION.
                MAIN.
                    PERFORM A THRU C.
                    DISPLAY "DONE".
                    STOP RUN.
                A.
                    DISPLAY "A".
                B.
                    DISPLAY "B".
                C.
                    DISPLAY "C".
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-perform-thru"));

        assertThat(run(result)).isEqualTo("A\nB\nC\nDONE\n");
    }

    @Test
    void performSectionRunsAllParagraphsInTheSection() throws Exception {
        Path source = tempDirectory.resolve("PERFORMSEC.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. PERFORMSEC.
                PROCEDURE DIVISION.
                MAIN SECTION.
                MAIN-PAR.
                    DISPLAY "M".
                    PERFORM SUB-SECTION.
                    DISPLAY "E".
                    STOP RUN.
                SUB-SECTION SECTION.
                SUB-PAR-1.
                    DISPLAY "S1".
                SUB-PAR-2.
                    DISPLAY "S2".
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-perform-section"));

        assertThat(run(result)).isEqualTo("M\nS1\nS2\nE\n");
    }

    @Test
    void alterCanTargetASection() throws Exception {
        Path source = tempDirectory.resolve("ALTERSEC.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. ALTERSEC.
                PROCEDURE DIVISION.
                MAIN SECTION.
                START-PAR.
                    ALTER M1 TO PROCEED TO OTHER-SECTION.
                    GO TO M1.
                M1.
                    DISPLAY "A".
                    GO TO M2.
                M2.
                    DISPLAY "M2".
                    STOP RUN.
                OTHER-SECTION SECTION.
                O1.
                    DISPLAY "B".
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-alter-section"));

        assertThat(run(result)).isEqualTo("A\nB\n");
    }

    @Test
    void exitSectionLeavesTheCurrentSection() throws Exception {
        Path source = tempDirectory.resolve("EXITSEC.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. EXITSEC.
                PROCEDURE DIVISION.
                MAIN SECTION.
                M1.
                    DISPLAY "A".
                    PERFORM SUB-SECTION.
                    DISPLAY "B".
                    GO TO G-SECTION.
                M2.
                    DISPLAY "NOPE1".
                SUB-SECTION SECTION.
                S1.
                    DISPLAY "S1".
                    EXIT SECTION.
                    DISPLAY "NOPE2".
                S2.
                    DISPLAY "S2".
                G-SECTION SECTION.
                G1.
                    DISPLAY "G1".
                    EXIT SECTION.
                    DISPLAY "NOPE3".
                G2.
                    DISPLAY "G2".
                AFTER SECTION.
                A1.
                    DISPLAY "AFTER".
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-exit-section"));

        assertThat(run(result)).isEqualTo("A\nS1\nB\nG1\nAFTER\n");
    }

    @Test
    void goToSectionJumpsToItsFirstParagraph() throws Exception {
        Path source = tempDirectory.resolve("GOTOSEC.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. GOTOSEC.
                PROCEDURE DIVISION.
                MAIN SECTION.
                MAIN-PAR.
                    DISPLAY "A".
                    GO TO OTHER-SECTION.
                AFTER-PAR.
                    DISPLAY "X".
                OTHER-SECTION SECTION.
                OTHER-PAR-1.
                    DISPLAY "B".
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-goto-section"));

        assertThat(run(result)).isEqualTo("A\nB\n");
    }

    @Test
    void expandsCopybook() throws Exception {
        Files.writeString(tempDirectory.resolve("BOOK.cpy"), """
                *> copybook
                01 BOOK-REC.
                   05 BOOK-NAME PIC X(5).
                   05 BOOK-AGE PIC 9(3).
                """, StandardCharsets.UTF_8);
        Path source = tempDirectory.resolve("COPYDEMO.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. COPYDEMO.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                COPY "BOOK.cpy".
                PROCEDURE DIVISION.
                MAIN.
                    MOVE "ALICE" TO BOOK-NAME.
                    MOVE 42 TO BOOK-AGE.
                    DISPLAY "NAME=" BOOK-NAME.
                    DISPLAY "AGE=" BOOK-AGE.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-copy"));

        assertThat(run(result)).isEqualTo(
                "NAME=ALICE\n"
                        + "AGE=042\n");
    }

    @Test
    void copybookNameIgnoresTrailingStatementPeriod() throws Exception {
        Files.writeString(tempDirectory.resolve("PERIOD.cpy"), """
                01 PERIOD-REC PIC X(4).
                """, StandardCharsets.UTF_8);
        Path source = tempDirectory.resolve("COPYPERIOD.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. COPYPERIOD.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                COPY PERIOD.
                PROCEDURE DIVISION.
                MAIN.
                    MOVE "OK" TO PERIOD-REC.
                    DISPLAY PERIOD-REC.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-copy-period"));

        assertThat(run(result)).isEqualTo("OK  \n");
    }

    @Test
    void appliesCopybookReplacing() throws Exception {
        Files.writeString(tempDirectory.resolve("ITEM.cpy"), """
                01 WS-ITEM PIC 9(3).
                """, StandardCharsets.UTF_8);
        Path source = tempDirectory.resolve("COPYREPL.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. COPYREPL.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                COPY "ITEM.cpy" REPLACING ==WS-ITEM== BY ==WS-NUM==.
                PROCEDURE DIVISION.
                MAIN.
                    MOVE 7 TO WS-NUM.
                    DISPLAY "N=" WS-NUM.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-copy-repl"));

        assertThat(run(result)).isEqualTo("N=007\n");
    }

    @Test
    void appliesMultiLineCopybookReplacing() throws Exception {
        Files.writeString(tempDirectory.resolve("ITEM2.cpy"), """
                01 WS-ITEM PIC 9(3).
                """, StandardCharsets.UTF_8);
        Path source = tempDirectory.resolve("COPYREPLML.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. COPYREPLML.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                COPY "ITEM2.cpy" REPLACING
                    ==WS-ITEM== BY ==WS-NUM==.
                PROCEDURE DIVISION.
                MAIN.
                    MOVE 8 TO WS-NUM.
                    DISPLAY "N=" WS-NUM.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-copy-repl-ml"));

        assertThat(run(result)).isEqualTo("N=008\n");
    }

    @Test
    void appliesCopybookReplacingPseudoTextWithIdentifier() throws Exception {
        Files.writeString(tempDirectory.resolve("COUNT.cpy"), """
                01 WS-COUNT PIC 9(3).
                """, StandardCharsets.UTF_8);
        Path source = tempDirectory.resolve("COPYREPLID.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. COPYREPLID.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                COPY "COUNT.cpy" REPLACING ==WS-COUNT== BY WS-TOTAL.
                PROCEDURE DIVISION.
                MAIN.
                    MOVE 9 TO WS-TOTAL.
                    DISPLAY "T=" WS-TOTAL.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-copy-repl-id"));

        assertThat(run(result)).isEqualTo("T=009\n");
    }

    @Test
    void copyReplacingIsNotCascadedAndMatchesWholeWords() throws Exception {
        Files.writeString(tempDirectory.resolve("SHOW.cpy"), """
                SHOW-VALUES.
                    MOVE 1 TO N1.
                    MOVE 15 TO N2.
                    DISPLAY N1 "-" N2.
                """, StandardCharsets.UTF_8);
        Path source = tempDirectory.resolve("COPYREPLCASCADE.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. COPYREPLCASCADE.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 N1 PIC 9(4).
                01 N2 PIC 9(4).
                PROCEDURE DIVISION.
                MAIN.
                    PERFORM SHOW-VALUES.
                    STOP RUN.
                COPY "SHOW.cpy" REPLACING ==1== BY ==5== ==5== BY ==7==.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-copy-repl-cascade"));

        assertThat(run(result)).isEqualTo("0005-0015\n");
    }

    @Test
    void copyUsesQualifiedLibraryName() throws Exception {
        Path library = Files.createDirectories(tempDirectory.resolve("LIB1"));
        Files.writeString(library.resolve("QUAL.cpy"), """
                01 WS-QUAL PIC X(4).
                """, StandardCharsets.UTF_8);
        Path source = tempDirectory.resolve("COPYQUAL.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. COPYQUAL.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                COPY QUAL OF LIB1.
                PROCEDURE DIVISION.
                MAIN.
                    MOVE "OK" TO WS-QUAL.
                    DISPLAY WS-QUAL.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-copy-qual"));

        assertThat(run(result)).isEqualTo("OK  \n");
    }

    @Test
    void expandsFixedFormatCopybook() throws Exception {
        Files.writeString(tempDirectory.resolve("FIXEDBOOK.cpy"), String.join("\n",
                ">>SOURCE FORMAT FIXED",
                "       01 FIXED-BOOK.",
                "          05 FIXED-NAME PIC X(5).",
                "          05 FIXED-NUM PIC 9(2).",
                ""), StandardCharsets.UTF_8);
        Path source = tempDirectory.resolve("FIXEDCOPY.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. FIXEDCOPY.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                COPY "FIXEDBOOK.cpy" REPLACING ==FIXED-NAME== BY ==BOOK-NAME==.
                PROCEDURE DIVISION.
                MAIN.
                    MOVE "ALICE" TO BOOK-NAME.
                    MOVE 42 TO FIXED-NUM.
                    DISPLAY "NAME=" BOOK-NAME.
                    DISPLAY "NUM=" FIXED-NUM.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-copy-fixed"));

        assertThat(run(result)).isEqualTo(
                "NAME=ALICE\n"
                        + "NUM=42\n");
    }

    @Test
    void writesAndReadsIndexedFile() throws Exception {
        Path dataFile = tempDirectory.resolve("INDEXED.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("INDEXED.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. INDEXED.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT OUT-FILE ASSIGN TO "%s"
                        ORGANIZATION INDEXED
                        ACCESS MODE DYNAMIC
                        RECORD KEY IS OUT-KEY.
                    SELECT IN-FILE ASSIGN TO "%s"
                        ORGANIZATION INDEXED
                        ACCESS MODE DYNAMIC
                        RECORD KEY IS IN-KEY.
                DATA DIVISION.
                FILE SECTION.
                FD OUT-FILE.
                01 OUT-REC.
                   05 OUT-KEY PIC X(2).
                   05 OUT-DATA PIC X(3).
                FD IN-FILE.
                01 IN-REC.
                   05 IN-KEY PIC X(2).
                   05 IN-DATA PIC X(3).
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT OUT-FILE.
                    MOVE "01" TO OUT-KEY.
                    MOVE "AAA" TO OUT-DATA.
                    WRITE OUT-REC.
                    MOVE "02" TO OUT-KEY.
                    MOVE "BBB" TO OUT-DATA.
                    WRITE OUT-REC.
                    MOVE "01" TO OUT-KEY.
                    MOVE "CCC" TO OUT-DATA.
                    WRITE OUT-REC
                        INVALID KEY DISPLAY "DUP"
                    END-WRITE.
                    CLOSE OUT-FILE.
                    OPEN INPUT IN-FILE.
                    MOVE "02" TO IN-KEY.
                    READ IN-FILE
                        INVALID KEY DISPLAY "INVALID"
                    END-READ.
                    DISPLAY "DATA=" IN-DATA.
                    MOVE "99" TO IN-KEY.
                    READ IN-FILE
                        INVALID KEY DISPLAY "INVALID"
                    END-READ.
                    CLOSE IN-FILE.
                    STOP RUN.
                """, dataPath, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-indexed"));

        assertThat(run(result)).isEqualTo(
                "DUP\n"
                        + "DATA=BBB\n"
                        + "INVALID\n");
    }

    @Test
    void writeSupportsNotInvalidKey() throws Exception {
        Path dataFile = tempDirectory.resolve("NOTINV.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("NOTINV.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. NOTINV.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT FILE-A ASSIGN TO "%s"
                        ORGANIZATION INDEXED
                        RECORD KEY IS A-KEY.
                DATA DIVISION.
                FILE SECTION.
                FD FILE-A.
                01 A-REC.
                   05 A-KEY PIC X(2).
                   05 A-DATA PIC X(3).
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT FILE-A.
                    MOVE "01" TO A-KEY.
                    MOVE "AAA" TO A-DATA.
                    WRITE A-REC
                        INVALID KEY DISPLAY "DUP1"
                        NOT INVALID KEY DISPLAY "OK1"
                    END-WRITE.
                    WRITE A-REC
                        INVALID KEY DISPLAY "DUP2"
                        NOT INVALID KEY DISPLAY "OK2"
                    END-WRITE.
                    CLOSE FILE-A.
                    STOP RUN.
                """, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-write-not-invalid"));

        assertThat(run(result)).isEqualTo("OK1\nDUP2\n");
    }

    @Test
    void startRewriteDeleteSupportNotInvalidKey() throws Exception {
        Path dataFile = tempDirectory.resolve("IOTERMS.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("IOTERMS.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. IOTERMS.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT FILE-A ASSIGN TO "%s"
                        ORGANIZATION INDEXED
                        ACCESS MODE DYNAMIC
                        RECORD KEY IS A-KEY.
                DATA DIVISION.
                FILE SECTION.
                FD FILE-A.
                01 A-REC.
                   05 A-KEY PIC X(2).
                   05 A-DATA PIC X(3).
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT FILE-A.
                    MOVE "01" TO A-KEY.
                    MOVE "AAA" TO A-DATA.
                    WRITE A-REC.
                    CLOSE FILE-A.
                    OPEN I-O FILE-A.
                    MOVE "01" TO A-KEY.
                    START FILE-A KEY IS >= A-KEY
                        INVALID KEY DISPLAY "S-BAD"
                        NOT INVALID KEY DISPLAY "S-OK"
                    END-START.
                    MOVE "BBB" TO A-DATA.
                    REWRITE A-REC
                        INVALID KEY DISPLAY "R-BAD"
                        NOT INVALID KEY DISPLAY "R-OK"
                    END-REWRITE.
                    DELETE FILE-A
                        INVALID KEY DISPLAY "D-BAD"
                        NOT INVALID KEY DISPLAY "D-OK"
                    END-DELETE.
                    CLOSE FILE-A.
                    STOP RUN.
                """, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-io-not-invalid"));

        assertThat(run(result)).isEqualTo("S-OK\nR-OK\nD-OK\n");
    }

    @Test
    void indexedFileSupportsCommitAndRollback() throws Exception {
        Path dataFile = tempDirectory.resolve("ISAMTX.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("ISAMTX.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. ISAMTX.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT FILE-A ASSIGN TO "%s"
                        ORGANIZATION INDEXED
                        ACCESS MODE DYNAMIC
                        RECORD KEY IS A-KEY.
                DATA DIVISION.
                FILE SECTION.
                FD FILE-A.
                01 A-REC.
                   05 A-KEY PIC X(2).
                   05 A-DATA PIC X(3).
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT FILE-A.
                    MOVE "01" TO A-KEY.
                    MOVE "AAA" TO A-DATA.
                    WRITE A-REC.
                    COMMIT.
                    CLOSE FILE-A.
                    OPEN I-O FILE-A.
                    MOVE "02" TO A-KEY.
                    MOVE "BBB" TO A-DATA.
                    WRITE A-REC.
                    MOVE "01" TO A-KEY.
                    MOVE "XXX" TO A-DATA.
                    REWRITE A-REC.
                    DELETE FILE-A.
                    ROLLBACK.
                    CLOSE FILE-A.
                    OPEN INPUT FILE-A.
                    MOVE "01" TO A-KEY.
                    READ FILE-A
                        INVALID KEY DISPLAY "MISSING1"
                    END-READ.
                    DISPLAY "R1=" A-DATA.
                    MOVE "02" TO A-KEY.
                    READ FILE-A
                        INVALID KEY DISPLAY "ABSENT2"
                    END-READ.
                    CLOSE FILE-A.
                    STOP RUN.
                """, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-isam-tx"));

        assertThat(run(result)).isEqualTo(
                "R1=AAA\n"
                        + "ABSENT2\n");
    }

    @Test
    void abnormalTerminationLeavesIndexedTransactionForRollback() throws Exception {
        Path dataFile = tempDirectory.resolve("ISAMABORT.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("ISAMABORT.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. ISAMABORT.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT FILE-A ASSIGN TO "%s"
                        ORGANIZATION INDEXED
                        RECORD KEY IS A-KEY.
                DATA DIVISION.
                FILE SECTION.
                FD FILE-A.
                01 A-REC.
                   05 A-KEY PIC X(2).
                   05 A-DATA PIC X(3).
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT FILE-A.
                    MOVE "01" TO A-KEY.
                    MOVE "AAA" TO A-DATA.
                    WRITE A-REC.
                    CALL "FAILNOW".
                    STOP RUN.
                """, dataPath), StandardCharsets.UTF_8);

        CobolRuntime.register("FAILNOW", call -> {
            throw new com.github.naofum.jcobol.runtime.CobolCallException("boom");
        });
        try {
            CompilationResult result = new JcobolCompiler().compile(
                    source, tempDirectory.resolve("out-isam-abort"));
            assertThatThrownBy(() -> run(result)).isInstanceOf(RuntimeException.class);
        } finally {
            CobolRuntime.clearRegistry();
        }

        Path journalPath = com.github.naofum.jcobol.runtime.IndexedFileJournal.pathFor(dataFile);
        assertThat(journalPath).exists();

        com.github.naofum.jcobol.runtime.CobolIndexedFile file =
                new com.github.naofum.jcobol.runtime.CobolIndexedFile(
                        dataPath, 5, 0, 2);
        file.openInput();
        assertThat(file.read("01".getBytes(StandardCharsets.US_ASCII))).isNull();
        file.close();
        assertThat(journalPath).doesNotExist();
    }

    @Test
    void sortsSequentialFileByKey() throws Exception {
        Path input = tempDirectory.resolve("SORT-IN.DAT");
        Path output = tempDirectory.resolve("SORT-OUT.DAT");
        Files.write(input, "03CCC01AAA02BBB".getBytes(StandardCharsets.US_ASCII));
        String inputPath = input.toString().replace('\\', '/');
        String outputPath = output.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("SORTDEMO.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. SORTDEMO.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT SORT-FILE ASSIGN TO "SORTWORK".
                    SELECT IN-FILE ASSIGN TO "%s"
                        ORGANIZATION SEQUENTIAL.
                    SELECT OUT-FILE ASSIGN TO "%s"
                        ORGANIZATION SEQUENTIAL.
                DATA DIVISION.
                FILE SECTION.
                SD SORT-FILE.
                01 SORT-REC.
                   05 SORT-KEY PIC X(2).
                   05 SORT-DATA PIC X(3).
                FD IN-FILE.
                01 IN-REC PIC X(5).
                FD OUT-FILE.
                01 OUT-REC PIC X(5).
                PROCEDURE DIVISION.
                MAIN.
                    SORT SORT-FILE ON ASCENDING KEY SORT-KEY
                        USING IN-FILE
                        GIVING OUT-FILE.
                    OPEN INPUT OUT-FILE.
                    READ OUT-FILE AT END DISPLAY "EOF" END-READ.
                    DISPLAY "R1=" OUT-REC.
                    READ OUT-FILE AT END DISPLAY "EOF" END-READ.
                    DISPLAY "R2=" OUT-REC.
                    READ OUT-FILE AT END DISPLAY "EOF" END-READ.
                    DISPLAY "R3=" OUT-REC.
                    CLOSE OUT-FILE.
                    STOP RUN.
                """, inputPath, outputPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-sort"));

        assertThat(run(result)).isEqualTo(
                "R1=01AAA\n"
                        + "R2=02BBB\n"
                        + "R3=03CCC\n");
    }

    @Test
    void sortSupportsMultipleUsingFiles() throws Exception {
        Path input1 = tempDirectory.resolve("SORT-MULTI1.DAT");
        Path input2 = tempDirectory.resolve("SORT-MULTI2.DAT");
        Path output = tempDirectory.resolve("SORT-MULTI-OUT.DAT");
        Files.write(input1, "03CCC01AAA".getBytes(StandardCharsets.US_ASCII));
        Files.write(input2, "05EEE02BBB04DDD".getBytes(StandardCharsets.US_ASCII));
        String inputPath1 = input1.toString().replace('\\', '/');
        String inputPath2 = input2.toString().replace('\\', '/');
        String outputPath = output.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("SORTMULTI.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. SORTMULTI.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT IN-FILE-1 ASSIGN TO "%s"
                        ORGANIZATION SEQUENTIAL.
                    SELECT IN-FILE-2 ASSIGN TO "%s"
                        ORGANIZATION SEQUENTIAL.
                    SELECT OUT-FILE ASSIGN TO "%s"
                        ORGANIZATION SEQUENTIAL.
                DATA DIVISION.
                FILE SECTION.
                SD SORT-FILE.
                01 SORT-REC.
                   05 SORT-KEY PIC X(2).
                   05 SORT-DATA PIC X(3).
                FD IN-FILE-1.
                01 IN-REC-1 PIC X(5).
                FD IN-FILE-2.
                01 IN-REC-2 PIC X(5).
                FD OUT-FILE.
                01 OUT-REC PIC X(5).
                PROCEDURE DIVISION.
                MAIN.
                    SORT SORT-FILE ON ASCENDING KEY SORT-KEY
                        USING IN-FILE-1 IN-FILE-2
                        GIVING OUT-FILE.
                    OPEN INPUT OUT-FILE.
                    PERFORM 5 TIMES
                        READ OUT-FILE AT END DISPLAY "EOF" END-READ
                        DISPLAY OUT-REC
                    END-PERFORM.
                    CLOSE OUT-FILE.
                    STOP RUN.
                """, inputPath1, inputPath2, outputPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-sort-multi"));

        assertThat(run(result)).isEqualTo(
                "01AAA\n02BBB\n03CCC\n04DDD\n05EEE\n");
    }

    @Test
    void sortReportsMissingUsingFile() throws Exception {
        Path missing = tempDirectory.resolve("SORT-MISSING.DAT");
        Path output = tempDirectory.resolve("SORT-MISSING-OUT.DAT");
        String missingPath = missing.toString().replace('\\', '/');
        String outputPath = output.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("SORTMISS.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. SORTMISS.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT IN-FILE ASSIGN TO "%s"
                        ORGANIZATION SEQUENTIAL.
                    SELECT OUT-FILE ASSIGN TO "%s"
                        ORGANIZATION SEQUENTIAL.
                DATA DIVISION.
                FILE SECTION.
                SD SORT-FILE.
                01 SORT-REC PIC X(5).
                FD IN-FILE.
                01 IN-REC PIC X(5).
                FD OUT-FILE.
                01 OUT-REC PIC X(5).
                PROCEDURE DIVISION.
                MAIN.
                    SORT SORT-FILE ON ASCENDING KEY SORT-REC
                        USING IN-FILE
                        GIVING OUT-FILE.
                    STOP RUN.
                """, missingPath, outputPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-sort-missing"));

        assertThatThrownBy(() -> run(result))
                .isInstanceOf(CobolFileException.class)
                .hasMessageContaining("35");
    }

    @Test
    void sortsWithInputAndOutputProcedures() throws Exception {
        Path output = tempDirectory.resolve("SORTPROC-OUT.DAT");
        String outputPath = output.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("SORTPROC.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. SORTPROC.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT OUT-FILE ASSIGN TO "%s"
                        ORGANIZATION SEQUENTIAL.
                DATA DIVISION.
                FILE SECTION.
                SD SORT-FILE.
                01 SORT-REC.
                   05 SORT-KEY PIC X(2).
                   05 SORT-DATA PIC X(3).
                FD OUT-FILE.
                01 OUT-REC PIC X(5).
                WORKING-STORAGE SECTION.
                01 WS-EOF PIC X VALUE "N".
                01 WS-LINE PIC X(5).
                01 WS-LINES OCCURS 2 TIMES PIC X(5).
                PROCEDURE DIVISION.
                MAIN.
                    SORT SORT-FILE
                        ON ASCENDING KEY SORT-KEY
                        INPUT PROCEDURE IS BUILD-INPUT
                        OUTPUT PROCEDURE IS WRITE-OUTPUT.
                    OPEN INPUT OUT-FILE.
                    READ OUT-FILE AT END DISPLAY "EOF" END-READ.
                    DISPLAY "R1=" OUT-REC.
                    READ OUT-FILE AT END DISPLAY "EOF" END-READ.
                    DISPLAY "R2=" OUT-REC.
                    READ OUT-FILE AT END DISPLAY "EOF" END-READ.
                    DISPLAY "R3=" OUT-REC.
                    CLOSE OUT-FILE.
                    STOP RUN.
                BUILD-INPUT.
                    MOVE "03CCC" TO WS-LINE.
                    RELEASE SORT-REC FROM WS-LINE.
                    MOVE "01AAA" TO SORT-REC.
                    RELEASE SORT-REC.
                    MOVE "02BBB" TO SORT-REC.
                    RELEASE SORT-REC.
                WRITE-OUTPUT.
                    OPEN OUTPUT OUT-FILE.
                    MOVE "N" TO WS-EOF.
                    PERFORM UNTIL WS-EOF = "Y"
                        RETURN SORT-FILE INTO WS-LINES(1)
                            AT END MOVE "Y" TO WS-EOF
                        END-RETURN
                        IF WS-EOF = "N"
                            MOVE WS-LINES(1) TO OUT-REC
                            WRITE OUT-REC
                        END-IF
                    END-PERFORM.
                    CLOSE OUT-FILE.
                """, outputPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-sort-proc"));

        assertThat(run(result)).isEqualTo(
                "R1=01AAA\n"
                        + "R2=02BBB\n"
                        + "R3=03CCC\n");
    }

    @Test
    void sortRangeHandlesGoToAndEndAbbreviation() throws Exception {
        Path source = tempDirectory.resolve("SORTRANGE.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. SORTRANGE.
                DATA DIVISION.
                FILE SECTION.
                SD SORT-FILE.
                01 SORT-REC.
                   05 SORT-KEY PIC X(2).
                   05 SORT-DATA PIC X(3).
                WORKING-STORAGE SECTION.
                01 WS-LINE PIC X(5).
                PROCEDURE DIVISION.
                MAIN.
                    SORT SORT-FILE
                        DESCENDING KEY SORT-KEY
                        INPUT PROCEDURE IS BUILD-INPUT THRU BUILD-EXIT
                        OUTPUT PROCEDURE IS WRITE-OUTPUT THRU WRITE-EXIT.
                    DISPLAY "DONE".
                    STOP RUN.
                BUILD-INPUT.
                    MOVE "01AAA" TO SORT-REC.
                    RELEASE SORT-REC.
                    MOVE "03CCC" TO SORT-REC.
                    RELEASE SORT-REC.
                    GO TO BUILD-EXIT.
                    MOVE "99ZZZ" TO SORT-REC.
                    RELEASE SORT-REC.
                BUILD-EXIT.
                    EXIT.
                WRITE-OUTPUT.
                    RETURN SORT-FILE INTO WS-LINE.
                    DISPLAY "1=" WS-LINE.
                    RETURN SORT-FILE INTO WS-LINE.
                    DISPLAY "2=" WS-LINE.
                    RETURN SORT-FILE INTO WS-LINE
                        END DISPLAY "AFTER".
                    GO TO WRITE-EXIT.
                    DISPLAY "SKIPPED".
                WRITE-EXIT.
                    EXIT.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-sort-range"));

        assertThat(run(result)).isEqualTo(
                "1=03CCC\n"
                        + "2=01AAA\n"
                        + "AFTER\n"
                        + "DONE\n");
    }

    @Test
    void sortComparesNumericKeysNumerically() throws Exception {
        Path source = tempDirectory.resolve("SORTNUM.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. SORTNUM.
                DATA DIVISION.
                FILE SECTION.
                SD SORT-FILE.
                01 SORT-REC.
                   05 SORT-NUM PIC S9(4) COMP.
                   05 SORT-TXT PIC X(3).
                WORKING-STORAGE SECTION.
                01 WS-EOF PIC X VALUE "N".
                PROCEDURE DIVISION.
                MAIN.
                    SORT SORT-FILE
                        ASCENDING SORT-NUM
                        INPUT PROCEDURE IS BUILD-INPUT
                        OUTPUT PROCEDURE IS SHOW-OUTPUT.
                    STOP RUN.
                BUILD-INPUT.
                    MOVE 5 TO SORT-NUM.
                    MOVE "B" TO SORT-TXT.
                    RELEASE SORT-REC.
                    MOVE -20 TO SORT-NUM.
                    MOVE "A" TO SORT-TXT.
                    RELEASE SORT-REC.
                SHOW-OUTPUT.
                    PERFORM UNTIL WS-EOF = "Y"
                        RETURN SORT-FILE
                            AT END MOVE "Y" TO WS-EOF
                        END-RETURN
                        IF WS-EOF = "N"
                            DISPLAY SORT-NUM
                        END-IF
                    END-PERFORM.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-sort-num"));

        assertThat(run(result)).isEqualTo("-0020\n0005\n");
    }

    @Test
    void sameRecordAreaSharesStorageBetweenSortAndFile() throws Exception {
        Path input = tempDirectory.resolve("SAMEREC.DAT");
        Files.write(input, "HELLO".getBytes(StandardCharsets.US_ASCII));
        Path source = tempDirectory.resolve("SAMEREC.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. SAMEREC.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT IN-FILE ASSIGN TO "%s"
                        ORGANIZATION SEQUENTIAL.
                I-O-CONTROL.
                    SAME RECORD AREA FOR SORT-FILE IN-FILE.
                DATA DIVISION.
                FILE SECTION.
                FD IN-FILE.
                01 IN-REC PIC X(5).
                SD SORT-FILE.
                01 SORT-REC PIC X(5).
                PROCEDURE DIVISION.
                MAIN.
                    SORT SORT-FILE
                        ASCENDING SORT-REC
                        INPUT PROCEDURE IS BUILD-INPUT
                        OUTPUT PROCEDURE IS SHOW-OUTPUT.
                    STOP RUN.
                BUILD-INPUT.
                    OPEN INPUT IN-FILE.
                    READ IN-FILE AT END GO TO BUILD-EXIT.
                    RELEASE SORT-REC.
                    CLOSE IN-FILE.
                BUILD-EXIT.
                    EXIT.
                SHOW-OUTPUT.
                    RETURN SORT-FILE AT END GO TO SHOW-EXIT.
                    DISPLAY SORT-REC.
                SHOW-EXIT.
                    EXIT.
                """, input.toString().replace('\\', '/')), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-same-rec"));

        assertThat(run(result)).isEqualTo("HELLO\n");
    }

    @Test
    void sortGivingWritesEveryListedFile() throws Exception {
        Path out1 = tempDirectory.resolve("GIVE1.DAT");
        Path out2 = tempDirectory.resolve("GIVE2.DAT");
        Path source = tempDirectory.resolve("SORTGIVE.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. SORTGIVE.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT OUT-1 ASSIGN TO "%s"
                        ORGANIZATION SEQUENTIAL.
                    SELECT OUT-2 ASSIGN TO "%s"
                        ORGANIZATION SEQUENTIAL.
                DATA DIVISION.
                FILE SECTION.
                SD SORT-FILE.
                01 SORT-REC PIC X(5).
                FD OUT-1.
                01 OUT-REC-1 PIC X(5).
                FD OUT-2.
                01 OUT-REC-2 PIC X(5).
                PROCEDURE DIVISION.
                MAIN.
                    SORT SORT-FILE
                        ASCENDING SORT-REC
                        INPUT PROCEDURE IS BUILD-INPUT
                        GIVING OUT-1 OUT-2.
                    OPEN INPUT OUT-1.
                    READ OUT-1 AT END DISPLAY "EOF1".
                    DISPLAY OUT-REC-1.
                    CLOSE OUT-1.
                    OPEN INPUT OUT-2.
                    READ OUT-2 AT END DISPLAY "EOF2".
                    DISPLAY OUT-REC-2.
                    CLOSE OUT-2.
                    STOP RUN.
                BUILD-INPUT.
                    MOVE "BBBBB" TO SORT-REC.
                    RELEASE SORT-REC.
                    MOVE "AAAAA" TO SORT-REC.
                    RELEASE SORT-REC.
                """, out1.toString().replace('\\', '/'),
                out2.toString().replace('\\', '/')), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-sort-give"));

        assertThat(run(result)).isEqualTo("AAAAA\nAAAAA\n");
    }

    @Test
    void closeReelLeavesSequentialFileOpen() throws Exception {
        Path output = tempDirectory.resolve("REEL.DAT");
        Path source = tempDirectory.resolve("REELDEMO.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. REELDEMO.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT OUT-FILE ASSIGN TO "%s"
                        ORGANIZATION SEQUENTIAL.
                DATA DIVISION.
                FILE SECTION.
                FD OUT-FILE.
                01 OUT-REC PIC X(5).
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT OUT-FILE.
                    MOVE "AAAAA" TO OUT-REC.
                    WRITE OUT-REC.
                    CLOSE OUT-FILE REEL.
                    MOVE "BBBBB" TO OUT-REC.
                    WRITE OUT-REC.
                    CLOSE OUT-FILE.
                    OPEN INPUT OUT-FILE.
                    READ OUT-FILE AT END DISPLAY "EOF".
                    DISPLAY OUT-REC.
                    READ OUT-FILE AT END DISPLAY "EOF".
                    DISPLAY OUT-REC.
                    CLOSE OUT-FILE.
                    STOP RUN.
                """, output.toString().replace('\\', '/')), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-reel"));

        assertThat(run(result)).isEqualTo("AAAAA\nBBBBB\n");
    }

    @Test
    void returnRecordIntoPopulatesTarget() throws Exception {
        Path source = tempDirectory.resolve("SORTRETINTO.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. SORTRETINTO.
                DATA DIVISION.
                FILE SECTION.
                SD SORT-FILE.
                01 SORT-REC PIC X(5).
                WORKING-STORAGE SECTION.
                01 WS-LINE PIC X(5).
                PROCEDURE DIVISION.
                MAIN.
                    SORT SORT-FILE
                        ASCENDING SORT-REC
                        INPUT PROCEDURE IS BUILD-INPUT
                        OUTPUT PROCEDURE IS SHOW-OUTPUT.
                    STOP RUN.
                BUILD-INPUT.
                    MOVE "HELLO" TO SORT-REC.
                    RELEASE SORT-REC.
                SHOW-OUTPUT.
                    RETURN SORT-FILE RECORD INTO WS-LINE
                        AT END GO TO SHOW-EXIT.
                    DISPLAY WS-LINE.
                SHOW-EXIT.
                    EXIT.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-sort-ret-into"));

        assertThat(run(result)).isEqualTo("HELLO\n");
    }

    @Test
    void readEndAbbreviationRunsAtEndStatements() throws Exception {
        Path input = tempDirectory.resolve("READEND.DAT");
        Files.write(input, "FIRST".getBytes(StandardCharsets.US_ASCII));
        Path source = tempDirectory.resolve("READEND.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. READEND.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT IN-FILE ASSIGN TO "%s"
                        ORGANIZATION SEQUENTIAL.
                DATA DIVISION.
                FILE SECTION.
                FD IN-FILE.
                01 IN-REC PIC X(5).
                PROCEDURE DIVISION.
                MAIN.
                    OPEN INPUT IN-FILE.
                    READ IN-FILE AT END DISPLAY "UNEXPECTED".
                    DISPLAY IN-REC.
                    READ IN-FILE END DISPLAY "EOF".
                    CLOSE IN-FILE.
                    STOP RUN.
                """, input.toString().replace('\\', '/')), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-read-end"));

        assertThat(run(result)).isEqualTo("FIRST\nEOF\n");
    }

    @Test
    void mergesSequentialFilesByKey() throws Exception {
        Path first = tempDirectory.resolve("MERGE-1.DAT");
        Path second = tempDirectory.resolve("MERGE-2.DAT");
        Path output = tempDirectory.resolve("MERGE-OUT.DAT");
        Files.write(first, "01AAA03CCC".getBytes(StandardCharsets.US_ASCII));
        Files.write(second, "02BBB04DDD".getBytes(StandardCharsets.US_ASCII));
        String firstPath = first.toString().replace('\\', '/');
        String secondPath = second.toString().replace('\\', '/');
        String outputPath = output.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("MERGEDEMO.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. MERGEDEMO.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT IN-1 ASSIGN TO "%s"
                        ORGANIZATION SEQUENTIAL.
                    SELECT IN-2 ASSIGN TO "%s"
                        ORGANIZATION SEQUENTIAL.
                    SELECT OUT-FILE ASSIGN TO "%s"
                        ORGANIZATION SEQUENTIAL.
                DATA DIVISION.
                FILE SECTION.
                SD MERGE-FILE.
                01 MERGE-REC.
                   05 MERGE-KEY PIC X(2).
                   05 MERGE-DATA PIC X(3).
                FD IN-1.
                01 IN-1-REC PIC X(5).
                FD IN-2.
                01 IN-2-REC PIC X(5).
                FD OUT-FILE.
                01 OUT-REC PIC X(5).
                PROCEDURE DIVISION.
                MAIN.
                    MERGE MERGE-FILE ON ASCENDING KEY MERGE-KEY
                        USING IN-1 IN-2
                        GIVING OUT-FILE.
                    OPEN INPUT OUT-FILE.
                    READ OUT-FILE AT END DISPLAY "EOF" END-READ.
                    DISPLAY "R1=" OUT-REC.
                    READ OUT-FILE AT END DISPLAY "EOF" END-READ.
                    DISPLAY "R2=" OUT-REC.
                    READ OUT-FILE AT END DISPLAY "EOF" END-READ.
                    DISPLAY "R3=" OUT-REC.
                    READ OUT-FILE AT END DISPLAY "EOF" END-READ.
                    DISPLAY "R4=" OUT-REC.
                    CLOSE OUT-FILE.
                    STOP RUN.
                """, firstPath, secondPath, outputPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-merge"));

        assertThat(run(result)).isEqualTo(
                "R1=01AAA\n"
                        + "R2=02BBB\n"
                        + "R3=03CCC\n"
                        + "R4=04DDD\n");
    }

    @Test
    void mergesWithOutputProcedure() throws Exception {
        Path first = tempDirectory.resolve("MERGEP-1.DAT");
        Path second = tempDirectory.resolve("MERGEP-2.DAT");
        Path output = tempDirectory.resolve("MERGEP-OUT.DAT");
        Files.write(first, "01AAA03CCC".getBytes(StandardCharsets.US_ASCII));
        Files.write(second, "02BBB04DDD".getBytes(StandardCharsets.US_ASCII));
        String firstPath = first.toString().replace('\\', '/');
        String secondPath = second.toString().replace('\\', '/');
        String outputPath = output.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("MERGEPROC.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. MERGEPROC.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT IN-1 ASSIGN TO "%s"
                        ORGANIZATION SEQUENTIAL.
                    SELECT IN-2 ASSIGN TO "%s"
                        ORGANIZATION SEQUENTIAL.
                    SELECT OUT-FILE ASSIGN TO "%s"
                        ORGANIZATION SEQUENTIAL.
                DATA DIVISION.
                FILE SECTION.
                SD MERGE-FILE.
                01 MERGE-REC.
                   05 MERGE-KEY PIC X(2).
                   05 MERGE-DATA PIC X(3).
                FD IN-1.
                01 IN-1-REC PIC X(5).
                FD IN-2.
                01 IN-2-REC PIC X(5).
                FD OUT-FILE.
                01 OUT-REC PIC X(5).
                WORKING-STORAGE SECTION.
                01 WS-EOF PIC X VALUE "N".
                PROCEDURE DIVISION.
                MAIN.
                    MERGE MERGE-FILE ON ASCENDING KEY MERGE-KEY
                        USING IN-1 IN-2
                        OUTPUT PROCEDURE IS WRITE-MERGED.
                    OPEN INPUT OUT-FILE.
                    READ OUT-FILE AT END DISPLAY "EOF" END-READ.
                    DISPLAY "R1=" OUT-REC.
                    READ OUT-FILE AT END DISPLAY "EOF" END-READ.
                    DISPLAY "R2=" OUT-REC.
                    READ OUT-FILE AT END DISPLAY "EOF" END-READ.
                    DISPLAY "R3=" OUT-REC.
                    READ OUT-FILE AT END DISPLAY "EOF" END-READ.
                    DISPLAY "R4=" OUT-REC.
                    CLOSE OUT-FILE.
                    STOP RUN.
                WRITE-MERGED.
                    OPEN OUTPUT OUT-FILE.
                    MOVE "N" TO WS-EOF.
                    PERFORM UNTIL WS-EOF = "Y"
                        RETURN MERGE-FILE
                            AT END MOVE "Y" TO WS-EOF
                        END-RETURN
                        IF WS-EOF = "N"
                            MOVE MERGE-REC TO OUT-REC
                            WRITE OUT-REC
                        END-IF
                    END-PERFORM.
                    CLOSE OUT-FILE.
                """, firstPath, secondPath, outputPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-merge-proc"));

        assertThat(run(result)).isEqualTo(
                "R1=01AAA\n"
                        + "R2=02BBB\n"
                        + "R3=03CCC\n"
                        + "R4=04DDD\n");
    }

    @Test
    void nextSentenceSkipsTheRestOfTheSentence() throws Exception {
        Path source = tempDirectory.resolve("NEXTSENT.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. NEXTSENT.
                PROCEDURE DIVISION.
                MAIN.
                    IF 1 = 1 THEN
                        DISPLAY "BEFORE"
                        NEXT SENTENCE
                        DISPLAY "SKIPPED"
                    END-IF.
                    DISPLAY "AFTER".
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-next-sentence"));

        assertThat(run(result)).isEqualTo("BEFORE\nAFTER\n");
    }

    @Test
    void indexedStartAndReadNext() throws Exception {
        Path dataFile = tempDirectory.resolve("INDEXED-NEXT.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("INDEXEDNEXT.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. INDEXEDNEXT.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT OUT-FILE ASSIGN TO "%s"
                        ORGANIZATION INDEXED
                        RECORD KEY IS OUT-KEY.
                    SELECT IN-FILE ASSIGN TO "%s"
                        ORGANIZATION INDEXED
                        RECORD KEY IS IN-KEY.
                DATA DIVISION.
                FILE SECTION.
                FD OUT-FILE.
                01 OUT-REC.
                   05 OUT-KEY PIC X(2).
                   05 OUT-DATA PIC X(3).
                FD IN-FILE.
                01 IN-REC.
                   05 IN-KEY PIC X(2).
                   05 IN-DATA PIC X(3).
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT OUT-FILE.
                    MOVE "01" TO OUT-KEY.
                    MOVE "AAA" TO OUT-DATA.
                    WRITE OUT-REC.
                    MOVE "02" TO OUT-KEY.
                    MOVE "BBB" TO OUT-DATA.
                    WRITE OUT-REC.
                    MOVE "03" TO OUT-KEY.
                    MOVE "CCC" TO OUT-DATA.
                    WRITE OUT-REC.
                    CLOSE OUT-FILE.
                    OPEN INPUT IN-FILE.
                    MOVE "02" TO IN-KEY.
                    START IN-FILE KEY IS = IN-KEY
                        INVALID KEY DISPLAY "START-INVALID"
                    END-START.
                    READ IN-FILE NEXT
                        AT END DISPLAY "EOF"
                    END-READ.
                    DISPLAY "NEXT=" IN-DATA.
                    CLOSE IN-FILE.
                    STOP RUN.
                """, dataPath, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-indexed-next"));

        assertThat(run(result)).isEqualTo("NEXT=BBB\n");
    }

    @Test
    void supportsStartKeyComparisons() throws Exception {
        Path dataFile = tempDirectory.resolve("STARTCMB.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("STARTCMB.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. STARTCMB.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT FILE-A ASSIGN TO "%s"
                        ORGANIZATION INDEXED
                        RECORD KEY IS A-KEY.
                DATA DIVISION.
                FILE SECTION.
                FD FILE-A.
                01 A-REC.
                   05 A-KEY PIC X(2).
                   05 A-DATA PIC X(3).
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT FILE-A.
                    MOVE "10" TO A-KEY.
                    MOVE "AAA" TO A-DATA.
                    WRITE A-REC.
                    MOVE "20" TO A-KEY.
                    MOVE "BBB" TO A-DATA.
                    WRITE A-REC.
                    MOVE "30" TO A-KEY.
                    MOVE "CCC" TO A-DATA.
                    WRITE A-REC.
                    MOVE "40" TO A-KEY.
                    MOVE "DDD" TO A-DATA.
                    WRITE A-REC.
                    CLOSE FILE-A.
                    OPEN INPUT FILE-A.
                    MOVE "25" TO A-KEY.
                    START FILE-A KEY IS GREATER THAN A-KEY
                        INVALID KEY DISPLAY "NF-GT"
                    END-START.
                    READ FILE-A NEXT
                        AT END DISPLAY "EOF-GT"
                    END-READ.
                    DISPLAY "GT=" A-KEY.
                    MOVE "25" TO A-KEY.
                    START FILE-A KEY IS LESS THAN A-KEY
                        INVALID KEY DISPLAY "NF-LT"
                    END-START.
                    READ FILE-A NEXT
                        AT END DISPLAY "EOF-LT"
                    END-READ.
                    DISPLAY "LT=" A-KEY.
                    MOVE "20" TO A-KEY.
                    START FILE-A KEY IS GREATER THAN OR EQUAL TO A-KEY
                        INVALID KEY DISPLAY "NF-GE"
                    END-START.
                    READ FILE-A NEXT
                        AT END DISPLAY "EOF-GE"
                    END-READ.
                    DISPLAY "GE=" A-KEY.
                    MOVE "20" TO A-KEY.
                    START FILE-A KEY IS LESS THAN OR EQUAL TO A-KEY
                        INVALID KEY DISPLAY "NF-LE"
                    END-START.
                    READ FILE-A NEXT
                        AT END DISPLAY "EOF-LE"
                    END-READ.
                    DISPLAY "LE=" A-KEY.
                    MOVE "40" TO A-KEY.
                    START FILE-A KEY IS GREATER THAN A-KEY
                        INVALID KEY DISPLAY "NF-GT2"
                    END-START.
                    MOVE "10" TO A-KEY.
                    START FILE-A KEY IS LESS THAN A-KEY
                        INVALID KEY DISPLAY "NF-LT2"
                    END-START.
                    CLOSE FILE-A.
                    STOP RUN.
                """, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-start-cmp"));

        assertThat(run(result)).isEqualTo(
                "GT=30\n"
                        + "LT=20\n"
                        + "GE=20\n"
                        + "LE=20\n"
                        + "NF-GT2\n"
                        + "NF-LT2\n");
    }

    @Test
    void supportsIndexedSequentialAccessMode() throws Exception {
        Path dataFile = tempDirectory.resolve("INDEXSEQ.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("INDEXSEQ.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. INDEXSEQ.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT FILE-A ASSIGN TO "%s"
                        ORGANIZATION INDEXED
                        ACCESS MODE SEQUENTIAL
                        RECORD KEY IS A-KEY.
                DATA DIVISION.
                FILE SECTION.
                FD FILE-A.
                01 A-REC.
                   05 A-KEY PIC X(2).
                   05 A-DATA PIC X(3).
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT FILE-A.
                    MOVE "01" TO A-KEY.
                    MOVE "AAA" TO A-DATA.
                    WRITE A-REC.
                    MOVE "02" TO A-KEY.
                    MOVE "BBB" TO A-DATA.
                    WRITE A-REC.
                    MOVE "03" TO A-KEY.
                    MOVE "CCC" TO A-DATA.
                    WRITE A-REC.
                    CLOSE FILE-A.
                    OPEN INPUT FILE-A.
                    READ FILE-A AT END DISPLAY "EOF1" END-READ.
                    DISPLAY "R1=" A-KEY.
                    READ FILE-A AT END DISPLAY "EOF2" END-READ.
                    DISPLAY "R2=" A-KEY.
                    READ FILE-A AT END DISPLAY "EOF3" END-READ.
                    DISPLAY "R3=" A-KEY.
                    READ FILE-A AT END DISPLAY "EOF4" END-READ.
                    CLOSE FILE-A.
                    STOP RUN.
                """, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-indexed-seq"));

        assertThat(run(result)).isEqualTo(
                "R1=01\n"
                        + "R2=02\n"
                        + "R3=03\n"
                        + "EOF4\n");
    }

    @Test
    void indexedRewriteAndDelete() throws Exception {
        Path dataFile = tempDirectory.resolve("INDEXED-UPDATE.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("INDEXEDUPDATE.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. INDEXEDUPDATE.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT FILE-A ASSIGN TO "%s"
                        ORGANIZATION INDEXED
                        ACCESS MODE DYNAMIC
                        RECORD KEY IS A-KEY.
                DATA DIVISION.
                FILE SECTION.
                FD FILE-A.
                01 A-REC.
                   05 A-KEY PIC X(2).
                   05 A-DATA PIC X(3).
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT FILE-A.
                    MOVE "01" TO A-KEY.
                    MOVE "AAA" TO A-DATA.
                    WRITE A-REC.
                    MOVE "02" TO A-KEY.
                    MOVE "BBB" TO A-DATA.
                    WRITE A-REC.
                    CLOSE FILE-A.
                    OPEN I-O FILE-A.
                    MOVE "01" TO A-KEY.
                    MOVE "XXX" TO A-DATA.
                    REWRITE A-REC.
                    MOVE "02" TO A-KEY.
                    DELETE FILE-A.
                    CLOSE FILE-A.
                    OPEN INPUT FILE-A.
                    MOVE "01" TO A-KEY.
                    READ FILE-A
                        INVALID KEY DISPLAY "INVALID"
                    END-READ.
                    DISPLAY "DATA=" A-DATA.
                    MOVE "02" TO A-KEY.
                    READ FILE-A
                        INVALID KEY DISPLAY "INVALID"
                    END-READ.
                    CLOSE FILE-A.
                    STOP RUN.
                """, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-indexed-update"));

        assertThat(run(result)).isEqualTo(
                "DATA=XXX\n"
                        + "INVALID\n");
    }

    @Test
    void readsAndWritesAlternateKeys() throws Exception {
        Path dataFile = tempDirectory.resolve("INDEXED-ALT.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("INDEXEDALT.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. INDEXEDALT.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT FILE-A ASSIGN TO "%s"
                        ORGANIZATION INDEXED
                        RECORD KEY IS A-KEY
                        ALTERNATE RECORD KEY IS A-ALT WITH DUPLICATES
                        ALTERNATE RECORD KEY IS A-CODE.
                DATA DIVISION.
                FILE SECTION.
                FD FILE-A.
                01 A-REC.
                   05 A-KEY PIC X(2).
                   05 A-ALT PIC X(2).
                   05 A-CODE PIC X(2).
                   05 A-DATA PIC X(3).
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT FILE-A.
                    MOVE "01" TO A-KEY.
                    MOVE "AA" TO A-ALT.
                    MOVE "X" TO A-CODE.
                    MOVE "001" TO A-DATA.
                    WRITE A-REC.
                    MOVE "02" TO A-KEY.
                    MOVE "BB" TO A-ALT.
                    MOVE "Y" TO A-CODE.
                    MOVE "002" TO A-DATA.
                    WRITE A-REC.
                    MOVE "03" TO A-KEY.
                    MOVE "AA" TO A-ALT.
                    MOVE "Z" TO A-CODE.
                    MOVE "003" TO A-DATA.
                    WRITE A-REC.
                    MOVE "04" TO A-KEY.
                    MOVE "CC" TO A-ALT.
                    MOVE "X" TO A-CODE.
                    MOVE "004" TO A-DATA.
                    WRITE A-REC
                        INVALID KEY DISPLAY "DUP-CODE"
                    END-WRITE.
                    CLOSE FILE-A.
                    OPEN INPUT FILE-A.
                    MOVE "AA" TO A-ALT.
                    READ FILE-A KEY IS A-ALT
                        INVALID KEY DISPLAY "INVALID-ALT"
                    END-READ.
                    DISPLAY "ALT=" A-KEY ":" A-DATA.
                    READ FILE-A NEXT
                        AT END DISPLAY "EOF"
                    END-READ.
                    DISPLAY "NEXT=" A-KEY.
                    MOVE "BB" TO A-ALT.
                    START FILE-A KEY IS = A-ALT
                        INVALID KEY DISPLAY "START-INVALID"
                    END-START.
                    READ FILE-A NEXT
                        AT END DISPLAY "EOF"
                    END-READ.
                    DISPLAY "START=" A-KEY.
                    MOVE "Y" TO A-CODE.
                    READ FILE-A KEY IS A-CODE
                        INVALID KEY DISPLAY "INVALID-CODE"
                    END-READ.
                    DISPLAY "CODE=" A-KEY.
                    CLOSE FILE-A.
                    OPEN INPUT FILE-A.
                    MOVE "AA" TO A-ALT.
                    READ FILE-A KEY IS A-ALT
                        INVALID KEY DISPLAY "INVALID-ALT"
                    END-READ.
                    DISPLAY "PERSIST=" A-KEY.
                    CLOSE FILE-A.
                    STOP RUN.
                """, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-indexed-alt"));

        assertThat(run(result)).isEqualTo(
                "DUP-CODE\n"
                        + "ALT=01:001\n"
                        + "NEXT=03\n"
                        + "START=02\n"
                        + "CODE=02\n"
                        + "PERSIST=01\n");
        assertThat(tempDirectory.resolve("INDEXED-ALT.DAT.idx")).isRegularFile();
        assertThat(tempDirectory.resolve("INDEXED-ALT.DAT.alt1.idx")).isRegularFile();
        assertThat(tempDirectory.resolve("INDEXED-ALT.DAT.alt2.idx")).isRegularFile();
    }

    @Test
    void rewritesAndDeletesAlternateKeyEntries() throws Exception {
        Path dataFile = tempDirectory.resolve("INDEXED-ALT-UPD.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("INDEXEDALTUPD.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. INDEXEDALTUPD.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT FILE-A ASSIGN TO "%s"
                        ORGANIZATION INDEXED
                        ACCESS MODE DYNAMIC
                        RECORD KEY IS A-KEY
                        ALTERNATE RECORD KEY IS A-ALT WITH DUPLICATES
                        ALTERNATE RECORD KEY IS A-CODE.
                DATA DIVISION.
                FILE SECTION.
                FD FILE-A.
                01 A-REC.
                   05 A-KEY PIC X(2).
                   05 A-ALT PIC X(2).
                   05 A-CODE PIC X(2).
                   05 A-DATA PIC X(3).
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT FILE-A.
                    MOVE "01" TO A-KEY.
                    MOVE "AA" TO A-ALT.
                    MOVE "X" TO A-CODE.
                    MOVE "001" TO A-DATA.
                    WRITE A-REC.
                    MOVE "02" TO A-KEY.
                    MOVE "BB" TO A-ALT.
                    MOVE "Y" TO A-CODE.
                    MOVE "002" TO A-DATA.
                    WRITE A-REC.
                    MOVE "03" TO A-KEY.
                    MOVE "CC" TO A-ALT.
                    MOVE "Z" TO A-CODE.
                    MOVE "003" TO A-DATA.
                    WRITE A-REC.
                    CLOSE FILE-A.
                    OPEN I-O FILE-A.
                    MOVE "01" TO A-KEY.
                    MOVE "XX" TO A-ALT.
                    MOVE "W" TO A-CODE.
                    MOVE "999" TO A-DATA.
                    REWRITE A-REC.
                    MOVE "AA" TO A-ALT.
                    READ FILE-A KEY IS A-ALT
                        INVALID KEY DISPLAY "OLD-ALT"
                    END-READ.
                    MOVE "XX" TO A-ALT.
                    READ FILE-A KEY IS A-ALT
                        INVALID KEY DISPLAY "NEW-ALT"
                    END-READ.
                    DISPLAY "REWRITTEN=" A-KEY ":" A-DATA.
                    MOVE "X" TO A-CODE.
                    READ FILE-A KEY IS A-CODE
                        INVALID KEY DISPLAY "OLD-CODE"
                    END-READ.
                    MOVE "02" TO A-KEY.
                    MOVE "BB" TO A-ALT.
                    MOVE "W" TO A-CODE.
                    MOVE "222" TO A-DATA.
                    REWRITE A-REC
                        INVALID KEY DISPLAY "DUP-REWRITE"
                    END-REWRITE.
                    MOVE "02" TO A-KEY.
                    MOVE "Y" TO A-CODE.
                    READ FILE-A KEY IS A-CODE
                        INVALID KEY DISPLAY "CODE-LOST"
                    END-READ.
                    DISPLAY "UNCHANGED=" A-DATA.
                    MOVE "03" TO A-KEY.
                    DELETE FILE-A
                        INVALID KEY DISPLAY "DELETE-INVALID"
                    END-DELETE.
                    MOVE "CC" TO A-ALT.
                    READ FILE-A KEY IS A-ALT
                        INVALID KEY DISPLAY "DELETED-ALT"
                    END-READ.
                    CLOSE FILE-A.
                    STOP RUN.
                """, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-indexed-alt-upd"));

        assertThat(run(result)).isEqualTo(
                "OLD-ALT\n"
                        + "REWRITTEN=01:999\n"
                        + "OLD-CODE\n"
                        + "DUP-REWRITE\n"
                        + "UNCHANGED=002\n"
                        + "DELETED-ALT\n");
    }

    @Test
    void writesAndReadsRelativeFile() throws Exception {
        Path dataFile = tempDirectory.resolve("RELATIVE.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("RELATIVE.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. RELATIVE.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT OUT-FILE ASSIGN TO "%s"
                        ORGANIZATION RELATIVE
                        ACCESS MODE RANDOM
                        RELATIVE KEY IS WS-KEY.
                    SELECT IN-FILE ASSIGN TO "%s"
                        ORGANIZATION RELATIVE
                        ACCESS MODE RANDOM
                        RELATIVE KEY IS WS-KEY.
                DATA DIVISION.
                FILE SECTION.
                FD OUT-FILE.
                01 OUT-REC PIC X(5).
                FD IN-FILE.
                01 IN-REC PIC X(5).
                WORKING-STORAGE SECTION.
                77 WS-KEY PIC 9(2).
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT OUT-FILE.
                    MOVE 1 TO WS-KEY.
                    MOVE "ONE" TO OUT-REC.
                    WRITE OUT-REC.
                    MOVE 2 TO WS-KEY.
                    MOVE "TWO" TO OUT-REC.
                    WRITE OUT-REC.
                    CLOSE OUT-FILE.
                    OPEN INPUT IN-FILE.
                    MOVE 2 TO WS-KEY.
                    READ IN-FILE
                        INVALID KEY DISPLAY "INVALID"
                    END-READ.
                    DISPLAY "REC=" IN-REC.
                    MOVE 9 TO WS-KEY.
                    READ IN-FILE
                        INVALID KEY DISPLAY "INVALID"
                    END-READ.
                    CLOSE IN-FILE.
                    STOP RUN.
                """, dataPath, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-relative"));

        assertThat(run(result)).isEqualTo(
                "REC=TWO  \n"
                        + "INVALID\n");
    }

    @Test
    void relativeFileSupportsReadNextAndPrevious() throws Exception {
        Path dataFile = tempDirectory.resolve("RELSEQ.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("RELSEQ.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. RELSEQ.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT FILE-A ASSIGN TO "%s"
                        ORGANIZATION RELATIVE
                        ACCESS MODE DYNAMIC
                        RELATIVE KEY IS WS-KEY.
                DATA DIVISION.
                FILE SECTION.
                FD FILE-A.
                01 IN-REC PIC X(5).
                WORKING-STORAGE SECTION.
                77 WS-KEY PIC 9(2).
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT FILE-A.
                    MOVE 1 TO WS-KEY.
                    MOVE "ONE" TO IN-REC.
                    WRITE IN-REC.
                    MOVE 2 TO WS-KEY.
                    MOVE "TWO" TO IN-REC.
                    WRITE IN-REC.
                    MOVE 3 TO WS-KEY.
                    MOVE "THR" TO IN-REC.
                    WRITE IN-REC.
                    CLOSE FILE-A.
                    OPEN I-O FILE-A.
                    MOVE 2 TO WS-KEY.
                    DELETE FILE-A
                        INVALID KEY DISPLAY "DEL-INVALID"
                    END-DELETE.
                    CLOSE FILE-A.
                    OPEN INPUT FILE-A.
                    READ FILE-A NEXT
                        AT END DISPLAY "EOF1"
                    END-READ.
                    DISPLAY "N1=" IN-REC.
                    READ FILE-A NEXT
                        AT END DISPLAY "EOF2"
                    END-READ.
                    DISPLAY "N2=" IN-REC.
                    READ FILE-A NEXT
                        AT END DISPLAY "EOF3"
                    END-READ.
                    READ FILE-A PREVIOUS
                        AT END DISPLAY "BEG"
                    END-READ.
                    DISPLAY "P1=" IN-REC.
                    CLOSE FILE-A.
                    STOP RUN.
                """, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-relative-seq"));

        assertThat(run(result)).isEqualTo(
                "N1=ONE  \n"
                        + "N2=THR  \n"
                        + "EOF3\n"
                        + "BEG\n"
                        + "P1=THR  \n");
    }

    @Test
    void relativeFileSupportsStartComparisons() throws Exception {
        Path dataFile = tempDirectory.resolve("RELSTART.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("RELSTART.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. RELSTART.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT FILE-A ASSIGN TO "%s"
                        ORGANIZATION RELATIVE
                        ACCESS MODE DYNAMIC
                        RELATIVE KEY IS WS-KEY.
                DATA DIVISION.
                FILE SECTION.
                FD FILE-A.
                01 IN-REC PIC X(5).
                WORKING-STORAGE SECTION.
                77 WS-KEY PIC 9(2).
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT FILE-A.
                    MOVE 1 TO WS-KEY.
                    MOVE "ONE" TO IN-REC.
                    WRITE IN-REC.
                    MOVE 2 TO WS-KEY.
                    MOVE "TWO" TO IN-REC.
                    WRITE IN-REC.
                    MOVE 3 TO WS-KEY.
                    MOVE "THR" TO IN-REC.
                    WRITE IN-REC.
                    CLOSE FILE-A.
                    OPEN I-O FILE-A.
                    MOVE 2 TO WS-KEY.
                    DELETE FILE-A.
                    CLOSE FILE-A.
                    OPEN INPUT FILE-A.
                    MOVE 2 TO WS-KEY.
                    START FILE-A KEY IS GREATER THAN WS-KEY
                        INVALID KEY DISPLAY "NF-GT"
                    END-START.
                    READ FILE-A NEXT AT END DISPLAY "EOF-GT" END-READ.
                    DISPLAY "GT=" IN-REC.
                    MOVE 2 TO WS-KEY.
                    START FILE-A KEY IS EQUAL TO WS-KEY
                        INVALID KEY DISPLAY "NF-EQ"
                    END-START.
                    MOVE 3 TO WS-KEY.
                    START FILE-A KEY IS LESS THAN WS-KEY
                        INVALID KEY DISPLAY "NF-LT"
                    END-START.
                    READ FILE-A NEXT AT END DISPLAY "EOF-LT" END-READ.
                    DISPLAY "LT=" IN-REC.
                    CLOSE FILE-A.
                    STOP RUN.
                """, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-relative-start"));

        assertThat(run(result)).isEqualTo(
                "GT=THR  \n"
                        + "NF-EQ\n"
                        + "LT=ONE  \n");
    }

    @Test
    void supportsDynamicAccessAndBareEndDelete() throws Exception {
        Path dataFile = tempDirectory.resolve("INDEXDYN.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("INDEXDYN.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. INDEXDYN.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT FILE-A ASSIGN TO "%s"
                        ORGANIZATION INDEXED
                        ACCESS MODE DYNAMIC
                        RECORD KEY IS A-KEY.
                DATA DIVISION.
                FILE SECTION.
                FD FILE-A.
                01 A-REC.
                   05 A-KEY PIC X(2).
                   05 A-DATA PIC X(3).
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT FILE-A.
                    MOVE "01" TO A-KEY.
                    MOVE "AAA" TO A-DATA.
                    WRITE A-REC.
                    MOVE "02" TO A-KEY.
                    MOVE "BBB" TO A-DATA.
                    WRITE A-REC.
                    MOVE "03" TO A-KEY.
                    MOVE "CCC" TO A-DATA.
                    WRITE A-REC.
                    CLOSE FILE-A.
                    OPEN I-O FILE-A.
                    MOVE "02" TO A-KEY.
                    DELETE FILE-A END-DELETE.
                    CLOSE FILE-A.
                    OPEN INPUT FILE-A.
                    READ FILE-A NEXT AT END DISPLAY "EOF1" END-READ.
                    DISPLAY "SEQ=" A-KEY.
                    MOVE "03" TO A-KEY.
                    READ FILE-A
                        INVALID KEY DISPLAY "INVALID"
                    END-READ.
                    DISPLAY "RND=" A-KEY.
                    CLOSE FILE-A.
                    STOP RUN.
                """, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-indexed-dynamic"));

        assertThat(run(result)).isEqualTo(
                "SEQ=01\n"
                        + "RND=03\n");
    }

    @Test
    void supportsRelativeSequentialAccessMode() throws Exception {
        Path dataFile = tempDirectory.resolve("RELSEQIO.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("RELSEQIO.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. RELSEQIO.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT FILE-A ASSIGN TO "%s"
                        ORGANIZATION RELATIVE
                        ACCESS MODE SEQUENTIAL
                        RELATIVE KEY IS WS-KEY.
                DATA DIVISION.
                FILE SECTION.
                FD FILE-A.
                01 IN-REC PIC X(5).
                WORKING-STORAGE SECTION.
                77 WS-KEY PIC 9(2).
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT FILE-A.
                    MOVE 1 TO WS-KEY.
                    MOVE "ONE" TO IN-REC.
                    WRITE IN-REC.
                    MOVE 2 TO WS-KEY.
                    MOVE "TWO" TO IN-REC.
                    WRITE IN-REC.
                    MOVE 3 TO WS-KEY.
                    MOVE "THR" TO IN-REC.
                    WRITE IN-REC.
                    CLOSE FILE-A.
                    OPEN I-O FILE-A.
                    READ FILE-A AT END DISPLAY "EOF0" END-READ.
                    READ FILE-A AT END DISPLAY "EOF0" END-READ.
                    DELETE FILE-A.
                    CLOSE FILE-A.
                    OPEN INPUT FILE-A.
                    READ FILE-A AT END DISPLAY "EOF1" END-READ.
                    DISPLAY "R1=" IN-REC.
                    READ FILE-A AT END DISPLAY "EOF2" END-READ.
                    DISPLAY "R2=" IN-REC.
                    READ FILE-A AT END DISPLAY "EOF3" END-READ.
                    CLOSE FILE-A.
                    STOP RUN.
                """, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-relative-seq-io"));

        assertThat(run(result)).isEqualTo(
                "R1=ONE  \n"
                        + "R2=THR  \n"
                        + "EOF3\n");
    }

    @Test
    void relativeRewriteRequiresExistingRecord() throws Exception {
        Path dataFile = tempDirectory.resolve("RELREWRITE.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("RELREWRITE.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. RELREWRITE.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT FILE-A ASSIGN TO "%s"
                        ORGANIZATION RELATIVE
                        ACCESS MODE DYNAMIC
                        RELATIVE KEY IS WS-KEY.
                DATA DIVISION.
                FILE SECTION.
                FD FILE-A.
                01 IN-REC PIC X(5).
                WORKING-STORAGE SECTION.
                77 WS-KEY PIC 9(2).
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT FILE-A.
                    MOVE 1 TO WS-KEY.
                    MOVE "AAA" TO IN-REC.
                    WRITE IN-REC.
                    CLOSE FILE-A.
                    OPEN I-O FILE-A.
                    MOVE 1 TO WS-KEY.
                    MOVE "BBB" TO IN-REC.
                    REWRITE IN-REC
                        INVALID KEY DISPLAY "NF1"
                    END-REWRITE.
                    MOVE 2 TO WS-KEY.
                    MOVE "CCC" TO IN-REC.
                    REWRITE IN-REC
                        INVALID KEY DISPLAY "NF2"
                    END-REWRITE.
                    CLOSE FILE-A.
                    OPEN INPUT FILE-A.
                    MOVE 1 TO WS-KEY.
                    READ FILE-A
                        INVALID KEY DISPLAY "MISSING"
                    END-READ.
                    DISPLAY "R1=" IN-REC.
                    CLOSE FILE-A.
                    STOP RUN.
                """, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-relative-rewrite"));

        assertThat(run(result)).isEqualTo(
                "NF2\n"
                        + "R1=BBB  \n");
    }

    @Test
    void readSupportsNotAtEnd() throws Exception {
        Path dataFile = tempDirectory.resolve("NOTATEND.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("NOTATEND.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. NOTATEND.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT FILE-A ASSIGN TO "%s" ORGANIZATION SEQUENTIAL.
                DATA DIVISION.
                FILE SECTION.
                FD FILE-A.
                01 A-REC PIC X(1).
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT FILE-A.
                    MOVE "A" TO A-REC.
                    WRITE A-REC.
                    MOVE "B" TO A-REC.
                    WRITE A-REC.
                    CLOSE FILE-A.
                    OPEN INPUT FILE-A.
                    READ FILE-A
                        AT END DISPLAY "EOF1"
                        NOT AT END DISPLAY "GOT=" A-REC
                    END-READ.
                    READ FILE-A
                        AT END DISPLAY "EOF2"
                        NOT AT END DISPLAY "GOT=" A-REC
                    END-READ.
                    READ FILE-A
                        AT END DISPLAY "EOF3"
                        NOT AT END DISPLAY "GOT=" A-REC
                    END-READ.
                    CLOSE FILE-A.
                    STOP RUN.
                """, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-read-not-at-end"));

        assertThat(run(result)).isEqualTo(
                "GOT=A\n"
                        + "GOT=B\n"
                        + "EOF3\n");
    }

    @Test
    void readIntoAndWriteFromTableElements() throws Exception {
        Path dataFile = tempDirectory.resolve("TABLEIO.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("TABLEIO.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. TABLEIO.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT FILE-A ASSIGN TO "%s" ORGANIZATION SEQUENTIAL.
                DATA DIVISION.
                FILE SECTION.
                FD FILE-A.
                01 A-REC PIC X(3).
                WORKING-STORAGE SECTION.
                01 WS-TABLE.
                   05 WS-LINE OCCURS 2 TIMES PIC X(3).
                01 WS-I PIC 9 VALUE 1.
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT FILE-A.
                    MOVE "AAA" TO WS-LINE(1).
                    WRITE A-REC FROM WS-LINE(1).
                    MOVE "BBB" TO WS-LINE(2).
                    WRITE A-REC FROM WS-LINE(2).
                    CLOSE FILE-A.
                    OPEN INPUT FILE-A.
                    READ FILE-A INTO WS-LINE(WS-I)
                        AT END DISPLAY "EOF1"
                    END-READ.
                    ADD 1 TO WS-I.
                    READ FILE-A INTO WS-LINE(WS-I)
                        AT END DISPLAY "EOF2"
                    END-READ.
                    CLOSE FILE-A.
                    DISPLAY "L1=" WS-LINE(1) "L2=" WS-LINE(2).
                    STOP RUN.
                """, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-table-io"));

        assertThat(run(result)).isEqualTo("L1=AAAL2=BBB\n");
    }

    @Test
    void readRecordIntoTruncatesAndPadsTarget() throws Exception {
        Path dataFile = tempDirectory.resolve("RECORDINTO.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("RECORDINTO.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. RECORDINTO.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT FILE-A ASSIGN TO "%s" ORGANIZATION SEQUENTIAL.
                DATA DIVISION.
                FILE SECTION.
                FD FILE-A.
                01 A-REC PIC X(10).
                WORKING-STORAGE SECTION.
                01 WS-SHORT PIC X(6).
                01 WS-LONG PIC X(12).
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT FILE-A.
                    MOVE "ABCDEFGHIJ" TO A-REC.
                    WRITE A-REC.
                    MOVE "KLMNOPQRST" TO A-REC.
                    WRITE A-REC.
                    CLOSE FILE-A.
                    OPEN INPUT FILE-A.
                    READ FILE-A RECORD INTO WS-SHORT
                        AT END DISPLAY "EOF1"
                    END-READ.
                    DISPLAY "S=[" WS-SHORT "]".
                    READ FILE-A RECORD INTO WS-LONG
                        AT END DISPLAY "EOF2"
                    END-READ.
                    DISPLAY "L=[" WS-LONG "]".
                    CLOSE FILE-A.
                    STOP RUN.
                """, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-record-into"));

        assertThat(run(result)).isEqualTo(
                "S=[ABCDEF]\n"
                        + "L=[KLMNOPQRST  ]\n");
    }

    @Test
    void writeFromVaryingRecordUsesDependingLength() throws Exception {
        Path dataFile = tempDirectory.resolve("VARYINGFROM.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("VARYINGFROM.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. VARYINGFROM.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT FILE-A ASSIGN TO "%s" ORGANIZATION SEQUENTIAL.
                DATA DIVISION.
                FILE SECTION.
                FD FILE-A
                    RECORD IS VARYING IN SIZE FROM 3 TO 6 CHARACTERS
                    DEPENDING ON WS-LEN.
                01 A-REC PIC X(6).
                WORKING-STORAGE SECTION.
                01 WS-LEN PIC 9 VALUE 0.
                01 WS-SRC PIC X(8) VALUE "ABCDEFGH".
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT FILE-A.
                    MOVE 3 TO WS-LEN.
                    WRITE A-REC FROM WS-SRC.
                    MOVE 5 TO WS-LEN.
                    WRITE A-REC FROM WS-SRC.
                    CLOSE FILE-A.
                    OPEN INPUT FILE-A.
                    READ FILE-A AT END DISPLAY "EOF1" END-READ.
                    DISPLAY "R1=[" A-REC "] LEN=" WS-LEN.
                    READ FILE-A AT END DISPLAY "EOF2" END-READ.
                    DISPLAY "R2=[" A-REC "] LEN=" WS-LEN.
                    CLOSE FILE-A.
                    STOP RUN.
                """, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-varying-from"));

        assertThat(run(result)).isEqualTo(
                "R1=[ABC   ] LEN=3\n"
                        + "R2=[ABCDE ] LEN=5\n");
    }

    @Test
    void writeHonorsLinageEndOfPagePhrases() throws Exception {
        Path dataFile = tempDirectory.resolve("LINAGEWRITE.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("LINAGEWRITE.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. LINAGEWRITE.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT PRINT-FILE ASSIGN TO "%s"
                        ORGANIZATION LINE SEQUENTIAL.
                DATA DIVISION.
                FILE SECTION.
                FD PRINT-FILE
                    LINAGE IS WS-PAGE LINES
                    WITH FOOTING AT WS-FOOT.
                01 P-REC PIC X(1).
                WORKING-STORAGE SECTION.
                01 WS-PAGE PIC 99 VALUE 5.
                01 WS-FOOT PIC 99 VALUE 3.
                01 WS-LC PIC 9(2).
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT PRINT-FILE.
                    MOVE "A" TO P-REC.
                    WRITE P-REC AFTER ADVANCING 2 LINES
                        NOT AT END-OF-PAGE
                            MOVE LINAGE-COUNTER TO WS-LC
                            DISPLAY "NOT-EOP " WS-LC
                        AT END-OF-PAGE
                            MOVE LINAGE-COUNTER TO WS-LC
                            DISPLAY "EOP " WS-LC
                    END-WRITE.
                    DISPLAY "LC=" LINAGE-COUNTER.
                    WRITE P-REC AFTER ADVANCING 3 LINES
                        NOT AT END-OF-PAGE
                            MOVE LINAGE-COUNTER TO WS-LC
                            DISPLAY "NOT-EOP " WS-LC
                        AT END-OF-PAGE
                            MOVE LINAGE-COUNTER TO WS-LC
                            DISPLAY "EOP " WS-LC
                    END-WRITE.
                    DISPLAY "LC=" LINAGE-COUNTER.
                    WRITE P-REC AFTER ADVANCING PAGE
                        NOT AT END-OF-PAGE
                            MOVE LINAGE-COUNTER TO WS-LC
                            DISPLAY "NOT-EOP " WS-LC
                        AT END-OF-PAGE
                            MOVE LINAGE-COUNTER TO WS-LC
                            DISPLAY "EOP " WS-LC
                    END-WRITE.
                    DISPLAY "LC=" LINAGE-COUNTER.
                    CLOSE PRINT-FILE.
                    STOP RUN.
                """, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-linage-write"));

        assertThat(run(result)).isEqualTo(
                "NOT-EOP 03\n"
                        + "LC=000003\n"
                        + "EOP 01\n"
                        + "LC=000001\n"
                        + "NOT-EOP 01\n"
                        + "LC=000001\n");
    }

    @Test
    void relativeFileSequentialAccessWithoutRelativeKey() throws Exception {
        Path dataFile = tempDirectory.resolve("RELNOKEY.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("RELNOKEY.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. RELNOKEY.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT FILE-A ASSIGN TO "%s"
                        ORGANIZATION IS RELATIVE
                        ACCESS MODE IS SEQUENTIAL.
                DATA DIVISION.
                FILE SECTION.
                FD FILE-A.
                01 A-REC PIC X(5).
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT FILE-A.
                    MOVE "AAAAA" TO A-REC.
                    WRITE A-REC.
                    MOVE "BBBBB" TO A-REC.
                    WRITE A-REC.
                    CLOSE FILE-A.
                    OPEN INPUT FILE-A.
                    READ FILE-A AT END DISPLAY "EOF1" END-READ.
                    DISPLAY "R1=" A-REC.
                    READ FILE-A AT END DISPLAY "EOF2" END-READ.
                    DISPLAY "R2=" A-REC.
                    READ FILE-A AT END DISPLAY "EOF3" END-READ.
                    CLOSE FILE-A.
                    STOP RUN.
                """, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-relative-no-key"));

        assertThat(run(result)).isEqualTo(
                "R1=AAAAA\n"
                        + "R2=BBBBB\n"
                        + "EOF3\n");
    }

    @Test
    void relativeFileDuplicateWriteUsesInvalidKey() throws Exception {
        Path dataFile = tempDirectory.resolve("RELDUP.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("RELDUP.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. RELDUP.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT FILE-A ASSIGN TO "%s"
                        ORGANIZATION IS RELATIVE
                        ACCESS MODE IS RANDOM
                        RELATIVE KEY IS WS-KEY
                        FILE STATUS IS WS-STATUS.
                DATA DIVISION.
                FILE SECTION.
                FD FILE-A.
                01 A-REC PIC X(5).
                WORKING-STORAGE SECTION.
                01 WS-KEY PIC 9(4).
                01 WS-STATUS PIC XX.
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT FILE-A.
                    MOVE 1 TO WS-KEY.
                    MOVE "AAAAA" TO A-REC.
                    WRITE A-REC.
                    MOVE 1 TO WS-KEY.
                    MOVE "BBBBB" TO A-REC.
                    WRITE A-REC
                        INVALID DISPLAY "DUP STATUS=" WS-STATUS
                        NOT INVALID DISPLAY "OK"
                    END-WRITE.
                    CLOSE FILE-A.
                    OPEN INPUT FILE-A.
                    MOVE 1 TO WS-KEY.
                    READ FILE-A AT END DISPLAY "EOF" END-READ.
                    DISPLAY "REC=" A-REC.
                    CLOSE FILE-A.
                    STOP RUN.
                """, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-relative-dup"));

        assertThat(run(result)).isEqualTo(
                "DUP STATUS=22\n"
                        + "REC=AAAAA\n");
    }

    @Test
    void relativeSequentialReadReportsKeyOverflow() throws Exception {
        Path dataFile = tempDirectory.resolve("RELLIMIT.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("RELLIMIT.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. RELLIMIT.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT FILE-A ASSIGN TO "%s"
                        ORGANIZATION IS RELATIVE
                        ACCESS MODE IS SEQUENTIAL
                        RELATIVE KEY IS WS-KEY3.
                    SELECT FILE-B ASSIGN TO "%s"
                        ORGANIZATION IS RELATIVE
                        ACCESS MODE IS SEQUENTIAL
                        RELATIVE KEY IS WS-KEY2
                        FILE STATUS IS WS-STATUS.
                DATA DIVISION.
                FILE SECTION.
                FD FILE-A.
                01 A-REC PIC X(5).
                FD FILE-B.
                01 B-REC PIC X(5).
                WORKING-STORAGE SECTION.
                01 WS-KEY3 PIC 999.
                01 WS-KEY2 PIC 99.
                01 WS-STATUS PIC XX.
                01 WS-I PIC 999.
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT FILE-A.
                    PERFORM 100 TIMES
                        MOVE "AAAAA" TO A-REC
                        WRITE A-REC
                    END-PERFORM.
                    CLOSE FILE-A.
                    OPEN INPUT FILE-B.
                    PERFORM VARYING WS-I FROM 1 BY 1
                            UNTIL WS-I > 100
                        READ FILE-B
                            AT END DISPLAY "STATUS=" WS-STATUS
                        END-READ
                    END-PERFORM.
                    CLOSE FILE-B.
                    STOP RUN.
                """, dataPath, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-relative-limit"));

        assertThat(run(result)).isEqualTo("STATUS=14\n");
    }

    @Test
    void relativeFilePreservesVaryingRecordLength() throws Exception {
        Path dataFile = tempDirectory.resolve("RELVARY.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("RELVARY.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. RELVARY.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT FILE-A ASSIGN TO "%s"
                        ORGANIZATION IS RELATIVE
                        ACCESS MODE IS SEQUENTIAL
                        RELATIVE KEY IS WS-KEY.
                DATA DIVISION.
                FILE SECTION.
                FD FILE-A
                    RECORD IS VARYING IN SIZE FROM 3 TO 6 CHARACTERS
                    DEPENDING ON WS-LEN.
                01 A-REC PIC X(6).
                WORKING-STORAGE SECTION.
                01 WS-KEY PIC 9(4).
                01 WS-LEN PIC 9.
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT FILE-A.
                    MOVE 3 TO WS-LEN.
                    MOVE "ABC" TO A-REC.
                    WRITE A-REC.
                    MOVE 5 TO WS-LEN.
                    MOVE "ABCDE" TO A-REC.
                    WRITE A-REC.
                    CLOSE FILE-A.
                    OPEN INPUT FILE-A.
                    READ FILE-A AT END DISPLAY "EOF1" END-READ.
                    DISPLAY "R1=[" A-REC "] LEN=" WS-LEN.
                    READ FILE-A AT END DISPLAY "EOF2" END-READ.
                    DISPLAY "R2=[" A-REC "] LEN=" WS-LEN.
                    CLOSE FILE-A.
                    STOP RUN.
                """, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-relative-varying"));

        assertThat(run(result)).isEqualTo(
                "R1=[ABC   ] LEN=3\n"
                        + "R2=[ABCDE ] LEN=5\n");
    }

    @Test
    void indexedReadNextContinuesAfterDeleteAndStart() throws Exception {
        Path dataFile = tempDirectory.resolve("IXRESUME.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("IXRESUME.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. IXRESUME.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT FILE-A ASSIGN TO "%s"
                        ORGANIZATION IS INDEXED
                        ACCESS MODE IS DYNAMIC
                        RECORD KEY IS A-KEY.
                DATA DIVISION.
                FILE SECTION.
                FD FILE-A.
                01 A-REC.
                   05 A-KEY PIC X(2).
                   05 A-DATA PIC X(3).
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT FILE-A.
                    MOVE "01AAA" TO A-REC.
                    WRITE A-REC.
                    MOVE "02BBB" TO A-REC.
                    WRITE A-REC.
                    MOVE "03CCC" TO A-REC.
                    WRITE A-REC.
                    CLOSE FILE-A.
                    OPEN I-O FILE-A.
                    MOVE "01" TO A-KEY.
                    READ FILE-A
                        INVALID KEY DISPLAY "INVALID"
                    END-READ.
                    DISPLAY "R=" A-REC.
                    DELETE FILE-A.
                    READ FILE-A NEXT RECORD
                        AT END DISPLAY "EOF1"
                    END-READ.
                    DISPLAY "N=" A-REC.
                    MOVE "02" TO A-KEY.
                    START FILE-A KEY IS EQUAL TO A-KEY
                        INVALID KEY DISPLAY "START-INVALID"
                    END-START.
                    READ FILE-A NEXT RECORD
                        AT END DISPLAY "EOF2"
                    END-READ.
                    DISPLAY "S=" A-REC.
                    CLOSE FILE-A.
                    STOP RUN.
                """, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-indexed-resume"));

        assertThat(run(result)).isEqualTo(
                "R=01AAA\n"
                        + "N=02BBB\n"
                        + "S=02BBB\n");
    }

    @Test
    void openSupportsMultipleModes() throws Exception {
        Path file1 = tempDirectory.resolve("OPENMODE1.DAT");
        Path file2 = tempDirectory.resolve("OPENMODE2.DAT");
        String path1 = file1.toString().replace('\\', '/');
        String path2 = file2.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("OPENMODE.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. OPENMODE.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT FILE-A ASSIGN TO "%s" ORGANIZATION SEQUENTIAL.
                    SELECT FILE-B ASSIGN TO "%s" ORGANIZATION SEQUENTIAL.
                DATA DIVISION.
                FILE SECTION.
                FD FILE-A.
                01 A-REC PIC X(1).
                FD FILE-B.
                01 B-REC PIC X(1).
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT FILE-A.
                    MOVE "A" TO A-REC.
                    WRITE A-REC.
                    CLOSE FILE-A.
                    OPEN INPUT FILE-A OUTPUT FILE-B.
                    READ FILE-A AT END DISPLAY "EOF-A" END-READ.
                    DISPLAY "A=" A-REC.
                    MOVE A-REC TO B-REC.
                    WRITE B-REC.
                    CLOSE FILE-A FILE-B.
                    OPEN INPUT FILE-B.
                    READ FILE-B AT END DISPLAY "EOF-B" END-READ.
                    DISPLAY "B=" B-REC.
                    CLOSE FILE-B.
                    STOP RUN.
                """, path1, path2), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-open-mode"));

        assertThat(run(result)).isEqualTo(
                "A=A\n"
                        + "B=A\n");
    }

    @Test
    void supportsOpeningMultipleFiles() throws Exception {
        Path file1 = tempDirectory.resolve("OPEN1.DAT");
        Path file2 = tempDirectory.resolve("OPEN2.DAT");
        String path1 = file1.toString().replace('\\', '/');
        String path2 = file2.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("OPENMULTI.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. OPENMULTI.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT FILE-A ASSIGN TO "%s" ORGANIZATION SEQUENTIAL.
                    SELECT FILE-B ASSIGN TO "%s" ORGANIZATION SEQUENTIAL.
                DATA DIVISION.
                FILE SECTION.
                FD FILE-A.
                01 A-REC PIC X(1).
                FD FILE-B.
                01 B-REC PIC X(1).
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT FILE-A FILE-B.
                    MOVE "A" TO A-REC.
                    WRITE A-REC.
                    MOVE "B" TO B-REC.
                    WRITE B-REC.
                    CLOSE FILE-A FILE-B.
                    OPEN INPUT FILE-A FILE-B.
                    READ FILE-A AT END DISPLAY "EOF-A" END-READ.
                    DISPLAY "A=" A-REC.
                    READ FILE-B AT END DISPLAY "EOF-B" END-READ.
                    DISPLAY "B=" B-REC.
                    CLOSE FILE-A FILE-B.
                    STOP RUN.
                """, path1, path2), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-open-multi"));

        assertThat(run(result)).isEqualTo(
                "A=A\n"
                        + "B=B\n");
    }

    @Test
    void closeWithLockReturnsStatus38OnReopen() throws Exception {
        Path file = tempDirectory.resolve("LOCKED.DAT");
        Path source = tempDirectory.resolve("LOCKED.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. LOCKED.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT LOCK-FILE ASSIGN TO "%s"
                        ORGANIZATION SEQUENTIAL
                        FILE STATUS IS WS-STATUS.
                DATA DIVISION.
                FILE SECTION.
                FD LOCK-FILE.
                01 LOCK-REC PIC X(1).
                WORKING-STORAGE SECTION.
                01 WS-STATUS PIC XX.
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT LOCK-FILE.
                    MOVE "X" TO LOCK-REC.
                    WRITE LOCK-REC.
                    CLOSE LOCK-FILE WITH LOCK.
                    OPEN INPUT LOCK-FILE.
                    DISPLAY WS-STATUS.
                    STOP RUN.
                """, file.toString().replace('\\', '/')), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-locked"));

        assertThat(run(result)).isEqualTo("38\n");
    }

    @Test
    void supportsClosingMultipleFiles() throws Exception {
        Path file1 = tempDirectory.resolve("CLOSE1.DAT");
        Path file2 = tempDirectory.resolve("CLOSE2.DAT");
        String path1 = file1.toString().replace('\\', '/');
        String path2 = file2.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("CLOSEMULTI.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. CLOSEMULTI.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT FILE-A ASSIGN TO "%s" ORGANIZATION SEQUENTIAL.
                    SELECT FILE-B ASSIGN TO "%s" ORGANIZATION SEQUENTIAL.
                DATA DIVISION.
                FILE SECTION.
                FD FILE-A.
                01 A-REC PIC X(1).
                FD FILE-B.
                01 B-REC PIC X(1).
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT FILE-A.
                    OPEN OUTPUT FILE-B.
                    MOVE "A" TO A-REC.
                    WRITE A-REC.
                    MOVE "B" TO B-REC.
                    WRITE B-REC.
                    CLOSE FILE-A FILE-B.
                    OPEN INPUT FILE-A.
                    READ FILE-A AT END DISPLAY "EOF-A" END-READ.
                    DISPLAY "A=" A-REC.
                    CLOSE FILE-A.
                    OPEN INPUT FILE-B.
                    READ FILE-B AT END DISPLAY "EOF-B" END-READ.
                    DISPLAY "B=" B-REC.
                    CLOSE FILE-B.
                    STOP RUN.
                """, path1, path2), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-close-multi"));

        assertThat(run(result)).isEqualTo(
                "A=A\n"
                        + "B=B\n");
    }

    @Test
    void writesAndReadsLineSequentialFile() throws Exception {
        Path dataFile = tempDirectory.resolve("LINESEQ.TXT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("LINESEQ.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. LINESEQ.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT OUT-FILE ASSIGN TO "%s"
                        ORGANIZATION LINE SEQUENTIAL.
                    SELECT IN-FILE ASSIGN TO "%s"
                        ORGANIZATION LINE SEQUENTIAL.
                DATA DIVISION.
                FILE SECTION.
                FD OUT-FILE.
                01 OUT-REC PIC X(5).
                FD IN-FILE.
                01 IN-REC PIC X(5).
                WORKING-STORAGE SECTION.
                77 EOF-FLAG PIC X VALUE "N".
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT OUT-FILE.
                    MOVE "AB" TO OUT-REC.
                    WRITE OUT-REC.
                    MOVE "CDE" TO OUT-REC.
                    WRITE OUT-REC.
                    CLOSE OUT-FILE.
                    OPEN INPUT IN-FILE.
                    READ IN-FILE AT END MOVE "Y" TO EOF-FLAG END-READ.
                    DISPLAY "R1=" IN-REC.
                    READ IN-FILE AT END MOVE "Y" TO EOF-FLAG END-READ.
                    DISPLAY "R2=" IN-REC.
                    DISPLAY "EOF=" EOF-FLAG.
                    CLOSE IN-FILE.
                    STOP RUN.
                """, dataPath, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-lineseq"));

        assertThat(run(result)).isEqualTo(
                "R1=AB   \n"
                        + "R2=CDE  \n"
                        + "EOF=N\n");
        assertThat(Files.readString(dataFile, StandardCharsets.UTF_8).replace("\r\n", "\n"))
                .isEqualTo("AB\nCDE\n");
    }

    @Test
    void writesLineSequentialWithAdvancing() throws Exception {
        Path dataFile = tempDirectory.resolve("ADVANCING.TXT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("ADVANCING.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. ADVANCING.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT OUT-FILE ASSIGN TO "%s"
                        ORGANIZATION LINE SEQUENTIAL.
                DATA DIVISION.
                FILE SECTION.
                FD OUT-FILE.
                01 OUT-REC PIC X(5).
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT OUT-FILE.
                    MOVE "A" TO OUT-REC.
                    WRITE OUT-REC AFTER ADVANCING 2 LINES.
                    MOVE "B" TO OUT-REC.
                    WRITE OUT-REC BEFORE ADVANCING 2 LINES.
                    MOVE "C" TO OUT-REC.
                    WRITE OUT-REC AFTER ADVANCING 1 LINE.
                    CLOSE OUT-FILE.
                    STOP RUN.
                """, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-advancing"));

        assertThat(run(result)).isEmpty();
        assertThat(Files.readAllLines(dataFile, StandardCharsets.UTF_8))
                .containsExactly("A", "", "", "B", "C");
    }

    @Test
    void rewritesFixedSequentialFileInIOMode() throws Exception {
        Path dataFile = tempDirectory.resolve("SEQIO.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("SEQIO.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. SEQIO.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT FILE-A ASSIGN TO "%s"
                        ORGANIZATION SEQUENTIAL.
                DATA DIVISION.
                FILE SECTION.
                FD FILE-A.
                01 A-REC.
                   05 A-KEY PIC X(2).
                   05 A-DATA PIC X(3).
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT FILE-A.
                    MOVE "01" TO A-KEY.
                    MOVE "AAA" TO A-DATA.
                    WRITE A-REC.
                    MOVE "02" TO A-KEY.
                    MOVE "BBB" TO A-DATA.
                    WRITE A-REC.
                    MOVE "03" TO A-KEY.
                    MOVE "CCC" TO A-DATA.
                    WRITE A-REC.
                    CLOSE FILE-A.
                    OPEN I-O FILE-A.
                    READ FILE-A
                        AT END DISPLAY "UNEXPECTED"
                    END-READ.
                    MOVE "XXX" TO A-DATA.
                    REWRITE A-REC.
                    CLOSE FILE-A.
                    OPEN INPUT FILE-A.
                    READ FILE-A AT END DISPLAY "EOF1" END-READ.
                    DISPLAY "R1=" A-KEY "-" A-DATA.
                    READ FILE-A AT END DISPLAY "EOF2" END-READ.
                    DISPLAY "R2=" A-KEY "-" A-DATA.
                    READ FILE-A AT END DISPLAY "EOF3" END-READ.
                    DISPLAY "R3=" A-KEY "-" A-DATA.
                    CLOSE FILE-A.
                    STOP RUN.
                """, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-seq-io"));

        assertThat(run(result)).isEqualTo(
                "R1=01-XXX\n"
                        + "R2=02-BBB\n"
                        + "R3=03-CCC\n");
    }

    @Test
    void writesAndReadsFixedLengthSequentialFile() throws Exception {
        Path dataFile = tempDirectory.resolve("FILEIO.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("FILEIO.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. FILEIO.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT OUT-FILE ASSIGN TO "%s"
                        ORGANIZATION SEQUENTIAL.
                    SELECT IN-FILE ASSIGN TO "%s"
                        ORGANIZATION SEQUENTIAL.
                DATA DIVISION.
                FILE SECTION.
                FD OUT-FILE.
                01 OUT-REC PIC X(5).
                FD IN-FILE.
                01 IN-REC PIC X(5).
                WORKING-STORAGE SECTION.
                77 EOF-FLAG PIC X VALUE "N".
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT OUT-FILE.
                    MOVE "HELLO" TO OUT-REC.
                    WRITE OUT-REC.
                    CLOSE OUT-FILE.
                    OPEN INPUT IN-FILE.
                    READ IN-FILE
                        AT END MOVE "Y" TO EOF-FLAG
                    END-READ.
                    DISPLAY "REC=" IN-REC.
                    READ IN-FILE
                        AT END MOVE "Y" TO EOF-FLAG
                    END-READ.
                    DISPLAY "EOF=" EOF-FLAG.
                    CLOSE IN-FILE.
                    STOP RUN.
                """, dataPath, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-file"));

        assertThat(run(result)).isEqualTo(
                "REC=HELLO\n"
                        + "EOF=Y\n");
        assertThat(Files.readAllBytes(dataFile))
                .isEqualTo("HELLO".getBytes(StandardCharsets.US_ASCII));
    }

    @Test
    void supportsIntrinsicFunctions() throws Exception {
        Path source = tempDirectory.resolve("INTRINSIC.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. INTRINSIC.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-NAME PIC X(5) VALUE "Abc  ".
                01 WS-NUM PIC 9(3).
                PROCEDURE DIVISION.
                MAIN.
                    MOVE FUNCTION UPPER-CASE(WS-NAME) TO WS-NAME.
                    DISPLAY "U=" WS-NAME.
                    DISPLAY "L=" FUNCTION LENGTH(WS-NAME).
                    MOVE FUNCTION NUMVAL("42") TO WS-NUM.
                    DISPLAY "N=" WS-NUM.
                    DISPLAY "M=" FUNCTION MAX(3, 5).
                    IF FUNCTION UPPER-CASE("abc") = "ABC"
                        DISPLAY "CMP"
                    END-IF.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-intrinsic"));

        assertThat(run(result)).isEqualTo(
                "U=ABC  \n"
                        + "L=5\n"
                        + "N=042\n"
                        + "M=5\n"
                        + "CMP\n");
    }

    @Test
    void intrinsicFunctionsSupportTextAndAllSubscripts() throws Exception {
        Path source = tempDirectory.resolve("INTRINSIC3.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. INTRINSIC3.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 LETTERS PIC X OCCURS 3 TIMES.
                01 NUMS PIC 9 OCCURS 3 TIMES.
                01 MEAN-VALUE PIC 9V9.
                PROCEDURE DIVISION.
                MAIN.
                    MOVE "R" TO LETTERS(1).
                    MOVE "I" TO LETTERS(2).
                    MOVE "a" TO LETTERS(3).
                    MOVE 1 TO NUMS(1).
                    MOVE 2 TO NUMS(2).
                    MOVE 3 TO NUMS(3).
                    DISPLAY "MIN=" FUNCTION MIN("R", LETTERS(2), "I", "a").
                    COMPUTE MEAN-VALUE = FUNCTION MEAN(NUMS(ALL)).
                    IF MEAN-VALUE = 2
                        DISPLAY "MEANOK"
                    END-IF.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-intrinsic3"));

        assertThat(run(result)).isEqualTo(
                "MIN=I\n"
                        + "MEANOK\n");
    }

    @Test
    void supportsIntegerDateConversions() throws Exception {
        Path source = tempDirectory.resolve("DATEINT.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. DATEINT.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-I PIC 9(9).
                01 WS-I2 PIC 9(9).
                01 WS-D PIC X(8).
                01 WS-YD PIC X(7).
                PROCEDURE DIVISION.
                MAIN.
                    COMPUTE WS-I = FUNCTION INTEGER-OF-DATE(20260226).
                    MOVE FUNCTION DATE-OF-INTEGER(WS-I) TO WS-D.
                    MOVE FUNCTION DAY-OF-INTEGER(WS-I) TO WS-YD.
                    COMPUTE WS-I2 = FUNCTION INTEGER-OF-DAY(2026057).
                    DISPLAY "DATE=" WS-D.
                    DISPLAY "YEARDAY=" WS-YD.
                    IF WS-I = WS-I2
                        DISPLAY "ROUNDTRIP"
                    END-IF.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-date-int"));

        assertThat(run(result)).isEqualTo(
                "DATE=20260226\n"
                        + "YEARDAY=2026057\n"
                        + "ROUNDTRIP\n");
    }

    @Test
    void supportsDateWindowIntrinsics() throws Exception {
        Path source = tempDirectory.resolve("DATEWIN.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. DATEWIN.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-D PIC 9(8).
                01 WS-D2 PIC 9(8).
                01 WS-Y PIC 9(4).
                PROCEDURE DIVISION.
                MAIN.
                    COMPUTE WS-D = FUNCTION DATE-TO-YYYYMMDD(251126).
                    COMPUTE WS-D2 = FUNCTION DATE-TO-YYYYMMDD(991231).
                    COMPUTE WS-Y = FUNCTION YEAR-TO-YYYY(25).
                    DISPLAY WS-D WS-D2 WS-Y.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-date-window"));

        assertThat(run(result)).isEqualTo("20251126199912312025\n");
    }

    @Test
    void supportsAggregateIntrinsics() throws Exception {
        Path source = tempDirectory.resolve("AGGREGATE.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. AGGREGATE.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-SUM PIC 9(3)V99.
                01 WS-MEAN PIC 9V99.
                01 WS-MED PIC 9V99.
                01 WS-MAX PIC 9.
                01 WS-MIN PIC 9.
                01 WS-RANGE PIC 9.
                01 WS-MID PIC 9V9.
                PROCEDURE DIVISION.
                MAIN.
                    COMPUTE WS-SUM = FUNCTION SUM(1, 2, 3.5).
                    COMPUTE WS-MEAN = FUNCTION MEAN(2, 4, 6).
                    COMPUTE WS-MED = FUNCTION MEDIAN(1, 2, 3, 4).
                    COMPUTE WS-MAX = FUNCTION MAX(3, 5, 2).
                    COMPUTE WS-MIN = FUNCTION MIN(3, 5, 2).
                    COMPUTE WS-RANGE = FUNCTION RANGE(3, 5, 2).
                    COMPUTE WS-MID = FUNCTION MIDRANGE(3, 5, 2).
                    DISPLAY "SUM=" WS-SUM.
                    DISPLAY "MEAN=" WS-MEAN.
                    DISPLAY "MED=" WS-MED.
                    DISPLAY "MAX=" WS-MAX " MIN=" WS-MIN.
                    DISPLAY "RANGE=" WS-RANGE " MID=" WS-MID.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-aggregate"));

        assertThat(run(result)).isEqualTo(
                "SUM=00650\n"
                        + "MEAN=400\n"
                        + "MED=250\n"
                        + "MAX=5 MIN=2\n"
                        + "RANGE=3 MID=35\n");
    }

    @Test
    void supportsLengthOfSpecialRegister() throws Exception {
        Path source = tempDirectory.resolve("LENGTHOF.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. LENGTHOF.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-A PIC X(5).
                01 WS-G.
                   05 G1 PIC X(2).
                   05 G2 PIC 9(3).
                01 WS-L PIC 9(2).
                01 WS-LG PIC 9(2).
                01 WS-N PIC N(4).
                PROCEDURE DIVISION.
                MAIN.
                    COMPUTE WS-L = LENGTH OF WS-A.
                    COMPUTE WS-LG = LENGTH OF WS-G.
                    DISPLAY "L=" WS-L " LG=" WS-LG.
                    DISPLAY "D=" LENGTH OF WS-G.
                    COMPUTE WS-LG = FUNCTION BYTE-LENGTH(WS-N).
                    DISPLAY "B=" WS-LG.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-length-of"));

        assertThat(run(result)).isEqualTo(
                "L=05 LG=05\n"
                        + "D=5\n"
                        + "B=08\n");
    }

    @Test
    void supportsOrdinalAggregateIntrinsics() throws Exception {
        Path source = tempDirectory.resolve("ORDAGG.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. ORDAGG.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-MAX-POS PIC 9.
                01 WS-MIN-POS PIC 9.
                01 WS-TIE-POS PIC 9.
                PROCEDURE DIVISION.
                MAIN.
                    COMPUTE WS-MAX-POS = FUNCTION ORD-MAX(3, 5, 2).
                    COMPUTE WS-MIN-POS = FUNCTION ORD-MIN(3, 5, 2).
                    COMPUTE WS-TIE-POS = FUNCTION ORD-MAX(5, 3, 5).
                    DISPLAY "MAXP=" WS-MAX-POS
                        " MINP=" WS-MIN-POS
                        " TIE=" WS-TIE-POS.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-ordinal-aggregate"));

        assertThat(run(result)).isEqualTo("MAXP=2 MINP=3 TIE=1\n");
    }

    @Test
    void supportsRandomAndFactorial() throws Exception {
        Path source = tempDirectory.resolve("RANDFACT.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. RANDFACT.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-R PIC 9V9999.
                01 WS-F PIC 9(4).
                PROCEDURE DIVISION.
                MAIN.
                    COMPUTE WS-R = FUNCTION RANDOM.
                    IF WS-R >= 0 AND WS-R < 1
                        DISPLAY "RANGE-OK"
                    END-IF.
                    COMPUTE WS-R = FUNCTION RANDOM(42).
                    IF WS-R >= 0 AND WS-R < 1
                        DISPLAY "SEED-OK"
                    END-IF.
                    COMPUTE WS-F = FUNCTION FACTORIAL(5).
                    DISPLAY "F=" WS-F.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-random-factorial"));

        assertThat(run(result)).isEqualTo(
                "RANGE-OK\n"
                        + "SEED-OK\n"
                        + "F=0120\n");
    }

    @Test
    void supportsOrdAndCharIntrinsics() throws Exception {
        Path source = tempDirectory.resolve("ORDCHAR.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. ORDCHAR.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 TEXT PIC X(3) VALUE "ABC".
                01 WS-CODE PIC 9(3).
                01 WS-CHAR PIC X.
                PROCEDURE DIVISION.
                MAIN.
                    COMPUTE WS-CODE = FUNCTION ORD(TEXT(1:1)).
                    MOVE FUNCTION CHAR(66) TO WS-CHAR.
                    DISPLAY "ORD=" WS-CODE.
                    DISPLAY "CH=" WS-CHAR.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-ord-char"));

        assertThat(run(result)).isEqualTo(
                "ORD=066\n"
                        + "CH=A\n");
    }

    @Test
    void supportsDateAndCompileIntrinsics() throws Exception {
        Path source = tempDirectory.resolve("DATEINTR.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. DATEINTR.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-DATE PIC X(21).
                01 WS-COMPILED PIC X(16).
                PROCEDURE DIVISION.
                MAIN.
                    MOVE FUNCTION CURRENT-DATE TO WS-DATE.
                    MOVE FUNCTION WHEN-COMPILED TO WS-COMPILED.
                    DISPLAY "D=" WS-DATE.
                    DISPLAY "C=" WS-COMPILED.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-date-intrinsic"));

        String output = run(result);
        assertThat(output).containsPattern("(?m)^D=\\d{16}[+-]\\d{4}$");
        assertThat(output).containsPattern("(?m)^C=\\d{16}$");
    }

    @Test
    void trimSupportsLeadingAndTrailing() throws Exception {
        Path source = tempDirectory.resolve("TRIM2.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. TRIM2.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 TEXT PIC X(6) VALUE "  AB  ".
                PROCEDURE DIVISION.
                MAIN.
                    DISPLAY "[" FUNCTION TRIM(TEXT LEADING) "]".
                    DISPLAY "[" FUNCTION TRIM(TEXT TRAILING) "]".
                    DISPLAY "[" FUNCTION TRIM(TEXT) "]".
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-trim2"));

        assertThat(run(result)).isEqualTo(
                "[AB  ]\n"
                        + "[  AB]\n"
                        + "[AB]\n");
    }

    @Test
    void supportsTestIntrinsics() throws Exception {
        Path source = tempDirectory.resolve("TESTINTR.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. TESTINTR.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-R PIC 9.
                PROCEDURE DIVISION.
                MAIN.
                    COMPUTE WS-R = FUNCTION TEST-NUMVAL("123.45").
                    DISPLAY "N1=" WS-R.
                    COMPUTE WS-R = FUNCTION TEST-NUMVAL("12A").
                    DISPLAY "N2=" WS-R.
                    COMPUTE WS-R = FUNCTION TEST-NUMVAL-C("$1,234.50").
                    DISPLAY "C1=" WS-R.
                    COMPUTE WS-R = FUNCTION TEST-DATE-YYYYMMDD(20260228).
                    DISPLAY "D1=" WS-R.
                    COMPUTE WS-R = FUNCTION TEST-DATE-YYYYMMDD(20260229).
                    DISPLAY "D2=" WS-R.
                    COMPUTE WS-R = FUNCTION TEST-DAY-YYYYDDD(2026365).
                    DISPLAY "Y1=" WS-R.
                    COMPUTE WS-R = FUNCTION TEST-DAY-YYYYDDD(2026367).
                    DISPLAY "Y2=" WS-R.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-test-intrinsic"));

        assertThat(run(result)).isEqualTo(
                "N1=0\n"
                        + "N2=3\n"
                        + "C1=0\n"
                        + "D1=0\n"
                        + "D2=3\n"
                        + "Y1=0\n"
                        + "Y2=2\n");
    }

    @Test
    void supportsMathematicalIntrinsicFunctions() throws Exception {
        Path source = tempDirectory.resolve("MATHINTR.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. MATHINTR.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-R PIC 9V9999.
                01 WS-HALF PIC 9V9999.
                PROCEDURE DIVISION.
                MAIN.
                    COMPUTE WS-R = FUNCTION PI.
                    IF WS-R > 3.14 AND WS-R < 3.15
                        DISPLAY "PI-OK"
                    END-IF.
                    COMPUTE WS-HALF = FUNCTION PI / 2.
                    COMPUTE WS-R = FUNCTION SIN(WS-HALF).
                    IF WS-R > 0.99 AND WS-R < 1.01
                        DISPLAY "SIN-OK"
                    END-IF.
                    COMPUTE WS-R = FUNCTION LOG(FUNCTION E).
                    IF WS-R > 0.99 AND WS-R < 1.01
                        DISPLAY "LOG-OK"
                    END-IF.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-math-intrinsics"));

        assertThat(run(result)).isEqualTo("PI-OK\nSIN-OK\nLOG-OK\n");
    }

    @Test
    void supportsTextIntrinsics() throws Exception {
        Path source = tempDirectory.resolve("TEXTINTR.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. TEXTINTR.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-T PIC X(5) VALUE "ABABA".
                PROCEDURE DIVISION.
                MAIN.
                    MOVE FUNCTION SUBSTITUTE(WS-T, "A", "X") TO WS-T.
                    DISPLAY "S=" WS-T.
                    DISPLAY "H=" FUNCTION HEX-OF("AB").
                    MOVE FUNCTION HEX-TO-CHAR("4142") TO WS-T.
                    DISPLAY "R=" WS-T.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-text-intrinsic"));

        assertThat(run(result)).isEqualTo(
                "S=XBXBX\n"
                        + "H=4142\n"
                        + "R=AB   \n");
    }

    @Test
    void supportsAdditionalTextIntrinsics() throws Exception {
        Path source = tempDirectory.resolve("TEXTINTR2.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. TEXTINTR2.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-T PIC X(6) VALUE "AB  ".
                01 WS-N PIC N(3) VALUE "あいう".
                01 WS-L PIC 9.
                PROCEDURE DIVISION.
                MAIN.
                    COMPUTE WS-L = FUNCTION STORED-CHAR-LENGTH(WS-T).
                    DISPLAY "L=" WS-L.
                    DISPLAY "R=" FUNCTION REVERSE("ABC").
                    DISPLAY "D=" FUNCTION DISPLAY-OF("AB").
                    DISPLAY "N=" FUNCTION NATIONAL-OF(WS-N).
                    DISPLAY "C=" FUNCTION CONCATENATE("AB", "CD", "EF").
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-text-intrinsic2"));

        assertThat(run(result)).isEqualTo(
                "L=2\n"
                        + "R=CBA\n"
                        + "D=AB\n"
                        + "N=あいう\n"
                        + "C=ABCDEF\n");
    }

    @Test
    void supportsNumvalC() throws Exception {
        Path source = tempDirectory.resolve("NUMVALC.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. NUMVALC.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-A PIC S9(5)V99.
                01 WS-B PIC S9(5)V99.
                PROCEDURE DIVISION.
                MAIN.
                    COMPUTE WS-A = FUNCTION NUMVAL-C("$1,234.50").
                    DISPLAY "A=" WS-A.
                    COMPUTE WS-B = FUNCTION NUMVAL-C("($1,234.50)").
                    DISPLAY "B=" WS-B.
                    COMPUTE WS-A = FUNCTION NUMVAL("1,234.50").
                    DISPLAY "C=" WS-A.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-numvalc"));

        assertThat(run(result)).isEqualTo(
                "A=0123450\n"
                        + "B=-0123450\n"
                        + "C=0123450\n");
    }

    @Test
    void supportsAdditionalNumericIntrinsicFunctions() throws Exception {
        Path source = tempDirectory.resolve("INTRINSIC2.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. INTRINSIC2.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 R-MOD PIC S9(2).
                01 R-REM PIC S9(2).
                01 R-SQRT PIC 9(3).
                01 R-INT PIC S9(2).
                01 R-SIGN PIC S9(1).
                PROCEDURE DIVISION.
                MAIN.
                    COMPUTE R-MOD = FUNCTION MOD(-17, 5).
                    COMPUTE R-REM = FUNCTION REM(-17, 5).
                    COMPUTE R-SQRT = FUNCTION SQRT(16).
                    COMPUTE R-INT = FUNCTION INTEGER(-3.7).
                    COMPUTE R-SIGN = FUNCTION SIGN(-5).
                    DISPLAY "MOD=" R-MOD " REM=" R-REM " SQRT=" R-SQRT
                        " INT=" R-INT " SIGN=" R-SIGN.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-intrinsic2"));

        assertThat(run(result)).isEqualTo("MOD=03 REM=-02 SQRT=004 INT=-04 SIGN=-1\n");
    }

    @Test
    void displaySupportsNoAdvancing() throws Exception {
        Path source = tempDirectory.resolve("NOADV.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. NOADV.
                PROCEDURE DIVISION.
                MAIN.
                    DISPLAY "A" WITH NO ADVANCING.
                    DISPLAY "B".
                    DISPLAY "C" WITH NO ADVANCING.
                    DISPLAY "D".
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-no-advancing"));

        assertThat(run(result)).isEqualTo("AB\nCD\n");
    }

    @Test
    void exitPerformControlsLoops() throws Exception {
        Path source = tempDirectory.resolve("EXITPERF.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. EXITPERF.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-I PIC 9(2).
                01 WS-SUM PIC 9(3) VALUE 0.
                01 WS-P PIC 9(2) VALUE 0.
                01 WS-Q PIC 9(2) VALUE 0.
                PROCEDURE DIVISION.
                MAIN.
                    PERFORM VARYING WS-I FROM 1 BY 1 UNTIL WS-I > 5
                        IF WS-I = 3
                            EXIT PERFORM CYCLE
                        END-IF
                        IF WS-I = 5
                            EXIT PERFORM
                        END-IF
                        ADD WS-I TO WS-SUM
                    END-PERFORM.
                    DISPLAY "SUM=" WS-SUM.
                    PERFORM VARYING WS-I FROM 1 BY 1 UNTIL WS-I > 3
                        PERFORM OUT-PARA
                    END-PERFORM.
                    DISPLAY "Q=" WS-Q.
                    PERFORM VARYING WS-I FROM 1 BY 1 UNTIL WS-I > 5
                        ADD 1 TO WS-P
                        IF WS-P = 3
                            EXIT PERFORM
                        END-IF
                    END-PERFORM.
                    DISPLAY "P=" WS-P.
                    STOP RUN.
                OUT-PARA.
                    ADD 1 TO WS-Q.
                    IF WS-I = 2
                        EXIT PERFORM CYCLE
                    END-IF.
                    ADD 10 TO WS-Q.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-exit-perform"));

        assertThat(run(result)).isEqualTo(
                "SUM=007\n"
                        + "Q=23\n"
                        + "P=03\n");
    }

    @Test
    void exitParagraphReturnsFromParagraph() throws Exception {
        Path source = tempDirectory.resolve("EXITPARA.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. EXITPARA.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-N PIC 9(1) VALUE 0.
                PROCEDURE DIVISION.
                MAIN.
                    PERFORM FIRST-PARA.
                    PERFORM SECOND-PARA.
                    DISPLAY "AFTER=" WS-N.
                    STOP RUN.
                FIRST-PARA.
                    DISPLAY "A".
                    EXIT PARAGRAPH.
                    DISPLAY "B".
                SECOND-PARA.
                    ADD 1 TO WS-N.
                    EXIT PARAGRAPH.
                    DISPLAY "C".
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-exit-paragraph"));

        assertThat(run(result)).isEqualTo(
                "A\n"
                        + "AFTER=1\n");
    }

    @Test
    void supportsOutOfLinePerformTimes() throws Exception {
        Path source = tempDirectory.resolve("PERFORMOUT.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. PERFORMOUT.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-N PIC 9(2) VALUE 0.
                01 WS-M PIC 9(2) VALUE 0.
                PROCEDURE DIVISION.
                MAIN.
                    PERFORM ADD-PARA 3 TIMES.
                    DISPLAY "N=" WS-N.
                    PERFORM TWO-PARA THRU THREE-PARA 2 TIMES.
                    DISPLAY "M=" WS-M.
                    STOP RUN.
                ADD-PARA.
                    ADD 1 TO WS-N.
                TWO-PARA.
                    ADD 1 TO WS-M.
                THREE-PARA.
                    ADD 10 TO WS-M.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-perform-out"));

        assertThat(run(result)).isEqualTo(
                "N=03\n"
                        + "M=22\n");
    }

    @Test
    void supportsPerformTimes() throws Exception {
        Path source = tempDirectory.resolve("PERFORMTIMES.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. PERFORMTIMES.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-COUNT PIC 9 VALUE 3.
                01 WS-SUM PIC 9(2) VALUE 0.
                PROCEDURE DIVISION.
                MAIN.
                    PERFORM 2 TIMES
                        DISPLAY "A"
                    END-PERFORM.
                    PERFORM WS-COUNT TIMES
                        ADD 1 TO WS-SUM
                    END-PERFORM.
                    DISPLAY "SUM=" WS-SUM.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-perform-times"));

        assertThat(run(result)).isEqualTo(
                "A\n"
                        + "A\n"
                        + "SUM=03\n");
    }

    @Test
    void supportsPerformUntil() throws Exception {
        Path source = tempDirectory.resolve("PERFUNTIL.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. PERFUNTIL.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-I PIC 9(2) VALUE 0.
                01 WS-TOTAL PIC 9(3) VALUE 0.
                PROCEDURE DIVISION.
                MAIN.
                    PERFORM ADD-ONE UNTIL WS-I >= 3.
                    DISPLAY "B=" WS-I "T=" WS-TOTAL.
                    MOVE 0 TO WS-I.
                    MOVE 0 TO WS-TOTAL.
                    PERFORM WITH TEST AFTER ADD-ONE UNTIL WS-I >= 0.
                    DISPLAY "A=" WS-I "T=" WS-TOTAL.
                    STOP RUN.
                ADD-ONE.
                    ADD 1 TO WS-I.
                    ADD WS-I TO WS-TOTAL.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-perform-until"));

        assertThat(run(result)).isEqualTo(
                "B=03T=006\n"
                        + "A=01T=001\n");
    }

    @Test
    void readsPreviousIndexedRecords() throws Exception {
        Path dataFile = tempDirectory.resolve("PREVIOUS.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("PREVIOUS.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. PREVIOUS.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT FILE-A ASSIGN TO "%s"
                        ORGANIZATION INDEXED
                        ACCESS MODE DYNAMIC
                        RECORD KEY IS A-KEY.
                DATA DIVISION.
                FILE SECTION.
                FD FILE-A.
                01 A-REC.
                   05 A-KEY PIC X(2).
                   05 A-DATA PIC X(3).
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT FILE-A.
                    MOVE "01" TO A-KEY.
                    MOVE "AAA" TO A-DATA.
                    WRITE A-REC.
                    MOVE "02" TO A-KEY.
                    MOVE "BBB" TO A-DATA.
                    WRITE A-REC.
                    MOVE "03" TO A-KEY.
                    MOVE "CCC" TO A-DATA.
                    WRITE A-REC.
                    CLOSE FILE-A.
                    OPEN INPUT FILE-A.
                    MOVE "03" TO A-KEY.
                    READ FILE-A
                        INVALID KEY DISPLAY "INVALID"
                    END-READ.
                    DISPLAY "R3=" A-KEY.
                    READ FILE-A PREVIOUS
                        AT END DISPLAY "BEG"
                    END-READ.
                    DISPLAY "P2=" A-KEY.
                    READ FILE-A PREVIOUS
                        AT END DISPLAY "BEG"
                    END-READ.
                    DISPLAY "P1=" A-KEY.
                    READ FILE-A PREVIOUS
                        AT END DISPLAY "BEGIN"
                    END-READ.
                    CLOSE FILE-A.
                    STOP RUN.
                """, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-previous"));

        assertThat(run(result)).isEqualTo(
                "R3=03\n"
                        + "P2=02\n"
                        + "P1=01\n"
                        + "BEGIN\n");
    }

    @Test
    void supportsInspectReplaceModes() throws Exception {
        Path source = tempDirectory.resolve("INSPECTREP.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. INSPECTREP.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-TEXT PIC X(6).
                PROCEDURE DIVISION.
                MAIN.
                    MOVE "ABABXX" TO WS-TEXT.
                    INSPECT WS-TEXT REPLACING LEADING "AB" BY "XY".
                    DISPLAY "L=" WS-TEXT.
                    MOVE "XXABAB" TO WS-TEXT.
                    INSPECT WS-TEXT REPLACING TRAILING "AB" BY "XY".
                    DISPLAY "T=" WS-TEXT.
                    MOVE "ABABAB" TO WS-TEXT.
                    INSPECT WS-TEXT REPLACING ALL "AB" BY "XY".
                    DISPLAY "A=" WS-TEXT.
                    MOVE "ABABAB" TO WS-TEXT.
                    INSPECT WS-TEXT REPLACING FIRST "AB" BY "XY".
                    DISPLAY "F=" WS-TEXT.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-inspect-replace"));

        assertThat(run(result)).isEqualTo(
                "L=XYXYXX\n"
                        + "T=XXXYXY\n"
                        + "A=XYXYXY\n"
                        + "F=XYABAB\n");
    }

    @Test
    void supportsGroupRecordAndAlternateKeys() throws Exception {
        Path dataFile = tempDirectory.resolve("GROUPKEY.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("GROUPKEY.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. GROUPKEY.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT FILE-A ASSIGN TO "%s"
                        ORGANIZATION INDEXED
                        ACCESS MODE DYNAMIC
                        RECORD KEY IS A-KEY
                        ALTERNATE RECORD KEY IS A-ALT.
                DATA DIVISION.
                FILE SECTION.
                FD FILE-A.
                01 A-REC.
                   05 A-KEY.
                      10 A-K1 PIC X.
                      10 A-K2 PIC X.
                   05 A-ALT.
                      10 A-ALT1 PIC X.
                      10 A-ALT2 PIC X.
                   05 A-DATA PIC X(3).
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT FILE-A.
                    MOVE "0" TO A-K1.
                    MOVE "1" TO A-K2.
                    MOVE "A" TO A-ALT1.
                    MOVE "A" TO A-ALT2.
                    MOVE "AAA" TO A-DATA.
                    WRITE A-REC.
                    MOVE "0" TO A-K1.
                    MOVE "2" TO A-K2.
                    MOVE "B" TO A-ALT1.
                    MOVE "B" TO A-ALT2.
                    MOVE "BBB" TO A-DATA.
                    WRITE A-REC.
                    CLOSE FILE-A.
                    OPEN INPUT FILE-A.
                    MOVE "0" TO A-K1.
                    MOVE "2" TO A-K2.
                    READ FILE-A
                        INVALID KEY DISPLAY "INVALID-PK"
                    END-READ.
                    DISPLAY "PK=" A-K1 A-K2 ":" A-DATA.
                    MOVE "A" TO A-ALT1.
                    MOVE "A" TO A-ALT2.
                    READ FILE-A KEY IS A-ALT
                        INVALID KEY DISPLAY "INVALID-AK"
                    END-READ.
                    DISPLAY "AK=" A-K1 A-K2 ":" A-DATA.
                    CLOSE FILE-A.
                    STOP RUN.
                """, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-group-key"));

        assertThat(run(result)).isEqualTo(
                "PK=02:BBB\n"
                        + "AK=01:AAA\n");
    }

    @Test
    void acceptsLongDateFormats() throws Exception {
        Path source = tempDirectory.resolve("ACCEPTDATE4.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. ACCEPTDATE4.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-DATE PIC X(8).
                01 WS-DAY PIC X(7).
                PROCEDURE DIVISION.
                MAIN.
                    ACCEPT WS-DATE FROM DATE YYYYMMDD.
                    ACCEPT WS-DAY FROM DAY YYYYDDD.
                    DISPLAY "DATE=" WS-DATE.
                    DISPLAY "DAY=" WS-DAY.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-accept-date4"));

        String output = run(result);
        assertThat(output).containsPattern("(?m)^DATE=\\d{8}$");
        assertThat(output).containsPattern("(?m)^DAY=\\d{7}$");
    }

    @Test
    void acceptsDateAndTimeSources() throws Exception {
        Path source = tempDirectory.resolve("ACCEPTDATE.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. ACCEPTDATE.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-DATE PIC X(6).
                01 WS-TIME PIC X(6).
                01 WS-DAY PIC X(5).
                01 WS-DOW PIC 9.
                PROCEDURE DIVISION.
                MAIN.
                    ACCEPT WS-DATE FROM DATE.
                    ACCEPT WS-TIME FROM TIME.
                    ACCEPT WS-DAY FROM DAY.
                    ACCEPT WS-DOW FROM DAY-OF-WEEK.
                    DISPLAY "DATE=" WS-DATE.
                    DISPLAY "TIME=" WS-TIME.
                    DISPLAY "DAY=" WS-DAY.
                    DISPLAY "DOW=" WS-DOW.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-accept-date"));

        String output = run(result);
        assertThat(output).containsPattern("(?m)^DATE=\\d{6}$");
        assertThat(output).containsPattern("(?m)^TIME=\\d{6}$");
        assertThat(output).containsPattern("(?m)^DAY=\\d{5}$");
        assertThat(output).containsPattern("(?m)^DOW=[1-7]$");
    }

    @Test
    void acceptsEnvironmentValues() throws Exception {
        Path source = tempDirectory.resolve("ACCEPTENV.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. ACCEPTENV.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-ENV PIC X(10).
                01 WS-NAME PIC X(10) VALUE "PATH".
                PROCEDURE DIVISION.
                MAIN.
                    ACCEPT WS-ENV FROM ENVIRONMENT "PATH".
                    IF WS-ENV = SPACES
                        DISPLAY "PATH-EMPTY"
                    ELSE
                        DISPLAY "PATH-FOUND"
                    END-IF.
                    ACCEPT WS-ENV FROM ENVIRONMENT WS-NAME.
                    IF WS-ENV = SPACES
                        DISPLAY "NAME-EMPTY"
                    ELSE
                        DISPLAY "NAME-FOUND"
                    END-IF.
                    ACCEPT WS-ENV
                        FROM ENVIRONMENT "JCOBOL_MISSING_ENV_VAR_123".
                    IF WS-ENV = SPACES
                        DISPLAY "MISSING-EMPTY"
                    ELSE
                        DISPLAY "MISSING-FOUND"
                    END-IF.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-accept-env"));

        assertThat(run(result)).isEqualTo(
                "PATH-FOUND\nNAME-FOUND\nMISSING-EMPTY\n");
    }

    @Test
    void initialProgramResetsWorkingStorageOnEveryRun() throws Exception {
        Path source = tempDirectory.resolve("INITIAL2.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. INITIAL2 IS INITIAL.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-N PIC 9(2) VALUE 5.
                PROCEDURE DIVISION.
                MAIN.
                    ADD 1 TO WS-N.
                    DISPLAY "N=" WS-N.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-initial2"));

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        PrintStream originalOut = CobolRuntime.out();
        PrintStream originalErr = CobolRuntime.err();
        CobolRuntime.setOut(new PrintStream(bytes, true, StandardCharsets.UTF_8));
        CobolRuntime.setErr(new PrintStream(
                OutputStream.nullOutputStream(), true, StandardCharsets.UTF_8));
        try (CobolProgram program = CobolRuntime.load(
                result.classesDir(), result.programId())) {
            program.run();
            program.run();
        } finally {
            CobolRuntime.setOut(originalOut);
            CobolRuntime.setErr(originalErr);
        }

        assertThat(bytes.toString(StandardCharsets.UTF_8).replace("\r\n", "\n"))
                .isEqualTo("N=06\nN=06\n");
    }

    @Test
    void initialProgramPreservesLinkageAcrossRuns() throws Exception {
        Path source = tempDirectory.resolve("INITLINK.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. INITLINK IS INITIAL.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-N PIC 9.
                LINKAGE SECTION.
                01 L-A PIC X(3).
                PROCEDURE DIVISION USING L-A.
                MAIN.
                    ADD 1 TO WS-N.
                    DISPLAY "N=" WS-N " A=" L-A.
                    DISPLAY "NP=" NUMBER-OF-CALL-PARAMETERS.
                    GOBACK.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-initial-linkage"));

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        PrintStream originalOut = CobolRuntime.out();
        PrintStream originalErr = CobolRuntime.err();
        CobolRuntime.setOut(new PrintStream(bytes, true, StandardCharsets.UTF_8));
        CobolRuntime.setErr(new PrintStream(
                OutputStream.nullOutputStream(), true, StandardCharsets.UTF_8));
        try (CobolProgram program = CobolRuntime.load(
                result.classesDir(), result.programId())) {
            CobolCall call = new CobolCall(
                    "INITLINK",
                    new CobolCall.Argument(
                            "ABC".getBytes(StandardCharsets.US_ASCII),
                            CobolCall.Mode.REFERENCE));
            program.run(call);
            program.run(call);
        } finally {
            CobolRuntime.setOut(originalOut);
            CobolRuntime.setErr(originalErr);
        }

        assertThat(bytes.toString(StandardCharsets.UTF_8).replace("\r\n", "\n"))
                .isEqualTo("N=1 A=ABC\nNP=0001\nN=1 A=ABC\nNP=0001\n");
    }

    @Test
    void acceptsCommandLineArguments() throws Exception {
        Path source = tempDirectory.resolve("ACCEPTCMD.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. ACCEPTCMD.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-CMD PIC X(13).
                PROCEDURE DIVISION.
                MAIN.
                    ACCEPT WS-CMD FROM COMMAND-LINE.
                    DISPLAY "C=" WS-CMD.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-accept-command-line"));

        CobolRuntime.setCommandLine("ONE", "TWO THREE");
        try {
            assertThat(run(result)).isEqualTo("C=ONE TWO THREE\n");
        } finally {
            CobolRuntime.setCommandLine();
        }
    }

    @Test
    void acceptsInitialProgramAttribute() throws Exception {
        Path source = tempDirectory.resolve("INITIAL.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. INITIALPROG IS INITIAL.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-N PIC 9(2) VALUE 1.
                PROCEDURE DIVISION.
                MAIN.
                    ADD 1 TO WS-N.
                    DISPLAY "N=" WS-N.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-initial"));

        assertThat(run(result)).isEqualTo("N=02\n");
    }

    @Test
    void supportsDivideRemainder() throws Exception {
        Path source = tempDirectory.resolve("REMAINDER.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. REMAINDER.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 A PIC 9(2) VALUE 10.
                01 B PIC 9(2) VALUE 3.
                01 Q PIC 9(2).
                01 R PIC 9(2).
                PROCEDURE DIVISION.
                MAIN.
                    DIVIDE B INTO A GIVING Q REMAINDER R.
                    DISPLAY "Q1=" Q "R1=" R.
                    DIVIDE A BY B GIVING Q REMAINDER R.
                    DISPLAY "Q2=" Q "R2=" R.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-remainder"));

        assertThat(run(result)).isEqualTo(
                "Q1=03R1=01\n"
                        + "Q2=03R2=01\n");
    }

    @Test
    void supportsEvaluateAlso() throws Exception {
        Path source = tempDirectory.resolve("EVALUATEALSO.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. EVALUATEALSO.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 A PIC 9(2) VALUE 2.
                01 B PIC X VALUE "B".
                PROCEDURE DIVISION.
                MAIN.
                    EVALUATE A ALSO B
                        WHEN 1 ALSO "A" DISPLAY "1A"
                        WHEN 2 ALSO "B" DISPLAY "2B"
                        WHEN ANY ALSO "C" DISPLAY "XC"
                        WHEN OTHER DISPLAY "OTHER"
                    END-EVALUATE.
                    MOVE 1 TO A.
                    MOVE "C" TO B.
                    EVALUATE A ALSO B
                        WHEN 1 ALSO "A" DISPLAY "1A"
                        WHEN 2 ALSO "B" DISPLAY "2B"
                        WHEN ANY ALSO "C" DISPLAY "XC"
                        WHEN OTHER DISPLAY "OTHER"
                    END-EVALUATE.
                    MOVE 9 TO A.
                    MOVE "Z" TO B.
                    EVALUATE A ALSO B
                        WHEN 1 ALSO "A" DISPLAY "1A"
                        WHEN 2 ALSO "B" DISPLAY "2B"
                        WHEN ANY ALSO "C" DISPLAY "XC"
                        WHEN OTHER DISPLAY "OTHER"
                    END-EVALUATE.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-evaluate-also"));

        assertThat(run(result)).isEqualTo("2B\nXC\nOTHER\n");
    }

    @Test
    void supportsEvaluateTrueAlso() throws Exception {
        Path source = tempDirectory.resolve("EVALUATETRUEALSO.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. EVALUATETRUEALSO.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 A PIC 9(2) VALUE 7.
                01 B PIC X VALUE "B".
                PROCEDURE DIVISION.
                MAIN.
                    EVALUATE TRUE ALSO B
                        WHEN A > 5 ALSO "B" DISPLAY "BIG-B"
                        WHEN A > 5 ALSO ANY DISPLAY "BIG"
                        WHEN OTHER DISPLAY "OTHER"
                    END-EVALUATE.
                    MOVE 2 TO A.
                    EVALUATE TRUE ALSO B
                        WHEN A > 5 ALSO "B" DISPLAY "BIG-B"
                        WHEN A > 5 ALSO ANY DISPLAY "BIG"
                        WHEN OTHER DISPLAY "OTHER"
                    END-EVALUATE.
                    MOVE "Z" TO B.
                    EVALUATE TRUE ALSO B
                        WHEN A > 5 ALSO "B" DISPLAY "BIG-B"
                        WHEN A > 5 ALSO ANY DISPLAY "BIG"
                        WHEN OTHER DISPLAY "OTHER"
                    END-EVALUATE.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-evaluate-true-also"));

        assertThat(run(result)).isEqualTo("BIG-B\nOTHER\nOTHER\n");
    }

    @Test
    void divisionByZeroRaisesSizeError() throws Exception {
        Path source = tempDirectory.resolve("DIVZERO.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. DIVZERO.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 A PIC 9(3) VALUE 10.
                01 B PIC 9(3) VALUE 0.
                01 C PIC 9(3).
                PROCEDURE DIVISION.
                MAIN.
                    COMPUTE C = A / B
                        ON SIZE ERROR DISPLAY "COMPUTE-ERR"
                        NOT ON SIZE ERROR DISPLAY "COMPUTE-OK"
                    END-COMPUTE.
                    DIVIDE B INTO A GIVING C
                        ON SIZE ERROR DISPLAY "DIVIDE-ERR"
                        NOT ON SIZE ERROR DISPLAY "DIVIDE-OK"
                    END-DIVIDE.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-divide-zero"));

        assertThat(run(result)).isEqualTo("COMPUTE-ERR\nDIVIDE-ERR\n");
    }

    @Test
    void supportsOnSizeError() throws Exception {
        Path source = tempDirectory.resolve("SIZEERROR.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. SIZEERROR.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 X PIC 9(2) VALUE 1.
                01 Z PIC 9(3).
                PROCEDURE DIVISION.
                MAIN.
                    ADD 99 TO X
                        ON SIZE ERROR DISPLAY "ADD-SIZE"
                        NOT ON SIZE ERROR DISPLAY "ADD-OK"
                    END-ADD.
                    DISPLAY "X=" X.
                    ADD 1 TO X
                        ON SIZE ERROR DISPLAY "ADD-SIZE2"
                        NOT ON SIZE ERROR DISPLAY "ADD-OK2"
                    END-ADD.
                    DISPLAY "X2=" X.
                    COMPUTE Z = 1234
                        ON SIZE ERROR DISPLAY "COMP-SIZE"
                        NOT ON SIZE ERROR DISPLAY "COMP-OK"
                    END-COMPUTE.
                    DISPLAY "Z=" Z.
                    MULTIPLY 100 BY X
                        ON SIZE ERROR DISPLAY "MUL-SIZE"
                    END-MULTIPLY.
                    DISPLAY "X3=" X.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-size-error"));

        assertThat(run(result)).isEqualTo(
                "ADD-SIZE\n"
                        + "X=01\n"
                        + "ADD-OK2\n"
                        + "X2=02\n"
                        + "COMP-SIZE\n"
                        + "Z=000\n"
                        + "MUL-SIZE\n"
                        + "X3=02\n");
    }

    @Test
    void supportsInspectTrailingTally() throws Exception {
        Path source = tempDirectory.resolve("INSPECTTR.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. INSPECTTR.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-TEXT PIC X(6) VALUE "XXABAB".
                01 WS-COUNT PIC 9(2).
                PROCEDURE DIVISION.
                MAIN.
                    INSPECT WS-TEXT TALLYING WS-COUNT FOR TRAILING "AB".
                    DISPLAY "T=" WS-COUNT.
                    MOVE "ABABXX" TO WS-TEXT.
                    INSPECT WS-TEXT TALLYING WS-COUNT FOR LEADING "AB".
                    DISPLAY "L=" WS-COUNT.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-inspect-trailing"));

        assertThat(run(result)).isEqualTo(
                "T=02\n"
                        + "L=04\n");
    }

    @Test
    void supportsRoundedArithmetic() throws Exception {
        Path source = tempDirectory.resolve("ROUNDED.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. ROUNDED.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 A PIC 9V99 VALUE 1.25.
                01 B PIC 9V9.
                01 C PIC 9V9.
                PROCEDURE DIVISION.
                MAIN.
                    COMPUTE B = A.
                    COMPUTE C = A ROUNDED.
                    IF B = 1.2 DISPLAY "TRUNC" END-IF.
                    IF C = 1.3 DISPLAY "ROUND" END-IF.
                    ADD 0.01 TO A GIVING B ROUNDED.
                    IF B = 1.3 DISPLAY "ADD-ROUND" END-IF.
                    DIVIDE 2 INTO A GIVING C ROUNDED.
                    IF C = 0.6 DISPLAY "DIV-ROUND" END-IF.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-rounded"));

        assertThat(run(result)).isEqualTo(
                "TRUNC\nROUND\nADD-ROUND\nDIV-ROUND\n");
    }

    @Test
    void supportsWriteFromAndReadInto() throws Exception {
        Path dataFile = tempDirectory.resolve("FROMINTO.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("FROMINTO.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. FROMINTO.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT OUT-FILE ASSIGN TO "%s"
                        ORGANIZATION SEQUENTIAL.
                    SELECT IN-FILE ASSIGN TO "%s"
                        ORGANIZATION SEQUENTIAL.
                DATA DIVISION.
                FILE SECTION.
                FD OUT-FILE.
                01 OUT-REC PIC X(5).
                FD IN-FILE.
                01 IN-REC PIC X(5).
                WORKING-STORAGE SECTION.
                01 WS-SOURCE PIC X(5) VALUE "WORLD".
                01 WS-COPY PIC X(5).
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT OUT-FILE.
                    WRITE OUT-REC FROM WS-SOURCE.
                    CLOSE OUT-FILE.
                    OPEN INPUT IN-FILE.
                    READ IN-FILE INTO WS-COPY
                        AT END DISPLAY "EOF"
                    END-READ.
                    DISPLAY "COPY=" WS-COPY.
                    DISPLAY "IN=" IN-REC.
                    CLOSE IN-FILE.
                    STOP RUN.
                """, dataPath, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-from-into"));

        assertThat(run(result)).isEqualTo(
                "COPY=WORLD\n"
                        + "IN=WORLD\n");
    }

    @Test
    void supportsRewriteFromForIndexedFiles() throws Exception {
        Path dataFile = tempDirectory.resolve("REWRITEFROM.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("REWRITEFROM.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. REWRITEFROM.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT FILE-A ASSIGN TO "%s"
                        ORGANIZATION INDEXED
                        ACCESS MODE DYNAMIC
                        RECORD KEY IS A-KEY.
                DATA DIVISION.
                FILE SECTION.
                FD FILE-A.
                01 A-REC.
                   05 A-KEY PIC X(2).
                   05 A-DATA PIC X(3).
                WORKING-STORAGE SECTION.
                01 WS-TABLE.
                   05 WS-SOURCE OCCURS 2 TIMES PIC X(5).
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT FILE-A.
                    MOVE "01" TO A-KEY.
                    MOVE "AAA" TO A-DATA.
                    WRITE A-REC.
                    CLOSE FILE-A.
                    OPEN I-O FILE-A.
                    MOVE "01" TO A-KEY.
                    MOVE "01XXX" TO WS-SOURCE(1).
                    REWRITE A-REC FROM WS-SOURCE(1).
                    CLOSE FILE-A.
                    OPEN INPUT FILE-A.
                    MOVE "01" TO A-KEY.
                    READ FILE-A
                        INVALID KEY DISPLAY "INVALID"
                    END-READ.
                    DISPLAY "DATA=" A-DATA.
                    CLOSE FILE-A.
                    STOP RUN.
                """, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-rewrite-from"));

        assertThat(run(result)).isEqualTo("DATA=XXX\n");
    }

    @Test
    void supportsQualifiedTableNames() throws Exception {
        Path source = tempDirectory.resolve("QUALSUB.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. QUALSUB.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 GA.
                   05 TBL OCCURS 2 TIMES PIC X(3).
                01 GB.
                   05 TBL OCCURS 2 TIMES PIC X(3).
                PROCEDURE DIVISION.
                MAIN.
                    MOVE "AAA" TO TBL OF GA(1).
                    MOVE "BBB" TO TBL OF GB(1).
                    DISPLAY "A=" TBL OF GA(1) "B=" TBL OF GB(1).
                    DISPLAY "S=" TBL OF GA(1)(1:2).
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-qualified-sub"));

        assertThat(run(result)).isEqualTo(
                "A=AAAB=BBB\n"
                        + "S=AA\n");
    }

    @Test
    void supportsReferenceModificationOfTableElements() throws Exception {
        Path source = tempDirectory.resolve("REFTABLE.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. REFTABLE.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-T.
                   05 WS-V OCCURS 2 TIMES PIC X(5).
                PROCEDURE DIVISION.
                MAIN.
                    MOVE "ABCDE" TO WS-V(1).
                    MOVE "XYZ" TO WS-V(2).
                    DISPLAY "S=" WS-V(1)(2:3).
                    MOVE WS-V(2)(1:2) TO WS-V(1)(4:2).
                    DISPLAY "V=" WS-V(1).
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-refmod-table"));

        assertThat(run(result)).isEqualTo(
                "S=BCD\n"
                        + "V=ABCXY\n");
    }

    @Test
    void supportsReferenceModification() throws Exception {
        Path source = tempDirectory.resolve("REFMOD.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. REFMOD.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-TEXT PIC X(10) VALUE "ABCDEFGHIJ".
                01 WS-OUT PIC X(3).
                PROCEDURE DIVISION.
                MAIN.
                    DISPLAY "S1=" WS-TEXT(3:4).
                    MOVE WS-TEXT(2:3) TO WS-OUT.
                    DISPLAY "S2=" WS-OUT.
                    MOVE "XY" TO WS-TEXT(5:2).
                    DISPLAY "S3=" WS-TEXT.
                    DISPLAY "S4=" WS-TEXT(1:5) ":" WS-TEXT(7:4).
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-refmod"));

        assertThat(run(result)).isEqualTo(
                "S1=CDEF\n"
                        + "S2=BCD\n"
                        + "S3=ABCDXYGHIJ\n"
                        + "S4=ABCDX:GHIJ\n");
    }

    @Test
    void acceptsInputFromStandardInput() throws Exception {
        Path source = tempDirectory.resolve("ACCEPT.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. ACCEPTDEMO.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-TEXT PIC X(5).
                01 WS-NUM PIC 9(3).
                PROCEDURE DIVISION.
                MAIN.
                    ACCEPT WS-TEXT FROM CONSOLE.
                    ACCEPT WS-NUM.
                    DISPLAY "T=" WS-TEXT.
                    DISPLAY "N=" WS-NUM.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-accept"));

        CobolRuntime.setIn(new ByteArrayInputStream(
                "\uFEFFHELLO\n42\n".getBytes(StandardCharsets.UTF_8)));
        try {
            assertThat(run(result)).isEqualTo(
                "T=HELLO\n"
                        + "N=042\n");
        } finally {
            CobolRuntime.resetIn();
        }
    }

    @Test
    void acceptsJapaneseInputWithoutSplittingSurrogatePairs() throws Exception {
        Path source = tempDirectory.resolve("ACCEPTJP.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. ACCEPTJP.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-TEXT PIC X(6).
                01 WS-NAT PIC N(3).
                PROCEDURE DIVISION.
                MAIN.
                    ACCEPT WS-TEXT FROM CONSOLE.
                    ACCEPT WS-NAT FROM CONSOLE.
                    DISPLAY "T=" WS-TEXT.
                    DISPLAY "N=" WS-NAT.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-accept-jp"));

        CobolRuntime.setIn(new ByteArrayInputStream(
                "あいう\n😀😀\n".getBytes(StandardCharsets.UTF_8)));
        try {
            assertThat(run(result)).isEqualTo(
                    "T=あい\n"
                            + "N=😀 \n");
        } finally {
            CobolRuntime.resetIn();
        }
    }

    @Test
    void supportsMultiplyDivideAndGiving() throws Exception {
        Path source = tempDirectory.resolve("ARITH2.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. ARITH2.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 A PIC 9(3) VALUE 6.
                01 B PIC 9(3) VALUE 7.
                01 C PIC 9(3).
                01 D PIC 9(3) VALUE 20.
                PROCEDURE DIVISION.
                MAIN.
                    MULTIPLY A BY B.
                    DISPLAY "M1=" B.
                    MOVE 7 TO B.
                    MULTIPLY A BY B GIVING C.
                    DISPLAY "M2=" B ":" C.
                    ADD A TO B GIVING C.
                    DISPLAY "A1=" C.
                    ADD A B TO D.
                    DISPLAY "A2=" D.
                    MOVE 20 TO D.
                    SUBTRACT A B FROM D.
                    DISPLAY "S2=" D.
                    MOVE 10 TO D.
                    ADD A B TO D GIVING C.
                    DISPLAY "A3=" C.
                    SUBTRACT A FROM B GIVING C.
                    DISPLAY "S1=" C.
                    MOVE 12 TO B.
                    DIVIDE 3 INTO B GIVING C.
                    DISPLAY "D1=" C.
                    MOVE 12 TO B.
                    DIVIDE 3 INTO B.
                    DISPLAY "D2=" B.
                    DIVIDE 12 BY 3 GIVING C.
                    DISPLAY "D3=" C.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-arith2"));

        assertThat(run(result)).isEqualTo(
                "M1=042\n"
                        + "M2=007:042\n"
                        + "A1=013\n"
                        + "A2=033\n"
                        + "S2=007\n"
                        + "A3=023\n"
                        + "S1=001\n"
                        + "D1=004\n"
                        + "D2=004\n"
                        + "D3=004\n");
    }

    @Test
    void supportsOccursDependingOn() throws Exception {
        Path source = tempDirectory.resolve("ODO.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. ODO.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-COUNT PIC 9(2) VALUE 3.
                01 WS-KEYS.
                   05 WS-KEY PIC X(2) OCCURS 1 TO 5 TIMES
                       DEPENDING ON WS-COUNT
                       ASCENDING KEY IS WS-KEY
                       INDEXED BY WS-IX.
                01 WS-NAMES.
                   05 WS-NAME PIC X(3) OCCURS 5 TIMES.
                01 WS-TARGET PIC X(2).
                PROCEDURE DIVISION.
                MAIN.
                    MOVE 5 TO WS-COUNT.
                    MOVE "10" TO WS-KEY(1).
                    MOVE "20" TO WS-KEY(2).
                    MOVE "30" TO WS-KEY(3).
                    MOVE "40" TO WS-KEY(4).
                    MOVE "50" TO WS-KEY(5).
                    MOVE "AAA" TO WS-NAME(1).
                    MOVE "BBB" TO WS-NAME(2).
                    MOVE "CCC" TO WS-NAME(3).
                    MOVE "DDD" TO WS-NAME(4).
                    MOVE "EEE" TO WS-NAME(5).
                    MOVE 3 TO WS-COUNT.
                    MOVE "30" TO WS-TARGET.
                    SEARCH ALL WS-KEY
                        AT END DISPLAY "NOT FOUND"
                        WHEN WS-KEY(WS-IX) = WS-TARGET
                            DISPLAY "S1" WS-NAME(WS-IX) "AT" WS-IX
                    END-SEARCH.
                    MOVE "40" TO WS-TARGET.
                    SEARCH ALL WS-KEY
                        AT END DISPLAY "S2-NOT-FOUND"
                        WHEN WS-KEY(WS-IX) = WS-TARGET
                            DISPLAY "S2" WS-NAME(WS-IX)
                    END-SEARCH.
                    MOVE 5 TO WS-COUNT.
                    SEARCH ALL WS-KEY
                        AT END DISPLAY "S3-NOT-FOUND"
                        WHEN WS-KEY(WS-IX) = WS-TARGET
                            DISPLAY "S3" WS-NAME(WS-IX) "AT" WS-IX
                    END-SEARCH.
                    MOVE 2 TO WS-COUNT.
                    SEARCH WS-KEY
                        AT END DISPLAY "S4-NOT-FOUND"
                        WHEN WS-KEY(WS-IX) = WS-TARGET
                            DISPLAY "S4" WS-NAME(WS-IX)
                    END-SEARCH.
                    MOVE 4 TO WS-COUNT.
                    SEARCH WS-KEY
                        AT END DISPLAY "S5-NOT-FOUND"
                        WHEN WS-KEY(WS-IX) = WS-TARGET
                            DISPLAY "S5" WS-NAME(WS-IX) "AT" WS-IX
                    END-SEARCH.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-odo"));

        assertThat(run(result)).isEqualTo(
                "S1CCCAT3\n"
                        + "S2-NOT-FOUND\n"
                        + "S3DDDAT4\n"
                        + "S4-NOT-FOUND\n"
                        + "S5DDDAT4\n");
    }

    @Test
    void supportsSetIndexAndSubscriptsOutsideSearch() throws Exception {
        Path source = tempDirectory.resolve("SETINDEX.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. SETINDEX.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-KEYS.
                   05 WS-KEY PIC X(2) OCCURS 3 TIMES INDEXED BY WS-IX.
                01 WS-COUNTER PIC 9(2) VALUE 1.
                PROCEDURE DIVISION.
                MAIN.
                    MOVE "10" TO WS-KEY(1).
                    MOVE "20" TO WS-KEY(2).
                    MOVE "30" TO WS-KEY(3).
                    SET WS-IX TO 2.
                    DISPLAY "IX=" WS-IX.
                    DISPLAY "VAL=" WS-KEY(WS-IX).
                    SET WS-IX TO WS-COUNTER.
                    DISPLAY "VAL1=" WS-KEY(WS-IX).
                    SET WS-IX UP BY 1.
                    DISPLAY "IX2=" WS-IX.
                    SET WS-IX DOWN BY 1.
                    DISPLAY "IX3=" WS-IX.
                    PERFORM VARYING WS-IX FROM 1 BY 1 UNTIL WS-IX > 3
                        DISPLAY "V=" WS-KEY(WS-IX)
                    END-PERFORM.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-set-index"));

        assertThat(run(result)).isEqualTo(
                "IX=2\n"
                        + "VAL=20\n"
                        + "VAL1=10\n"
                        + "IX2=2\n"
                        + "IX3=1\n"
                        + "V=10\n"
                        + "V=20\n"
                        + "V=30\n");
    }

    @Test
    void supportsInitialize() throws Exception {
        Path source = tempDirectory.resolve("INITIALIZE.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. INITIALIZE.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-REC.
                   05 WS-NAME PIC X(3) VALUE "ABC".
                   05 WS-NUM PIC 9(2) VALUE 12.
                01 WS-FLAG PIC X VALUE "Y".
                   88 WS-YES VALUE "Y".
                PROCEDURE DIVISION.
                MAIN.
                    MOVE "AAA" TO WS-NAME.
                    INITIALIZE WS-NAME.
                    IF WS-NAME = "   " DISPLAY "NAME-SPACES" END-IF.
                    MOVE 12 TO WS-NUM.
                    INITIALIZE WS-NUM.
                    IF WS-NUM = 0 DISPLAY "NUM-ZERO" END-IF.
                    INITIALIZE WS-REC.
                    IF WS-NAME = "   " AND WS-NUM = 0
                        DISPLAY "GROUP-INIT"
                    END-IF.
                    INITIALIZE WS-REC
                        REPLACING NUMERIC BY 9 ALPHANUMERIC BY "ZZZ".
                    IF WS-NUM = 9 DISPLAY "NUM9" END-IF.
                    IF WS-NAME = "ZZZ" DISPLAY "TEXTZ" END-IF.
                    SET WS-YES TO TRUE.
                    DISPLAY "FLAG=" WS-FLAG.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-initialize"));

        assertThat(run(result)).isEqualTo(
                "NAME-SPACES\n"
                        + "NUM-ZERO\n"
                        + "GROUP-INIT\n"
                        + "NUM9\n"
                        + "TEXTZ\n"
                        + "FLAG=Y\n");
    }

    @Test
    void initializeSkipsRedefinesItems() throws Exception {
        Path source = tempDirectory.resolve("INITREDEF.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. INITREDEF.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-REC.
                   05 WS-NUM PIC 9(3) VALUE 123.
                   05 WS-TEXT REDEFINES WS-NUM PIC X(3).
                   05 WS-TAIL PIC X(2) VALUE "AB".
                PROCEDURE DIVISION.
                MAIN.
                    INITIALIZE WS-REC.
                    DISPLAY "N=[" WS-NUM "]".
                    DISPLAY "T=[" WS-TEXT "]".
                    DISPLAY "M=[" WS-TAIL "]".
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-initialize-redef"));

        assertThat(run(result)).isEqualTo(
                "N=[000]\n"
                        + "T=[000]\n"
                        + "M=[  ]\n");
    }

    @Test
    void initializeSupportsGroupTables() throws Exception {
        Path source = tempDirectory.resolve("INITTABLE.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. INITTABLE.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-TABLE.
                   05 WS-ENTRY OCCURS 2 TIMES.
                      10 WS-NUM PIC 9(2) VALUE 1.
                      10 WS-TXT PIC X VALUE "A".
                PROCEDURE DIVISION.
                MAIN.
                    INITIALIZE WS-TABLE.
                    IF WS-NUM(1) = 0 AND WS-TXT(1) = SPACE
                        DISPLAY "OK1"
                    END-IF.
                    IF WS-NUM(2) = 0 AND WS-TXT(2) = SPACE
                        DISPLAY "OK2"
                    END-IF.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-initialize-table"));

        assertThat(run(result)).isEqualTo("OK1\nOK2\n");
    }

    @Test
    void initializeSupportsMultiDimensionalTables() throws Exception {
        Path source = tempDirectory.resolve("INITMULTI.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. INITMULTI.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-MATRIX.
                   05 WS-ROW OCCURS 2 TIMES.
                      10 WS-COL OCCURS 2 TIMES.
                         15 WS-VAL PIC 9(2) VALUE 1.
                PROCEDURE DIVISION.
                MAIN.
                    INITIALIZE WS-MATRIX REPLACING NUMERIC BY 9.
                    IF WS-VAL(1, 1) = 9 AND WS-VAL(2, 2) = 9
                        DISPLAY "INIT9"
                    END-IF.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-initialize-multi"));

        assertThat(run(result)).isEqualTo("INIT9\n");
    }

    @Test
    void initializeSupportsTableElementTarget() throws Exception {
        Path source = tempDirectory.resolve("INITELEM.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. INITELEM.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-N OCCURS 3 TIMES PIC 9(2).
                PROCEDURE DIVISION.
                MAIN.
                    MOVE 1 TO WS-N(1) WS-N(2) WS-N(3).
                    INITIALIZE WS-N(2).
                    IF WS-N(1) = 1 AND WS-N(2) = 0 AND WS-N(3) = 1
                        DISPLAY "ONE"
                    END-IF.
                    INITIALIZE WS-N(3) REPLACING NUMERIC BY 9.
                    IF WS-N(3) = 9
                        DISPLAY "NINE"
                    END-IF.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-initialize-element"));

        assertThat(run(result)).isEqualTo("ONE\nNINE\n");
    }

    @Test
    void initializeSupportsGroupTableElement() throws Exception {
        Path source = tempDirectory.resolve("INITGROUPELEM.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. INITGROUPELEM.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-T.
                   05 WS-E OCCURS 2 TIMES.
                      10 WS-N PIC 9(2).
                      10 WS-X PIC X.
                PROCEDURE DIVISION.
                MAIN.
                    MOVE 1 TO WS-N(1) WS-N(2).
                    MOVE "A" TO WS-X(1) WS-X(2).
                    INITIALIZE WS-E(1).
                    IF WS-N(1) = 0 AND WS-X(1) = SPACE
                        DISPLAY "ONE"
                    END-IF.
                    IF WS-N(2) = 1 AND WS-X(2) = "A"
                        DISPLAY "TWO"
                    END-IF.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-initialize-group-element"));

        assertThat(run(result)).isEqualTo("ONE\nTWO\n");
    }

    @Test
    void initializeSkipsFillerUnlessWithFiller() throws Exception {
        Path source = tempDirectory.resolve("INITFILLER.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. INITFILLER.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-G.
                   05 WS-A PIC X(2).
                   05 FILLER PIC X(3).
                   05 WS-B PIC X(2).
                01 WS-OUT PIC X(7).
                PROCEDURE DIVISION.
                MAIN.
                    MOVE "1234567" TO WS-G.
                    INITIALIZE WS-G.
                    DISPLAY WS-G.
                    MOVE WS-G TO WS-OUT.
                    IF WS-OUT = SPACES
                        DISPLAY "BAD"
                    ELSE
                        DISPLAY "KEPT"
                    END-IF.
                    INITIALIZE WS-G WITH FILLER.
                    MOVE WS-G TO WS-OUT.
                    IF WS-OUT = SPACES
                        DISPLAY "ALL-BLANK"
                    END-IF.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-initialize-filler"));

        assertThat(run(result)).isEqualTo("  345  \nKEPT\nALL-BLANK\n");
    }

    @Test
    void comparesGroupItemsAsAlphanumeric() throws Exception {
        Path source = tempDirectory.resolve("GRPCMP.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. GRPCMP.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-G.
                   05 WS-A PIC X(2).
                   05 WS-B PIC X(3).
                PROCEDURE DIVISION.
                MAIN.
                    MOVE "ABCDE" TO WS-G.
                    IF WS-G = "ABCDE"
                        DISPLAY "EQ"
                    END-IF.
                    MOVE SPACES TO WS-G.
                    IF WS-G = SPACES
                        DISPLAY "BLANK"
                    END-IF.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-group-compare"));

        assertThat(run(result)).isEqualTo("EQ\nBLANK\n");
    }

    @Test
    void supportsEditedPictures() throws Exception {
        Path source = tempDirectory.resolve("EDITED.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. EDITED.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 ED-1 PIC Z(5).
                01 ED-2 PIC Z,ZZ9.99.
                01 ED-3 PIC $9(4).99.
                01 ED-4 PIC 9(4)-.
                01 ED-5 PIC +9(4).
                01 ED-6 PIC **9(3).
                01 ED-7 PIC 9(3).99.
                01 ED-8 PIC 9(3)CR.
                01 ED-9 PIC Z(4)9.
                01 ED-10 PIC $$$9.
                01 ED-Z PIC Z,ZZ9.99.
                01 WS-NUM PIC 9(3)V99.
                PROCEDURE DIVISION.
                MAIN.
                    MOVE 123 TO ED-1.
                    MOVE 1234.56 TO ED-2.
                    MOVE 1234.56 TO ED-3.
                    MOVE -1234 TO ED-4.
                    MOVE -1234 TO ED-5.
                    MOVE 12 TO ED-6.
                    MOVE 123.45 TO ED-7.
                    MOVE -123 TO ED-8.
                    MOVE 12 TO ED-9.
                    MOVE 12 TO ED-10.
                    MOVE 0 TO ED-Z.
                    DISPLAY "E1=[" ED-1 "]".
                    DISPLAY "E2=[" ED-2 "]".
                    DISPLAY "E3=[" ED-3 "]".
                    DISPLAY "E4=[" ED-4 "]".
                    DISPLAY "E5=[" ED-5 "]".
                    DISPLAY "E6=[" ED-6 "]".
                    DISPLAY "E7=[" ED-7 "]".
                    DISPLAY "E8=[" ED-8 "]".
                    DISPLAY "E9=[" ED-9 "]".
                    DISPLAY "E10=[" ED-10 "]".
                    DISPLAY "EZ=[" ED-Z "]".
                    MOVE ED-7 TO WS-NUM.
                    COMPUTE WS-NUM = WS-NUM + 0.01.
                    DISPLAY "N=" WS-NUM.
                    MOVE "987.65" TO ED-7.
                    DISPLAY "S=" ED-7.
                    INITIALIZE ED-1.
                    DISPLAY "EI=[" ED-1 "]".
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-edited"));

        assertThat(run(result)).isEqualTo(
                "E1=[  123]\n"
                        + "E2=[1,234.56]\n"
                        + "E3=[$1234.56]\n"
                        + "E4=[1234-]\n"
                        + "E5=[-1234]\n"
                        + "E6=[**012]\n"
                        + "E7=[123.45]\n"
                        + "E8=[123CR]\n"
                        + "E9=[   12]\n"
                        + "E10=[ $12]\n"
                        + "EZ=[    0.00]\n"
                        + "N=12346\n"
                        + "S=987.65\n"
                        + "EI=[     ]\n");
    }

    @Test
    void editedPicturesFillAsterisksForProtectedZero() throws Exception {
        Path source = tempDirectory.resolve("EDITZ.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. EDITZ.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 ED-A PIC $.**.
                01 ED-B PIC $**.**CR.
                01 ED-C PIC $*9.99.
                01 ED-D PIC $*9.99DB.
                PROCEDURE DIVISION.
                MAIN.
                    MOVE ZERO TO ED-A ED-B ED-C ED-D.
                    DISPLAY "A=[" ED-A "]".
                    DISPLAY "B=[" ED-B "]".
                    DISPLAY "C=[" ED-C "]".
                    DISPLAY "D=[" ED-D "]".
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-editz"));

        assertThat(run(result)).isEqualTo(
                "A=[*.**]\n"
                        + "B=[***.****]\n"
                        + "C=[$*0.00]\n"
                        + "D=[$*0.00  ]\n");
    }

    @Test
    void editedPicturesHonourScalingPositions() throws Exception {
        Path source = tempDirectory.resolve("EDITP.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. EDITP.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-SRC PIC 999PP.
                01 WS-ED PIC ZZZPP.
                01 WS-TEXT PIC X(5).
                PROCEDURE DIVISION.
                MAIN.
                    MOVE 00900 TO WS-SRC.
                    MOVE WS-SRC TO WS-ED.
                    DISPLAY "P=[" WS-ED "]".
                    MOVE WS-ED TO WS-TEXT.
                    DISPLAY "T=[" WS-TEXT "]".
                    MOVE 01200 TO WS-SRC.
                    MOVE WS-SRC TO WS-ED.
                    MOVE WS-ED TO WS-TEXT.
                    DISPLAY "T2=[" WS-TEXT "]".
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-editp"));

        assertThat(run(result)).isEqualTo(
                "P=[  9]\n"
                        + "T=[  9  ]\n"
                        + "T2=[ 12  ]\n");
    }

    @Test
    void supportsRenamesLevel66() throws Exception {
        Path source = tempDirectory.resolve("RENAMES.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. RENAMES.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-REC.
                   05 WS-A PIC X(3) VALUE "ABC".
                   05 WS-B PIC X(2) VALUE "DE".
                   05 WS-C PIC X(3) VALUE "FGH".
                66 WS-AB RENAMES WS-A THRU WS-B.
                66 WS-BC RENAMES WS-B THRU WS-C.
                01 WS-OUT PIC X(5).
                PROCEDURE DIVISION.
                MAIN.
                    MOVE WS-AB TO WS-OUT.
                    DISPLAY "AB=" WS-OUT.
                    IF WS-AB = "ABCDE"
                        DISPLAY "EQ"
                    END-IF.
                    MOVE WS-BC TO WS-OUT.
                    DISPLAY "BC=" WS-OUT.
                    MOVE "XY" TO WS-B.
                    DISPLAY "AB2=" WS-AB.
                    INITIALIZE WS-AB.
                    DISPLAY "I=[" WS-AB "]".
                    DISPLAY "C=" WS-C.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-renames"));

        assertThat(run(result)).isEqualTo(
                "AB=ABCDE\n"
                        + "EQ\n"
                        + "BC=DEFGH\n"
                        + "AB2=ABCXY\n"
                        + "I=[     ]\n"
                        + "C=FGH\n");
    }

    @Test
    void editedPicturesSupportImpliedDecimalAndBlankWhenZero() throws Exception {
        Path source = tempDirectory.resolve("EDITED2.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. EDITED2.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 ED-V PIC Z(3)V99.
                01 ED-B PIC $9(4).99 BLANK WHEN ZERO.
                01 WS-NUM PIC 9(3)V99.
                PROCEDURE DIVISION.
                MAIN.
                    MOVE 12.34 TO ED-V.
                    DISPLAY ED-V.
                    MOVE ED-V TO WS-NUM.
                    DISPLAY WS-NUM.
                    MOVE 0 TO ED-B.
                    IF ED-B = SPACES
                        DISPLAY "BLANK"
                    ELSE
                        DISPLAY "NOT-BLANK"
                    END-IF.
                    MOVE 123.45 TO ED-B.
                    DISPLAY ED-B.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-edited-implied"));

        assertThat(run(result)).isEqualTo(
                " 1234\n"
                        + "01234\n"
                        + "BLANK\n"
                        + "$0123.45\n");
    }

    @Test
    void supportsArithmeticOnEditedItems() throws Exception {
        Path source = tempDirectory.resolve("EDARITH.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. EDARITH.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 ED PIC Z(5).
                01 ED2 PIC $9(3).99.
                PROCEDURE DIVISION.
                MAIN.
                    MOVE 10 TO ED.
                    ADD 5 TO ED.
                    DISPLAY "ED=" ED.
                    MOVE 1.25 TO ED2.
                    ADD 2.50 TO ED2.
                    DISPLAY "ED2=" ED2.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-edited-arithmetic"));

        assertThat(run(result)).isEqualTo(
                "ED=   15\n"
                        + "ED2=$003.75\n");
    }

    @Test
    void editedItemsSupportOnSizeError() throws Exception {
        Path source = tempDirectory.resolve("EDSIZE.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. EDSIZE.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 ED PIC Z(3).
                01 ED2 PIC $9(3).99.
                PROCEDURE DIVISION.
                MAIN.
                    ADD 5 TO ED
                        ON SIZE ERROR DISPLAY "E1"
                        NOT ON SIZE ERROR DISPLAY "OK1"
                    END-ADD.
                    MOVE 999 TO ED.
                    ADD 5 TO ED
                        ON SIZE ERROR DISPLAY "E2"
                        NOT ON SIZE ERROR DISPLAY "OK2"
                    END-ADD.
                    MOVE 1.25 TO ED2.
                    ADD 2.50 TO ED2
                        ON SIZE ERROR DISPLAY "E3"
                        NOT ON SIZE ERROR DISPLAY "OK3"
                    END-ADD.
                    MOVE 999.99 TO ED2.
                    ADD 0.01 TO ED2
                        ON SIZE ERROR DISPLAY "E4"
                        NOT ON SIZE ERROR DISPLAY "OK4"
                    END-ADD.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-edited-size"));

        assertThat(run(result)).isEqualTo("OK1\nE2\nOK3\nE4\n");
    }

    @Test
    void correspondingArithmeticSupportsEditedReceivers() throws Exception {
        Path source = tempDirectory.resolve("CORRED.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. CORRED.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 SRC-GROUP.
                   05 AMOUNT PIC 9(3) VALUE 100.
                01 DST-GROUP.
                   05 AMOUNT PIC Z(4) VALUE 20.
                PROCEDURE DIVISION.
                MAIN.
                    ADD CORRESPONDING SRC-GROUP TO DST-GROUP.
                    DISPLAY DST-GROUP.
                    SUBTRACT CORRESPONDING SRC-GROUP FROM DST-GROUP.
                    DISPLAY DST-GROUP.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-corr-edited"));

        assertThat(run(result)).isEqualTo(" 120\n  20\n");
    }

    @Test
    void supportsAlphabeticAndMixedPictures() throws Exception {
        Path source = tempDirectory.resolve("MIXPIC.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. MIXPIC.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-ALPHA PIC A(5) VALUE "HELLO".
                01 WS-MIX PIC X(3)9(2) VALUE "ABC12".
                01 WS-GROUP.
                   05 WS-PREFIX PIC X(2) VALUE "XY".
                   05 WS-NUMBER PIC 9(3) VALUE 123.
                01 WS-SAME PIC X(2)9(3).
                01 WS-OUT PIC X(5).
                PROCEDURE DIVISION.
                MAIN.
                    DISPLAY "A=" WS-ALPHA.
                    DISPLAY "M=" WS-MIX.
                    MOVE WS-GROUP TO WS-SAME.
                    DISPLAY "G=" WS-SAME.
                    MOVE WS-MIX TO WS-OUT.
                    DISPLAY "O=" WS-OUT.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-mixed-pictures"));

        assertThat(run(result)).isEqualTo(
                "A=HELLO\n"
                        + "M=ABC12\n"
                        + "G=XY123\n"
                        + "O=ABC12\n");
    }

    @Test
    void supportsFloatingPointUsages() throws Exception {
        Path source = tempDirectory.resolve("FLOAT.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. FLOAT.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 F1 COMP-1.
                01 F2 USAGE COMP-2.
                01 N PIC 9(3)V99.
                PROCEDURE DIVISION.
                MAIN.
                    MOVE 12.5 TO F1.
                    MOVE -3.25 TO F2.
                    MOVE F1 TO N.
                    DISPLAY "N1=" N.
                    COMPUTE N = F1 + F2.
                    DISPLAY "N2=" N.
                    DISPLAY "D1=" F1.
                    DISPLAY "D2=" F2.
                    ADD 0.5 TO F1.
                    DISPLAY "A1=" F1.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-floating"));

        assertThat(run(result)).isEqualTo(
                "N1=01250\n"
                        + "N2=00925\n"
                        + "D1=12.5\n"
                        + "D2=-3.25\n"
                        + "A1=13\n");
    }

    @Test
    void supportsLevel88ValuesAre() throws Exception {
        Path source = tempDirectory.resolve("COND88VALUES.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. COND88VALUES.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-N PIC 9 VALUE 9.
                   88 WS-RANGE VALUES ARE 1 THRU 5, 9.
                PROCEDURE DIVISION.
                MAIN.
                    IF WS-RANGE DISPLAY "RANGE-OK" END-IF.
                    MOVE 6 TO WS-N.
                    IF WS-RANGE
                        DISPLAY "STILL"
                    ELSE
                        DISPLAY "NO"
                    END-IF.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-cond88-values"));

        assertThat(run(result)).isEqualTo("RANGE-OK\nNO\n");
    }

    @Test
    void supportsLevel88OnGroupItem() throws Exception {
        Path source = tempDirectory.resolve("COND88GROUP.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. COND88GROUP.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-GROUP.
                   88 WS-AB VALUE "AB".
                   05 WS-A PIC X.
                   05 WS-B PIC X.
                PROCEDURE DIVISION.
                MAIN.
                    MOVE "A" TO WS-A.
                    MOVE "B" TO WS-B.
                    IF WS-AB DISPLAY "AB-YES" END-IF.
                    SET WS-AB TO TRUE.
                    DISPLAY "V=" WS-A WS-B.
                    MOVE "X" TO WS-A.
                    IF WS-AB
                        DISPLAY "STILL"
                    ELSE
                        DISPLAY "NO"
                    END-IF.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-cond88-group"));

        assertThat(run(result)).isEqualTo(
                "AB-YES\n"
                        + "V=AB\n"
                        + "NO\n");
    }

    @Test
    void setsMultipleConditionNames() throws Exception {
        Path source = tempDirectory.resolve("SETCONDMULTI.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. SETCONDMULTI.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 FLAG-A PIC X VALUE "N".
                   88 A-ON VALUE "Y".
                01 FLAG-B PIC X VALUE "N".
                   88 B-ON VALUE "Y".
                PROCEDURE DIVISION.
                MAIN.
                    SET A-ON B-ON TO TRUE.
                    DISPLAY "T=" FLAG-A FLAG-B.
                    SET A-ON B-ON TO FALSE.
                    DISPLAY "F=" FLAG-A FLAG-B.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-set-cond-multi"));

        assertThat(run(result)).isEqualTo(
                "T=YY\n"
                        + "F=  \n");
    }

    @Test
    void supportsLevel88ConditionNames() throws Exception {
        Path source = tempDirectory.resolve("COND88.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. COND88.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-FLAG PIC X VALUE "N".
                   88 WS-YES VALUE "Y".
                   88 WS-NO VALUE "N".
                01 WS-CODE PIC 9(2) VALUE 1.
                   88 WS-ONE VALUE 1.
                   88 WS-SMALL VALUE 1 THRU 5.
                PROCEDURE DIVISION.
                MAIN.
                    IF WS-YES
                        DISPLAY "YES"
                    ELSE
                        DISPLAY "NO"
                    END-IF.
                    SET WS-YES TO TRUE.
                    DISPLAY "FLAG=" WS-FLAG.
                    IF WS-YES DISPLAY "SET-YES" END-IF.
                    SET WS-ONE TO TRUE.
                    DISPLAY "CODE=" WS-CODE.
                    IF WS-SMALL DISPLAY "SMALL" END-IF.
                    MOVE 9 TO WS-CODE.
                    IF WS-SMALL
                        DISPLAY "SMALL9"
                    ELSE
                        DISPLAY "NOT-SMALL"
                    END-IF.
                    IF NOT WS-SMALL DISPLAY "NOT-SMALL2" END-IF.
                    EVALUATE TRUE
                        WHEN WS-YES DISPLAY "EV-YES"
                        WHEN OTHER DISPLAY "EV-OTHER"
                    END-EVALUATE.
                    SET WS-YES TO FALSE.
                    DISPLAY "FLAG=" WS-FLAG.
                    IF WS-YES
                        DISPLAY "STILL-YES"
                    ELSE
                        DISPLAY "NOT-YES"
                    END-IF.
                    SET WS-ONE TO FALSE.
                    DISPLAY "CODE=" WS-CODE.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-cond88"));

        assertThat(run(result)).isEqualTo(
                "NO\n"
                        + "FLAG=Y\n"
                        + "SET-YES\n"
                        + "CODE=01\n"
                        + "SMALL\n"
                        + "NOT-SMALL\n"
                        + "NOT-SMALL2\n"
                        + "EV-YES\n"
                        + "FLAG= \n"
                        + "NOT-YES\n"
                        + "CODE=00\n");
    }

    @Test
    void stopRunReturningSetsReturnCode() throws Exception {
        Path source = tempDirectory.resolve("STOPRET.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. STOPRET.
                PROCEDURE DIVISION.
                MAIN.
                    STOP RUN RETURNING 7.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-stop-returning"));

        try (CobolProgram program = CobolRuntime.load(
                result.classesDir(), result.programId())) {
            program.run();
            assertThat(program.returnCode()).isEqualTo(7);
        }
    }

    @Test
    void supportsStandardRoundedAndTestAfterPlacement() throws Exception {
        Path source = tempDirectory.resolve("STDFORMS.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. STDFORMS.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 A PIC 9V99 VALUE 1.25.
                01 C PIC 9V9.
                01 WS-I PIC 9 VALUE 0.
                PROCEDURE DIVISION.
                MAIN.
                    COMPUTE C ROUNDED = A.
                    DISPLAY "C=" C.
                    PERFORM ADD-ONE WITH TEST AFTER UNTIL WS-I >= 0.
                    DISPLAY "I=" WS-I.
                    STOP RUN.
                ADD-ONE.
                    ADD 1 TO WS-I.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-std-forms"));

        assertThat(run(result)).isEqualTo("C=13\nI=1\n");
    }

    @Test
    void inspectTallyingSupportsStandardCounterLists() throws Exception {
        Path source = tempDirectory.resolve("TALLYLIST.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. TALLYLIST.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-TEXT PIC X(8) VALUE "AABXBACD".
                01 C-A PIC 9(2) VALUE 0.
                01 C-B PIC 9(2) VALUE 0.
                01 C-AB PIC 9(2) VALUE 0.
                01 C-REST PIC 9(2) VALUE 0.
                PROCEDURE DIVISION.
                MAIN.
                    INSPECT WS-TEXT TALLYING
                        C-A FOR ALL "A"
                        C-B FOR ALL "B".
                    DISPLAY "A=" C-A " B=" C-B.
                    INSPECT WS-TEXT TALLYING
                        C-AB FOR ALL "A" "B"
                        C-REST FOR CHARACTERS.
                    DISPLAY "AB=" C-AB " REST=" C-REST.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-tally-list"));

        assertThat(run(result)).isEqualTo("A=03 B=02\nAB=05 REST=03\n");
    }

    @Test
    void unquotedAssignNameIsResolvedFromEnvironment() throws Exception {
        Path output = tempDirectory.resolve("env-assign.dat");
        Path source = tempDirectory.resolve("ENVASSIGN.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. ENVASSIGN.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT F ASSIGN TO JC_TEST_ASSIGN
                        ORGANIZATION LINE SEQUENTIAL.
                DATA DIVISION.
                FILE SECTION.
                FD F.
                01 F-REC PIC X(6).
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT F.
                    MOVE "HELLO" TO F-REC.
                    WRITE F-REC.
                    CLOSE F.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-env-assign"));

        try {
            CobolRuntime.setFileName("JC_TEST_ASSIGN", output.toString());
            run(result);
        } finally {
            CobolRuntime.clearFileNames();
        }
        assertThat(Files.readString(output, StandardCharsets.UTF_8).trim())
                .isEqualTo("HELLO");
    }

    @Test
    void periodTerminatesIfAndWordComparisons() throws Exception {
        Path source = tempDirectory.resolve("IFPERIOD.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. IFPERIOD.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-A PIC 9 VALUE 2.
                PROCEDURE DIVISION.
                MAIN.
                    IF WS-A EQUAL TO 1
                        DISPLAY "ONE"
                    ELSE
                        DISPLAY "NOT-ONE".
                    IF WS-A GREATER THAN 1 DISPLAY "GT" END-IF.
                    IF WS-A NOT LESS THAN 2 DISPLAY "GE" END-IF.
                    IF WS-A LESS THAN OR EQUAL TO 2 DISPLAY "LE" END-IF.
                    DISPLAY "AFTER".
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-if-period"));

        assertThat(run(result)).isEqualTo("NOT-ONE\nGT\nGE\nLE\nAFTER\n");
    }

    @Test
    void arithmeticGivingWithoutToAcceptsLiterals() throws Exception {
        Path source = tempDirectory.resolve("GIVELIT.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. GIVELIT.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-X PIC 9(3).
                01 WS-Y PIC 9(3).
                PROCEDURE DIVISION.
                MAIN.
                    ADD 2 3 GIVING WS-X.
                    SUBTRACT 3 FROM 10 GIVING WS-Y.
                    DISPLAY "X=" WS-X " Y=" WS-Y.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-give-literal"));

        assertThat(run(result)).isEqualTo("X=005 Y=007\n");
    }

    @Test
    void scalingPositionsScaleArithmetic() throws Exception {
        Path source = tempDirectory.resolve("PSCALE.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. PSCALE.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-A PIC P(3)9.
                01 WS-B PIC 9(2)P(2).
                01 WS-X PIC 9(4).
                PROCEDURE DIVISION.
                MAIN.
                    MOVE 0.0005 TO WS-A.
                    MOVE 1200 TO WS-B.
                    COMPUTE WS-X = WS-A * 10000.
                    DISPLAY "X=" WS-X.
                    COMPUTE WS-X = WS-B / 100.
                    DISPLAY "Y=" WS-X.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-p-scale"));

        assertThat(run(result)).isEqualTo("X=0005\nY=0012\n");
    }

    @Test
    void inspectReplacingCharactersReplacesEveryCharacter() throws Exception {
        Path source = tempDirectory.resolve("INSPCHR.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. INSPCHR.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-TEXT PIC X(5) VALUE "ABCDE".
                PROCEDURE DIVISION.
                MAIN.
                    INSPECT WS-TEXT REPLACING CHARACTERS BY "X".
                    DISPLAY WS-TEXT.
                    INSPECT WS-TEXT REPLACING CHARACTERS BY "AB"
                        AFTER INITIAL "X".
                    DISPLAY WS-TEXT.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-inspect-characters"));

        assertThat(run(result)).isEqualTo("XXXXX\nXAAAA\n");
    }

    @Test
    void specialNamesSwitchesCanBeSetAndTested() throws Exception {
        Path source = tempDirectory.resolve("SWITCHES.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. SWITCHES.
                ENVIRONMENT DIVISION.
                CONFIGURATION SECTION.
                SPECIAL-NAMES.
                    SWITCH-1 IS SW-1
                        ON STATUS IS SW-1-ON
                        OFF STATUS IS SW-1-OFF
                    SWITCH-2 IS SW-2
                        ON IS SW-2-ON
                        OFF IS SW-2-OFF.
                DATA DIVISION.
                PROCEDURE DIVISION.
                MAIN.
                    IF SW-1-OFF DISPLAY "OFF0" END-IF.
                    SET SW-1-ON TO TRUE.
                    IF SW-1-ON DISPLAY "ON1" END-IF.
                    SET SW-1 TO OFF.
                    IF SW-1-OFF DISPLAY "OFF1" END-IF.
                    SET SW-2-ON TO TRUE SW-1-ON TO TRUE.
                    IF SW-1-ON AND SW-2-ON DISPLAY "BOTH" END-IF.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-switches"));

        assertThat(run(result)).isEqualTo("OFF0\nON1\nOFF1\nBOTH\n");
    }

    @Test
    void classConditionsTestContent() throws Exception {
        Path source = tempDirectory.resolve("CLASSTEST.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. CLASSTEST.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-NUM PIC X(4) VALUE "1234".
                01 WS-ALPHA PIC X(4) VALUE "AB  ".
                01 WS-MIX PIC X(4) VALUE "12A4".
                PROCEDURE DIVISION.
                MAIN.
                    IF WS-NUM IS NUMERIC DISPLAY "N1" END-IF.
                    IF WS-NUM NOT ALPHABETIC DISPLAY "N2" END-IF.
                    IF WS-ALPHA ALPHABETIC DISPLAY "A1" END-IF.
                    IF WS-ALPHA ALPHABETIC-UPPER DISPLAY "A2" END-IF.
                    IF WS-MIX NOT NUMERIC DISPLAY "M1" END-IF.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-class-test"));

        assertThat(run(result)).isEqualTo("N1\nN2\nA1\nA2\nM1\n");
    }

    @Test
    void nestedOccursAreIndexedAcrossDimensions() throws Exception {
        Path source = tempDirectory.resolve("NESTEDOCC.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. NESTEDOCC.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-TABLE.
                   05 WS-G1 OCCURS 2 TIMES.
                      10 WS-G2 OCCURS 3 TIMES.
                         15 WS-E PIC X(2).
                01 WS-MATRIX.
                   05 WS-ROW OCCURS 2 TIMES.
                      10 WS-CELL OCCURS 2 TIMES PIC 9.
                PROCEDURE DIVISION.
                MAIN.
                    MOVE "A1" TO WS-E(1, 1).
                    MOVE "A3" TO WS-E(1, 3).
                    MOVE "B2" TO WS-E(2, 2).
                    MOVE "C3" TO WS-E(2, 3).
                    DISPLAY WS-E(1, 1) WS-E(1, 2) WS-E(1, 3).
                    DISPLAY WS-E(2, 1) WS-E(2, 2) WS-E(2, 3).
                    MOVE 1 TO WS-CELL(1, 1).
                    MOVE 2 TO WS-CELL(1, 2).
                    MOVE 3 TO WS-CELL(2, 1).
                    MOVE 4 TO WS-CELL(2, 2).
                    DISPLAY WS-CELL(1, 1) WS-CELL(1, 2)
                            WS-CELL(2, 1) WS-CELL(2, 2).
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-nested-occurs"));

        assertThat(run(result)).isEqualTo("A1  A3\n  B2C3\n1234\n");
    }

    @Test
    void duplicateDataNamesAreResolvedByQualification() throws Exception {
        Path source = tempDirectory.resolve("DUPNAME.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. DUPNAME.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 GROUP-A.
                   05 ITEM PIC 9(2) VALUE 11.
                   05 AMOUNT PIC 9(3) VALUE 100.
                01 GROUP-B.
                   05 ITEM PIC 9(2) VALUE 22.
                   05 AMOUNT PIC 9(3) VALUE 200.
                01 TOTAL PIC 9(4).
                PROCEDURE DIVISION.
                MAIN.
                    DISPLAY ITEM OF GROUP-A ITEM OF GROUP-B.
                    MOVE 55 TO ITEM OF GROUP-B.
                    DISPLAY ITEM OF GROUP-B.
                    COMPUTE TOTAL = AMOUNT OF GROUP-A + AMOUNT OF GROUP-B.
                    DISPLAY "T=" TOTAL.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-duplicate-names"));

        assertThat(run(result)).isEqualTo("1122\n55\nT=0300\n");
    }

    @Test
    void supportsFigurativeConstants() throws Exception {
        Path source = tempDirectory.resolve("FIGURATIVE.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. FIGURATIVE.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-X PIC X(3).
                01 WS-Q PIC X.
                01 WS-C PIC 9(3).
                PROCEDURE DIVISION.
                MAIN.
                    MOVE LOW-VALUE TO WS-X.
                    MOVE QUOTE TO WS-Q.
                    COMPUTE WS-C = FUNCTION ORD(WS-X(1:1)).
                    DISPLAY "C=" WS-C.
                    DISPLAY "Q=" WS-Q.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-figurative"));

        assertThat(run(result)).isEqualTo(
                "C=001\n"
                        + "Q=\"\n");
    }

    @Test
    void supportsValueAllLiterals() throws Exception {
        Path source = tempDirectory.resolve("VALUEALL.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. VALUEALL.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-D PIC X(7) VALUE ALL "AB".
                01 WS-Z PIC X(3) VALUE ALL "0".
                01 WS-S PIC X(4) VALUE ALL SPACE.
                PROCEDURE DIVISION.
                MAIN.
                    DISPLAY WS-D.
                    DISPLAY WS-Z.
                    IF WS-S = SPACES
                        DISPLAY "SPACE-OK"
                    END-IF.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-value-all"));

        assertThat(run(result)).isEqualTo("ABABABA\n000\nSPACE-OK\n");
    }

    @Test
    void supportsStopLiteral() throws Exception {
        Path source = tempDirectory.resolve("STOPLIT.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. STOPLIT.
                PROCEDURE DIVISION.
                MAIN.
                    DISPLAY "BEFORE".
                    STOP "DONE".
                    DISPLAY "AFTER".
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-stop-literal"));

        assertThat(run(result)).isEqualTo("BEFORE\nDONE\nAFTER\n");
    }

    @Test
    void supportsMultipleArithmeticReceivers() throws Exception {
        Path source = tempDirectory.resolve("ARITHMULTI.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. ARITHMULTI.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-A PIC 9(2) VALUE 5.
                01 WS-B PIC 9(2) VALUE 10.
                01 WS-C PIC 9(3) VALUE 20.
                01 WS-X PIC 9(2).
                PROCEDURE DIVISION.
                MAIN.
                    ADD WS-A TO WS-B WS-C.
                    DISPLAY "B=" WS-B " C=" WS-C.
                    SUBTRACT WS-A FROM WS-B WS-C.
                    DISPLAY "B=" WS-B " C=" WS-C.
                    ADD WS-A TO WS-B GIVING WS-X.
                    DISPLAY "X=" WS-X.
                    MULTIPLY WS-A BY WS-B WS-C.
                    DISPLAY "MB=" WS-B " MC=" WS-C.
                    DIVIDE WS-A INTO WS-B WS-C.
                    DISPLAY "DB=" WS-B " DC=" WS-C.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-arithmetic-multi"));

        assertThat(run(result)).isEqualTo(
                "B=15 C=025\n"
                        + "B=10 C=020\n"
                        + "X=15\n"
                        + "MB=50 MC=100\n"
                        + "DB=10 DC=020\n");
    }

    @Test
    void supportsMoveCorresponding() throws Exception {
        Path source = tempDirectory.resolve("MOVECORR.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. MOVECORR.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 SRC-GROUP.
                   05 SHARED-NAME PIC X(5) VALUE "ALICE".
                   05 SHARED-AGE PIC 9(2) VALUE 30.
                   05 SRC-ONLY PIC X(2) VALUE "XX".
                01 DST-GROUP.
                   05 SHARED-NAME PIC X(5).
                   05 DST-NAME-VIEW REDEFINES SHARED-NAME PIC X(5).
                   05 SHARED-AGE PIC 9(3).
                   05 DST-AGE-VIEW REDEFINES SHARED-AGE PIC 9(3).
                   05 DST-ONLY PIC X(2) VALUE "YY".
                01 SRC2.
                   05 SHARED-CODE PIC X(2) VALUE "AB".
                01 DST2.
                   05 SHARED-CODE PIC X(2).
                   05 DST2-VIEW REDEFINES SHARED-CODE PIC X(2).
                PROCEDURE DIVISION.
                MAIN.
                    MOVE CORRESPONDING SRC-GROUP TO DST-GROUP.
                    DISPLAY "N=" DST-NAME-VIEW " A=" DST-AGE-VIEW
                        " O=" DST-ONLY.
                    MOVE CORR SRC2 TO DST2.
                    DISPLAY "C=" DST2-VIEW.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-move-corr"));

        assertThat(run(result)).isEqualTo(
                "N=ALICE A=030 O=YY\n"
                        + "C=AB\n");
    }

    @Test
    void moveCorrespondingSupportsOccursItems() throws Exception {
        Path source = tempDirectory.resolve("MOVECORROCC.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. MOVECORROCC.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 SRC-GROUP.
                   05 SRC-ITEM OCCURS 2 TIMES.
                      10 KEY PIC X(2).
                      10 NUM PIC 9(2).
                01 DST-GROUP.
                   05 DST-ITEM OCCURS 2 TIMES.
                      10 KEY PIC X(2).
                      10 NUM PIC 9(2).
                PROCEDURE DIVISION.
                MAIN.
                    MOVE "AB12CD34" TO SRC-GROUP.
                    MOVE "EE99FF88" TO DST-GROUP.
                    MOVE CORRESPONDING SRC-GROUP TO DST-GROUP.
                    DISPLAY DST-GROUP.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-move-corr-occurs"));

        assertThat(run(result)).isEqualTo("EE99FF88\n");
    }

    @Test
    void supportsCorrespondingArithmetic() throws Exception {
        Path source = tempDirectory.resolve("CORRARITH.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. CORRARITH.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 SRC-GROUP.
                   05 AMOUNT PIC 9(3) VALUE 100.
                   05 COUNT-X PIC 9(2) VALUE 5.
                   05 SRC-NOTE PIC X(3) VALUE "ABC".
                01 DST-GROUP.
                   05 AMOUNT PIC 9(3) VALUE 20.
                   05 AMOUNT-VIEW REDEFINES AMOUNT PIC 9(3).
                   05 COUNT-X PIC 9(3) VALUE 1.
                   05 COUNT-VIEW REDEFINES COUNT-X PIC 9(3).
                   05 DST-NOTE PIC X(3) VALUE "XYZ".
                PROCEDURE DIVISION.
                MAIN.
                    ADD CORRESPONDING SRC-GROUP TO DST-GROUP.
                    DISPLAY "A=" AMOUNT-VIEW " C=" COUNT-VIEW
                        " N=" DST-NOTE.
                    SUBTRACT CORR SRC-GROUP FROM DST-GROUP.
                    DISPLAY "A=" AMOUNT-VIEW " C=" COUNT-VIEW.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-corr-arith"));

        assertThat(run(result)).isEqualTo(
                "A=120 C=006 N=XYZ\n"
                        + "A=020 C=001\n");
    }

    @Test
    void correspondingArithmeticSupportsOccursItems() throws Exception {
        Path source = tempDirectory.resolve("CORROCC.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. CORROCC.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 SRC-GROUP.
                   05 SRC-ITEM OCCURS 2 TIMES.
                      10 AMOUNT PIC 9(3).
                01 DST-GROUP.
                   05 DST-ITEM OCCURS 2 TIMES.
                      10 AMOUNT PIC 9(3).
                PROCEDURE DIVISION.
                MAIN.
                    MOVE "010020" TO SRC-GROUP.
                    MOVE "001002" TO DST-GROUP.
                    ADD CORRESPONDING SRC-GROUP TO DST-GROUP.
                    DISPLAY DST-GROUP.
                    SUBTRACT CORRESPONDING SRC-GROUP FROM DST-GROUP.
                    DISPLAY DST-GROUP.
                    MOVE "999999" TO DST-GROUP.
                    ADD CORRESPONDING SRC-GROUP TO DST-GROUP
                        ON SIZE ERROR DISPLAY "ERR"
                        NOT ON SIZE ERROR DISPLAY "OK"
                    END-ADD.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-corr-occurs"));

        assertThat(run(result)).isEqualTo("001002\n001002\nOK\n");
    }

    @Test
    void supportsGroupMoves() throws Exception {
        Path source = tempDirectory.resolve("GROUPMOVE.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. GROUPMOVE.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 G1.
                   05 G1-A PIC X(3) VALUE "ABC".
                   05 G1-B PIC 9(2) VALUE 12.
                01 G2.
                   05 G2-A PIC X(3).
                   05 G2-B PIC X(1).
                01 SRC-TEXT PIC X(4) VALUE "WXYZ".
                01 DST-GRP.
                   05 DST-TEXT PIC X(6).
                01 DST-TEXT2 PIC X(3).
                01 DST-SP.
                   05 DST-SP-TEXT PIC X(2).
                PROCEDURE DIVISION.
                MAIN.
                    MOVE G1 TO G2.
                    DISPLAY "A=" G2-A "B=" G2-B.
                    MOVE SRC-TEXT TO DST-GRP.
                    DISPLAY "T=[" DST-TEXT "]".
                    MOVE G1 TO DST-TEXT2.
                    DISPLAY "U=" DST-TEXT2.
                    MOVE SPACES TO DST-SP.
                    DISPLAY "S=[" DST-SP-TEXT "]".
                    MOVE "PQR" TO DST-GRP.
                    DISPLAY "V=[" DST-TEXT "]".
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-group-move"));

        assertThat(run(result)).isEqualTo(
                "A=ABCB=1\n"
                        + "T=[WXYZ  ]\n"
                        + "U=ABC\n"
                        + "S=[  ]\n"
                        + "V=[PQR   ]\n");
    }

    @Test
    void supportsQualifiedDataNames() throws Exception {
        Path source = tempDirectory.resolve("QUALIFIED.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. QUALIFIED.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 SRC-GROUP.
                   05 SHARED-NAME PIC X(5) VALUE "ALICE".
                   05 SHARED-AGE PIC 9(2) VALUE 30.
                01 DST-GROUP.
                   05 SHARED-NAME PIC X(5).
                   05 SHARED-AGE PIC 9(3).
                PROCEDURE DIVISION.
                MAIN.
                    MOVE CORRESPONDING SRC-GROUP TO DST-GROUP.
                    DISPLAY "N=" SHARED-NAME OF DST-GROUP
                        " A=" SHARED-AGE OF DST-GROUP.
                    MOVE "BOB" TO SHARED-NAME OF DST-GROUP.
                    MOVE 45 TO SHARED-AGE IN DST-GROUP.
                    DISPLAY "N2=" SHARED-NAME IN DST-GROUP
                        " A2=" SHARED-AGE IN DST-GROUP.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-qualified"));

        assertThat(run(result)).isEqualTo(
                "N=ALICE A=030\n"
                        + "N2=BOB   A2=045\n");
    }

    @Test
    void rejectsAmbiguousUnqualifiedField() throws Exception {
        Path source = tempDirectory.resolve("AMBIGUOUS.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. AMBIGUOUS.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 SRC-GROUP.
                   05 SHARED-NAME PIC X(5) VALUE "ALICE".
                01 DST-GROUP.
                   05 SHARED-NAME PIC X(5).
                PROCEDURE DIVISION.
                MAIN.
                    DISPLAY SHARED-NAME.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        assertThatThrownBy(() -> new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-ambiguous")))
                .isInstanceOf(CompilerException.class)
                .hasMessageContaining("Ambiguous COBOL field");
    }

    @Test
    void arithmeticSupportsTableElements() throws Exception {
        Path source = tempDirectory.resolve("ARITHTABLE.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. ARITHTABLE.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-T.
                   05 WS-N OCCURS 3 TIMES PIC 9(3).
                01 WS-I PIC 9 VALUE 1.
                01 WS-G PIC 9(3).
                01 WS-R PIC 9.
                PROCEDURE DIVISION.
                MAIN.
                    MOVE 10 TO WS-N(1).
                    ADD 5 TO WS-N(1).
                    COMPUTE WS-N(2) = WS-N(1) * 2.
                    SUBTRACT 1 FROM WS-N(2).
                    ADD 2 TO WS-N(2) GIVING WS-N(3).
                    DISPLAY "N1=" WS-N(1) "N2=" WS-N(2) "N3=" WS-N(3).
                    MOVE 2 TO WS-I.
                    ADD 100 TO WS-N(WS-I).
                    DIVIDE 10 INTO WS-N(2) GIVING WS-G REMAINDER WS-R.
                    DISPLAY "N2=" WS-N(2) "N3=" WS-N(3) "G=" WS-G "R=" WS-R.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-arith-table"));

        assertThat(run(result)).isEqualTo(
                "N1=015N2=029N3=031\n"
                        + "N2=129N3=031G=012R=9\n");
    }

    @Test
    void supportsMoveAll() throws Exception {
        Path source = tempDirectory.resolve("MOVEALL.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. MOVEALL.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-X PIC X(5).
                01 WS-Y PIC X(3).
                PROCEDURE DIVISION.
                MAIN.
                    MOVE ALL "AB" TO WS-X.
                    MOVE ALL "Z" TO WS-Y.
                    DISPLAY "X=" WS-X.
                    DISPLAY "Y=" WS-Y.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-move-all"));

        assertThat(run(result)).isEqualTo(
                "X=ABABA\n"
                        + "Y=ZZZ\n");
    }

    @Test
    void supportsJustifiedRightAndBlankWhenZero() throws Exception {
        Path source = tempDirectory.resolve("DISPLAYCLAUSE.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. DISPLAYCLAUSE.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-S PIC X(5) JUSTIFIED RIGHT.
                01 WS-N PIC 9(3) BLANK WHEN ZERO VALUE 0.
                01 WS-M PIC 9(3) VALUE 5.
                PROCEDURE DIVISION.
                MAIN.
                    MOVE "AB" TO WS-S.
                    DISPLAY "[" WS-S "]".
                    DISPLAY "[" WS-N "]".
                    MOVE 7 TO WS-N.
                    DISPLAY "[" WS-N "]".
                    DISPLAY "[" WS-M "]".
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-display-clause"));

        assertThat(run(result)).isEqualTo(
                "[   AB]\n"
                        + "[   ]\n"
                        + "[007]\n"
                        + "[005]\n");
    }

    @Test
    void nationalFieldsSupportJustifiedRight() throws Exception {
        Path source = tempDirectory.resolve("NATJUST.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. NATJUST.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-N PIC N(4) JUSTIFIED RIGHT VALUE "AB".
                01 WS-T.
                   05 WS-C PIC N(3) JUSTIFIED RIGHT VALUE "A" OCCURS 2 TIMES.
                PROCEDURE DIVISION.
                MAIN.
                    IF WS-N = "AB  "
                        DISPLAY "VALUE-LEFT"
                    END-IF.
                    MOVE "XY" TO WS-N.
                    IF WS-N = "  XY"
                        DISPLAY "MOVE-RIGHT"
                    END-IF.
                    IF WS-C(1) = "A   " AND WS-C(2) = "A   "
                        DISPLAY "TABLE-LEFT"
                    END-IF.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-national-justified"));

        assertThat(run(result)).isEqualTo(
                "VALUE-LEFT\nMOVE-RIGHT\nTABLE-LEFT\n");
    }

    @Test
    void supportsLeadingEmbeddedSign() throws Exception {
        Path source = tempDirectory.resolve("SIGNLEAD.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. SIGNLEAD.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-LEAD PIC S9(3) SIGN IS LEADING.
                01 WS-VIEW REDEFINES WS-LEAD PIC X(3).
                PROCEDURE DIVISION.
                MAIN.
                    MOVE -42 TO WS-LEAD.
                    DISPLAY "L=" WS-VIEW.
                    MOVE 42 TO WS-LEAD.
                    DISPLAY "P=" WS-VIEW.
                    MOVE -1 TO WS-LEAD.
                    DISPLAY "N=" WS-VIEW.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-sign-leading"));

        assertThat(run(result)).isEqualTo(
                "L=}42\n"
                        + "P=042\n"
                        + "N=}01\n");
    }

    @Test
    void supportsSeparateSign() throws Exception {
        Path source = tempDirectory.resolve("SIGNSEP.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. SIGNSEP.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-LEAD PIC S9(3) SIGN IS LEADING SEPARATE.
                01 WS-LEAD-VIEW REDEFINES WS-LEAD PIC X(4).
                01 WS-TRAIL PIC S9(3) SIGN IS TRAILING SEPARATE.
                01 WS-TRAIL-VIEW REDEFINES WS-TRAIL PIC X(4).
                PROCEDURE DIVISION.
                MAIN.
                    MOVE -42 TO WS-LEAD.
                    DISPLAY "L=" WS-LEAD-VIEW.
                    MOVE 8 TO WS-TRAIL.
                    DISPLAY "T=" WS-TRAIL-VIEW.
                    MOVE "-123" TO WS-LEAD.
                    DISPLAY "V=" WS-LEAD.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-sign-separate"));

        assertThat(run(result)).isEqualTo(
                "L=-042\n"
                        + "T=008+\n"
                        + "V=-123\n");
    }

    @Test
    void supportsRedefinesViews() throws Exception {
        Path source = tempDirectory.resolve("REDEFINES.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. REDEFINES.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-AREA.
                   05 WS-A PIC X(6) VALUE "ABC123".
                   05 WS-B REDEFINES WS-A.
                      10 WS-B1 PIC X(3).
                      10 WS-B2 PIC X(3).
                01 WS-NUM-AREA.
                   05 WS-NUM PIC 9(3) VALUE 123.
                   05 WS-NUM-X REDEFINES WS-NUM PIC X(3).
                PROCEDURE DIVISION.
                MAIN.
                    DISPLAY "A=" WS-A.
                    DISPLAY "B1=" WS-B1 "B2=" WS-B2.
                    MOVE "XYZ" TO WS-B1.
                    DISPLAY "A2=" WS-A.
                    DISPLAY "NUM=" WS-NUM-X.
                    MOVE "456" TO WS-NUM-X.
                    DISPLAY "NUM2=" WS-NUM.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-redefines"));

        assertThat(run(result)).isEqualTo(
                "A=ABC123\n"
                        + "B1=ABCB2=123\n"
                        + "A2=XYZ123\n"
                        + "NUM=123\n"
                        + "NUM2=456\n");
    }

    @Test
    void supportsRedefinesWithOccurs() throws Exception {
        Path source = tempDirectory.resolve("REDEFINESOCCURS.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. REDEFINESOCCURS.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-BYTES PIC X(8).
                01 WS-CHARS REDEFINES WS-BYTES.
                   05 WS-CHAR PIC X OCCURS 8 TIMES.
                01 WS-RAW PIC X(8).
                01 WS-TABLE REDEFINES WS-RAW.
                   05 WS-ENTRY OCCURS 4 TIMES.
                      10 WS-CODE PIC X(2).
                PROCEDURE DIVISION.
                MAIN.
                    MOVE "A1B2C3D4" TO WS-BYTES.
                    DISPLAY "C2=" WS-CHAR(2) " C8=" WS-CHAR(8).
                    MOVE "0102030405060708" TO WS-RAW.
                    DISPLAY "T3=" WS-CODE(3).
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-redefines-occurs"));

        assertThat(run(result)).isEqualTo(
                "C2=1 C8=4\n"
                        + "T3=03\n");
    }

    @Test
    void supportsGroupOccursDependingOn() throws Exception {
        Path source = tempDirectory.resolve("GROUPODO.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. GROUPODO.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-COUNT PIC 9(2) VALUE 2.
                01 WS-TABLE.
                   05 WS-ENTRY OCCURS 1 TO 3 TIMES
                      DEPENDING ON WS-COUNT
                      ASCENDING KEY IS WS-ENTRY-KEY
                      INDEXED BY WS-IX.
                      10 WS-ENTRY-KEY PIC X(2).
                      10 WS-ENTRY-DATA PIC X(3).
                01 WS-TARGET PIC X(2) VALUE "30".
                PROCEDURE DIVISION.
                MAIN.
                    MOVE 3 TO WS-COUNT.
                    MOVE "10" TO WS-ENTRY-KEY(1).
                    MOVE "20" TO WS-ENTRY-KEY(2).
                    MOVE "30" TO WS-ENTRY-KEY(3).
                    MOVE "AAA" TO WS-ENTRY-DATA(1).
                    MOVE "BBB" TO WS-ENTRY-DATA(2).
                    MOVE "CCC" TO WS-ENTRY-DATA(3).
                    MOVE 2 TO WS-COUNT.
                    SEARCH ALL WS-ENTRY
                        AT END DISPLAY "S1-NOT-FOUND"
                        WHEN WS-ENTRY-KEY(WS-IX) = WS-TARGET
                            DISPLAY "S1" WS-ENTRY-DATA(WS-IX)
                    END-SEARCH.
                    MOVE 3 TO WS-COUNT.
                    SEARCH ALL WS-ENTRY
                        AT END DISPLAY "S2-NOT-FOUND"
                        WHEN WS-ENTRY-KEY(WS-IX) = WS-TARGET
                            DISPLAY "S2" WS-ENTRY-DATA(WS-IX) "AT" WS-IX
                    END-SEARCH.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-group-odo"));

        assertThat(run(result)).isEqualTo(
                "S1-NOT-FOUND\n"
                        + "S2CCCAT3\n");
    }

    @Test
    void occursDependingOnLimitsGroupOperands() throws Exception {
        Path source = tempDirectory.resolve("GROUPODOLEN.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. GROUPODOLEN.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-REC.
                   05 WS-COUNT PIC 9 VALUE 3.
                   05 WS-FIXED PIC X(9) VALUE " ACTIVE: ".
                   05 WS-TBL PIC X OCCURS 0 TO 9 TIMES
                      DEPENDING ON WS-COUNT.
                01 WS-OUT PIC X(20).
                01 WS-STR PIC X(20).
                PROCEDURE DIVISION.
                MAIN.
                    MOVE "1" TO WS-TBL(1).
                    MOVE "2" TO WS-TBL(2).
                    MOVE "3" TO WS-TBL(3).
                    MOVE WS-REC TO WS-OUT.
                    STRING WS-REC DELIMITED BY SIZE INTO WS-STR.
                    DISPLAY "[" WS-OUT "]".
                    DISPLAY "[" WS-STR "]".
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-group-odo-len"));

        assertThat(run(result)).isEqualTo(
                "[3 ACTIVE: 123       ]\n"
                        + "[3 ACTIVE: 123       ]\n");
    }

    @Test
    void supportsComp5NativeRange() throws Exception {
        Path source = tempDirectory.resolve("COMP5.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. COMP5.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-N PIC S9(4) COMP-5.
                01 WS-OUT PIC 9(5).
                01 WS-NEG PIC S9(5).
                PROCEDURE DIVISION.
                MAIN.
                    MOVE 30000 TO WS-N.
                    IF WS-N > 9999
                        DISPLAY "RANGE-OK"
                    END-IF.
                    COMPUTE WS-OUT = WS-N + 1.
                    DISPLAY "OUT=" WS-OUT.
                    MOVE -30000 TO WS-N.
                    ADD 10000 TO WS-N.
                    MOVE WS-N TO WS-NEG.
                    DISPLAY "NEG=" WS-NEG.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-comp5"));

        assertThat(run(result)).isEqualTo(
                "RANGE-OK\n"
                        + "OUT=30001\n"
                        + "NEG=-20000\n");
    }

    @Test
    void synchronizedCompsAreAligned() throws Exception {
        Path source = tempDirectory.resolve("SYNC.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. SYNC.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-R.
                   05 WS-A PIC X.
                   05 WS-B PIC S9(4) COMP SYNC.
                   05 WS-C PIC X.
                   05 WS-D PIC S9(5) COMP SYNC.
                   05 WS-E PIC X.
                01 WS-L PIC 9(2).
                01 WS-PAD PIC X.
                01 WS-T.
                   05 WS-TA PIC X.
                   05 WS-TB PIC S9(4) COMP SYNC OCCURS 2 TIMES.
                   05 WS-TC PIC X.
                01 WS-L2 PIC 9(2).
                PROCEDURE DIVISION.
                MAIN.
                    COMPUTE WS-L = LENGTH OF WS-R.
                    DISPLAY "LEN=" WS-L.
                    MOVE 1234 TO WS-B.
                    MOVE 12345 TO WS-D.
                    DISPLAY WS-B WS-D.
                    COMPUTE WS-L2 = LENGTH OF WS-T.
                    DISPLAY "TL=" WS-L2.
                    MOVE 111 TO WS-TB(1).
                    MOVE 222 TO WS-TB(2).
                    DISPLAY WS-TB(1) WS-TB(2).
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-synchronized"));

        assertThat(run(result)).isEqualTo(
                "LEN=13\n"
                        + "123412345\n"
                        + "TL=07\n"
                        + "01110222\n");
    }

    @Test
    void supportsComputationalAndPackedDecimalAliases() throws Exception {
        Path source = tempDirectory.resolve("COMPALIAS.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. COMPALIAS.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-A PIC S9(4) COMPUTATIONAL.
                01 WS-B PIC S9(5)V99 COMPUTATIONAL-3.
                01 WS-C PIC S9(3) PACKED-DECIMAL VALUE 5.
                01 WS-D PIC 9(4) COMPUTATIONAL-5.
                01 WS-E PIC 9(5)V99.
                01 WS-N PIC N(2) USAGE DISPLAY-1 VALUE "AB".
                PROCEDURE DIVISION.
                MAIN.
                    MOVE 1234 TO WS-A.
                    MOVE 123.45 TO WS-B.
                    MOVE 34 TO WS-D.
                    COMPUTE WS-E = WS-A + WS-B + WS-C + WS-D.
                    DISPLAY "E=" WS-E.
                    DISPLAY "N=" WS-N.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-comp-aliases"));

        assertThat(run(result)).isEqualTo(
                "E=0139645\n"
                        + "N=AB\n");
    }

    @Test
    void supportsNumericOccursTables() throws Exception {
        Path source = tempDirectory.resolve("NUMTABLE.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. NUMTABLE.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-PK-TABLE.
                   05 WS-PK PIC S9(5)V99 COMP-3 OCCURS 3 TIMES.
                01 WS-BIN-TABLE.
                   05 WS-BN PIC S9(4) COMP OCCURS 2 TIMES.
                PROCEDURE DIVISION.
                MAIN.
                    MOVE -123.45 TO WS-PK(1).
                    MOVE 12.34 TO WS-PK(2).
                    MOVE 100 TO WS-BN(1).
                    MOVE -5 TO WS-BN(2).
                    DISPLAY "P1=" WS-PK(1) " P2=" WS-PK(2).
                    DISPLAY "B1=" WS-BN(1) " B2=" WS-BN(2).
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-numeric-table"));

        assertThat(run(result)).isEqualTo(
                "P1=-0012345 P2=0001234\n"
                        + "B1=0100 B2=-0005\n");
    }

    @Test
    void supportsNestedOccursDependingOn() throws Exception {
        Path source = tempDirectory.resolve("NESTEDODO.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. NESTEDODO.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-COUNT PIC 9 VALUE 2.
                01 WS-TABLE.
                   05 WS-ROW OCCURS 1 TO 3 TIMES
                      DEPENDING ON WS-COUNT.
                      10 WS-COL OCCURS 2 TIMES.
                         15 WS-VAL PIC X(2).
                PROCEDURE DIVISION.
                MAIN.
                    MOVE 2 TO WS-COUNT.
                    MOVE "A1" TO WS-VAL(2, 1).
                    MOVE "A2" TO WS-VAL(2, 2).
                    DISPLAY "21=" WS-VAL(2, 1) "22=" WS-VAL(2, 2).
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-nested-odo"));

        assertThat(run(result)).isEqualTo("21=A122=A2\n");
    }

    @Test
    void initializesOccursItemsWithValue() throws Exception {
        Path source = tempDirectory.resolve("OCCURSVAL.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. OCCURSVAL.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-T.
                   05 WS-C PIC X VALUE "A" OCCURS 3 TIMES.
                   05 WS-N PIC 9 VALUE 7 OCCURS 2 TIMES.
                PROCEDURE DIVISION.
                MAIN.
                    DISPLAY "C=" WS-C(1) WS-C(2) WS-C(3).
                    DISPLAY "N=" WS-N(1) WS-N(2).
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-occurs-value"));

        assertThat(run(result)).isEqualTo(
                "C=AAA\n"
                        + "N=77\n");
    }

    @Test
    void initializesGroupOccursChildrenWithValue() throws Exception {
        Path source = tempDirectory.resolve("GROUPOCCURSVAL.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. GROUPOCCURSVAL.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-T.
                   05 WS-E OCCURS 2 TIMES.
                      10 WS-A PIC X VALUE "A".
                      10 WS-N PIC 9 VALUE 3.
                PROCEDURE DIVISION.
                MAIN.
                    DISPLAY "A=" WS-A(1) WS-A(2).
                    DISPLAY "N=" WS-N(1) WS-N(2).
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-group-occurs-value"));

        assertThat(run(result)).isEqualTo(
                "A=AA\n"
                        + "N=33\n");
    }

    @Test
    void supportsNestedOccurs() throws Exception {
        Path source = tempDirectory.resolve("NESTEDOCCURS.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. NESTEDOCCURS.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-TABLE.
                   05 WS-ROW OCCURS 2 TIMES.
                      10 WS-COL OCCURS 2 TIMES.
                         15 WS-VAL PIC X(2).
                PROCEDURE DIVISION.
                MAIN.
                    MOVE "A1" TO WS-VAL(1, 1).
                    MOVE "A2" TO WS-VAL(1, 2).
                    MOVE "B1" TO WS-VAL(2, 1).
                    MOVE "B2" TO WS-VAL(2, 2).
                    DISPLAY "11=" WS-VAL(1, 1) "12=" WS-VAL(1, 2).
                    DISPLAY "21=" WS-VAL(2, 1) "22=" WS-VAL(2, 2).
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-nested-occurs"));

        assertThat(run(result)).isEqualTo(
                "11=A112=A2\n"
                        + "21=B122=B2\n");
    }

    @Test
    void supportsMultipleIndexNames() throws Exception {
        Path source = tempDirectory.resolve("MULTIIDX.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. MULTIIDX.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-TABLE.
                   05 WS-ENTRY OCCURS 3 TIMES
                      INDEXED BY IDX1 IDX2.
                      10 WS-VAL PIC X(2).
                PROCEDURE DIVISION.
                MAIN.
                    MOVE "A" TO WS-VAL(1).
                    MOVE "B" TO WS-VAL(2).
                    MOVE "C" TO WS-VAL(3).
                    SET IDX1 IDX2 TO 2.
                    DISPLAY "V=" WS-VAL(IDX2).
                    SET IDX1 IDX2 UP BY 1.
                    DISPLAY "W=" WS-VAL(IDX2).
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-multi-index"));

        assertThat(run(result)).isEqualTo(
                "V=B \n"
                        + "W=C \n");
    }

    @Test
    void supportsGroupTableSubscript() throws Exception {
        Path source = tempDirectory.resolve("GROUPSUB.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. GROUPSUB.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-TABLE.
                   05 WS-ENTRY OCCURS 3 TIMES.
                      10 WS-KEY PIC X(2).
                      10 WS-DATA PIC X(3).
                01 WS-COPY PIC X(5).
                PROCEDURE DIVISION.
                MAIN.
                    MOVE "01" TO WS-KEY(1).
                    MOVE "AAA" TO WS-DATA(1).
                    MOVE "02" TO WS-KEY(2).
                    MOVE "BBB" TO WS-DATA(2).
                    MOVE WS-ENTRY(2) TO WS-COPY.
                    DISPLAY "C=" WS-COPY.
                    MOVE "XYZ12" TO WS-COPY.
                    MOVE WS-COPY TO WS-ENTRY(1).
                    DISPLAY "E1=" WS-ENTRY(1).
                    DISPLAY "K1=" WS-KEY(1) " D1=" WS-DATA(1).
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-group-subscript"));

        assertThat(run(result)).isEqualTo(
                "C=02BBB\n"
                        + "E1=XYZ12\n"
                        + "K1=XY D1=Z12\n");
    }

    @Test
    void supportsGroupOccursAndSearchAllOnGroupTable() throws Exception {
        Path source = tempDirectory.resolve("GROUPOCCURS.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. GROUPOCCURS.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-TABLE.
                   05 WS-ENTRY OCCURS 3 TIMES
                      ASCENDING KEY IS WS-ENTRY-KEY
                      INDEXED BY WS-IX.
                      10 WS-ENTRY-KEY PIC X(2).
                      10 WS-ENTRY-DATA PIC X(3).
                01 WS-TARGET PIC X(2) VALUE "20".
                PROCEDURE DIVISION.
                MAIN.
                    MOVE "10" TO WS-ENTRY-KEY(1).
                    MOVE "20" TO WS-ENTRY-KEY(2).
                    MOVE "30" TO WS-ENTRY-KEY(3).
                    MOVE "AAA" TO WS-ENTRY-DATA(1).
                    MOVE "BBB" TO WS-ENTRY-DATA(2).
                    MOVE "CCC" TO WS-ENTRY-DATA(3).
                    SEARCH ALL WS-ENTRY
                        AT END DISPLAY "NOT FOUND"
                        WHEN WS-ENTRY-KEY(WS-IX) = WS-TARGET
                            DISPLAY "FOUND" WS-ENTRY-DATA(WS-IX) "AT" WS-IX
                    END-SEARCH.
                    MOVE "25" TO WS-TARGET.
                    SEARCH WS-ENTRY
                        AT END DISPLAY "SEQ NOT FOUND"
                        WHEN WS-ENTRY-KEY(WS-IX) = WS-TARGET
                            DISPLAY "SEQ FOUND" WS-ENTRY-DATA(WS-IX)
                    END-SEARCH.
                    DISPLAY "LAST=" WS-ENTRY-DATA(3).
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-group-occurs"));

        assertThat(run(result)).isEqualTo(
                "FOUNDBBBAT2\n"
                        + "SEQ NOT FOUND\n"
                        + "LAST=CCC\n");
    }

    @Test
    void searchesAllWithMultipleKeys() throws Exception {
        Path source = tempDirectory.resolve("SEARCHALLMULTI.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. SEARCHALLMULTI.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-TABLE.
                   05 WS-ENTRY OCCURS 4 TIMES
                      ASCENDING KEY IS WS-K1 WS-K2
                      INDEXED BY WS-IX.
                      10 WS-K1 PIC X.
                      10 WS-K2 PIC 9.
                      10 WS-DATA PIC X(2).
                PROCEDURE DIVISION.
                MAIN.
                    MOVE "A" TO WS-K1(1).
                    MOVE 2 TO WS-K2(1).
                    MOVE "R1" TO WS-DATA(1).
                    MOVE "A" TO WS-K1(2).
                    MOVE 5 TO WS-K2(2).
                    MOVE "R2" TO WS-DATA(2).
                    MOVE "B" TO WS-K1(3).
                    MOVE 1 TO WS-K2(3).
                    MOVE "R3" TO WS-DATA(3).
                    MOVE "B" TO WS-K1(4).
                    MOVE 4 TO WS-K2(4).
                    MOVE "R4" TO WS-DATA(4).
                    SEARCH ALL WS-ENTRY
                        AT END DISPLAY "NF1"
                        WHEN WS-K1(WS-IX) = "B" AND WS-K2(WS-IX) = 1
                            DISPLAY "F1" WS-DATA(WS-IX) "AT" WS-IX
                    END-SEARCH.
                    SEARCH ALL WS-ENTRY
                        AT END DISPLAY "NF2"
                        WHEN 5 = WS-K2(WS-IX) AND "A" = WS-K1(WS-IX)
                            DISPLAY "F2" WS-DATA(WS-IX) "AT" WS-IX
                    END-SEARCH.
                    SEARCH ALL WS-ENTRY
                        AT END DISPLAY "NF3"
                        WHEN WS-K1(WS-IX) = "A" AND WS-K2(WS-IX) = 4
                            DISPLAY "F3" WS-DATA(WS-IX) "AT" WS-IX
                    END-SEARCH.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-search-all-multi"));

        assertThat(run(result)).isEqualTo(
                "F1R3AT3\n"
                        + "F2R2AT2\n"
                        + "NF3\n");
    }

    @Test
    void searchesAllWithAscendingKey() throws Exception {
        Path source = tempDirectory.resolve("SEARCHALL.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. SEARCHALL.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-KEYS.
                   05 WS-KEY PIC X(2) OCCURS 5 TIMES
                       ASCENDING KEY IS WS-KEY
                       INDEXED BY WS-IX.
                01 WS-NAMES.
                   05 WS-NAME PIC X(3) OCCURS 5 TIMES.
                01 WS-TARGET PIC X(2).
                PROCEDURE DIVISION.
                MAIN.
                    MOVE "10" TO WS-KEY(1).
                    MOVE "20" TO WS-KEY(2).
                    MOVE "30" TO WS-KEY(3).
                    MOVE "40" TO WS-KEY(4).
                    MOVE "50" TO WS-KEY(5).
                    MOVE "AAA" TO WS-NAME(1).
                    MOVE "BBB" TO WS-NAME(2).
                    MOVE "CCC" TO WS-NAME(3).
                    MOVE "DDD" TO WS-NAME(4).
                    MOVE "EEE" TO WS-NAME(5).
                    MOVE "30" TO WS-TARGET.
                    SEARCH ALL WS-KEY
                        AT END DISPLAY "NOT FOUND"
                        WHEN WS-KEY(WS-IX) = WS-TARGET
                            DISPLAY "FOUND" WS-NAME(WS-IX) "AT" WS-IX
                    END-SEARCH.
                    MOVE "35" TO WS-TARGET.
                    SEARCH ALL WS-KEY
                        AT END DISPLAY "NOT FOUND"
                        WHEN WS-KEY(WS-IX) = WS-TARGET
                            DISPLAY "FOUND" WS-NAME(WS-IX)
                    END-SEARCH.
                    MOVE "10" TO WS-TARGET.
                    SEARCH ALL WS-KEY
                        AT END DISPLAY "NOT FOUND"
                        WHEN WS-KEY(WS-IX) = WS-TARGET
                            DISPLAY "FOUND" WS-NAME(WS-IX) "AT" WS-IX
                    END-SEARCH.
                    MOVE "50" TO WS-TARGET.
                    SEARCH ALL WS-KEY
                        AT END DISPLAY "NOT FOUND"
                        WHEN WS-KEY(WS-IX) = WS-TARGET
                            DISPLAY "FOUND" WS-NAME(WS-IX) "AT" WS-IX
                    END-SEARCH.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-search-all"));

        assertThat(run(result)).isEqualTo(
                "FOUNDCCCAT3\n"
                        + "NOT FOUND\n"
                        + "FOUNDAAAAT1\n"
                        + "FOUNDEEEAT5\n");
    }

    @Test
    void searchesAllWithDescendingNumericKey() throws Exception {
        Path source = tempDirectory.resolve("SEARCHALLD.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. SEARCHALLD.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-NUMS.
                   05 WS-NUM PIC 9(2) OCCURS 5 TIMES
                       DESCENDING KEY IS WS-NUM
                       INDEXED BY WS-NIX.
                01 WS-TARGET PIC 9(2).
                PROCEDURE DIVISION.
                MAIN.
                    MOVE 50 TO WS-NUM(1).
                    MOVE 40 TO WS-NUM(2).
                    MOVE 30 TO WS-NUM(3).
                    MOVE 20 TO WS-NUM(4).
                    MOVE 10 TO WS-NUM(5).
                    MOVE 20 TO WS-TARGET.
                    SEARCH ALL WS-NUM
                        AT END DISPLAY "NOT FOUND"
                        WHEN WS-NUM(WS-NIX) = WS-TARGET
                            DISPLAY "FOUND" WS-NUM(WS-NIX) "AT" WS-NIX
                    END-SEARCH.
                    MOVE 35 TO WS-TARGET.
                    SEARCH ALL WS-NUM
                        AT END DISPLAY "NOT FOUND"
                        WHEN WS-NUM(WS-NIX) = WS-TARGET
                            DISPLAY "FOUND" WS-NUM(WS-NIX)
                    END-SEARCH.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-search-all-desc"));

        assertThat(run(result)).isEqualTo(
                "FOUND20AT4\n"
                        + "NOT FOUND\n");
    }

    @Test
    void searchSupportsVaryingIndex() throws Exception {
        Path source = tempDirectory.resolve("SEARCHVARY.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. SEARCHVARY.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-TABLE.
                   05 WS-ENTRY OCCURS 3 TIMES
                      INDEXED BY IDX1 IDX2.
                      10 WS-VAL PIC X.
                PROCEDURE DIVISION.
                MAIN.
                    MOVE "A" TO WS-VAL(1).
                    MOVE "B" TO WS-VAL(2).
                    MOVE "C" TO WS-VAL(3).
                    SET IDX1 TO 1.
                    SET IDX2 TO 1.
                    SEARCH WS-ENTRY VARYING IDX2
                        AT END DISPLAY "NO"
                        WHEN WS-VAL(IDX2) = "B"
                            DISPLAY "FOUND" IDX1 IDX2
                    END-SEARCH.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-search-varying"));

        assertThat(run(result)).isEqualTo("FOUND12\n");
    }

    @Test
    void supportsOccursTablesAndSequentialSearch() throws Exception {
        Path source = tempDirectory.resolve("OCCURSDEMO.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. OCCURSDEMO.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-KEYS.
                   05 WS-KEY PIC X(2) OCCURS 3 TIMES INDEXED BY WS-IX.
                01 WS-NAMES.
                   05 WS-NAME PIC X(3) OCCURS 3 TIMES.
                01 WS-SEARCH-KEY PIC X(2) VALUE "20".
                PROCEDURE DIVISION.
                MAIN.
                    MOVE "10" TO WS-KEY(1).
                    MOVE "20" TO WS-KEY(2).
                    MOVE "30" TO WS-KEY(3).
                    MOVE "AAA" TO WS-NAME(1).
                    MOVE "BBB" TO WS-NAME(2).
                    MOVE "CCC" TO WS-NAME(3).
                    DISPLAY "K2=" WS-KEY(2).
                    SEARCH WS-KEY
                        AT END DISPLAY "NOT FOUND"
                        WHEN WS-KEY(WS-IX) = WS-SEARCH-KEY
                            DISPLAY "FOUND" WS-NAME(WS-IX) "AT" WS-IX
                    END-SEARCH.
                    MOVE "99" TO WS-SEARCH-KEY.
                    SEARCH WS-KEY
                        AT END DISPLAY "NOT FOUND"
                        WHEN WS-KEY(WS-IX) = WS-SEARCH-KEY
                            DISPLAY "FOUND" WS-NAME(WS-IX)
                    END-SEARCH.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-occurs"));

        assertThat(run(result)).isEqualTo(
                "K2=20\n"
                        + "FOUNDBBBAT2\n"
                        + "NOT FOUND\n");
    }

    @Test
    void supportsNationalOccursTables() throws Exception {
        Path source = tempDirectory.resolve("OCCURSN.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. OCCURSN.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-NAMES.
                   05 WS-NAME PIC N(2) OCCURS 2 TIMES INDEXED BY WS-IX.
                PROCEDURE DIVISION.
                MAIN.
                    MOVE "日本" TO WS-NAME(1).
                    MOVE "語X" TO WS-NAME(2).
                    SEARCH WS-NAME
                        AT END DISPLAY "NOT FOUND"
                        WHEN WS-NAME(WS-IX) = "語X"
                            DISPLAY "FOUND" WS-NAME(WS-IX)
                    END-SEARCH.
                    DISPLAY "N1=" WS-NAME(1).
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-occursn"), EncodingContext.modernUtf8());

        assertThat(run(result)).isEqualTo(
                "FOUND語X\n"
                        + "N1=日本\n");
    }

    @Test
    void legacyTablesUseCp932Codecs() throws Exception {
        Path source = tempDirectory.resolve("LEGACYTABLE.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. LEGACYTABLE.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-X.
                   05 WS-XT PIC X(2) OCCURS 2 TIMES.
                01 WS-N.
                   05 WS-NT PIC N(2) OCCURS 2 TIMES.
                PROCEDURE DIVISION.
                MAIN.
                    MOVE "あ" TO WS-XT(1).
                    MOVE "日本" TO WS-NT(1).
                    DISPLAY "X=" WS-XT(1).
                    DISPLAY "N=" WS-NT(1).
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-legacy-table"),
                EncodingContext.legacyCp932());

        String generated = Files.readString(
                result.generatedJava(), StandardCharsets.UTF_8);
        assertThat(generated).contains("addNationalTableCp932");
        assertThat(generated).contains("windows-31j");
        assertThat(run(result)).isEqualTo(
                "X=あ\n"
                        + "N=日本\n");
    }

    @Test
    void callsSubprogramWithReturning() throws Exception {
        Path sub1 = tempDirectory.resolve("RETSUB.cob");
        Files.writeString(sub1, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. RETSUB.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-RES PIC X(5) VALUE "VALUE".
                PROCEDURE DIVISION.
                MAIN.
                    GOBACK RETURNING WS-RES.
                """, StandardCharsets.UTF_8);

        Path sub2 = tempDirectory.resolve("RETSUB2.cob");
        Files.writeString(sub2, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. RETSUB2.
                DATA DIVISION.
                LINKAGE SECTION.
                01 L-NUM PIC 9(2).
                PROCEDURE DIVISION USING L-NUM.
                MAIN.
                    MOVE 42 TO L-NUM.
                    GOBACK RETURNING L-NUM.
                """, StandardCharsets.UTF_8);

        Path mainSource = tempDirectory.resolve("RETMAIN.cob");
        Files.writeString(mainSource, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. RETMAIN.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-RET PIC X(5).
                01 WS-NUM PIC 9(2) VALUE 1.
                01 WS-OUT PIC 9(2).
                PROCEDURE DIVISION.
                MAIN.
                    CALL "RETSUB" RETURNING WS-RET.
                    DISPLAY "R1=" WS-RET.
                    CALL "RETSUB2" USING WS-NUM RETURNING WS-OUT.
                    DISPLAY "R2=" WS-OUT.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        Path output = tempDirectory.resolve("out-call-returning");
        JcobolCompiler compiler = new JcobolCompiler();
        compiler.compile(sub1, output);
        compiler.compile(sub2, output);
        CompilationResult result = compiler.compile(mainSource, output);

        assertThat(run(result)).isEqualTo(
                "R1=VALUE\n"
                        + "R2=42\n");
    }

    @Test
    void compilesNestedProgramsInOneSource() throws Exception {
        Path source = tempDirectory.resolve("NESTED.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. OUTER.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-IN PIC 9(2) VALUE 6.
                01 WS-OUT PIC 9(4).
                PROCEDURE DIVISION.
                MAIN.
                    CALL "INNER" USING WS-IN RETURNING WS-OUT.
                    DISPLAY "OUT=" WS-OUT.
                    STOP RUN.
                IDENTIFICATION DIVISION.
                PROGRAM-ID. INNER.
                DATA DIVISION.
                LINKAGE SECTION.
                01 L-IN PIC 9(2).
                01 L-OUT PIC 9(4).
                PROCEDURE DIVISION USING L-IN RETURNING L-OUT.
                MAIN.
                    COMPUTE L-OUT = L-IN * 3.
                    EXIT PROGRAM.
                END PROGRAM INNER.
                END PROGRAM OUTER.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-nested"));

        assertThat(run(result)).isEqualTo("OUT=0018\n");
    }

    @Test
    void callsSubprogramWithProcedureDivisionReturning() throws Exception {
        Path subSource = tempDirectory.resolve("PRCRET.cob");
        Files.writeString(subSource, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. PRCRET.
                DATA DIVISION.
                LINKAGE SECTION.
                01 L-IN PIC 9(2).
                01 L-OUT PIC 9(4).
                PROCEDURE DIVISION USING L-IN RETURNING L-OUT.
                MAIN.
                    COMPUTE L-OUT = L-IN * L-IN.
                    EXIT PROGRAM.
                """, StandardCharsets.UTF_8);

        Path mainSource = tempDirectory.resolve("PRCMAIN.cob");
        Files.writeString(mainSource, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. PRCMAIN.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-IN PIC 9(2) VALUE 7.
                01 WS-OUT PIC 9(4).
                PROCEDURE DIVISION.
                MAIN.
                    CALL "PRCRET" USING WS-IN RETURNING WS-OUT.
                    DISPLAY "SQUARE=" WS-OUT.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        Path output = tempDirectory.resolve("out-procedure-returning");
        JcobolCompiler compiler = new JcobolCompiler();
        compiler.compile(subSource, output);
        CompilationResult result = compiler.compile(mainSource, output);

        assertThat(run(result)).isEqualTo("SQUARE=0049\n");
    }

    @Test
    void callsSubprogramWithProcedureDivisionUsing() throws Exception {
        Path subSource = tempDirectory.resolve("PROCSUB.cob");
        Files.writeString(subSource, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. PROCSUB.
                DATA DIVISION.
                LINKAGE SECTION.
                01 L-UNUSED PIC X(3).
                01 L-A PIC X(5).
                01 L-B PIC 9(2).
                PROCEDURE DIVISION USING L-A L-B.
                MAIN.
                    DISPLAY "N=" NUMBER-OF-CALL-PARAMETERS.
                    MOVE "USED" TO L-A.
                    ADD 5 TO L-B.
                    EXIT PROGRAM.
                """, StandardCharsets.UTF_8);

        Path mainSource = tempDirectory.resolve("PROCMAIN.cob");
        Files.writeString(mainSource, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. PROCMAIN.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-A PIC X(5).
                01 WS-B PIC 9(2) VALUE 1.
                01 WS-C PIC X(3) VALUE "XXX".
                PROCEDURE DIVISION.
                MAIN.
                    CALL "PROCSUB" USING WS-A WS-B.
                    DISPLAY "A=" WS-A.
                    DISPLAY "B=" WS-B.
                    DISPLAY "C=" WS-C.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        Path output = tempDirectory.resolve("out-procedure-using");
        JcobolCompiler compiler = new JcobolCompiler();
        compiler.compile(subSource, output);
        CompilationResult result = compiler.compile(mainSource, output);

        assertThat(run(result)).isEqualTo(
                "N=0002\n"
                        + "A=USED \n"
                        + "B=06\n"
                        + "C=XXX\n");
    }

    @Test
    void supportsEntryPoints() throws Exception {
        Path subSource = tempDirectory.resolve("ENTRYSUB.cob");
        Files.writeString(subSource, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. ENTRYSUB.
                DATA DIVISION.
                LINKAGE SECTION.
                01 L-A PIC X(3).
                PROCEDURE DIVISION.
                MAIN.
                    DISPLAY "MAIN".
                    GOBACK.
                ALT-ENTRY.
                    ENTRY "ALTSUB" USING L-A.
                    MOVE "ALT" TO L-A.
                    DISPLAY "ALT".
                    GOBACK.
                """, StandardCharsets.UTF_8);

        Path mainSource = tempDirectory.resolve("ENTRYMAIN.cob");
        Files.writeString(mainSource, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. ENTRYMAIN.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-A PIC X(3) VALUE "XXX".
                PROCEDURE DIVISION.
                MAIN.
                    CALL "ENTRYSUB".
                    DISPLAY "A1=" WS-A.
                    CALL "ALTSUB" USING WS-A.
                    DISPLAY "A2=" WS-A.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        Path output = tempDirectory.resolve("out-entry");
        JcobolCompiler compiler = new JcobolCompiler();
        compiler.compile(subSource, output);
        CompilationResult result = compiler.compile(mainSource, output);

        assertThat(run(result)).isEqualTo(
                "MAIN\n"
                        + "A1=XXX\n"
                        + "ALT\n"
                        + "A2=ALT\n");
    }

    @Test
    void procedureDivisionUsingAcceptsByReferenceAndByValue() throws Exception {
        Path subSource = tempDirectory.resolve("PROCBYREF.cob");
        Files.writeString(subSource, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. PROCBYREF.
                DATA DIVISION.
                LINKAGE SECTION.
                01 L-A PIC X(5).
                01 L-B PIC 9(2).
                PROCEDURE DIVISION USING BY REFERENCE L-A BY REFERENCE L-B.
                MAIN.
                    MOVE "USED" TO L-A.
                    ADD 5 TO L-B.
                    EXIT PROGRAM.
                """, StandardCharsets.UTF_8);

        Path mainSource = tempDirectory.resolve("PROCBYMAIN.cob");
        Files.writeString(mainSource, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. PROCBYMAIN.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-A PIC X(5).
                01 WS-B PIC 9(2) VALUE 1.
                PROCEDURE DIVISION.
                MAIN.
                    CALL "PROCBYREF" USING BY REFERENCE WS-A BY CONTENT WS-B.
                    DISPLAY "A=" WS-A.
                    DISPLAY "B=" WS-B.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        Path output = tempDirectory.resolve("out-procedure-by");
        JcobolCompiler compiler = new JcobolCompiler();
        compiler.compile(subSource, output);
        CompilationResult result = compiler.compile(mainSource, output);

        assertThat(run(result)).isEqualTo(
                "A=USED \n"
                        + "B=01\n");
    }

    @Test
    void propagatesReturnCodeFromCobolSubprogram() throws Exception {
        Path subSource = tempDirectory.resolve("RCSUB.cob");
        Files.writeString(subSource, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. RCSUB.
                PROCEDURE DIVISION.
                MAIN.
                    MOVE 5 TO RETURN-CODE.
                    GOBACK.
                """, StandardCharsets.UTF_8);

        Path mainSource = tempDirectory.resolve("RCMAIN.cob");
        Files.writeString(mainSource, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. RCMAIN.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-RC PIC 9(2).
                PROCEDURE DIVISION.
                MAIN.
                    CALL "RCSUB".
                    MOVE RETURN-CODE TO WS-RC.
                    DISPLAY "RC=" WS-RC.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        Path output = tempDirectory.resolve("out-return-code-sub");
        JcobolCompiler compiler = new JcobolCompiler();
        compiler.compile(subSource, output);
        CompilationResult result = compiler.compile(mainSource, output);

        assertThat(run(result)).isEqualTo("RC=05\n");
    }

    @Test
    void callsCobolSubprogramWithLinkage() throws Exception {
        Path subSource = tempDirectory.resolve("CALLSUB.cob");
        Files.writeString(subSource, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. CALLSUB.
                DATA DIVISION.
                LINKAGE SECTION.
                01 L-REC.
                   05 L-NAME PIC X(5).
                   05 L-NUM PIC 9(2).
                01 L-EXTRA PIC 9(2).
                PROCEDURE DIVISION.
                MAIN.
                    MOVE "SUBOK" TO L-NAME.
                    ADD 10 TO L-NUM.
                    ADD 10 TO L-EXTRA.
                    GOBACK.
                """, StandardCharsets.UTF_8);

        Path mainSource = tempDirectory.resolve("CALLDEMO.cob");
        Files.writeString(mainSource, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. CALLDEMO.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-REC.
                   05 WS-NAME PIC X(5).
                   05 WS-NUM PIC 9(2) VALUE 5.
                01 WS-NUM2 PIC 9(2) VALUE 7.
                01 WS-PGM PIC X(7) VALUE "CALLSUB".
                PROCEDURE DIVISION.
                MAIN.
                    CALL "CALLSUB" USING WS-REC BY CONTENT WS-NUM2.
                    DISPLAY "NAME=" WS-NAME.
                    DISPLAY "NUM=" WS-NUM.
                    DISPLAY "NUM2=" WS-NUM2.
                    CALL WS-PGM USING WS-REC WS-NUM2.
                    DISPLAY "NUM3=" WS-NUM2.
                    DISPLAY "NUM4=" WS-NUM.
                    CALL "NO-SUCH-PROG"
                        ON EXCEPTION DISPLAY "ON-EXCEPTION"
                        NOT ON EXCEPTION DISPLAY "NOT-ON-EXCEPTION"
                    END-CALL.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        Path output = tempDirectory.resolve("out-call-program");
        JcobolCompiler compiler = new JcobolCompiler();
        compiler.compile(subSource, output);
        CompilationResult result = compiler.compile(mainSource, output);

        assertThat(run(result)).isEqualTo(
                "NAME=SUBOK\n"
                        + "NUM=15\n"
                        + "NUM2=07\n"
                        + "NUM3=17\n"
                        + "NUM4=25\n"
                        + "ON-EXCEPTION\n");
    }

    @Test
    void callsJavaHandlerByReferenceAndContent() throws Exception {
        CobolRuntime.register("UPPER", call -> {
            byte[] bytes = call.argument(0).bytes();
            String value = new String(bytes, StandardCharsets.US_ASCII)
                    .toUpperCase(java.util.Locale.ROOT);
            call.argument(0).setBytes(value.getBytes(StandardCharsets.US_ASCII));
        });
        CobolRuntime.register("RETJAVA", call ->
                call.setReturnValue("OK".getBytes(StandardCharsets.US_ASCII)));
        CobolRuntime.register("VALCALL", call -> {
            if (call.argument(0).mode() != com.github.naofum.jcobol.runtime.CobolCall.Mode.VALUE) {
                throw new IllegalStateException("expected BY VALUE");
            }
            call.argument(0).setBytes("ZZ".getBytes(StandardCharsets.US_ASCII));
        });
        try {
            Path source = tempDirectory.resolve("JAVACALL.cob");
            Files.writeString(source, """
                    IDENTIFICATION DIVISION.
                    PROGRAM-ID. JAVACALL.
                    DATA DIVISION.
                    WORKING-STORAGE SECTION.
                    01 WS-TEXT PIC X(5) VALUE "abcde".
                    01 WS-PGM PIC X(5) VALUE "UPPER".
                    01 WS-RET PIC X(2).
                    01 WS-VAL PIC X(2) VALUE "AB".
                    PROCEDURE DIVISION.
                    MAIN.
                        CALL "UPPER" USING WS-TEXT.
                        DISPLAY "REF=" WS-TEXT.
                        MOVE "abcde" TO WS-TEXT.
                        CALL WS-PGM USING BY CONTENT WS-TEXT.
                        DISPLAY "CONTENT=" WS-TEXT.
                        CALL "VALCALL" USING BY VALUE WS-VAL.
                        DISPLAY "VALUE=" WS-VAL.
                        CALL "RETJAVA" RETURNING WS-RET.
                        DISPLAY "JRET=" WS-RET.
                        CANCEL "UPPER" "VALCALL".
                        CALL "UPPER"
                            ON EXCEPTION DISPLAY "CANCELLED"
                        END-CALL.
                        CALL "VALCALL"
                            ON EXCEPTION DISPLAY "CANCELLED2"
                        END-CALL.
                        CALL "FAILING"
                            ON EXCEPTION DISPLAY "ON-EXCEPTION"
                        END-CALL.
                        CALL "FAILING-2"
                            ON EXCEPTION DISPLAY "PERIOD-EXCEPTION".
                        DISPLAY "AFTER".
                        STOP RUN.
                    """, StandardCharsets.UTF_8);

            CompilationResult result = new JcobolCompiler().compile(
                    source, tempDirectory.resolve("out-java-call"));

            assertThat(run(result)).isEqualTo(
                "REF=ABCDE\n"
                        + "CONTENT=abcde\n"
                        + "VALUE=AB\n"
                        + "JRET=OK\n"
                        + "CANCELLED\n"
                        + "CANCELLED2\n"
                        + "ON-EXCEPTION\n"
                        + "PERIOD-EXCEPTION\n"
                        + "AFTER\n");
        } finally {
            CobolRuntime.clearRegistry();
        }
    }

    @Test
    void exposesReturnCodeAfterCall() throws Exception {
        CobolRuntime.register("RCALL", call -> call.setReturnCode(7));
        try {
            Path source = tempDirectory.resolve("RETCODE.cob");
            Files.writeString(source, """
                    IDENTIFICATION DIVISION.
                    PROGRAM-ID. RETCODE.
                    DATA DIVISION.
                    WORKING-STORAGE SECTION.
                    01 WS-RC PIC 9(2).
                    PROCEDURE DIVISION.
                    MAIN.
                        CALL "RCALL".
                        MOVE RETURN-CODE TO WS-RC.
                        DISPLAY "RC=" WS-RC.
                        STOP RUN.
                    """, StandardCharsets.UTF_8);

            CompilationResult result = new JcobolCompiler().compile(
                    source, tempDirectory.resolve("out-return-code"));

            assertThat(run(result)).isEqualTo("RC=07\n");
        } finally {
            CobolRuntime.clearRegistry();
        }
    }

    @Test
    void supportsReplaceDirective() throws Exception {
        Path source = tempDirectory.resolve("REPLACEDEMO.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. REPLACEDEMO.
                REPLACE ==ws-orig== BY ==WS-RENAMED==.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-ORIG PIC X(5) VALUE "HELLO".
                01 WS-RENAMED-2 PIC X(3) VALUE "ABC".
                PROCEDURE DIVISION.
                MAIN.
                    DISPLAY WS-RENAMED.
                    DISPLAY WS-RENAMED-2.
                    REPLACE OFF.
                    DISPLAY "DONE".
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-replace"));

        assertThat(run(result)).isEqualTo("HELLO\nABC\nDONE\n");
    }

    @Test
    void supportsMultiLineReplaceDirective() throws Exception {
        Path source = tempDirectory.resolve("REPLACEML.cob");
        Files.writeString(source, """
                REPLACE
                    ==WS-OLDNAME== BY ==WS-NEWNAME==.
                IDENTIFICATION DIVISION.
                PROGRAM-ID. REPLACEML.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-NEWNAME PIC X(5) VALUE "HELLO".
                PROCEDURE DIVISION.
                MAIN.
                    DISPLAY WS-OLDNAME.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-replace-multiline"));

        assertThat(run(result)).isEqualTo("HELLO\n");
    }

    @Test
    void reportsFileStatusForSequentialFiles() throws Exception {
        Path dataFile = tempDirectory.resolve("STATUS.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("STATUS.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. STATUS.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT OUT-FILE ASSIGN TO "%s"
                        ORGANIZATION SEQUENTIAL
                        FILE STATUS IS WS-OUT-STATUS.
                    SELECT IN-FILE ASSIGN TO "%s"
                        ORGANIZATION SEQUENTIAL
                        FILE STATUS IS WS-IN-STATUS.
                DATA DIVISION.
                FILE SECTION.
                FD OUT-FILE.
                01 OUT-REC PIC X(5).
                FD IN-FILE.
                01 IN-REC PIC X(5).
                WORKING-STORAGE SECTION.
                77 WS-OUT-STATUS PIC XX.
                77 WS-IN-STATUS PIC XX.
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT OUT-FILE.
                    DISPLAY "O-OPEN=" WS-OUT-STATUS.
                    MOVE "HELLO" TO OUT-REC.
                    WRITE OUT-REC.
                    DISPLAY "O-WRITE=" WS-OUT-STATUS.
                    CLOSE OUT-FILE.
                    DISPLAY "O-CLOSE=" WS-OUT-STATUS.
                    OPEN INPUT IN-FILE.
                    DISPLAY "I-OPEN=" WS-IN-STATUS.
                    READ IN-FILE AT END DISPLAY "EOF" END-READ.
                    DISPLAY "I-READ=" WS-IN-STATUS "REC=" IN-REC.
                    READ IN-FILE AT END DISPLAY "EOF" END-READ.
                    DISPLAY "I-EOF=" WS-IN-STATUS.
                    CLOSE IN-FILE.
                    STOP RUN.
                """, dataPath, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-status"));

        assertThat(run(result)).isEqualTo(
                "O-OPEN=00\n"
                        + "O-WRITE=00\n"
                        + "O-CLOSE=00\n"
                        + "I-OPEN=00\n"
                        + "I-READ=00REC=HELLO\n"
                        + "EOF\n"
                        + "I-EOF=10\n");
    }

    @Test
    void reportsFileStatusForIndexedKeys() throws Exception {
        Path dataFile = tempDirectory.resolve("STATUS-INDEXED.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("STATUSIDX.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. STATUSIDX.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT FILE-A ASSIGN TO "%s"
                        ORGANIZATION INDEXED
                        ACCESS MODE DYNAMIC
                        RECORD KEY IS A-KEY
                        FILE STATUS IS WS-STATUS.
                DATA DIVISION.
                FILE SECTION.
                FD FILE-A.
                01 A-REC.
                   05 A-KEY PIC X(2).
                   05 A-DATA PIC X(3).
                WORKING-STORAGE SECTION.
                77 WS-STATUS PIC XX.
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT FILE-A.
                    MOVE "01" TO A-KEY.
                    MOVE "AAA" TO A-DATA.
                    WRITE A-REC.
                    DISPLAY "W1=" WS-STATUS.
                    MOVE "01" TO A-KEY.
                    WRITE A-REC
                        INVALID KEY DISPLAY "DUP"
                    END-WRITE.
                    DISPLAY "W2=" WS-STATUS.
                    CLOSE FILE-A.
                    OPEN INPUT FILE-A.
                    MOVE "99" TO A-KEY.
                    READ FILE-A
                        INVALID KEY DISPLAY "MISS"
                    END-READ.
                    DISPLAY "R=" WS-STATUS.
                    START FILE-A KEY IS = A-KEY
                        INVALID KEY DISPLAY "START-MISS"
                    END-START.
                    DISPLAY "S=" WS-STATUS.
                    CLOSE FILE-A.
                    STOP RUN.
                """, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-status-indexed"));

        assertThat(run(result)).isEqualTo(
                "W1=00\n"
                        + "DUP\n"
                        + "W2=22\n"
                        + "MISS\n"
                        + "R=23\n"
                        + "START-MISS\n"
                        + "S=23\n");
    }

    @Test
    void reportsFileNotFoundWhenOpeningMissingInput() throws Exception {
        Path missing = tempDirectory.resolve("MISSING.DAT");
        String missingPath = missing.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("OPENMISS.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. OPENMISS.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT IN-FILE ASSIGN TO "%s"
                        ORGANIZATION SEQUENTIAL
                        FILE STATUS IS WS-STATUS.
                DATA DIVISION.
                FILE SECTION.
                FD IN-FILE.
                01 IN-REC PIC X(5).
                WORKING-STORAGE SECTION.
                77 WS-STATUS PIC XX.
                PROCEDURE DIVISION.
                MAIN.
                    OPEN INPUT IN-FILE.
                    DISPLAY "OPEN=" WS-STATUS.
                    CLOSE IN-FILE.
                    STOP RUN.
                """, missingPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-open-missing"));

        assertThat(run(result)).isEqualTo("OPEN=35\n");
        assertThat(missing).doesNotExist();
    }

    @Test
    void reportsFileNotFoundWhenOpeningMissingIndexedInput() throws Exception {
        Path missing = tempDirectory.resolve("MISSING-IDX.DAT");
        String missingPath = missing.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("OPENMISSIDX.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. OPENMISSIDX.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT FILE-A ASSIGN TO "%s"
                        ORGANIZATION INDEXED
                        RECORD KEY IS A-KEY
                        FILE STATUS IS WS-STATUS.
                DATA DIVISION.
                FILE SECTION.
                FD FILE-A.
                01 A-REC.
                   05 A-KEY PIC X(2).
                   05 A-DATA PIC X(3).
                WORKING-STORAGE SECTION.
                77 WS-STATUS PIC XX.
                PROCEDURE DIVISION.
                MAIN.
                    OPEN INPUT FILE-A.
                    DISPLAY "OPEN=" WS-STATUS.
                    CLOSE FILE-A.
                    STOP RUN.
                """, missingPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-open-missing-indexed"));

        assertThat(run(result)).isEqualTo("OPEN=35\n");
        assertThat(missing).doesNotExist();
    }

    @Test
    void missingFileWithoutStatusAbortsTheProgram() throws Exception {
        Path missing = tempDirectory.resolve("NO-STATUS.DAT");
        String missingPath = missing.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("OPENERR.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. OPENERR.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT IN-FILE ASSIGN TO "%s"
                        ORGANIZATION SEQUENTIAL.
                DATA DIVISION.
                FILE SECTION.
                FD IN-FILE.
                01 IN-REC PIC X(5).
                PROCEDURE DIVISION.
                MAIN.
                    OPEN INPUT IN-FILE.
                    DISPLAY "NOT REACHED".
                    STOP RUN.
                """, missingPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-open-error"));

        assertThatThrownBy(() -> run(result))
                .isInstanceOf(CobolFileException.class)
                .hasMessageContaining("35");
        assertThat(missing).doesNotExist();
    }

    @Test
    void optionalSequentialInputTreatsMissingFileAsEmpty() throws Exception {
        Path missing = tempDirectory.resolve("OPTIONAL-SEQ.DAT");
        String missingPath = missing.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("OPTSEQ.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. OPTSEQ.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT IN-FILE ASSIGN TO "%s"
                        ORGANIZATION SEQUENTIAL
                        OPTIONAL
                        FILE STATUS IS WS-STATUS.
                DATA DIVISION.
                FILE SECTION.
                FD IN-FILE.
                01 IN-REC PIC X(5).
                WORKING-STORAGE SECTION.
                77 WS-STATUS PIC XX.
                PROCEDURE DIVISION.
                MAIN.
                    OPEN INPUT IN-FILE.
                    DISPLAY "OPEN=" WS-STATUS.
                    READ IN-FILE AT END DISPLAY "EOF" END-READ.
                    DISPLAY "READ=" WS-STATUS.
                    CLOSE IN-FILE.
                    STOP RUN.
                """, missingPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-optional-seq"));

        assertThat(run(result)).isEqualTo(
                "OPEN=05\n"
                        + "EOF\n"
                        + "READ=10\n");
        assertThat(missing).doesNotExist();
    }

    @Test
    void optionalIndexedInputCreatesEmptyFile() throws Exception {
        Path dataFile = tempDirectory.resolve("OPTIONAL-IDX.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("OPTIDX.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. OPTIDX.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT OPTIONAL FILE-A ASSIGN TO "%s"
                        ORGANIZATION INDEXED
                        ACCESS MODE DYNAMIC
                        RECORD KEY IS A-KEY
                        FILE STATUS IS WS-STATUS.
                DATA DIVISION.
                FILE SECTION.
                FD FILE-A.
                01 A-REC.
                   05 A-KEY PIC X(2).
                   05 A-DATA PIC X(3).
                WORKING-STORAGE SECTION.
                77 WS-STATUS PIC XX.
                PROCEDURE DIVISION.
                MAIN.
                    OPEN INPUT FILE-A.
                    DISPLAY "OPEN=" WS-STATUS.
                    MOVE "99" TO A-KEY.
                    READ FILE-A
                        INVALID KEY DISPLAY "MISS"
                    END-READ.
                    DISPLAY "READ=" WS-STATUS.
                    CLOSE FILE-A.
                    STOP RUN.
                """, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-optional-indexed"));

        assertThat(run(result)).isEqualTo(
                "OPEN=05\n"
                        + "MISS\n"
                        + "READ=23\n");
        assertThat(dataFile).exists();
    }

    @Test
    void optionalRelativeInputCreatesEmptyFile() throws Exception {
        Path dataFile = tempDirectory.resolve("OPTIONAL-REL.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("OPTREL.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. OPTREL.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT OPTIONAL REL-FILE ASSIGN TO "%s"
                        ORGANIZATION RELATIVE
                        ACCESS MODE DYNAMIC
                        RELATIVE KEY IS REL-KEY
                        FILE STATUS IS WS-STATUS.
                DATA DIVISION.
                FILE SECTION.
                FD REL-FILE.
                01 REL-REC PIC X(5).
                WORKING-STORAGE SECTION.
                77 WS-STATUS PIC XX.
                77 REL-KEY PIC 9(4).
                PROCEDURE DIVISION.
                MAIN.
                    OPEN INPUT REL-FILE.
                    DISPLAY "OPEN=" WS-STATUS.
                    MOVE 1 TO REL-KEY.
                    READ REL-FILE
                        INVALID KEY DISPLAY "MISS"
                    END-READ.
                    DISPLAY "READ=" WS-STATUS.
                    CLOSE REL-FILE.
                    STOP RUN.
                """, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-optional-relative"));

        assertThat(run(result)).isEqualTo(
                "OPEN=05\n"
                        + "MISS\n"
                        + "READ=23\n");
        assertThat(dataFile).exists();
    }

    @Test
    void reportsAlreadyOpenAndAlreadyClosedStatus() throws Exception {
        Path dataFile = tempDirectory.resolve("STATUS-REOPEN.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("STATUSREOPEN.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. STATUSREOPEN.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT OUT-FILE ASSIGN TO "%s"
                        ORGANIZATION SEQUENTIAL
                        FILE STATUS IS WS-STATUS.
                DATA DIVISION.
                FILE SECTION.
                FD OUT-FILE.
                01 OUT-REC PIC X(5).
                WORKING-STORAGE SECTION.
                77 WS-STATUS PIC XX.
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT OUT-FILE.
                    DISPLAY "O1=" WS-STATUS.
                    OPEN OUTPUT OUT-FILE.
                    DISPLAY "O2=" WS-STATUS.
                    CLOSE OUT-FILE.
                    DISPLAY "C1=" WS-STATUS.
                    CLOSE OUT-FILE.
                    DISPLAY "C2=" WS-STATUS.
                    STOP RUN.
                """, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-status-reopen"));

        assertThat(run(result)).isEqualTo(
                "O1=00\n"
                        + "O2=41\n"
                        + "C1=00\n"
                        + "C2=42\n");
    }

    @Test
    void reportsStatus47WhenFileIsNotOpen() throws Exception {
        Path dataFile = tempDirectory.resolve("STATUS47.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("STATUS47.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. STATUS47.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT IN-FILE ASSIGN TO "%s"
                        ORGANIZATION SEQUENTIAL
                        FILE STATUS IS WS-STATUS.
                DATA DIVISION.
                FILE SECTION.
                FD IN-FILE.
                01 IN-REC PIC X(5).
                WORKING-STORAGE SECTION.
                77 WS-STATUS PIC XX.
                PROCEDURE DIVISION.
                MAIN.
                    READ IN-FILE
                        AT END DISPLAY "EOF"
                    END-READ.
                    DISPLAY "R=" WS-STATUS.
                    WRITE IN-REC.
                    DISPLAY "W=" WS-STATUS.
                    STOP RUN.
                """, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-status-47"));

        assertThat(run(result)).isEqualTo(
                "R=47\n"
                        + "W=48\n");
    }

    @Test
    void reportsWrongOpenModeStatuses() throws Exception {
        Path dataFile = tempDirectory.resolve("OPENMODE.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("MODESTAT.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. MODESTAT.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT F ASSIGN TO "%s"
                        ORGANIZATION SEQUENTIAL
                        FILE STATUS IS WS-STATUS.
                DATA DIVISION.
                FILE SECTION.
                FD F.
                01 F-REC PIC X(5).
                WORKING-STORAGE SECTION.
                77 WS-STATUS PIC XX.
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT F.
                    READ F AT END CONTINUE END-READ.
                    DISPLAY "R=" WS-STATUS.
                    MOVE "AAAAA" TO F-REC.
                    WRITE F-REC.
                    CLOSE F.
                    OPEN INPUT F.
                    WRITE F-REC.
                    DISPLAY "W=" WS-STATUS.
                    REWRITE F-REC.
                    DISPLAY "RW=" WS-STATUS.
                    CLOSE F.
                    STOP RUN.
                """, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-mode-status"));

        assertThat(run(result)).isEqualTo("R=47\nW=48\nRW=49\n");
    }

    @Test
    void reportsSequentialPositioningStatuses() throws Exception {
        Path dataFile = tempDirectory.resolve("POSSTAT.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("POSSTAT.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. POSSTAT.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT F ASSIGN TO "%s"
                        ORGANIZATION SEQUENTIAL
                        FILE STATUS IS WS-STATUS.
                DATA DIVISION.
                FILE SECTION.
                FD F.
                01 F-REC PIC X(5).
                WORKING-STORAGE SECTION.
                77 WS-STATUS PIC XX.
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT F.
                    MOVE "AAAAA" TO F-REC.
                    WRITE F-REC.
                    CLOSE F.
                    OPEN I-O F.
                    REWRITE F-REC.
                    DISPLAY "RW=" WS-STATUS.
                    READ F AT END CONTINUE END-READ.
                    REWRITE F-REC.
                    DISPLAY "RW2=" WS-STATUS.
                    READ F AT END DISPLAY "END1" END-READ.
                    DISPLAY "R1=" WS-STATUS.
                    READ F AT END DISPLAY "END2" END-READ.
                    DISPLAY "R2=" WS-STATUS.
                    CLOSE F.
                    STOP RUN.
                """, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-position-status"));

        assertThat(run(result)).isEqualTo(
                "RW=43\nRW2=00\nEND1\nR1=10\nEND2\nR2=46\n");
    }

    @Test
    void runsDeclarativeWhenOpenFails() throws Exception {
        Path missing = tempDirectory.resolve("DECL-MISSING.DAT");
        String missingPath = missing.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("DECLOPEN.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. DECLOPEN.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT IN-FILE ASSIGN TO "%s"
                        ORGANIZATION SEQUENTIAL
                        FILE STATUS IS WS-STATUS.
                DATA DIVISION.
                FILE SECTION.
                FD IN-FILE.
                01 IN-REC PIC X(5).
                WORKING-STORAGE SECTION.
                77 WS-STATUS PIC XX.
                PROCEDURE DIVISION.
                DECLARATIVES.
                ERR-SECTION SECTION.
                USE AFTER STANDARD EXCEPTION PROCEDURE ON IN-FILE.
                ERR-PAR.
                    DISPLAY "D=" WS-STATUS.
                END DECLARATIVES.
                MAIN.
                    OPEN INPUT IN-FILE.
                    DISPLAY "A=" WS-STATUS.
                    CLOSE IN-FILE.
                    STOP RUN.
                """, missingPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-declarative-open"));

        assertThat(run(result)).isEqualTo(
                "D=35\n"
                        + "A=35\n"
                        + "D=42\n");
        assertThat(missing).doesNotExist();
    }

    @Test
    void declarativeHandlesOpenFailureWithoutFileStatus() throws Exception {
        Path missing = tempDirectory.resolve("DECL-NO-STATUS.DAT");
        String missingPath = missing.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("DECLNOSTATUS.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. DECLNOSTATUS.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT IN-FILE ASSIGN TO "%s"
                        ORGANIZATION SEQUENTIAL.
                DATA DIVISION.
                FILE SECTION.
                FD IN-FILE.
                01 IN-REC PIC X(5).
                PROCEDURE DIVISION.
                DECLARATIVES.
                ERR-SECTION SECTION.
                USE AFTER STANDARD EXCEPTION PROCEDURE ON IN-FILE.
                ERR-PAR.
                    DISPLAY "CAUGHT".
                END DECLARATIVES.
                MAIN.
                    OPEN INPUT IN-FILE.
                    DISPLAY "CONTINUED".
                    CLOSE IN-FILE.
                    STOP RUN.
                """, missingPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-declarative-no-status"));

        assertThat(run(result)).isEqualTo("CAUGHT\nCONTINUED\nCAUGHT\n");
        assertThat(missing).doesNotExist();
    }

    @Test
    void declarativeHandlesInvalidKeyUnlessPhraseIsPresent() throws Exception {
        Path dataFile = tempDirectory.resolve("DECL-KEY.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("DECLKEY.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. DECLKEY.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT FILE-A ASSIGN TO "%s"
                        ORGANIZATION INDEXED
                        ACCESS MODE DYNAMIC
                        RECORD KEY IS A-KEY
                        FILE STATUS IS WS-STATUS.
                DATA DIVISION.
                FILE SECTION.
                FD FILE-A.
                01 A-REC.
                   05 A-KEY PIC X(2).
                   05 A-DATA PIC X(3).
                WORKING-STORAGE SECTION.
                77 WS-STATUS PIC XX.
                PROCEDURE DIVISION.
                DECLARATIVES.
                ERR-SECTION SECTION.
                USE AFTER STANDARD EXCEPTION PROCEDURE ON INPUT.
                ERR-PAR.
                    DISPLAY "READ-ERR=" WS-STATUS.
                END DECLARATIVES.
                MAIN.
                    OPEN OUTPUT FILE-A.
                    MOVE "01" TO A-KEY.
                    MOVE "AAA" TO A-DATA.
                    WRITE A-REC.
                    CLOSE FILE-A.
                    OPEN INPUT FILE-A.
                    MOVE "99" TO A-KEY.
                    READ FILE-A.
                    DISPLAY "AFTER1=" WS-STATUS.
                    READ FILE-A
                        INVALID KEY DISPLAY "HANDLED"
                    END-READ.
                    DISPLAY "AFTER2=" WS-STATUS.
                    CLOSE FILE-A.
                    STOP RUN.
                """, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-declarative-key"));

        assertThat(run(result)).isEqualTo(
                "READ-ERR=23\n"
                        + "AFTER1=23\n"
                        + "HANDLED\n"
                        + "AFTER2=23\n");
    }

    @Test
    void sharesExternalDataBetweenPrograms() throws Exception {
        try {
            Path source = tempDirectory.resolve("EXTDATA.cob");
            Files.writeString(source, """
                    IDENTIFICATION DIVISION.
                    PROGRAM-ID. EXTMAIN.
                    DATA DIVISION.
                    WORKING-STORAGE SECTION.
                    01 EXT-DATA IS EXTERNAL.
                       03 EXT-TEXT PIC X(3).
                       03 EXT-NUM PIC 9(3).
                    PROCEDURE DIVISION.
                    MAIN.
                        MOVE "ABC" TO EXT-TEXT.
                        MOVE 123 TO EXT-NUM.
                        CALL "EXTSUB".
                        DISPLAY "MAIN=" EXT-TEXT "/" EXT-NUM.
                        STOP RUN.
                    END PROGRAM EXTMAIN.
                    PROGRAM-ID. EXTSUB.
                    DATA DIVISION.
                    WORKING-STORAGE SECTION.
                    01 EXT-DATA IS EXTERNAL.
                       03 EXT-TEXT PIC X(3).
                       03 EXT-NUM PIC 9(3).
                    PROCEDURE DIVISION.
                    MAIN.
                        DISPLAY "SUB=" EXT-TEXT "/" EXT-NUM.
                        MOVE "XYZ" TO EXT-TEXT.
                        MOVE 789 TO EXT-NUM.
                        EXIT PROGRAM.
                    END PROGRAM EXTSUB.
                    """, StandardCharsets.UTF_8);

            CompilationResult result = new JcobolCompiler().compile(
                    source, tempDirectory.resolve("out-ext-data"));

            assertThat(run(result)).isEqualTo(
                    "SUB=ABC/123\n"
                            + "MAIN=XYZ/789\n");
        } finally {
            CobolExternalStorage.reset();
        }
    }

    @Test
    void exposesGlobalDataToContainedProgram() throws Exception {
        try {
            Path source = tempDirectory.resolve("GLOBALDATA.cob");
            Files.writeString(source, """
                    IDENTIFICATION DIVISION.
                    PROGRAM-ID. GLBMAIN.
                    DATA DIVISION.
                    WORKING-STORAGE SECTION.
                    01 GLOBAL-DATA IS GLOBAL.
                       03 GLB-TEXT PIC X(3).
                       03 GLB-NUM PIC 9(3).
                    PROCEDURE DIVISION.
                    MAIN.
                        MOVE "ABC" TO GLB-TEXT.
                        MOVE 123 TO GLB-NUM.
                        CALL "GLBSUB".
                        DISPLAY "MAIN=" GLB-TEXT "/" GLB-NUM.
                        STOP RUN.
                    PROGRAM-ID. GLBSUB.
                    PROCEDURE DIVISION.
                    MAIN.
                        DISPLAY "SUB=" GLB-TEXT "/" GLB-NUM.
                        MOVE "XYZ" TO GLB-TEXT.
                        MOVE 789 TO GLB-NUM.
                        EXIT PROGRAM.
                    END PROGRAM GLBSUB.
                    END PROGRAM GLBMAIN.
                    """, StandardCharsets.UTF_8);

            CompilationResult result = new JcobolCompiler().compile(
                    source, tempDirectory.resolve("out-global-data"));

            assertThat(run(result)).isEqualTo(
                    "SUB=ABC/123\n"
                            + "MAIN=XYZ/789\n");
        } finally {
            CobolExternalStorage.reset();
        }
    }

    @Test
    void continuesAfterCallInAtEndPhrase() throws Exception {
        Path dataFile = tempDirectory.resolve("ATENDCALL.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("ATENDCALL.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. ATENDMAIN.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT SEQ-FILE ASSIGN TO "%s".
                DATA DIVISION.
                FILE SECTION.
                FD SEQ-FILE.
                01 SEQ-REC PIC X(3).
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT SEQ-FILE.
                    MOVE "AAA" TO SEQ-REC.
                    WRITE SEQ-REC.
                    CLOSE SEQ-FILE.
                    OPEN INPUT SEQ-FILE.
                    READ SEQ-FILE
                        AT END
                            CALL "ATENDSUB"
                            GO TO DONE.
                    DISPLAY "REC=" SEQ-REC.
                    READ SEQ-FILE
                        AT END
                            CALL "ATENDSUB"
                            GO TO DONE.
                    DISPLAY "BAD".
                DONE.
                    CLOSE SEQ-FILE.
                    STOP RUN.
                END PROGRAM ATENDMAIN.
                PROGRAM-ID. ATENDSUB.
                PROCEDURE DIVISION.
                MAIN.
                    DISPLAY "ATEND".
                    EXIT PROGRAM.
                END PROGRAM ATENDSUB.
                """, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-at-end-call"));

        assertThat(run(result)).isEqualTo(
                "REC=AAA\n"
                        + "ATEND\n");
    }

    @Test
    void resetsAlterInIndependentSegmentAndSupportsEmptyGoTo() throws Exception {
        Path source = tempDirectory.resolve("SEGMENT.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. SEGMENT.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-CHECK PIC X(4).
                PROCEDURE DIVISION.
                MAIN.
                    PERFORM SEC-50.
                    IF WS-CHECK = "GOOD"
                        DISPLAY "FIRST=GOOD"
                    ELSE
                        DISPLAY "FIRST=BAD".
                    MOVE SPACE TO WS-CHECK.
                    PERFORM SEC-50.
                    IF WS-CHECK = "GOOD"
                        DISPLAY "SECOND=GOOD"
                    ELSE
                        DISPLAY "SECOND=BAD".
                    ALTER EMPTY-PARA TO PROCEED TO TARGET.
                    GO TO EMPTY-PARA.
                EMPTY-PARA.
                    GO TO.
                    DISPLAY "BAD".
                TARGET.
                    DISPLAY "ALTERED".
                    STOP RUN.
                SEC-50 SECTION 50.
                S50.
                    GO TO S50A.
                S50A.
                    MOVE "GOOD" TO WS-CHECK.
                    ALTER S50 TO PROCEED TO S50C.
                S50C.
                    EXIT.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-segment"));

        assertThat(run(result)).isEqualTo(
                "FIRST=GOOD\n"
                        + "SECOND=GOOD\n"
                        + "ALTERED\n");
    }

    @Test
    void runsDebuggingDeclarativeWhenProcedureIsEntered() throws Exception {
        Path source = tempDirectory.resolve("DEBUGPROC.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. DEBUGPROC.
                ENVIRONMENT DIVISION.
                CONFIGURATION SECTION.
                SOURCE-COMPUTER.
                    X WITH DEBUGGING MODE.
                OBJECT-COMPUTER.
                    Y.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-KEY PIC 99 VALUE 0.
                01 WS-NAME PIC X(30).
                PROCEDURE DIVISION.
                DECLARATIVES.
                DBG-SECTION SECTION.
                    USE FOR DEBUGGING ON DBG-TARGET.
                DBG-PARA.
                    ADD 1 TO WS-KEY.
                    MOVE DEBUG-NAME TO WS-NAME.
                END DECLARATIVES.
                MAIN.
                    PERFORM DBG-TARGET.
                    DISPLAY WS-KEY ":" WS-NAME(1:10).
                    STOP RUN.
                DBG-TARGET.
                    EXIT.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-debug-proc"));

        assertThat(run(result)).isEqualTo("01:DBG-TARGET\n");
    }

    @Test
    void writesReportWriterLineAndCounters() throws Exception {
        Path dataFile = tempDirectory.resolve("REPORT.DAT");
        String dataPath = dataFile.toString().replace('\\', '/');
        Path source = tempDirectory.resolve("REPORTW.cob");
        Files.writeString(source, String.format("""
                IDENTIFICATION DIVISION.
                PROGRAM-ID. REPORTW.
                ENVIRONMENT DIVISION.
                INPUT-OUTPUT SECTION.
                FILE-CONTROL.
                    SELECT REPORT-FILE ASSIGN TO "%s".
                DATA DIVISION.
                FILE SECTION.
                FD REPORT-FILE
                    REPORT IS SALES-REPORT.
                WORKING-STORAGE SECTION.
                01 WS-TEXT PIC X(3) VALUE "ABC".
                REPORT SECTION.
                RD SALES-REPORT
                    PAGE LIMIT IS 20 LINES.
                01 SALES-DETAIL
                    TYPE IS DETAIL
                    LINE NUMBER IS PLUS 1.
                    03 PIC X(3) COLUMN 5 SOURCE IS WS-TEXT.
                PROCEDURE DIVISION.
                MAIN.
                    OPEN OUTPUT REPORT-FILE.
                    INITIATE SALES-REPORT.
                    GENERATE SALES-DETAIL.
                    DISPLAY LINE-COUNTER ":" PAGE-COUNTER.
                    TERMINATE SALES-REPORT.
                    CLOSE REPORT-FILE.
                    STOP RUN.
                """, dataPath), StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-report-writer"));

        assertThat(run(result)).isEqualTo("000001:001\n");
    }

    @Test
    void executesEmbeddedSqlAgainstH2() throws Exception {
        String database = "sqla_" + System.nanoTime();
        try {
            SqlRuntime.configure(
                    "jdbc:h2:mem:" + database + ";DB_CLOSE_DELAY=-1",
                    "sa", "", "org.h2.Driver", true);
            Path source = tempDirectory.resolve("SQLA.cob");
            Files.writeString(source, """
                    IDENTIFICATION DIVISION.
                    PROGRAM-ID. SQLA.
                    DATA DIVISION.
                    WORKING-STORAGE SECTION.
                    01 WS-ID PIC 9(3) VALUE 10.
                    01 WS-NAME PIC X(10) VALUE SPACES.
                    01 WS-AMOUNT PIC 9(5) VALUE 123.
                    01 WS-IND PIC S9(4) COMP VALUE 0.
                    01 WS-COUNT PIC 9(3) VALUE 0.
                    PROCEDURE DIVISION.
                    MAIN.
                        EXEC SQL
                            CREATE TABLE SQLA_TEST (
                                ID INT PRIMARY KEY,
                                NAME VARCHAR(20),
                                AMT DECIMAL(5,0)
                            )
                        END-EXEC.
                        IF SQLCODE = 0
                            DISPLAY "CREATE=OK"
                        ELSE
                            DISPLAY "CREATE=" SQLCODE.
                        EXEC SQL
                            INSERT INTO SQLA_TEST (ID, NAME, AMT)
                            VALUES (:WS-ID, :WS-NAME, :WS-AMOUNT)
                        END-EXEC.
                        IF SQLCODE = 0
                            DISPLAY "INSERT=OK"
                        ELSE
                            DISPLAY "INSERT=" SQLCODE.
                        MOVE 10 TO WS-ID.
                        EXEC SQL
                            SELECT NAME, AMT
                            INTO :WS-NAME, :WS-AMOUNT:WS-IND
                            FROM SQLA_TEST
                            WHERE ID = :WS-ID
                        END-EXEC.
                        IF SQLCODE = 0
                            DISPLAY "SELECT=OK NAME=[" WS-NAME "] AMT="
                                WS-AMOUNT " IND=" WS-IND
                        ELSE
                            DISPLAY "SELECT=" SQLCODE.
                        EXEC SQL
                            UPDATE SQLA_TEST SET AMT = AMT + 1 WHERE ID = :WS-ID
                        END-EXEC.
                        EXEC SQL
                            DELETE FROM SQLA_TEST WHERE ID = :WS-ID
                        END-EXEC.
                        EXEC SQL
                            SELECT COUNT(*) INTO :WS-COUNT FROM SQLA_TEST
                        END-EXEC.
                        DISPLAY "COUNT=" WS-COUNT.
                        EXEC SQL COMMIT END-EXEC.
                        DISPLAY "COMMIT=OK".
                        STOP RUN.
                    """, StandardCharsets.UTF_8);

            CompilationResult result = new JcobolCompiler().compile(
                    source, tempDirectory.resolve("out-sqla"));

            assertThat(run(result)).isEqualTo(
                    "CREATE=OK\n"
                            + "INSERT=OK\n"
                            + "SELECT=OK NAME=[          ] AMT=00123 IND=0000\n"
                            + "COUNT=000\n"
                            + "COMMIT=OK\n");
        } finally {
            SqlRuntime.reset();
        }
    }

    @Test
    void handlesSqlNullIndicatorsAndNoRow() throws Exception {
        String database = "sqlnull_" + System.nanoTime();
        try {
            SqlRuntime.configure(
                    "jdbc:h2:mem:" + database + ";DB_CLOSE_DELAY=-1",
                    "sa", "", "org.h2.Driver", true);
            Path source = tempDirectory.resolve("SQLNULL.cob");
            Files.writeString(source, """
                    IDENTIFICATION DIVISION.
                    PROGRAM-ID. SQLNULL.
                    DATA DIVISION.
                    WORKING-STORAGE SECTION.
                    01 WS-ID PIC 9(3) VALUE 0.
                    01 WS-NAME PIC X(10) VALUE SPACES.
                    01 WS-IND PIC S9(4) COMP VALUE 0.
                    PROCEDURE DIVISION.
                    MAIN.
                        EXEC SQL
                            CREATE TABLE SQLA_NULL (
                                ID INT PRIMARY KEY,
                                NAME VARCHAR(20)
                            )
                        END-EXEC.
                        MOVE 99 TO WS-ID.
                        MOVE -1 TO WS-IND.
                        EXEC SQL
                            INSERT INTO SQLA_NULL (ID, NAME)
                            VALUES (:WS-ID, :WS-NAME:WS-IND)
                        END-EXEC.
                        IF SQLCODE = 0
                            DISPLAY "NULL-INSERT=OK".
                        EXEC SQL
                            SELECT NAME INTO :WS-NAME:WS-IND
                            FROM SQLA_NULL WHERE ID = :WS-ID
                        END-EXEC.
                        IF SQLCODE = 0
                            DISPLAY "NULL-SELECT=OK IND=" WS-IND.
                        MOVE 123 TO WS-ID.
                        EXEC SQL
                            SELECT NAME INTO :WS-NAME
                            FROM SQLA_NULL WHERE ID = :WS-ID
                        END-EXEC.
                        DISPLAY "MISSING=" SQLCODE.
                        STOP RUN.
                    """, StandardCharsets.UTF_8);

            CompilationResult result = new JcobolCompiler().compile(
                    source, tempDirectory.resolve("out-sqlnull"));

            assertThat(run(result)).isEqualTo(
                    "NULL-INSERT=OK\n"
                            + "NULL-SELECT=OK IND=-0001\n"
                            + "MISSING=000000100\n");
        } finally {
            SqlRuntime.reset();
        }
    }

    @Test
    void rollsBackEmbeddedSqlTransaction() throws Exception {
        String database = "sqlrollback_" + System.nanoTime();
        try {
            SqlRuntime.configure(
                    "jdbc:h2:mem:" + database + ";DB_CLOSE_DELAY=-1",
                    "sa", "", "org.h2.Driver", false);
            Path source = tempDirectory.resolve("SQLROLLBACK.cob");
            Files.writeString(source, """
                    IDENTIFICATION DIVISION.
                    PROGRAM-ID. SQLROLLBACK.
                    DATA DIVISION.
                    WORKING-STORAGE SECTION.
                    01 WS-ID PIC 9(3) VALUE 1.
                    01 WS-COUNT PIC 9(3) VALUE 0.
                    PROCEDURE DIVISION.
                    MAIN.
                        EXEC SQL
                            CREATE TABLE SQLA_ROLLBACK (ID INT PRIMARY KEY)
                        END-EXEC.
                        EXEC SQL COMMIT END-EXEC.
                        EXEC SQL
                            INSERT INTO SQLA_ROLLBACK (ID) VALUES (:WS-ID)
                        END-EXEC.
                        EXEC SQL ROLLBACK END-EXEC.
                        EXEC SQL
                            SELECT COUNT(*) INTO :WS-COUNT FROM SQLA_ROLLBACK
                        END-EXEC.
                        DISPLAY "COUNT=" WS-COUNT.
                        STOP RUN.
                    """, StandardCharsets.UTF_8);

            CompilationResult result = new JcobolCompiler().compile(
                    source, tempDirectory.resolve("out-sqlrollback"));

            assertThat(run(result)).isEqualTo("COUNT=000\n");
        } finally {
            SqlRuntime.reset();
        }
    }

    @Test
    void executesSqlCursorsAndDynamicSql() throws Exception {
        String database = "sqlb_" + System.nanoTime();
        try {
            SqlRuntime.configure(
                    "jdbc:h2:mem:" + database + ";DB_CLOSE_DELAY=-1",
                    "sa", "", "org.h2.Driver", true);
            Path source = tempDirectory.resolve("SQLB.cob");
            Files.writeString(source, """
                    IDENTIFICATION DIVISION.
                    PROGRAM-ID. SQLB.
                    DATA DIVISION.
                    WORKING-STORAGE SECTION.
                    01 WS-ID PIC 9(3) VALUE 0.
                    01 WS-NAME PIC X(10) VALUE SPACES.
                    01 WS-COUNT PIC 9(3) VALUE 0.
                    01 WS-SQL PIC X(80) VALUE SPACES.
                    EXEC SQL
                        DECLARE C1 CURSOR FOR
                            SELECT ID, NAME FROM SQLB_TEST ORDER BY ID
                    END-EXEC.
                    EXEC SQL
                        DECLARE C2 CURSOR FOR
                            SELECT NAME FROM SQLB_TEST WHERE ID = :WS-ID
                    END-EXEC.
                    PROCEDURE DIVISION.
                    MAIN.
                        EXEC SQL
                            CREATE TABLE SQLB_TEST (
                                ID INT PRIMARY KEY,
                                NAME VARCHAR(20)
                            )
                        END-EXEC.
                        EXEC SQL
                            INSERT INTO SQLB_TEST (ID, NAME) VALUES (1, 'ONE')
                        END-EXEC.
                        EXEC SQL
                            INSERT INTO SQLB_TEST (ID, NAME) VALUES (2, 'TWO')
                        END-EXEC.
                        EXEC SQL OPEN C1 END-EXEC.
                        EXEC SQL FETCH C1 INTO :WS-ID, :WS-NAME END-EXEC.
                        DISPLAY "FETCH1=" WS-ID ":" WS-NAME.
                        EXEC SQL FETCH C1 INTO :WS-ID, :WS-NAME END-EXEC.
                        DISPLAY "FETCH2=" WS-ID ":" WS-NAME.
                        EXEC SQL FETCH C1 INTO :WS-ID, :WS-NAME END-EXEC.
                        IF SQLCODE = 100
                            DISPLAY "FETCH3=EOF"
                        ELSE
                            DISPLAY "FETCH3=" SQLCODE.
                        EXEC SQL CLOSE C1 END-EXEC.
                        MOVE 1 TO WS-ID.
                        EXEC SQL OPEN C2 USING :WS-ID END-EXEC.
                        EXEC SQL FETCH C2 INTO :WS-NAME END-EXEC.
                        DISPLAY "C2=" WS-NAME.
                        EXEC SQL CLOSE C2 END-EXEC.
                        MOVE "INSERT INTO SQLB_TEST (ID, NAME) VALUES (?, ?)"
                            TO WS-SQL.
                        EXEC SQL PREPARE S1 FROM :WS-SQL END-EXEC.
                        IF SQLCODE = 0
                            DISPLAY "PREPARE=OK".
                        MOVE 3 TO WS-ID.
                        MOVE "THREE" TO WS-NAME.
                        EXEC SQL EXECUTE S1 USING :WS-ID, :WS-NAME END-EXEC.
                        IF SQLCODE = 0
                            DISPLAY "EXECUTE=OK".
                        MOVE "DELETE FROM SQLB_TEST WHERE ID = 3" TO WS-SQL.
                        EXEC SQL EXECUTE IMMEDIATE :WS-SQL END-EXEC.
                        IF SQLCODE = 0
                            DISPLAY "IMMEDIATE=OK".
                        EXEC SQL
                            SELECT COUNT(*) INTO :WS-COUNT FROM SQLB_TEST
                        END-EXEC.
                        DISPLAY "COUNT=" WS-COUNT.
                        STOP RUN.
                    """, StandardCharsets.UTF_8);

            CompilationResult result = new JcobolCompiler().compile(
                    source, tempDirectory.resolve("out-sqlb"));

            assertThat(run(result)).isEqualTo(
                    "FETCH1=001:ONE       \n"
                            + "FETCH2=002:TWO       \n"
                            + "FETCH3=EOF\n"
                            + "C2=ONE       \n"
                            + "PREPARE=OK\n"
                            + "EXECUTE=OK\n"
                            + "IMMEDIATE=OK\n"
                            + "COUNT=002\n");
        } finally {
            SqlRuntime.reset();
        }
    }

    @Test
    void executesDynamicSqlSelectIntoAndCursor() throws Exception {
        String database = "sqldyn_" + System.nanoTime();
        try {
            SqlRuntime.configure(
                    "jdbc:h2:mem:" + database + ";DB_CLOSE_DELAY=-1",
                    "sa", "", "org.h2.Driver", true);
            Path source = tempDirectory.resolve("SQLDYN.cob");
            Files.writeString(source, """
                    IDENTIFICATION DIVISION.
                    PROGRAM-ID. SQLDYN.
                    DATA DIVISION.
                    WORKING-STORAGE SECTION.
                    01 WS-ID PIC 9(3) VALUE 0.
                    01 WS-NAME PIC X(20) VALUE SPACES.
                    01 WS-SQL PIC X(100) VALUE SPACES.
                    EXEC SQL
                        DECLARE C3 CURSOR FOR S3
                    END-EXEC.
                    EXEC SQL
                        DECLARE C4 CURSOR FOR S4
                    END-EXEC.
                    PROCEDURE DIVISION.
                    MAIN.
                        EXEC SQL
                            CREATE TABLE SQLDYN_TEST (
                                ID INT PRIMARY KEY,
                                NAME VARCHAR(20)
                            )
                        END-EXEC.
                        EXEC SQL
                            INSERT INTO SQLDYN_TEST (ID, NAME)
                            VALUES (1, 'ONE')
                        END-EXEC.
                        EXEC SQL
                            INSERT INTO SQLDYN_TEST (ID, NAME)
                            VALUES (2, 'TWO')
                        END-EXEC.
                        MOVE "SELECT NAME FROM SQLDYN_TEST WHERE ID = ?"
                            TO WS-SQL.
                        EXEC SQL PREPARE S1 FROM :WS-SQL END-EXEC.
                        MOVE 2 TO WS-ID.
                        EXEC SQL EXECUTE S1 INTO :WS-NAME USING :WS-ID END-EXEC.
                        DISPLAY "EXEC-INTO=" WS-NAME.
                        MOVE "SELECT ID, NAME FROM SQLDYN_TEST ORDER BY ID"
                            TO WS-SQL.
                        EXEC SQL PREPARE S3 FROM :WS-SQL END-EXEC.
                        EXEC SQL OPEN C3 END-EXEC.
                        EXEC SQL FETCH C3 INTO :WS-ID, :WS-NAME END-EXEC.
                        DISPLAY "DYN1=" WS-ID ":" WS-NAME.
                        EXEC SQL FETCH C3 INTO :WS-ID, :WS-NAME END-EXEC.
                        DISPLAY "DYN2=" WS-ID ":" WS-NAME.
                        EXEC SQL CLOSE C3 END-EXEC.
                        MOVE "SELECT NAME FROM SQLDYN_TEST WHERE ID = ?"
                            TO WS-SQL.
                        EXEC SQL PREPARE S4 FROM :WS-SQL END-EXEC.
                        MOVE 1 TO WS-ID.
                        EXEC SQL OPEN C4 USING :WS-ID END-EXEC.
                        EXEC SQL FETCH C4 INTO :WS-NAME END-EXEC.
                        DISPLAY "DYN3=" WS-NAME.
                        EXEC SQL CLOSE C4 END-EXEC.
                        STOP RUN.
                    """, StandardCharsets.UTF_8);

            CompilationResult result = new JcobolCompiler().compile(
                    source, tempDirectory.resolve("out-sqldyn"));

            assertThat(run(result)).isEqualTo(
                    "EXEC-INTO=TWO                 \n"
                            + "DYN1=001:ONE                 \n"
                            + "DYN2=002:TWO                 \n"
                            + "DYN3=ONE                 \n");
        } finally {
            SqlRuntime.reset();
        }
    }

    @Test
    void executesSqlDeclareSectionsAndLiteralDynamicSql() throws Exception {
        String database = "sqle_" + System.nanoTime();
        try {
            SqlRuntime.configure(
                    "jdbc:h2:mem:" + database + ";DB_CLOSE_DELAY=-1",
                    "sa", "", "org.h2.Driver", true);
            Path source = tempDirectory.resolve("SQLE.cob");
            Files.writeString(source, """
                    IDENTIFICATION DIVISION.
                    PROGRAM-ID. SQLE.
                    DATA DIVISION.
                    WORKING-STORAGE SECTION.
                    EXEC SQL BEGIN DECLARE SECTION END-EXEC.
                    01 WS-VALUE PIC 9(3) VALUE 0.
                    01 WS-NAME PIC X(20) VALUE SPACES.
                    EXEC SQL END DECLARE SECTION END-EXEC.
                    PROCEDURE DIVISION.
                    MAIN.
                        EXEC SQL
                            SELECT 'END-EXEC' INTO :WS-NAME
                        END-EXEC.
                        DISPLAY "NAME=[" WS-NAME "]".
                        EXEC SQL
                            SELECT 44
                            -- END-EXEC is ignored in a comment
                            INTO :WS-VALUE
                        END-EXEC.
                        DISPLAY "VALUE=" WS-VALUE.
                        EXEC SQL PREPARE S1 FROM 'SELECT 43' END-EXEC.
                        EXEC SQL EXECUTE S1 INTO :WS-VALUE END-EXEC.
                        DISPLAY "PREP=" WS-VALUE.
                        EXEC SQL EXECUTE IMMEDIATE
                            'CREATE TABLE SQL_E_DEMO (ID INT)'
                        END-EXEC.
                        IF SQLCODE = 0
                            DISPLAY "IMMEDIATE=OK".
                        STOP RUN.
                    """, StandardCharsets.UTF_8);

            CompilationResult result = new JcobolCompiler().compile(
                    source, tempDirectory.resolve("out-sqle"));

            assertThat(run(result)).isEqualTo(
                    "NAME=[END-EXEC            ]\n"
                            + "VALUE=044\n"
                            + "PREP=043\n"
                            + "IMMEDIATE=OK\n");
        } finally {
            SqlRuntime.reset();
        }
    }

    @Test
    void updatesSqlWarnings() throws Exception {
        String database = "sqlwarn_" + System.nanoTime();
        try {
            SqlRuntime.configure(
                    "jdbc:h2:mem:" + database + ";DB_CLOSE_DELAY=-1",
                    "sa", "", "org.h2.Driver", true);
            Path source = tempDirectory.resolve("SQLWARN.cob");
            Files.writeString(source, """
                    IDENTIFICATION DIVISION.
                    PROGRAM-ID. SQLWARN.
                    DATA DIVISION.
                    WORKING-STORAGE SECTION.
                    01 WS-ID PIC 9(3) VALUE 0.
                    01 WS-SQL PIC X(80) VALUE SPACES.
                    01 WS-SHORT PIC X(3) VALUE SPACES.
                    EXEC SQL INCLUDE SQLCA END-EXEC.
                    PROCEDURE DIVISION.
                    MAIN.
                        EXEC SQL
                            CREATE TABLE SQLWARN_TEST (
                                ID INT PRIMARY KEY,
                                NAME VARCHAR(10)
                            )
                        END-EXEC.
                        EXEC SQL
                            INSERT INTO SQLWARN_TEST (ID, NAME)
                            VALUES (1, 'ONE')
                        END-EXEC.
                        EXEC SQL
                            UPDATE SQLWARN_TEST SET NAME = 'X'
                        END-EXEC.
                        DISPLAY "WARN4=[" SQLWARN4 "]" SQLWARN0.
                        IF SQLWARN4 = "W" AND SQLWARN0 = "W"
                            DISPLAY "WARN=OK"
                        END-IF.
                        EXEC SQL
                            SELECT ID, NAME INTO :WS-ID
                            FROM SQLWARN_TEST WHERE ID = 1
                        END-EXEC.
                        DISPLAY "WARN3=[" SQLWARN3 "]" SQLWARN0.
                        EXEC SQL
                            SELECT ID INTO :WS-ID
                            FROM SQLWARN_TEST WHERE ID = 1
                        END-EXEC.
                        DISPLAY "WARN3B=[" SQLWARN3 "]" SQLWARN0.
                        EXEC SQL
                            UPDATE SQLWARN_TEST SET NAME = 'Y'
                            WHERE ID = 1
                        END-EXEC.
                        DISPLAY "WARN4B=[" SQLWARN4 "]" SQLWARN0.
                        MOVE "UPDATE SQLWARN_TEST SET NAME = 'Z'"
                            TO WS-SQL.
                        EXEC SQL PREPARE S1 FROM :WS-SQL END-EXEC.
                        EXEC SQL EXECUTE S1 END-EXEC.
                        DISPLAY "WARN4D=[" SQLWARN4 "]" SQLWARN0.
                        MOVE "UPDATE SQLWARN_TEST SET NAME = 'Q' WHERE ID = 1"
                            TO WS-SQL.
                        EXEC SQL PREPARE S2 FROM :WS-SQL END-EXEC.
                        EXEC SQL EXECUTE S2 END-EXEC.
                        DISPLAY "WARN4E=[" SQLWARN4 "]" SQLWARN0.
                        EXEC SQL
                            SELECT 'ABCDEFGHIJ' INTO :WS-SHORT
                        END-EXEC.
                        DISPLAY "SHORT=[" WS-SHORT "]".
                        DISPLAY "WARN1=[" SQLWARN1 "]" SQLWARN0.
                        EXEC SQL SELECT 'ABC' INTO :WS-SHORT END-EXEC.
                        DISPLAY "WARN1B=[" SQLWARN1 "]" SQLWARN0.
                        STOP RUN.
                    """, StandardCharsets.UTF_8);

            CompilationResult result = new JcobolCompiler().compile(
                    source, tempDirectory.resolve("out-sqlwarn"));

            assertThat(run(result)).isEqualTo(
                    "WARN4=[W]W\n"
                            + "WARN=OK\n"
                            + "WARN3=[W]W\n"
                            + "WARN3B=[ ] \n"
                            + "WARN4B=[ ] \n"
                            + "WARN4D=[W]W\n"
                            + "WARN4E=[ ] \n"
                            + "SHORT=[ABC]\n"
                            + "WARN1=[W]W\n"
                            + "WARN1B=[ ] \n");
        } finally {
            SqlRuntime.reset();
        }
    }

    @Test
    void executesSqlSetAssignments() throws Exception {
        String database = "sqlset_" + System.nanoTime();
        try {
            SqlRuntime.configure(
                    "jdbc:h2:mem:" + database + ";DB_CLOSE_DELAY=-1",
                    "sa", "", "org.h2.Driver", true);
            Path source = tempDirectory.resolve("SQLSET.cob");
            Files.writeString(source, """
                    IDENTIFICATION DIVISION.
                    PROGRAM-ID. SQLSET.
                    DATA DIVISION.
                    WORKING-STORAGE SECTION.
                    01 WS-VALUE PIC 9(3) VALUE 0.
                    01 WS-BASE PIC 9(2) VALUE 40.
                    01 WS-DATE PIC X(10) VALUE SPACES.
                    01 WS-TEXT PIC X(20) VALUE SPACES.
                    01 WS-USER PIC X(10) VALUE SPACES.
                    PROCEDURE DIVISION.
                    MAIN.
                        EXEC SQL SET :WS-VALUE = 40 + 2 END-EXEC.
                        DISPLAY "SET=" WS-VALUE.
                        EXEC SQL SET :WS-VALUE = :WS-BASE + 1 END-EXEC.
                        DISPLAY "PARAM=" WS-VALUE.
                        EXEC SQL SET :WS-DATE = CURRENT DATE END-EXEC.
                        IF WS-DATE(5:1) = "-" AND WS-DATE(8:1) = "-"
                            DISPLAY "DATE=OK"
                        ELSE
                            DISPLAY "DATE=" WS-DATE
                        END-IF.
                        EXEC SQL SET :WS-TEXT = 'CURRENT DATE' END-EXEC.
                        DISPLAY "LITERAL=[" WS-TEXT "]".
                        EXEC SQL SET :WS-USER = USER END-EXEC.
                        IF WS-USER = SPACES
                            DISPLAY "USER=NG"
                        ELSE
                            DISPLAY "USER=OK"
                        END-IF.
                        STOP RUN.
                    """, StandardCharsets.UTF_8);

            CompilationResult result = new JcobolCompiler().compile(
                    source, tempDirectory.resolve("out-sqlset"));

            assertThat(run(result)).isEqualTo(
                    "SET=042\n"
                            + "PARAM=041\n"
                            + "DATE=OK\n"
                            + "LITERAL=[CURRENT DATE        ]\n"
                            + "USER=OK\n");
        } finally {
            SqlRuntime.reset();
        }
    }

    @Test
    void exposesSqlErrdGeneratedKeys() throws Exception {
        String database = "sqlerrd_" + System.nanoTime();
        try {
            SqlRuntime.configure(
                    "jdbc:h2:mem:" + database + ";DB_CLOSE_DELAY=-1",
                    "sa", "", "org.h2.Driver", true);
            Path source = tempDirectory.resolve("SQLERRD.cob");
            Files.writeString(source, """
                    IDENTIFICATION DIVISION.
                    PROGRAM-ID. SQLERRD.
                    DATA DIVISION.
                    WORKING-STORAGE SECTION.
                    01 WS-SQL PIC X(100) VALUE SPACES.
                    EXEC SQL INCLUDE SQLCA END-EXEC.
                    PROCEDURE DIVISION.
                    MAIN.
                        EXEC SQL
                            CREATE TABLE SQLERRD_TEST (
                                ID INT AUTO_INCREMENT PRIMARY KEY,
                                NAME VARCHAR(10)
                            )
                        END-EXEC.
                        EXEC SQL
                            INSERT INTO SQLERRD_TEST (NAME) VALUES ('ONE')
                        END-EXEC.
                        IF SQLERRD(1) = 1
                            DISPLAY "KEY1=1".
                        IF SQLERRD(3) = 1
                            DISPLAY "ROWS1=1".
                        EXEC SQL
                            INSERT INTO SQLERRD_TEST (NAME) VALUES ('TWO')
                        END-EXEC.
                        IF SQLERRD(1) = 2
                            DISPLAY "KEY2=2".
                        EXEC SQL
                            UPDATE SQLERRD_TEST SET NAME = 'THREE'
                            WHERE ID = 1
                        END-EXEC.
                        IF SQLERRD(1) = 0
                            DISPLAY "KEY3=0".
                        IF SQLERRD(3) = 1
                            DISPLAY "ROWS3=1".
                        MOVE "INSERT INTO SQLERRD_TEST (NAME) VALUES ('FOUR')"
                            TO WS-SQL.
                        EXEC SQL EXECUTE IMMEDIATE :WS-SQL END-EXEC.
                        IF SQLERRD(1) = 3
                            DISPLAY "DYNKEY=3".
                        STOP RUN.
                    """, StandardCharsets.UTF_8);

            CompilationResult result = new JcobolCompiler().compile(
                    source, tempDirectory.resolve("out-sqlerrd"));

            assertThat(run(result)).isEqualTo(
                    "KEY1=1\n"
                            + "ROWS1=1\n"
                            + "KEY2=2\n"
                            + "KEY3=0\n"
                            + "ROWS3=1\n"
                            + "DYNKEY=3\n");
        } finally {
            SqlRuntime.reset();
        }
    }

    @Test
    void mapsSqlCodesForDb2Dialect() throws Exception {
        String database = "sqldb2_" + System.nanoTime();
        try {
            SqlRuntime.configure(
                    "jdbc:h2:mem:" + database + ";DB_CLOSE_DELAY=-1",
                    "sa", "", "org.h2.Driver", true);
            SqlRuntime.configureDialect("db2");
            Path source = tempDirectory.resolve("SQLDB2.cob");
            Files.writeString(source, """
                    IDENTIFICATION DIVISION.
                    PROGRAM-ID. SQLDB2.
                    DATA DIVISION.
                    WORKING-STORAGE SECTION.
                    01 WS-ID PIC 9(3) VALUE 0.
                    EXEC SQL INCLUDE SQLCA END-EXEC.
                    PROCEDURE DIVISION.
                    MAIN.
                        EXEC SQL
                            CREATE TABLE SQLF_DB2 (ID INT PRIMARY KEY)
                        END-EXEC.
                        EXEC SQL
                            INSERT INTO SQLF_DB2 (ID) VALUES (1)
                        END-EXEC.
                        EXEC SQL
                            INSERT INTO SQLF_DB2 (ID) VALUES (1)
                        END-EXEC.
                        IF SQLCODE = -803
                            DISPLAY "DB2-803".
                        EXEC SQL
                            SELECT ID INTO :WS-ID FROM NO_SUCH_OBJECT
                        END-EXEC.
                        IF SQLCODE = -204
                            DISPLAY "DB2-204".
                        STOP RUN.
                    """, StandardCharsets.UTF_8);

            CompilationResult result = new JcobolCompiler().compile(
                    source, tempDirectory.resolve("out-sqldb2"));

            assertThat(run(result)).isEqualTo(
                    "DB2-803\n"
                            + "DB2-204\n");
        } finally {
            SqlRuntime.reset();
        }
    }

    @Test
    void mapsHostVariableConversionErrorsToSqlCode() throws Exception {
        String database = "sqlconv_" + System.nanoTime();
        try {
            SqlRuntime.configure(
                    "jdbc:h2:mem:" + database + ";DB_CLOSE_DELAY=-1",
                    "sa", "", "org.h2.Driver", true);
            SqlRuntime.configureDialect("db2");
            Path source = tempDirectory.resolve("SQLCONV.cob");
            Files.writeString(source, """
                    IDENTIFICATION DIVISION.
                    PROGRAM-ID. SQLCONV.
                    DATA DIVISION.
                    WORKING-STORAGE SECTION.
                    01 WS-NAME PIC X(8) VALUE SPACES.
                    EXEC SQL INCLUDE SQLCA END-EXEC.
                    PROCEDURE DIVISION.
                    MAIN.
                        EXEC SQL
                            CREATE TABLE SQLF_CONV (ID INT, NAME VARCHAR(8))
                        END-EXEC.
                        EXEC SQL
                            INSERT INTO SQLF_CONV VALUES (1, U&'\\+01F600')
                        END-EXEC.
                        EXEC SQL
                            INSERT INTO SQLF_CONV VALUES (2, 'あ')
                        END-EXEC.
                        EXEC SQL WHENEVER SQLERROR GO TO BAD-ROW END-EXEC.
                        EXEC SQL
                            SELECT NAME INTO :WS-NAME FROM SQLF_CONV WHERE ID = 1
                        END-EXEC.
                        DISPLAY "NOT-REACHED".
                        STOP RUN.
                    BAD-ROW.
                        DISPLAY "CODE=" SQLCODE " STATE=" SQLSTATE.
                        EXEC SQL WHENEVER SQLERROR CONTINUE END-EXEC.
                        EXEC SQL
                            SELECT NAME INTO :WS-NAME FROM SQLF_CONV WHERE ID = 2
                        END-EXEC.
                        DISPLAY "OK=" SQLCODE " NAME=" WS-NAME.
                        STOP RUN.
                    """, StandardCharsets.UTF_8);

            CompilationResult result = new JcobolCompiler().compile(
                    source, tempDirectory.resolve("out-sqlconv"),
                    EncodingContext.legacyCp932());

            assertThat(run(result)).isEqualTo(
                    "CODE=-000000330 STATE=22021\n"
                            + "OK=000000000 NAME=あ      \n");
        } finally {
            SqlRuntime.reset();
        }
    }

    @Test
    void mapsSqlCodesForOracleDialect() throws Exception {
        String database = "sqloracle_" + System.nanoTime();
        try {
            SqlRuntime.configure(
                    "jdbc:h2:mem:" + database + ";DB_CLOSE_DELAY=-1",
                    "sa", "", "org.h2.Driver", true);
            SqlRuntime.configureDialect("oracle");
            Path source = tempDirectory.resolve("SQLORACLE.cob");
            Files.writeString(source, """
                    IDENTIFICATION DIVISION.
                    PROGRAM-ID. SQLORACLE.
                    DATA DIVISION.
                    WORKING-STORAGE SECTION.
                    01 WS-ID PIC 9(3) VALUE 0.
                    EXEC SQL INCLUDE SQLCA END-EXEC.
                    PROCEDURE DIVISION.
                    MAIN.
                        EXEC SQL
                            CREATE TABLE SQLF_ORA (ID INT PRIMARY KEY)
                        END-EXEC.
                        EXEC SQL
                            INSERT INTO SQLF_ORA (ID) VALUES (1)
                        END-EXEC.
                        EXEC SQL
                            INSERT INTO SQLF_ORA (ID) VALUES (1)
                        END-EXEC.
                        IF SQLCODE = -1
                            DISPLAY "ORA-1".
                        EXEC SQL
                            SELECT ID INTO :WS-ID FROM NO_SUCH_OBJECT
                        END-EXEC.
                        IF SQLCODE = -942
                            DISPLAY "ORA-942".
                        STOP RUN.
                    """, StandardCharsets.UTF_8);

            CompilationResult result = new JcobolCompiler().compile(
                    source, tempDirectory.resolve("out-sqloracle"));

            assertThat(run(result)).isEqualTo(
                    "ORA-1\n"
                            + "ORA-942\n");
        } finally {
            SqlRuntime.reset();
        }
    }

    @Test
    void executesCicsJsonHandler() throws Exception {
        Path source = tempDirectory.resolve("CICSHELLO.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. CICSHELLO.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-NAME PIC X(20) VALUE SPACES.
                01 WS-MESSAGE PIC X(40) VALUE SPACES.
                01 WS-CODE PIC 9(3) VALUE 0.
                01 WS-RESP PIC S9(4) COMP VALUE 0.
                01 WS-USER PIC X(8) VALUE SPACES.
                PROCEDURE DIVISION.
                MAIN.
                    EXEC CICS
                        GET CONTAINER('name') INTO(WS-NAME)
                        RESP(WS-RESP)
                    END-EXEC.
                    IF WS-RESP = 0
                        STRING "Hello, " DELIMITED BY SIZE
                               WS-NAME DELIMITED BY SPACE
                            INTO WS-MESSAGE
                        END-STRING
                    ELSE
                        MOVE "Hello, guest" TO WS-MESSAGE
                    END-IF.
                    EXEC CICS
                        ASSIGN USERID(WS-USER)
                    END-EXEC.
                    EXEC CICS
                        PUT CONTAINER('message') FROM(WS-MESSAGE)
                    END-EXEC.
                    EXEC CICS
                        PUT CONTAINER('user') FROM(WS-USER)
                    END-EXEC.
                    EXEC CICS
                        PUT CONTAINER('code') FROM(WS-CODE)
                    END-EXEC.
                    EXEC CICS RETURN END-EXEC.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-cicshello"));

        CicsApplication application = CicsApplication.builder()
                .program(result.programId(),
                        () -> CobolRuntime.load(
                                result.classesDir(), result.programId()))
                .defaultTransaction(result.programId())
                .build();
        CicsRequest request = CicsRequest.builder()
                .sessionId("session-1")
                .header("Content-Type", "application/json")
                .body("{\"name\":\"Alice\"}")
                .principal("ALICE")
                .build();

        CicsResponse response = application.handle(request);

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.header("Content-Type"))
                .isEqualTo("application/json; charset=UTF-8");
        assertThat(response.bodyText()).contains("\"message\":\"Hello, Alice\"");
        assertThat(response.bodyText()).contains("\"user\":\"ALICE\"");
        assertThat(response.bodyText()).contains("\"code\":0");
        assertThat(response.header("X-CICS-Taskid")).isNotBlank();
        assertThat(response.header("X-CICS-Duration-Ms")).isNotBlank();
        assertThat(application.metrics().requests()).isEqualTo(1);
        assertThat(application.metrics().succeeded()).isEqualTo(1);
        assertThat(application.metrics().abended()).isZero();
        assertThat(application.metrics().failed()).isZero();
    }

    @Test
    void mapsCicsContainerConversionErrorsToCodepageerr() throws Exception {
        Path source = tempDirectory.resolve("CICSCP.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. CICSCP.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-NAME PIC X(20) VALUE SPACES.
                01 WS-RESULT PIC X(20) VALUE SPACES.
                01 WS-RESP PIC S9(8) COMP VALUE 0.
                PROCEDURE DIVISION.
                MAIN.
                    EXEC CICS
                        GET CONTAINER('name') INTO(WS-NAME)
                        RESP(WS-RESP)
                    END-EXEC.
                    IF WS-RESP = DFHRESP(CODEPAGEERR)
                        MOVE "CODEPAGEERR" TO WS-RESULT
                    ELSE
                        MOVE "OTHER" TO WS-RESULT
                    END-IF.
                    EXEC CICS
                        PUT CONTAINER('result') FROM(WS-RESULT)
                    END-EXEC.
                    EXEC CICS RETURN END-EXEC.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-cicscp"),
                EncodingContext.legacyCp932());

        CicsApplication application = CicsApplication.builder()
                .program(result.programId(),
                        () -> CobolRuntime.load(
                                result.classesDir(), result.programId()))
                .defaultTransaction(result.programId())
                .build();
        CicsRequest request = CicsRequest.builder()
                .sessionId("session-cp")
                .header("Content-Type", "application/json")
                .body("{\"name\":\"\\ud83d\\ude00\"}")
                .build();

        CicsResponse response = application.handle(request);

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.bodyText()).contains("\"result\":\"CODEPAGEERR\"");
    }

    @Test
    void mapsNestedCicsJsonContainers() throws Exception {
        Path source = tempDirectory.resolve("CICSNEST.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. CICSNEST.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-ID PIC X(10) VALUE SPACES.
                01 WS-SKU PIC X(10) VALUE SPACES.
                01 WS-QTY PIC 9(3) VALUE 0.
                01 WS-TAG PIC X(10) VALUE "first".
                01 WS-TAG2 PIC X(10) VALUE "second".
                PROCEDURE DIVISION.
                MAIN.
                    EXEC CICS
                        GET CONTAINER('customer.id') INTO(WS-ID)
                    END-EXEC.
                    EXEC CICS
                        GET CONTAINER('items[1].sku') INTO(WS-SKU)
                    END-EXEC.
                    EXEC CICS
                        GET CONTAINER('items.0.qty') INTO(WS-QTY)
                    END-EXEC.
                    EXEC CICS
                        PUT CONTAINER('result.id') FROM(WS-ID)
                    END-EXEC.
                    EXEC CICS
                        PUT CONTAINER('result.sku') FROM(WS-SKU)
                    END-EXEC.
                    EXEC CICS
                        PUT CONTAINER('result.qty') FROM(WS-QTY)
                    END-EXEC.
                    EXEC CICS
                        PUT CONTAINER('tags.0') FROM(WS-TAG)
                    END-EXEC.
                    EXEC CICS
                        PUT CONTAINER('tags.1') FROM(WS-TAG2)
                    END-EXEC.
                    EXEC CICS RETURN END-EXEC.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-cicsnest"));

        CicsApplication application = CicsApplication.builder()
                .program(result.programId(), () -> CobolRuntime.load(
                        result.classesDir(), result.programId()))
                .defaultTransaction(result.programId())
                .build();
        CicsRequest request = CicsRequest.builder()
                .sessionId("session-nest-json")
                .header("Content-Type", "application/json")
                .body("""
                        {
                          "customer": {"id": "C001", "name": "Alice"},
                          "items": [{"sku": "A1", "qty": 2},
                                    {"sku": "B2", "qty": 3}]
                        }
                        """)
                .build();

        CicsResponse response = application.handle(request);

        assertThat(response.bodyText()).isEqualTo(
                "{\"result\":{\"id\":\"C001\",\"sku\":\"B2\",\"qty\":2},"
                        + "\"tags\":[\"first\",\"second\"]}");
    }

    @Test
    void executesCicsPseudoConversation() throws Exception {
        Path first = tempDirectory.resolve("CICSS1.cob");
        Files.writeString(first, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. CICSS1.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-COMM PIC X(20) VALUE "FROM-ONE".
                PROCEDURE DIVISION.
                MAIN.
                    EXEC CICS
                        RETURN TRANSID('S2') COMMAREA(WS-COMM)
                    END-EXEC.
                """, StandardCharsets.UTF_8);
        Path second = tempDirectory.resolve("CICSS2.cob");
        Files.writeString(second, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. CICSS2.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-COMM PIC X(20) VALUE SPACES.
                PROCEDURE DIVISION.
                MAIN.
                    EXEC CICS
                        GET CONTAINER('COMMAREA') INTO(WS-COMM)
                    END-EXEC.
                    EXEC CICS
                        PUT CONTAINER('seen') FROM(WS-COMM)
                    END-EXEC.
                    EXEC CICS RETURN END-EXEC.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                first, tempDirectory.resolve("out-cicss"));
        new JcobolCompiler().compile(
                second, tempDirectory.resolve("out-cicss"));

        CicsApplication application = CicsApplication.builder()
                .program("S1", () -> CobolRuntime.load(
                        result.classesDir(), "CICSS1"))
                .program("S2", () -> CobolRuntime.load(
                        result.classesDir(), "CICSS2"))
                .defaultTransaction("S1")
                .build();

        CicsResponse firstResponse = application.handle(
                CicsRequest.builder().sessionId("session-s").build());
        assertThat(firstResponse.header("X-CICS-Transid")).isEqualTo("S2");

        CicsResponse secondResponse = application.handle(
                CicsRequest.builder().sessionId("session-s").build());
        assertThat(secondResponse.bodyText())
                .isEqualTo("{\"seen\":\"FROM-ONE\"}");
    }

    @Test
    void executesCicsLinkWithCommarea() throws Exception {
        Path main = tempDirectory.resolve("CICSLINK.cob");
        Files.writeString(main, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. CICSLINK.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-COMM PIC X(20) VALUE "FROM-CALLER".
                01 WS-RESP PIC S9(4) COMP VALUE 0.
                PROCEDURE DIVISION.
                MAIN.
                    EXEC CICS
                        LINK PROGRAM('SUBLINK') COMMAREA(WS-COMM)
                        RESP(WS-RESP)
                    END-EXEC.
                    EXEC CICS
                        PUT CONTAINER('message') FROM(WS-COMM)
                    END-EXEC.
                    EXEC CICS
                        PUT CONTAINER('resp') FROM(WS-RESP)
                    END-EXEC.
                    EXEC CICS RETURN END-EXEC.
                """, StandardCharsets.UTF_8);
        Path sub = tempDirectory.resolve("SUBLINK.cob");
        Files.writeString(sub, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. SUBLINK.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-IN PIC X(20) VALUE SPACES.
                01 WS-OUT PIC X(20) VALUE SPACES.
                PROCEDURE DIVISION.
                MAIN.
                    EXEC CICS
                        GET CONTAINER('COMMAREA') INTO(WS-IN)
                    END-EXEC.
                    STRING "SUB-" DELIMITED BY SIZE
                           WS-IN DELIMITED BY SPACE
                        INTO WS-OUT
                    END-STRING.
                    EXEC CICS
                        RETURN COMMAREA(WS-OUT)
                    END-EXEC.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                main, tempDirectory.resolve("out-cicslink"));
        new JcobolCompiler().compile(
                sub, tempDirectory.resolve("out-cicslink"));

        CicsApplication application = CicsApplication.builder()
                .program("CICSLINK", () -> CobolRuntime.load(
                        result.classesDir(), "CICSLINK"))
                .program("SUBLINK", () -> CobolRuntime.load(
                        result.classesDir(), "SUBLINK"))
                .defaultTransaction("CICSLINK")
                .build();
        CicsResponse response = application.handle(
                CicsRequest.builder().sessionId("session-link").build());

        assertThat(response.bodyText())
                .contains("\"message\":\"SUB-FROM-CALLER\"")
                .contains("\"resp\":0");
    }

    @Test
    void executesCicsLinkWithContainerCommarea() throws Exception {
        Path main = tempDirectory.resolve("CICSPUTLINK.cob");
        Files.writeString(main, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. CICSPUTLINK.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-COMM PIC X(20) VALUE "FROM-CALLER".
                PROCEDURE DIVISION.
                MAIN.
                    EXEC CICS
                        LINK PROGRAM('SUBPUT') COMMAREA(WS-COMM)
                    END-EXEC.
                    EXEC CICS
                        PUT CONTAINER('message') FROM(WS-COMM)
                    END-EXEC.
                    EXEC CICS RETURN END-EXEC.
                """, StandardCharsets.UTF_8);
        Path sub = tempDirectory.resolve("SUBPUT.cob");
        Files.writeString(sub, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. SUBPUT.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-IN PIC X(20) VALUE SPACES.
                01 WS-OUT PIC X(20) VALUE SPACES.
                PROCEDURE DIVISION.
                MAIN.
                    EXEC CICS
                        GET CONTAINER('COMMAREA') INTO(WS-IN)
                    END-EXEC.
                    STRING "PUT-" DELIMITED BY SIZE
                           WS-IN DELIMITED BY SPACE
                        INTO WS-OUT
                    END-STRING.
                    EXEC CICS
                        PUT CONTAINER('COMMAREA') FROM(WS-OUT)
                    END-EXEC.
                    EXEC CICS RETURN END-EXEC.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                main, tempDirectory.resolve("out-cicsput"));
        new JcobolCompiler().compile(
                sub, tempDirectory.resolve("out-cicsput"));

        CicsApplication application = CicsApplication.builder()
                .program("CICSPUTLINK", () -> CobolRuntime.load(
                        result.classesDir(), "CICSPUTLINK"))
                .program("SUBPUT", () -> CobolRuntime.load(
                        result.classesDir(), "SUBPUT"))
                .defaultTransaction("CICSPUTLINK")
                .build();
        CicsResponse response = application.handle(
                CicsRequest.builder().sessionId("session-put").build());

        assertThat(response.bodyText())
                .isEqualTo("{\"message\":\"PUT-FROM-CALLER\"}");
    }

    @Test
    void executesCicsXctlWithoutReturning() throws Exception {
        Path main = tempDirectory.resolve("CICSXCTL.cob");
        Files.writeString(main, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. CICSXCTL.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-COMM PIC X(20) VALUE "XCTL-DATA".
                PROCEDURE DIVISION.
                MAIN.
                    EXEC CICS
                        XCTL PROGRAM('SUBXCTL') COMMAREA(WS-COMM)
                    END-EXEC.
                    EXEC CICS
                        PUT CONTAINER('notReached') FROM(WS-COMM)
                    END-EXEC.
                """, StandardCharsets.UTF_8);
        Path sub = tempDirectory.resolve("SUBXCTL.cob");
        Files.writeString(sub, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. SUBXCTL.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-IN PIC X(20) VALUE SPACES.
                PROCEDURE DIVISION.
                MAIN.
                    EXEC CICS
                        GET CONTAINER('COMMAREA') INTO(WS-IN)
                    END-EXEC.
                    EXEC CICS
                        PUT CONTAINER('message') FROM(WS-IN)
                    END-EXEC.
                    EXEC CICS RETURN END-EXEC.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                main, tempDirectory.resolve("out-cicsxctl"));
        new JcobolCompiler().compile(
                sub, tempDirectory.resolve("out-cicsxctl"));

        CicsApplication application = CicsApplication.builder()
                .program("CICSXCTL", () -> CobolRuntime.load(
                        result.classesDir(), "CICSXCTL"))
                .program("SUBXCTL", () -> CobolRuntime.load(
                        result.classesDir(), "SUBXCTL"))
                .defaultTransaction("CICSXCTL")
                .build();
        CicsResponse response = application.handle(
                CicsRequest.builder().sessionId("session-xctl").build());

        assertThat(response.bodyText()).isEqualTo(
                "{\"message\":\"XCTL-DATA\"}");
    }

    @Test
    void executesCicsXctlFromLinkWithoutReturning() throws Exception {
        Path main = tempDirectory.resolve("NESTMAIN.cob");
        Files.writeString(main, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. NESTMAIN.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-COMM PIC X(20) VALUE "NESTED".
                PROCEDURE DIVISION.
                MAIN.
                    EXEC CICS
                        LINK PROGRAM('NESTLINK') COMMAREA(WS-COMM)
                    END-EXEC.
                    EXEC CICS
                        PUT CONTAINER('notReached') FROM(WS-COMM)
                    END-EXEC.
                    EXEC CICS RETURN END-EXEC.
                """, StandardCharsets.UTF_8);
        Path link = tempDirectory.resolve("NESTLINK.cob");
        Files.writeString(link, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. NESTLINK.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-COMM PIC X(20) VALUE SPACES.
                PROCEDURE DIVISION.
                MAIN.
                    EXEC CICS
                        GET CONTAINER('COMMAREA') INTO(WS-COMM)
                    END-EXEC.
                    EXEC CICS
                        XCTL PROGRAM('NESTXCTL') COMMAREA(WS-COMM)
                    END-EXEC.
                """, StandardCharsets.UTF_8);
        Path xctl = tempDirectory.resolve("NESTXCTL.cob");
        Files.writeString(xctl, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. NESTXCTL.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-IN PIC X(20) VALUE SPACES.
                PROCEDURE DIVISION.
                MAIN.
                    EXEC CICS
                        GET CONTAINER('COMMAREA') INTO(WS-IN)
                    END-EXEC.
                    EXEC CICS
                        PUT CONTAINER('message') FROM(WS-IN)
                    END-EXEC.
                    EXEC CICS RETURN END-EXEC.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                main, tempDirectory.resolve("out-nest"));
        new JcobolCompiler().compile(
                link, tempDirectory.resolve("out-nest"));
        new JcobolCompiler().compile(
                xctl, tempDirectory.resolve("out-nest"));

        CicsApplication application = CicsApplication.builder()
                .program("NESTMAIN", () -> CobolRuntime.load(
                        result.classesDir(), "NESTMAIN"))
                .program("NESTLINK", () -> CobolRuntime.load(
                        result.classesDir(), "NESTLINK"))
                .program("NESTXCTL", () -> CobolRuntime.load(
                        result.classesDir(), "NESTXCTL"))
                .defaultTransaction("NESTMAIN")
                .build();
        CicsResponse response = application.handle(
                CicsRequest.builder().sessionId("session-nest").build());

        assertThat(response.bodyText()).isEqualTo(
                "{\"message\":\"NESTED\"}");
    }

    @Test
    void reportsCicsPgmiderr() throws Exception {
        Path source = tempDirectory.resolve("CICSPGM.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. CICSPGM.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-RESP PIC S9(4) COMP VALUE 0.
                01 WS-MESSAGE PIC X(20) VALUE SPACES.
                PROCEDURE DIVISION.
                MAIN.
                    EXEC CICS
                        LINK PROGRAM('MISSING') RESP(WS-RESP)
                    END-EXEC.
                    IF WS-RESP = DFHRESP(PGMIDERR)
                        MOVE "PGMIDERR-OK" TO WS-MESSAGE
                    ELSE
                        MOVE "PGMIDERR-NG" TO WS-MESSAGE
                    END-IF.
                    EXEC CICS
                        PUT CONTAINER('message') FROM(WS-MESSAGE)
                    END-EXEC.
                    EXEC CICS RETURN END-EXEC.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-cicspgm"));

        CicsApplication application = CicsApplication.builder()
                .program(result.programId(), () -> CobolRuntime.load(
                        result.classesDir(), result.programId()))
                .defaultTransaction(result.programId())
                .build();
        CicsResponse response = application.handle(
                CicsRequest.builder().sessionId("session-pgm").build());

        assertThat(response.bodyText())
                .isEqualTo("{\"message\":\"PGMIDERR-OK\"}");
    }

    @Test
    void executesCicsTsQueues() throws Exception {
        Path source = tempDirectory.resolve("CICSTS.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. CICSTS.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-ITEM PIC X(20) VALUE "FIRST".
                01 WS-ITEM2 PIC X(20) VALUE "SECOND".
                01 WS-REPLACE PIC X(20) VALUE "REPLACED".
                01 WS-READ PIC X(20) VALUE SPACES.
                01 WS-SHORT PIC X(5) VALUE SPACES.
                01 WS-COUNT PIC 9(3) VALUE 0.
                01 WS-INDEX PIC 9(2) VALUE 2.
                01 WS-RESP PIC S9(4) COMP VALUE 0.
                PROCEDURE DIVISION.
                MAIN.
                    EXEC CICS
                        WRITEQ TS QUEUE('Q1') FROM(WS-ITEM)
                    END-EXEC.
                    EXEC CICS
                        WRITEQ TS QUEUE('Q1') FROM(WS-ITEM2)
                    END-EXEC.
                    EXEC CICS
                        READQ TS QUEUE('Q1') INTO(WS-READ)
                        ITEM(WS-INDEX) NUMITEMS(WS-COUNT)
                    END-EXEC.
                    EXEC CICS
                        PUT CONTAINER('second') FROM(WS-READ)
                    END-EXEC.
                    EXEC CICS
                        PUT CONTAINER('count') FROM(WS-COUNT)
                    END-EXEC.
                    EXEC CICS
                        READQ TS QUEUE('Q1') INTO(WS-READ) NEXT
                    END-EXEC.
                    EXEC CICS
                        PUT CONTAINER('next1') FROM(WS-READ)
                    END-EXEC.
                    EXEC CICS
                        READQ TS QUEUE('Q1') INTO(WS-READ) NEXT
                    END-EXEC.
                    EXEC CICS
                        PUT CONTAINER('next2') FROM(WS-READ)
                    END-EXEC.
                    EXEC CICS
                        WRITEQ TS QUEUE('Q1') FROM(WS-REPLACE)
                        ITEM(1) REWRITE
                    END-EXEC.
                    EXEC CICS
                        READQ TS QUEUE('Q1') INTO(WS-READ) ITEM(1)
                    END-EXEC.
                    EXEC CICS
                        PUT CONTAINER('rewritten') FROM(WS-READ)
                    END-EXEC.
                    EXEC CICS
                        READQ TS QUEUE('Q1') INTO(WS-SHORT)
                        ITEM(1) RESP(WS-RESP)
                    END-EXEC.
                    IF WS-RESP = DFHRESP(LENGERR)
                        MOVE "LENGERR-OK" TO WS-READ
                    ELSE
                        MOVE "LENGERR-NG" TO WS-READ
                    END-IF.
                    EXEC CICS
                        PUT CONTAINER('lengerr') FROM(WS-READ)
                    END-EXEC.
                    EXEC CICS
                        READQ TS QUEUE('Q1') INTO(WS-READ)
                        ITEM(3) RESP(WS-RESP)
                    END-EXEC.
                    IF WS-RESP = DFHRESP(ITEMERR)
                        MOVE "ITEMERR-OK" TO WS-READ
                    ELSE
                        MOVE "ITEMERR-NG" TO WS-READ
                    END-IF.
                    EXEC CICS
                        PUT CONTAINER('itemerr') FROM(WS-READ)
                    END-EXEC.
                    EXEC CICS
                        DELETEQ TS QUEUE('Q1')
                    END-EXEC.
                    EXEC CICS
                        READQ TS QUEUE('Q1') INTO(WS-READ)
                        RESP(WS-RESP)
                    END-EXEC.
                    IF WS-RESP = DFHRESP(QIDERR)
                        MOVE "QIDERR-OK" TO WS-READ
                    ELSE
                        MOVE "QIDERR-NG" TO WS-READ
                    END-IF.
                    EXEC CICS
                        PUT CONTAINER('qiderr') FROM(WS-READ)
                    END-EXEC.
                    EXEC CICS RETURN END-EXEC.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-cicsts"));

        CicsApplication application = CicsApplication.builder()
                .program(result.programId(), () -> CobolRuntime.load(
                        result.classesDir(), result.programId()))
                .defaultTransaction(result.programId())
                .build();
        CicsResponse response = application.handle(
                CicsRequest.builder().sessionId("session-ts").build());

        assertThat(response.bodyText())
                .contains("\"second\":\"SECOND\"")
                .contains("\"count\":2")
                .contains("\"next1\":\"FIRST\"")
                .contains("\"next2\":\"SECOND\"")
                .contains("\"rewritten\":\"REPLACED\"")
                .contains("\"lengerr\":\"LENGERR-OK\"")
                .contains("\"itemerr\":\"ITEMERR-OK\"")
                .contains("\"qiderr\":\"QIDERR-OK\"");
    }

    @Test
    void keepsCicsTsQueuesInSession() throws Exception {
        Path writer = tempDirectory.resolve("TSWRITE.cob");
        Files.writeString(writer, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. TSWRITE.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-ITEM PIC X(20) VALUE "PERSIST".
                PROCEDURE DIVISION.
                MAIN.
                    EXEC CICS
                        WRITEQ TS QUEUE('Q2') FROM(WS-ITEM)
                    END-EXEC.
                    EXEC CICS
                        RETURN TRANSID('TSREAD')
                    END-EXEC.
                """, StandardCharsets.UTF_8);
        Path reader = tempDirectory.resolve("TSREAD.cob");
        Files.writeString(reader, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. TSREAD.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-READ PIC X(20) VALUE SPACES.
                PROCEDURE DIVISION.
                MAIN.
                    EXEC CICS
                        READQ TS QUEUE('Q2') INTO(WS-READ) ITEM(1)
                    END-EXEC.
                    EXEC CICS
                        PUT CONTAINER('value') FROM(WS-READ)
                    END-EXEC.
                    EXEC CICS RETURN END-EXEC.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                writer, tempDirectory.resolve("out-cicsts2"));
        new JcobolCompiler().compile(
                reader, tempDirectory.resolve("out-cicsts2"));

        CicsApplication application = CicsApplication.builder()
                .program("TSWRITE", () -> CobolRuntime.load(
                        result.classesDir(), "TSWRITE"))
                .program("TSREAD", () -> CobolRuntime.load(
                        result.classesDir(), "TSREAD"))
                .defaultTransaction("TSWRITE")
                .build();
        CicsResponse first = application.handle(
                CicsRequest.builder().sessionId("session-ts2").build());
        assertThat(first.header("X-CICS-Transid")).isEqualTo("TSREAD");

        CicsResponse second = application.handle(
                CicsRequest.builder().sessionId("session-ts2").build());
        assertThat(second.bodyText()).isEqualTo("{\"value\":\"PERSIST\"}");
    }

    @Test
    void executesCicsHandleAbend() throws Exception {
        Path main = tempDirectory.resolve("ABMAIN.cob");
        Files.writeString(main, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. ABMAIN.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-CODE PIC X(4) VALUE SPACES.
                PROCEDURE DIVISION.
                MAIN.
                    EXEC CICS
                        HANDLE ABEND PROGRAM('ABHAND')
                    END-EXEC.
                    EXEC CICS
                        ABEND ABCODE('TEST')
                    END-EXEC.
                    EXEC CICS
                        PUT CONTAINER('notReached') FROM(WS-CODE)
                    END-EXEC.
                    EXEC CICS RETURN END-EXEC.
                """, StandardCharsets.UTF_8);
        Path handler = tempDirectory.resolve("ABHAND.cob");
        Files.writeString(handler, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. ABHAND.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-CODE PIC X(4) VALUE SPACES.
                PROCEDURE DIVISION.
                MAIN.
                    EXEC CICS
                        ASSIGN ABCODE(WS-CODE)
                    END-EXEC.
                    EXEC CICS
                        PUT CONTAINER('handled') FROM(WS-CODE)
                    END-EXEC.
                    EXEC CICS RETURN END-EXEC.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                main, tempDirectory.resolve("out-abend"));
        new JcobolCompiler().compile(
                handler, tempDirectory.resolve("out-abend"));

        CicsApplication application = CicsApplication.builder()
                .program("ABMAIN", () -> CobolRuntime.load(
                        result.classesDir(), "ABMAIN"))
                .program("ABHAND", () -> CobolRuntime.load(
                        result.classesDir(), "ABHAND"))
                .defaultTransaction("ABMAIN")
                .build();
        CicsResponse response = application.handle(
                CicsRequest.builder().sessionId("session-abend").build());

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.bodyText()).isEqualTo("{\"handled\":\"TEST\"}");
    }

    @Test
    void rollsBackSqlOnUnhandledCicsAbend() throws Exception {
        String database = "cicsabend_" + System.nanoTime();
        String url = "jdbc:h2:mem:" + database + ";DB_CLOSE_DELAY=-1";
        try {
            SqlRuntime.configure(url, "sa", "", "org.h2.Driver", false);
            Path source = tempDirectory.resolve("CICSABSQL.cob");
            Files.writeString(source, """
                    IDENTIFICATION DIVISION.
                    PROGRAM-ID. CICSABSQL.
                    DATA DIVISION.
                    WORKING-STORAGE SECTION.
                    01 WS-ID PIC 9(3) VALUE 1.
                    PROCEDURE DIVISION.
                    MAIN.
                        EXEC SQL
                            CREATE TABLE CICS_AB (ID INT PRIMARY KEY)
                        END-EXEC.
                        EXEC SQL COMMIT END-EXEC.
                        EXEC SQL
                            INSERT INTO CICS_AB (ID) VALUES (:WS-ID)
                        END-EXEC.
                        EXEC CICS ABEND ABCODE('ROLL') END-EXEC.
                    """, StandardCharsets.UTF_8);

            CompilationResult result = new JcobolCompiler().compile(
                    source, tempDirectory.resolve("out-cicsabsql"));

            CicsApplication application = CicsApplication.builder()
                    .program(result.programId(), () -> CobolRuntime.load(
                            result.classesDir(), result.programId()))
                    .defaultTransaction(result.programId())
                    .build();
            CicsResponse response = application.handle(
                    CicsRequest.builder().sessionId("session-absql").build());

            assertThat(response.status()).isEqualTo(500);
            assertThat(response.bodyText()).contains("\"error\":\"ROLL\"");
            assertThat(application.metrics().abended()).isEqualTo(1);

            SqlRuntime.Result check = SqlRuntime.query(
                    "SELECT COUNT(*) FROM CICS_AB", new Object[0]);
            assertThat(check.sqlCode()).isZero();
            assertThat(((Number) check.rows().get(0)[0]).intValue()).isZero();
        } finally {
            SqlRuntime.reset();
        }
    }

    @Test
    void commitsAndRollsBackCicsSyncpoint() throws Exception {
        String database = "cicssync_" + System.nanoTime();
        String url = "jdbc:h2:mem:" + database + ";DB_CLOSE_DELAY=-1";
        try {
            SqlRuntime.configure(url, "sa", "", "org.h2.Driver", false);
            Path source = tempDirectory.resolve("CICSSYNC.cob");
            Files.writeString(source, """
                    IDENTIFICATION DIVISION.
                    PROGRAM-ID. CICSSYNC.
                    DATA DIVISION.
                    WORKING-STORAGE SECTION.
                    01 WS-COUNT PIC 9(3) VALUE 0.
                    PROCEDURE DIVISION.
                    MAIN.
                        EXEC SQL
                            CREATE TABLE CICS_SYNC (ID INT PRIMARY KEY)
                        END-EXEC.
                        EXEC SQL COMMIT END-EXEC.
                        EXEC SQL
                            INSERT INTO CICS_SYNC (ID) VALUES (1)
                        END-EXEC.
                        EXEC CICS SYNCPOINT END-EXEC.
                        EXEC SQL
                            INSERT INTO CICS_SYNC (ID) VALUES (2)
                        END-EXEC.
                        EXEC CICS SYNCPOINT ROLLBACK END-EXEC.
                        EXEC SQL
                            SELECT COUNT(*) INTO :WS-COUNT FROM CICS_SYNC
                        END-EXEC.
                        EXEC CICS
                            PUT CONTAINER('count') FROM(WS-COUNT)
                        END-EXEC.
                        EXEC CICS RETURN END-EXEC.
                    """, StandardCharsets.UTF_8);

            CompilationResult result = new JcobolCompiler().compile(
                    source, tempDirectory.resolve("out-cicssync"));

            CicsApplication application = CicsApplication.builder()
                    .program(result.programId(), () -> CobolRuntime.load(
                            result.classesDir(), result.programId()))
                    .defaultTransaction(result.programId())
                    .build();
            CicsResponse response = application.handle(
                    CicsRequest.builder().sessionId("session-sync").build());

            assertThat(response.bodyText()).isEqualTo("{\"count\":1}");
        } finally {
            SqlRuntime.reset();
        }
    }

    @Test
    void commitsCicsSqlAtSuccessfulRequestEnd() throws Exception {
        String database = "cicscommit_" + System.nanoTime();
        String url = "jdbc:h2:mem:" + database + ";DB_CLOSE_DELAY=-1";
        try {
            SqlRuntime.configure(url, "sa", "", "org.h2.Driver", false);
            Path source = tempDirectory.resolve("CICSCOMMIT.cob");
            Files.writeString(source, """
                    IDENTIFICATION DIVISION.
                    PROGRAM-ID. CICSCOMMIT.
                    DATA DIVISION.
                    WORKING-STORAGE SECTION.
                    01 WS-ID PIC 9(3) VALUE 1.
                    PROCEDURE DIVISION.
                    MAIN.
                        EXEC SQL
                            CREATE TABLE CICS_COMMIT (ID INT PRIMARY KEY)
                        END-EXEC.
                        EXEC SQL COMMIT END-EXEC.
                        EXEC SQL
                            INSERT INTO CICS_COMMIT (ID) VALUES (:WS-ID)
                        END-EXEC.
                        EXEC CICS RETURN END-EXEC.
                    """, StandardCharsets.UTF_8);

            CompilationResult result = new JcobolCompiler().compile(
                    source, tempDirectory.resolve("out-cicscommit"));

            CicsApplication application = CicsApplication.builder()
                    .program(result.programId(), () -> CobolRuntime.load(
                            result.classesDir(), result.programId()))
                    .defaultTransaction(result.programId())
                    .build();
            CicsResponse response = application.handle(
                    CicsRequest.builder().sessionId("session-commit").build());

            assertThat(response.status()).isEqualTo(200);
            SqlRuntime.Result check = SqlRuntime.query(
                    "SELECT COUNT(*) FROM CICS_COMMIT", new Object[0]);
            assertThat(check.sqlCode()).isZero();
            assertThat(((Number) check.rows().get(0)[0]).intValue())
                    .isEqualTo(1);
        } finally {
            SqlRuntime.reset();
        }
    }

    @Test
    void doesNotCommitWithoutSyncpointWhenCommitOnSuccessDisabled()
            throws Exception {
        String database = "cicsnocommit_" + System.nanoTime();
        String url = "jdbc:h2:mem:" + database + ";DB_CLOSE_DELAY=-1";
        try {
            SqlRuntime.configure(url, "sa", "", "org.h2.Driver", false);
            Path source = tempDirectory.resolve("CICSNOCOMMIT.cob");
            Files.writeString(source, """
                    IDENTIFICATION DIVISION.
                    PROGRAM-ID. CICSNOCOMMIT.
                    DATA DIVISION.
                    WORKING-STORAGE SECTION.
                    01 WS-ID PIC 9(3) VALUE 1.
                    PROCEDURE DIVISION.
                    MAIN.
                        EXEC SQL
                            CREATE TABLE CICS_NOCOMMIT (ID INT PRIMARY KEY)
                        END-EXEC.
                        EXEC SQL COMMIT END-EXEC.
                        EXEC SQL
                            INSERT INTO CICS_NOCOMMIT (ID) VALUES (:WS-ID)
                        END-EXEC.
                        EXEC CICS RETURN END-EXEC.
                    """, StandardCharsets.UTF_8);

            CompilationResult result = new JcobolCompiler().compile(
                    source, tempDirectory.resolve("out-cicsnocommit"));

            CicsApplication application = CicsApplication.builder()
                    .program(result.programId(), () -> CobolRuntime.load(
                            result.classesDir(), result.programId()))
                    .defaultTransaction(result.programId())
                    .commitOnSuccess(false)
                    .build();
            CicsResponse response = application.handle(
                    CicsRequest.builder().sessionId("session-nocommit").build());

            assertThat(response.status()).isEqualTo(200);
            SqlRuntime.Result check = SqlRuntime.query(
                    "SELECT COUNT(*) FROM CICS_NOCOMMIT", new Object[0]);
            assertThat(check.sqlCode()).isZero();
            assertThat(((Number) check.rows().get(0)[0]).intValue())
                    .isZero();
        } finally {
            SqlRuntime.reset();
        }
    }

    @Test
    void handlesConcurrentCicsRequestsWithRequestScopedSql() throws Exception {
        String database = "cicsconc_" + System.nanoTime();
        String url = "jdbc:h2:mem:" + database + ";DB_CLOSE_DELAY=-1";
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            SqlRuntime.configure(url, "sa", "", "org.h2.Driver", false);
            assertThat(SqlRuntime.update(
                    "CREATE TABLE CICS_CONC (ID INT PRIMARY KEY)",
                    new Object[0]).sqlCode()).isZero();
            assertThat(SqlRuntime.commit().sqlCode()).isZero();

            Path source = tempDirectory.resolve("CICSCONC.cob");
            Files.writeString(source, """
                    IDENTIFICATION DIVISION.
                    PROGRAM-ID. CICSCONC.
                    DATA DIVISION.
                    WORKING-STORAGE SECTION.
                    01 WS-ID PIC 9(3) VALUE 0.
                    PROCEDURE DIVISION.
                    MAIN.
                        EXEC CICS
                            GET CONTAINER('id') INTO(WS-ID)
                        END-EXEC.
                        EXEC SQL
                            INSERT INTO CICS_CONC (ID) VALUES (:WS-ID)
                        END-EXEC.
                        EXEC CICS
                            PUT CONTAINER('inserted') FROM(WS-ID)
                        END-EXEC.
                        EXEC CICS RETURN END-EXEC.
                    """, StandardCharsets.UTF_8);

            CompilationResult result = new JcobolCompiler().compile(
                    source, tempDirectory.resolve("out-cicsconc"));

            CicsApplication application = CicsApplication.builder()
                    .program(result.programId(), () -> CobolRuntime.load(
                            result.classesDir(), result.programId()))
                    .defaultTransaction(result.programId())
                    .build();
            CountDownLatch start = new CountDownLatch(1);
            Future<CicsResponse> first = pool.submit(() -> {
                start.await();
                return application.handle(CicsRequest.builder()
                        .sessionId("concurrent-1")
                        .header("Content-Type", "application/json")
                        .body("{\"id\":1}")
                        .build());
            });
            Future<CicsResponse> second = pool.submit(() -> {
                start.await();
                return application.handle(CicsRequest.builder()
                        .sessionId("concurrent-2")
                        .header("Content-Type", "application/json")
                        .body("{\"id\":2}")
                        .build());
            });
            start.countDown();
            CicsResponse firstResponse = first.get(15, TimeUnit.SECONDS);
            CicsResponse secondResponse = second.get(15, TimeUnit.SECONDS);

            assertThat(firstResponse.status()).isEqualTo(200);
            assertThat(secondResponse.status()).isEqualTo(200);
            assertThat(firstResponse.bodyText()).contains("\"inserted\":1");
            assertThat(secondResponse.bodyText()).contains("\"inserted\":2");
            SqlRuntime.Result check = SqlRuntime.query(
                    "SELECT COUNT(*) FROM CICS_CONC", new Object[0]);
            assertThat(check.sqlCode()).isZero();
            assertThat(((Number) check.rows().get(0)[0]).intValue())
                    .isEqualTo(2);
        } finally {
            pool.shutdownNow();
            SqlRuntime.reset();
        }
    }

    @Test
    void resetsCalledProgramStateBetweenCicsRequests() throws Exception {
        Path main = tempDirectory.resolve("CALLREQ.cob");
        Files.writeString(main, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. CALLREQ.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-COUNT PIC 9(3) VALUE 0.
                PROCEDURE DIVISION.
                MAIN.
                    CALL 'SUBCALL' USING WS-COUNT.
                    CALL 'SUBCALL' USING WS-COUNT.
                    EXEC CICS
                        PUT CONTAINER('count') FROM(WS-COUNT)
                    END-EXEC.
                    EXEC CICS RETURN END-EXEC.
                """, StandardCharsets.UTF_8);
        Path sub = tempDirectory.resolve("SUBCALL.cob");
        Files.writeString(sub, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. SUBCALL.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-CALLS PIC 9(3) VALUE 0.
                LINKAGE SECTION.
                01 WS-OUT PIC 9(3).
                PROCEDURE DIVISION USING WS-OUT.
                MAIN.
                    ADD 1 TO WS-CALLS.
                    MOVE WS-CALLS TO WS-OUT.
                    EXIT PROGRAM.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                main, tempDirectory.resolve("out-callreq"));
        new JcobolCompiler().compile(
                sub, tempDirectory.resolve("out-callreq"));

        CicsApplication application = CicsApplication.builder()
                .program("CALLREQ", () -> CobolRuntime.load(
                        result.classesDir(), "CALLREQ"))
                .defaultTransaction("CALLREQ")
                .build();

        CicsResponse first = application.handle(
                CicsRequest.builder().sessionId("session-call").build());
        CicsResponse second = application.handle(
                CicsRequest.builder().sessionId("session-call").build());

        assertThat(first.bodyText()).isEqualTo("{\"count\":2}");
        assertThat(second.bodyText()).isEqualTo("{\"count\":2}");
    }

    @Test
    void executesCicsHandleCondition() throws Exception {
        Path source = tempDirectory.resolve("CICSHANDLE.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. CICSHANDLE.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-NAME PIC X(10) VALUE SPACES.
                01 WS-MESSAGE PIC X(20) VALUE SPACES.
                PROCEDURE DIVISION.
                MAIN.
                    EXEC CICS
                        HANDLE CONDITION NOTFND(NOT-FOUND)
                    END-EXEC.
                    EXEC CICS
                        GET CONTAINER('missing') INTO(WS-NAME)
                    END-EXEC.
                    MOVE "NOT-CALLED" TO WS-MESSAGE.
                    GO TO DONE.
                NOT-FOUND.
                    MOVE "HANDLED" TO WS-MESSAGE.
                DONE.
                    EXEC CICS
                        PUT CONTAINER('message') FROM(WS-MESSAGE)
                    END-EXEC.
                    EXEC CICS RETURN END-EXEC.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-cicshandle"));

        CicsApplication application = CicsApplication.builder()
                .program(result.programId(),
                        () -> CobolRuntime.load(
                                result.classesDir(), result.programId()))
                .defaultTransaction(result.programId())
                .build();
        CicsResponse response = application.handle(
                CicsRequest.builder()
                        .header("Content-Type", "application/json")
                        .body("{}")
                        .build());

        assertThat(response.bodyText())
                .isEqualTo("{\"message\":\"HANDLED\"}");
    }

    @Test
    void evaluatesDfhresp() throws Exception {
        Path source = tempDirectory.resolve("CICSRESP.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. CICSRESP.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-NAME PIC X(5) VALUE SPACES.
                01 WS-RESP PIC S9(4) COMP VALUE 0.
                01 WS-MESSAGE PIC X(20) VALUE SPACES.
                PROCEDURE DIVISION.
                MAIN.
                    EXEC CICS
                        GET CONTAINER('missing') INTO(WS-NAME)
                        RESP(WS-RESP)
                    END-EXEC.
                    IF WS-RESP = DFHRESP(NOTFND)
                        MOVE "DFHRESP-OK" TO WS-MESSAGE
                    ELSE
                        MOVE "DFHRESP-NG" TO WS-MESSAGE
                    END-IF.
                    EXEC CICS
                        PUT CONTAINER('message') FROM(WS-MESSAGE)
                    END-EXEC.
                    EXEC CICS RETURN END-EXEC.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-cicsresp"));

        CicsApplication application = CicsApplication.builder()
                .program(result.programId(),
                        () -> CobolRuntime.load(
                                result.classesDir(), result.programId()))
                .defaultTransaction(result.programId())
                .build();
        CicsResponse response = application.handle(
                CicsRequest.builder()
                        .header("Content-Type", "application/json")
                        .body("{}")
                        .build());

        assertThat(response.bodyText())
                .isEqualTo("{\"message\":\"DFHRESP-OK\"}");
    }

    @Test
    void executesCicsWebHeadersAndStatus() throws Exception {
        Path source = tempDirectory.resolve("CICSHEADER.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. CICSHEADER.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-TRACE PIC X(20) VALUE SPACES.
                01 WS-ECHO PIC X(20) VALUE SPACES.
                PROCEDURE DIVISION.
                MAIN.
                    EXEC CICS
                        WEB READ HTTPHEADER('X-Trace') INTO(WS-TRACE)
                    END-EXEC.
                    STRING "TRACE=" DELIMITED BY SIZE
                           WS-TRACE DELIMITED BY SPACE
                        INTO WS-ECHO
                    END-STRING.
                    EXEC CICS
                        WEB WRITE HTTPHEADER('X-Echo') FROM(WS-ECHO)
                    END-EXEC.
                    EXEC CICS
                        WEB SEND FROM(WS-ECHO) STATUSCODE(202)
                    END-EXEC.
                    EXEC CICS RETURN END-EXEC.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-cicsheader"));

        CicsApplication application = CicsApplication.builder()
                .program(result.programId(),
                        () -> CobolRuntime.load(
                                result.classesDir(), result.programId()))
                .defaultTransaction(result.programId())
                .build();
        CicsResponse response = application.handle(
                CicsRequest.builder()
                        .header("X-Trace", "abc")
                        .header("Content-Type", "application/json")
                        .body("{}")
                        .build());

        assertThat(response.status()).isEqualTo(202);
        assertThat(response.header("X-Echo")).isEqualTo("TRACE=abc");
        assertThat(response.bodyText()).startsWith("TRACE=abc");
    }

    @Test
    void appliesWheneverSqlErrorGoto() throws Exception {
        String database = "sqlwhenever_" + System.nanoTime();
        try {
            SqlRuntime.configure(
                    "jdbc:h2:mem:" + database + ";DB_CLOSE_DELAY=-1",
                    "sa", "", "org.h2.Driver", true);
            Path source = tempDirectory.resolve("SQLWHENEVER.cob");
            Files.writeString(source, """
                    IDENTIFICATION DIVISION.
                    PROGRAM-ID. SQLWHENEVER.
                    DATA DIVISION.
                    WORKING-STORAGE SECTION.
                    01 WS-COUNT PIC 9(3) VALUE 0.
                    PROCEDURE DIVISION.
                    MAIN.
                        EXEC SQL
                            WHENEVER SQLERROR GOTO SQL-ERROR
                        END-EXEC.
                        EXEC SQL
                            SELECT COUNT(*) INTO :WS-COUNT FROM NO_SUCH_TABLE
                        END-EXEC.
                        DISPLAY "NOT-GOTO".
                        GO TO DONE.
                    SQL-ERROR.
                        IF SQLCODE < 0
                            DISPLAY "SQL-ERROR=OK".
                    DONE.
                        STOP RUN.
                    """, StandardCharsets.UTF_8);

            CompilationResult result = new JcobolCompiler().compile(
                    source, tempDirectory.resolve("out-sqlwhenever"));

            assertThat(run(result)).isEqualTo("SQL-ERROR=OK\n");
        } finally {
            SqlRuntime.reset();
        }
    }

    @Test
    void appliesWheneverPerformAction() throws Exception {
        Path source = tempDirectory.resolve("SQLWHENEVERPERF.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. SQLWHENEVERPERF.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-COUNT PIC 9(3) VALUE 0.
                PROCEDURE DIVISION.
                MAIN.
                    EXEC SQL
                        WHENEVER SQLERROR PERFORM SQL-ERROR
                    END-EXEC.
                    EXEC SQL
                        SELECT COUNT(*) INTO :WS-COUNT FROM NO_SUCH_TABLE
                    END-EXEC.
                    DISPLAY "AFTER".
                    STOP RUN.
                SQL-ERROR.
                    DISPLAY "PERFORMED".
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-sqlwhenever-perform"));

        assertThat(run(result)).isEqualTo("PERFORMED\nAFTER\n");
    }

    @Test
    void executesQualifiedSqlHostVariables() throws Exception {
        String database = "sqlqual_" + System.nanoTime();
        try {
            SqlRuntime.configure(
                    "jdbc:h2:mem:" + database + ";DB_CLOSE_DELAY=-1",
                    "sa", "", "org.h2.Driver", true);
            Path source = tempDirectory.resolve("SQLQUAL.cob");
            Files.writeString(source, """
                    IDENTIFICATION DIVISION.
                    PROGRAM-ID. SQLQUAL.
                    DATA DIVISION.
                    WORKING-STORAGE SECTION.
                    01 WS-GROUP.
                        05 WS-Q-ID PIC 9(3) VALUE 7.
                        05 WS-Q-NAME PIC X(10) VALUE "QUAL".
                    01 WS-WHOLE.
                        05 WS-WHOLE-TEXT PIC X(10) VALUE "WHOLE".
                    PROCEDURE DIVISION.
                    MAIN.
                        EXEC SQL
                            CREATE TABLE SQLC_TEST (
                                ID INT PRIMARY KEY,
                                NAME VARCHAR(10)
                            )
                        END-EXEC.
                        EXEC SQL
                            INSERT INTO SQLC_TEST (ID, NAME)
                            VALUES (:WS-Q-ID OF WS-GROUP,
                                    :WS-Q-NAME OF WS-GROUP)
                        END-EXEC.
                        MOVE 7 TO WS-Q-ID.
                        EXEC SQL
                            SELECT NAME INTO :WS-Q-NAME OF WS-GROUP
                            FROM SQLC_TEST
                            WHERE ID = :WS-Q-ID OF WS-GROUP
                        END-EXEC.
                        DISPLAY "NAME=[" WS-Q-NAME "]".
                        MOVE 8 TO WS-Q-ID.
                        EXEC SQL
                            INSERT INTO SQLC_TEST (ID, NAME)
                            VALUES (:WS-Q-ID OF WS-GROUP, :WS-WHOLE)
                        END-EXEC.
                        EXEC SQL
                            SELECT NAME INTO :WS-WHOLE
                            FROM SQLC_TEST
                            WHERE ID = :WS-Q-ID OF WS-GROUP
                        END-EXEC.
                        DISPLAY "WHOLE=[" WS-WHOLE-TEXT "]".
                        STOP RUN.
                    """, StandardCharsets.UTF_8);

            CompilationResult result = new JcobolCompiler().compile(
                    source, tempDirectory.resolve("out-sqlqual"));

            assertThat(run(result)).isEqualTo(
                    "NAME=[QUAL      ]\n"
                            + "WHOLE=[WHOLE     ]\n");
        } finally {
            SqlRuntime.reset();
        }
    }

    @Test
    void executesSqlOccursHostVariables() throws Exception {
        String database = "sqloccurs_" + System.nanoTime();
        try {
            SqlRuntime.configure(
                    "jdbc:h2:mem:" + database + ";DB_CLOSE_DELAY=-1",
                    "sa", "", "org.h2.Driver", true);
            Path source = tempDirectory.resolve("SQLOCCURS.cob");
            Files.writeString(source, """
                    IDENTIFICATION DIVISION.
                    PROGRAM-ID. SQLOCCURS.
                    DATA DIVISION.
                    WORKING-STORAGE SECTION.
                    01 WS-ROWS.
                        05 WS-ROW OCCURS 3 TIMES.
                            10 WS-ID PIC 9(3).
                            10 WS-NAME PIC X(10).
                    01 WS-GRID.
                        05 WS-GRID-ROW OCCURS 2 TIMES.
                            10 WS-GRID-CELL OCCURS 2 TIMES PIC 9(3).
                    01 WS-IDX PIC 9(2) VALUE 0.
                    PROCEDURE DIVISION.
                    MAIN.
                        EXEC SQL
                            CREATE TABLE SQLD_TEST (
                                ID INT PRIMARY KEY,
                                NAME VARCHAR(10)
                            )
                        END-EXEC.
                        MOVE 1 TO WS-ID(1).
                        MOVE "ONE" TO WS-NAME(1).
                        MOVE 2 TO WS-ID(2).
                        MOVE "TWO" TO WS-NAME(2).
                        MOVE 3 TO WS-ID(3).
                        MOVE "THREE" TO WS-NAME(3).
                        EXEC SQL
                            INSERT INTO SQLD_TEST (ID, NAME)
                            VALUES (:WS-ID(1), :WS-NAME(1))
                        END-EXEC.
                        EXEC SQL
                            INSERT INTO SQLD_TEST (ID, NAME)
                            VALUES (:WS-ID(2), :WS-NAME(2))
                        END-EXEC.
                        EXEC SQL
                            INSERT INTO SQLD_TEST (ID, NAME)
                            VALUES (:WS-ID(3), :WS-NAME(3))
                        END-EXEC.
                        EXEC SQL
                            SELECT NAME INTO :WS-NAME(2)
                            FROM SQLD_TEST
                            WHERE ID = :WS-ID(2)
                        END-EXEC.
                        DISPLAY "ROW2=[" WS-NAME(2) "]".
                        MOVE 1 TO WS-IDX.
                        EXEC SQL
                            SELECT ID INTO :WS-ID(WS-IDX + 1)
                            FROM SQLD_TEST
                            WHERE NAME = :WS-NAME(3)
                        END-EXEC.
                        DISPLAY "CALC=" WS-ID(2).
                        EXEC SQL
                            SELECT COUNT(*) INTO :WS-GRID-CELL(2, 1)
                            FROM SQLD_TEST
                        END-EXEC.
                        DISPLAY "GRID=" WS-GRID-CELL(2, 1).
                        STOP RUN.
                    """, StandardCharsets.UTF_8);

            CompilationResult result = new JcobolCompiler().compile(
                    source, tempDirectory.resolve("out-sqloccurs"));

            assertThat(run(result)).isEqualTo(
                    "ROW2=[TWO       ]\n"
                            + "CALC=003\n"
                            + "GRID=003\n");
        } finally {
            SqlRuntime.reset();
        }
    }

    @Test
    void includesSqlcaCopybook() throws Exception {
        String database = "sqlca_" + System.nanoTime();
        try {
            SqlRuntime.configure(
                    "jdbc:h2:mem:" + database + ";DB_CLOSE_DELAY=-1",
                    "sa", "", "org.h2.Driver", true);
            Path source = tempDirectory.resolve("SQLCA.cob");
            Files.writeString(source, """
                    IDENTIFICATION DIVISION.
                    PROGRAM-ID. SQLCA.
                    DATA DIVISION.
                    WORKING-STORAGE SECTION.
                    01 WS-LEN PIC 9(4) VALUE 0.
                    EXEC SQL INCLUDE SQLCA END-EXEC.
                    PROCEDURE DIVISION.
                    MAIN.
                        EXEC SQL
                            CREATE TABLE SQLCA_TEST (ID INT PRIMARY KEY)
                        END-EXEC.
                        IF SQLCODE = 0
                            DISPLAY "SQLCA=OK".
                        DISPLAY "STATE=" SQLSTATE.
                        IF SQLCABC = 136
                            DISPLAY "CABC=OK".
                        COMPUTE WS-LEN = LENGTH OF SQLCA.
                        IF WS-LEN = 136
                            DISPLAY "LEN=OK".
                        IF SQLWARN8 = SPACE AND SQLWARNA = SPACE
                            DISPLAY "EXT=OK".
                        STOP RUN.
                    """, StandardCharsets.UTF_8);

            CompilationResult result = new JcobolCompiler().compile(
                    source, tempDirectory.resolve("out-sqlca"));

            assertThat(run(result)).isEqualTo(
                    "SQLCA=OK\n"
                            + "STATE=00000\n"
                            + "CABC=OK\n"
                            + "LEN=OK\n"
                            + "EXT=OK\n");
        } finally {
            SqlRuntime.reset();
        }
    }

    @Test
    void expandsDclgenIncludeCopybook() throws Exception {
        String database = "sqldcl_" + System.nanoTime();
        try {
            SqlRuntime.configure(
                    "jdbc:h2:mem:" + database + ";DB_CLOSE_DELAY=-1",
                    "sa", "", "org.h2.Driver", true);
            Files.writeString(tempDirectory.resolve("DCLGEN.cpy"), """
                    01 DCL-REC.
                        05 DCL-ID PIC 9(3).
                    """, StandardCharsets.UTF_8);
            Path source = tempDirectory.resolve("SQLDCL.cob");
            Files.writeString(source, """
                    IDENTIFICATION DIVISION.
                    PROGRAM-ID. SQLDCL.
                    DATA DIVISION.
                    WORKING-STORAGE SECTION.
                    EXEC SQL INCLUDE DCLGEN END-EXEC.
                    PROCEDURE DIVISION.
                    MAIN.
                        EXEC SQL
                            CREATE TABLE SQLDCL_TEST (ID INT PRIMARY KEY)
                        END-EXEC.
                        MOVE 5 TO DCL-ID.
                        EXEC SQL
                            INSERT INTO SQLDCL_TEST (ID) VALUES (:DCL-ID)
                        END-EXEC.
                        EXEC SQL
                            SELECT COUNT(*) INTO :DCL-ID FROM SQLDCL_TEST
                        END-EXEC.
                        DISPLAY "DCL-ID=" DCL-ID.
                        STOP RUN.
                    """, StandardCharsets.UTF_8);

            CompilationResult result = new JcobolCompiler().compile(
                    source, tempDirectory.resolve("out-sqldcl"));

            assertThat(run(result)).isEqualTo("DCL-ID=001\n");
        } finally {
            SqlRuntime.reset();
        }
    }

    private static String runError(CompilationResult result) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        PrintStream original = CobolRuntime.err();
        PrintStream originalOut = CobolRuntime.out();
        CobolRuntime.setErr(new PrintStream(bytes, true, StandardCharsets.UTF_8));
        CobolRuntime.setOut(new PrintStream(
                OutputStream.nullOutputStream(), true, StandardCharsets.UTF_8));
        try (CobolProgram program = CobolRuntime.load(result.classesDir(), result.programId())) {
            program.run();
        } finally {
            CobolRuntime.setErr(original);
            CobolRuntime.setOut(originalOut);
        }
        return bytes.toString(StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private static String run(CompilationResult result) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        PrintStream original = CobolRuntime.out();
        PrintStream originalErr = CobolRuntime.err();
        CobolRuntime.setOut(new PrintStream(bytes, true, StandardCharsets.UTF_8));
        CobolRuntime.setErr(new PrintStream(
                OutputStream.nullOutputStream(), true, StandardCharsets.UTF_8));
        try (CobolProgram program = CobolRuntime.load(result.classesDir(), result.programId())) {
            program.run();
        } finally {
            CobolRuntime.setOut(original);
            CobolRuntime.setErr(originalErr);
        }
        return bytes.toString(StandardCharsets.UTF_8).replace("\r\n", "\n");
    }
}
