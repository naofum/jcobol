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
package com.github.naofum.jcobol.compiler.debug;

import com.github.naofum.jcobol.compiler.SourceMap;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

/** Generates a JSR-45 SMAP from a {@link SourceMap}. */
public final class SmapGenerator {

    private SmapGenerator() {
    }

    public static String generate(SourceMap sourceMap) {
        if (sourceMap == null || sourceMap.entries().isEmpty()) {
            return null;
        }
        TreeMap<Integer, SourceMap.Entry> byLine = new TreeMap<>();
        for (SourceMap.Entry entry : sourceMap.entries()) {
            if (entry.generatedLine() > 0 && entry.sourceLine() > 0) {
                byLine.putIfAbsent(entry.generatedLine(), entry);
            }
        }
        if (byLine.isEmpty()) {
            return null;
        }
        Map<String, Integer> fileIds = new LinkedHashMap<>();
        for (SourceMap.Entry entry : byLine.values()) {
            String file = entry.sourceFile().isBlank()
                    ? "COBOL" : entry.sourceFile();
            fileIds.computeIfAbsent(file, key -> fileIds.size() + 1);
        }
        Path generated = sourceMap.generatedJava();
        String generatedName = generated == null
                ? sourceMap.programId() + ".java"
                : generated.getFileName().toString();
        StringBuilder smap = new StringBuilder();
        smap.append("SMAP\n")
                .append(generatedName).append('\n')
                .append("COBOL\n")
                .append("*S COBOL\n")
                .append("*F\n");
        for (Map.Entry<String, Integer> file : fileIds.entrySet()) {
            smap.append("+ ").append(file.getValue()).append(' ')
                    .append(file.getKey()).append('\n');
        }
        smap.append("*L\n");
        for (Map.Entry<Integer, SourceMap.Entry> mapping : byLine.entrySet()) {
            SourceMap.Entry entry = mapping.getValue();
            String file = entry.sourceFile().isBlank()
                    ? "COBOL" : entry.sourceFile();
            smap.append(mapping.getKey()).append('#')
                    .append(fileIds.get(file)).append(':')
                    .append(entry.sourceLine()).append('\n');
        }
        smap.append("*E\n");
        return smap.toString();
    }
}
