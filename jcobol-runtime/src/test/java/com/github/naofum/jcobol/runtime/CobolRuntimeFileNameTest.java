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
package com.github.naofum.jcobol.runtime;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class CobolRuntimeFileNameTest {

    @AfterEach
    void tearDown() {
        CobolRuntime.clearFileNames();
    }

    @Test
    void resolvesMvsAssignmentNamesToDdNames() {
        CobolRuntime.setFileName("INFILE", "/data/in");

        assertThat(CobolRuntime.resolveFileName("INFILE")).isEqualTo("/data/in");
        assertThat(CobolRuntime.resolveFileName("UT-S-INFILE")).isEqualTo("/data/in");
        assertThat(CobolRuntime.resolveFileName("S-INFILE")).isEqualTo("/data/in");
        assertThat(CobolRuntime.resolveFileName("UT-INFILE")).isEqualTo("/data/in");
        assertThat(CobolRuntime.resolveFileName("SYS001-UT-3330-S-INFILE")).isEqualTo("/data/in");
        assertThat(CobolRuntime.resolveFileName("IN-FILE")).isEqualTo("IN-FILE");
        assertThat(CobolRuntime.resolveFileName("UT-S-OTHER")).isEqualTo("UT-S-OTHER");
    }

    @Test
    void appendsOnOpenOutputForModDatasets(@TempDir Path directory) {
        Path path = directory.resolve("MOD.DATA");
        CobolRuntime.setAppendOutput(path);

        for (String text : new String[] {"AAAA", "BBBB"}) {
            CobolSequentialFile file = new CobolSequentialFile(path.toString(), 4);
            assertThat(file.openOutput()).isEqualTo("00");
            file.write(text.getBytes(StandardCharsets.US_ASCII));
            file.close();
        }

        assertThat(path).hasContent("AAAABBBB");
        CobolRuntime.clearFileNames();
        assertThat(CobolRuntime.appendsOutput(path)).isFalse();
        assertThat(Files.exists(path)).isTrue();
    }
}
