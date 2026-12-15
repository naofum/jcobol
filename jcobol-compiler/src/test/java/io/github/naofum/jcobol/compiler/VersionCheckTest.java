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
package io.github.naofum.jcobol.compiler;

import io.github.naofum.jcobol.runtime.CobolProgram;
import io.github.naofum.jcobol.runtime.CobolRuntime;
import io.github.naofum.jcobol.runtime.CobolVersion;
import io.github.naofum.jcobol.runtime.CobolVersionException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class VersionCheckTest {

    private static final String PROGRAM = String.join("\n",
            "       IDENTIFICATION DIVISION.",
            "       PROGRAM-ID. VERCHECK.",
            "       PROCEDURE DIVISION.",
            "           DISPLAY 'OK'.",
            "           STOP RUN.",
            "");

    @TempDir
    private Path directory;

    @Test
    void recordsTheCompilerVersionAndRunsWithTheSameRuntime() throws Exception {
        assertThat(JcobolCompiler.VERSION).isEqualTo(CobolVersion.RUNTIME).doesNotContain("${");
        Path source = directory.resolve("VERCHECK.cbl");
        Files.writeString(source, PROGRAM, StandardCharsets.US_ASCII);
        CompilationResult result = new JcobolCompiler().compile(source, directory.resolve("classes"));

        try (CobolProgram program = CobolRuntime.load(result.classesDir(), "VERCHECK")) {
            assertThat(program.getClass().getField("__JCOBOL_VERSION").get(null)).isEqualTo(JcobolCompiler.VERSION);
        }
    }

    @Test
    void rejectsProgramsCompiledByAnotherVersion() throws Exception {
        String old = String.join("\n",
                "package io.github.naofum.jcobol.generated;",
                "public class VERCHECK implements io.github.naofum.jcobol.runtime.CobolProgram {",
                "    public static final String __JCOBOL_VERSION = \"0.0.1-OLD\";",
                "    static {",
                "        io.github.naofum.jcobol.runtime.CobolVersion.check(__JCOBOL_VERSION, \"VERCHECK\");",
                "    }",
                "    public void run() { }",
                "    public void set(String name, Object value) { }",
                "    public Object get(String name) { return null; }",
                "    public byte[] getBytes(String name) { return null; }",
                "    public void setBytes(String name, byte[] value) { }",
                "    public <T> T call(String entry, Object... args) { return null; }",
                "}",
                "");
        Path generated = directory.resolve("generated");
        Path file = generated.resolve("io/github/naofum/jcobol/generated/VERCHECK.java");
        Files.createDirectories(file.getParent());
        Files.writeString(file, old, StandardCharsets.UTF_8);
        Path classes = directory.resolve("old-classes");
        Files.createDirectories(classes);
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        int status = javac.run(null, null, null, "-d", classes.toString(),
                "-cp", System.getProperty("java.class.path"), file.toString());
        assertThat(status).isZero();

        assertThatThrownBy(() -> CobolRuntime.load(classes, "VERCHECK"))
                .isInstanceOf(CobolVersionException.class)
                .hasMessageContaining("compiled by JCOBOL 0.0.1-OLD")
                .hasMessageContaining("runtime is JCOBOL " + CobolVersion.RUNTIME);
    }
}
