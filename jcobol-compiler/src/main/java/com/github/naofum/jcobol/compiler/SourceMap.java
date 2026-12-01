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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Maps generated Java lines back to COBOL source locations. */
public record SourceMap(
        String programId,
        Path generatedJava,
        List<Entry> entries) {

    public record Entry(
            int generatedLine,
            int generatedColumn,
            String sourceFile,
            int sourceLine,
            int sourceColumn,
            String paragraph) {

        public Entry {
            sourceFile = sourceFile == null ? "" : sourceFile;
            paragraph = paragraph == null ? "" : paragraph;
        }
    }

    public SourceMap {
        entries = List.copyOf(entries);
    }

    public static SourceMap empty(String programId) {
        return new SourceMap(programId, null, List.of());
    }

    public String toJson() {
        StringBuilder json = new StringBuilder();
        json.append("{\n");
        json.append("  \"program\": ").append(quote(programId)).append(",\n");
        json.append("  \"generated\": ")
                .append(quote(generatedJava == null
                        ? "" : generatedJava.toString()))
                .append(",\n");
        json.append("  \"mappings\": [");
        for (int index = 0; index < entries.size(); index++) {
            Entry entry = entries.get(index);
            json.append(index == 0 ? "\n" : ",\n");
            json.append("    {")
                    .append("\"generatedLine\":").append(entry.generatedLine())
                    .append(",\"generatedColumn\":").append(entry.generatedColumn())
                    .append(",\"sourceFile\":").append(quote(entry.sourceFile()))
                    .append(",\"sourceLine\":").append(entry.sourceLine())
                    .append(",\"sourceColumn\":").append(entry.sourceColumn())
                    .append(",\"paragraph\":").append(quote(entry.paragraph()))
                    .append("}");
        }
        if (!entries.isEmpty()) {
            json.append('\n');
        }
        json.append("  ]\n}\n");
        return json.toString();
    }

    public void write(Path path) throws IOException {
        Path parent = path.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.writeString(path, toJson(), StandardCharsets.UTF_8);
    }

    private static String quote(String text) {
        StringBuilder quoted = new StringBuilder("\"");
        for (int index = 0; index < text.length(); index++) {
            char character = text.charAt(index);
            switch (character) {
                case '"' -> quoted.append("\\\"");
                case '\\' -> quoted.append("\\\\");
                case '\b' -> quoted.append("\\b");
                case '\f' -> quoted.append("\\f");
                case '\n' -> quoted.append("\\n");
                case '\r' -> quoted.append("\\r");
                case '\t' -> quoted.append("\\t");
                default -> {
                    if (character < 0x20) {
                        quoted.append(String.format("\\u%04x", (int) character));
                    } else {
                        quoted.append(character);
                    }
                }
            }
        }
        return quoted.append('"').toString();
    }
}
