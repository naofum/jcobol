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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Opcodes;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class SourceMapTest {

    @TempDir
    Path tempDirectory;

    @Test
    void emitsSourceMapAndListing() throws Exception {
        Path source = tempDirectory.resolve("MAPDEMO.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. MAPDEMO.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-COUNT PIC 9(3) VALUE 0.
                PROCEDURE DIVISION.
                MAIN.
                    MOVE 1 TO WS-COUNT.
                    PERFORM SUB.
                    STOP RUN.
                SUB.
                    ADD 2 TO WS-COUNT.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out"));

        assertThat(result.sourceMap().entries()).isNotEmpty();
        SourceMap.Entry first = result.sourceMap().entries().get(0);
        assertThat(first.sourceFile()).isEqualTo(source.toString());
        assertThat(first.sourceLine()).isEqualTo(8);
        assertThat(first.generatedLine()).isPositive();
        assertThat(first.paragraph()).isEqualTo("MAIN");

        assertThat(result.listing()).isNotNull();
        String listing = result.listing().toText();
        assertThat(listing).contains("PROGRAM-ID: MAPDEMO");
        assertThat(listing).contains("WS-COUNT");
        assertThat(listing).contains("MAIN");
        assertThat(listing).contains("MOVE 1 TO WS-COUNT.");
        assertThat(result.crossReference().toText())
                .contains("WS-COUNT")
                .contains("MAIN")
                .contains("SUB")
                .contains("WRITE")
                .contains("UPDATE");
        assertThat(result.listing().toHtml())
                .contains("<!DOCTYPE html>")
                .contains("MAPDEMO");
        assertThat(result.crossReference().toHtml())
                .contains("<!DOCTYPE html>")
                .contains("WS-COUNT");
    }

    @Test
    void preservesCopybookFileInSourceMap() throws Exception {
        Files.writeString(tempDirectory.resolve("INNER.cpy"), """
                ADD 2 TO WS-COUNT.
                """, StandardCharsets.UTF_8);
        Path source = tempDirectory.resolve("COPYMAP.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. COPYMAP.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-COUNT PIC 9(3) VALUE 0.
                PROCEDURE DIVISION.
                MAIN.
                    MOVE 1 TO WS-COUNT.
                    COPY INNER.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-copy"));

        assertThat(result.sourceMap().entries())
                .anySatisfy(entry -> {
                    assertThat(entry.sourceFile()).contains("INNER.cpy");
                    assertThat(entry.sourceLine()).isEqualTo(1);
                });
        assertThat(result.listing().toText()).contains("[");
    }

    @Test
    void embedsSourceDebugExtension() throws Exception {
        Path source = tempDirectory.resolve("SMAPDEMO.cob");
        Files.writeString(source, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. SMAPDEMO.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-COUNT PIC 9(3) VALUE 0.
                PROCEDURE DIVISION.
                MAIN.
                    MOVE 1 TO WS-COUNT.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        CompilationResult result = new JcobolCompiler().compile(
                source, tempDirectory.resolve("out-smap"));
        Path classFile = result.classesDir().resolve(
                result.className().replace('.', '/') + ".class");
        StringBuilder debug = new StringBuilder();
        new ClassReader(Files.readAllBytes(classFile)).accept(
                new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public void visitSource(String name, String value) {
                        if (value != null) {
                            debug.append(value);
                        }
                    }
                }, 0);

        assertThat(debug.toString())
                .contains("SMAP")
                .contains("COBOL")
                .contains("SMAPDEMO.cob")
                .contains(":8");
    }
}
