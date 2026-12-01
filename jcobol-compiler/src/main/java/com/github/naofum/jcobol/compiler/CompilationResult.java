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

import java.nio.file.Path;
import java.util.List;

/**
 * The result of compiling one COBOL source file.
 */
public record CompilationResult(
        String programId,
        String className,
        Path sourceFile,
        Path generatedJava,
        Path classesDir,
        SourceMap sourceMap,
        CompilerListing listing,
        CrossReference crossReference,
        List<String> classNames,
        List<Path> generatedJavaFiles,
        List<Path> copybookFiles) {

    public CompilationResult {
        classNames = classNames == null || classNames.isEmpty()
                ? List.of(className)
                : List.copyOf(classNames);
        generatedJavaFiles = generatedJavaFiles == null
                || generatedJavaFiles.isEmpty()
                ? List.of(generatedJava)
                : List.copyOf(generatedJavaFiles);
        copybookFiles = copybookFiles == null
                ? List.of() : List.copyOf(copybookFiles);
    }

    public CompilationResult(
            String programId,
            String className,
            Path sourceFile,
            Path generatedJava,
            Path classesDir) {
        this(programId, className, sourceFile, generatedJava, classesDir,
                SourceMap.empty(programId), null, null,
                List.of(className), List.of(generatedJava), List.of());
    }

    public CompilationResult(
            String programId,
            String className,
            Path sourceFile,
            Path generatedJava,
            Path classesDir,
            SourceMap sourceMap) {
        this(programId, className, sourceFile, generatedJava, classesDir,
                sourceMap, null, null,
                List.of(className), List.of(generatedJava), List.of());
    }

    public CompilationResult(
            String programId,
            String className,
            Path sourceFile,
            Path generatedJava,
            Path classesDir,
            SourceMap sourceMap,
            CompilerListing listing) {
        this(programId, className, sourceFile, generatedJava, classesDir,
                sourceMap, listing, null,
                List.of(className), List.of(generatedJava), List.of());
    }

    public CompilationResult(
            String programId,
            String className,
            Path sourceFile,
            Path generatedJava,
            Path classesDir,
            SourceMap sourceMap,
            CompilerListing listing,
            CrossReference crossReference) {
        this(programId, className, sourceFile, generatedJava, classesDir,
                sourceMap, listing, crossReference,
                List.of(className), List.of(generatedJava), List.of());
    }
}
