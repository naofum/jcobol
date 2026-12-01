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
package com.github.naofum.jcobol.compiler.migrate;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class CharsetMigratorTest {

    @TempDir
    Path tempDirectory;

    @Test
    void convertsCp932ToUtf8() throws Exception {
        Path source = tempDirectory.resolve("LEGACY.cob");
        Files.write(source, "表示\r\n日本語\r\n".getBytes(Charset.forName("MS932")));

        Path output = new CharsetMigrator().migrate(
                source,
                tempDirectory.resolve("migrated"),
                Charset.forName("MS932"),
                StandardCharsets.UTF_8);

        assertThat(output).isEqualTo(tempDirectory.resolve("migrated").resolve("LEGACY.cob"));
        assertThat(Files.readString(output, StandardCharsets.UTF_8))
                .isEqualTo("表示\r\n日本語\r\n");
    }
}
