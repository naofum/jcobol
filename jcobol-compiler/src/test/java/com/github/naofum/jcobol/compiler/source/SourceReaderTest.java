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
package com.github.naofum.jcobol.compiler.source;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SourceReaderTest {

    @Test
    void expandsInlineCopy(@TempDir Path directory) throws Exception {
        Files.writeString(directory.resolve("INLINE.cpy"),
                "       .\n       05 INL-FLD PIC X(4).\n", StandardCharsets.UTF_8);
        String source = String.join("\n",
                ">>SOURCE FORMAT FIXED",
                "000100 IDENTIFICATION DIVISION.",
                "000200 PROGRAM-ID. INLINECOPY.",
                "000300 DATA DIVISION.",
                "000400 WORKING-STORAGE SECTION.",
                "000500 01 INL-GROUP COPY INLINE.",
                "000600 PROCEDURE DIVISION.",
                "000700     STOP RUN.");
        Path program = directory.resolve("INLINECOPY.cob");
        Files.writeString(program, source, StandardCharsets.UTF_8);

        List<SourceLine> lines = new SourceReader().read(program);

        assertThat(lines).anySatisfy(line ->
                assertThat(line.text()).isEqualTo("05 INL-FLD PIC X(4)."));
        assertThat(lines).anySatisfy(line ->
                assertThat(line.text()).startsWith("01 INL-GROUP"));
    }

    @Test
    void expandsFixedFormatCopybook(@TempDir Path directory) throws Exception {
        String copybook = "000100 01 FIXED-COPY PIC X(4)."
                + " ".repeat(49) + "00000100\n";
        Files.writeString(directory.resolve("FIXED2.cpy"), copybook,
                StandardCharsets.UTF_8);
        String source = String.join("\n",
                ">>SOURCE FORMAT FIXED",
                "000100 IDENTIFICATION DIVISION.",
                "000200 PROGRAM-ID. FIXEDCOPY.",
                "000300 DATA DIVISION.",
                "000400 WORKING-STORAGE SECTION.",
                "000500        COPY FIXED2.",
                "000600 PROCEDURE DIVISION.",
                "000700            STOP RUN.");
        Path program = directory.resolve("FIXEDCOPY.cob");
        Files.writeString(program, source, StandardCharsets.UTF_8);

        List<SourceLine> lines = new SourceReader().read(program);

        assertThat(lines).anySatisfy(line ->
                assertThat(line.text()).isEqualTo("01 FIXED-COPY PIC X(4)."));
    }

    @Test
    void joinsContinuedNonnumericLiteral() {
        String source = """
                >>SOURCE FORMAT FIXED
                000100 IDENTIFICATION DIVISION.
                000200 PROGRAM-ID. CONT.
                000300 DATA DIVISION.
                000400 WORKING-STORAGE SECTION.
                000500 01 T PIC X(10) VALUE "AB
                000600-    "CD".
                000700 PROCEDURE DIVISION.
                000800     DISPLAY T.
                000900     STOP RUN.
                """;

        List<SourceLine> lines = new SourceReader().read(source);

        assertThat(lines).anySatisfy(line ->
                assertThat(line.text()).isEqualTo("01 T PIC X(10) VALUE \"ABCD\"."));
    }

    @Test
    void treatsSemicolonAsSeparator() {
        String source = """
                >>SOURCE FORMAT FIXED
                000100 IDENTIFICATION DIVISION.
                000200 PROGRAM-ID. SEMI.
                000300 DATA DIVISION.
                000400 WORKING-STORAGE SECTION.
                000500 01 A PIC X(2).
                000600 01 B PIC X(2).
                000700 PROCEDURE DIVISION.
                000800     MOVE "AB" TO A; MOVE "CD" TO B.
                000900     STOP RUN.
                """;

        List<SourceLine> lines = new SourceReader().read(source);

        assertThat(lines).anySatisfy(line ->
                assertThat(line.text()).isEqualTo("MOVE \"AB\" TO A; MOVE \"CD\" TO B."));
    }

    @Test
    void stripsUtf8Bom() {
        String source = "\uFEFFIDENTIFICATION DIVISION.\n"
                + "PROGRAM-ID. BOM.\n";

        List<SourceLine> lines = new SourceReader().read(source);

        assertThat(lines.get(0).text()).isEqualTo("IDENTIFICATION DIVISION.");
        assertThat(lines.get(1).text()).isEqualTo("PROGRAM-ID. BOM.");
    }

    @Test
    void fixedFormatCountsFullWidthCharactersAsTwoColumns() {
        String source = String.join("\n",
                ">>SOURCE FORMAT FIXED",
                "000100 IDENTIFICATION DIVISION.",
                "000200 PROGRAM-ID. WIDTH.",
                "000300 DATA DIVISION.",
                "000400 WORKING-STORAGE SECTION.",
                "000500 01 あ PIC X(2).",
                "000600 PROCEDURE DIVISION.",
                "000700     STOP RUN.");

        List<SourceLine> lines = new SourceReader().read(source);

        assertThat(lines).anySatisfy(line ->
                assertThat(line.text()).isEqualTo("01 あ PIC X(2)."));
    }
}
