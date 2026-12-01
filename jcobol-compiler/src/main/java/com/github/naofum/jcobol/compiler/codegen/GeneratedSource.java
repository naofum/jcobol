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
package com.github.naofum.jcobol.compiler.codegen;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * The generated Java source for one COBOL program.
 */
public record GeneratedSource(
        String className,
        Path javaFile,
        String source,
        List<Path> additionalFiles,
        com.github.naofum.jcobol.compiler.SourceMap sourceMap,
        List<String> classNames) {

    public GeneratedSource {
        additionalFiles = List.copyOf(additionalFiles);
        sourceMap = sourceMap == null
                ? com.github.naofum.jcobol.compiler.SourceMap.empty(className)
                : sourceMap;
        classNames = classNames == null || classNames.isEmpty()
                ? List.of(className)
                : List.copyOf(classNames);
    }

    public GeneratedSource(String className, Path javaFile, String source) {
        this(className, javaFile, source, List.of(),
                com.github.naofum.jcobol.compiler.SourceMap.empty(className),
                List.of(className));
    }

    public GeneratedSource(
            String className, Path javaFile, String source,
            List<Path> additionalFiles) {
        this(className, javaFile, source, additionalFiles,
                com.github.naofum.jcobol.compiler.SourceMap.empty(className),
                List.of(className));
    }

    public GeneratedSource(
            String className, Path javaFile, String source,
            List<Path> additionalFiles,
            com.github.naofum.jcobol.compiler.SourceMap sourceMap) {
        this(className, javaFile, source, additionalFiles, sourceMap,
                List.of(className));
    }
}
