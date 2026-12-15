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

import java.nio.file.Path;
import java.util.List;

/**
 * The result of compiling one COBOL source file.
 *
 * @param programId the PROGRAM-ID of the first program in the source file
 * @param className the generated Java class name of the first program
 * @param sourceFile the COBOL source file
 * @param generatedJava the generated Java source file of the first program
 * @param classesDir the directory containing the compiled class files
 * @param sourceMap the map from generated Java lines to COBOL source locations
 * @param listing the compiler listing, or {@code null} if none was built
 * @param crossReference the cross-reference, or {@code null} if none was built
 * @param classNames all generated class names; defaults to {@code className} when {@code null} or empty
 * @param generatedJavaFiles all generated Java source files; defaults to {@code generatedJava} when
 *     {@code null} or empty
 * @param copybookFiles the copybook files read while compiling; empty when {@code null}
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

    /** Creates a result, applying the defaults for the list components and copying them. */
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

    /**
     * Creates a result for a single generated class with an empty source map and no listing or
     * cross-reference.
     *
     * @param programId the PROGRAM-ID
     * @param className the generated Java class name
     * @param sourceFile the COBOL source file
     * @param generatedJava the generated Java source file
     * @param classesDir the directory containing the compiled class files
     */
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

    /**
     * Creates a result for a single generated class with no listing or cross-reference.
     *
     * @param programId the PROGRAM-ID
     * @param className the generated Java class name
     * @param sourceFile the COBOL source file
     * @param generatedJava the generated Java source file
     * @param classesDir the directory containing the compiled class files
     * @param sourceMap the source map
     */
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

    /**
     * Creates a result for a single generated class with no cross-reference.
     *
     * @param programId the PROGRAM-ID
     * @param className the generated Java class name
     * @param sourceFile the COBOL source file
     * @param generatedJava the generated Java source file
     * @param classesDir the directory containing the compiled class files
     * @param sourceMap the source map
     * @param listing the compiler listing
     */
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

    /**
     * Creates a result for a single generated class.
     *
     * @param programId the PROGRAM-ID
     * @param className the generated Java class name
     * @param sourceFile the COBOL source file
     * @param generatedJava the generated Java source file
     * @param classesDir the directory containing the compiled class files
     * @param sourceMap the source map
     * @param listing the compiler listing
     * @param crossReference the cross-reference
     */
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
