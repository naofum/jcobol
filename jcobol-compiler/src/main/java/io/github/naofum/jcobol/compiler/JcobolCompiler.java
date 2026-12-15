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

import io.github.naofum.jcobol.compiler.ast.Ast;
import io.github.naofum.jcobol.compiler.codegen.GeneratedSource;
import io.github.naofum.jcobol.compiler.codegen.JavaEmitter;
import io.github.naofum.jcobol.compiler.debug.ClassDebugInfo;
import io.github.naofum.jcobol.compiler.debug.SmapGenerator;
import io.github.naofum.jcobol.compiler.javac.JavaSourceCompiler;
import io.github.naofum.jcobol.compiler.lexer.Lexer;
import io.github.naofum.jcobol.compiler.parser.Parser;
import io.github.naofum.jcobol.compiler.semantics.SemanticAnalyzer;
import io.github.naofum.jcobol.compiler.source.SourceLine;
import io.github.naofum.jcobol.compiler.source.SourceReader;
import io.github.naofum.jcobol.compiler.source.SourceReplacer;
import io.github.naofum.jcobol.encoding.EncodingContext;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Front door of the PoC compiler: COBOL source to JVM class files.
 */
public final class JcobolCompiler {

    /**
     * The JCOBOL version of this compiler. Generated programs record it and run only with the
     * runtime of the same version.
     */
    public static final String VERSION = io.github.naofum.jcobol.runtime.CobolVersion.read(
            JcobolCompiler.class, "jcobol-version.properties");

    /** Creates a compiler. */
    public JcobolCompiler() {
    }

    /**
     * Returns the generated Java class name for a PROGRAM-ID.
     *
     * <p>The name is upper-cased, characters other than {@code A-Z}, {@code 0-9}, and {@code _}
     * become {@code _}, and a leading digit is prefixed with {@code P_}.
     *
     * @param programId the PROGRAM-ID
     * @return the Java class name
     */
    public static String generatedClassName(String programId) {
        String className = programId.toUpperCase(Locale.ROOT)
                .replaceAll("[^A-Z0-9_]", "_");
        if (className.isEmpty()) {
            className = "PROGRAM";
        }
        if (Character.isDigit(className.charAt(0))) {
            className = "P_" + className;
        }
        return className;
    }

    /**
     * Compiles a COBOL source file with the modern UTF-8 encoding profile and no copybook paths.
     *
     * @param source the COBOL source file
     * @param outputDirectory the output directory; generated Java goes to {@code generated} and
     *     class files to {@code classes} below it
     * @return the compilation result
     * @throws CompilerException if the source cannot be read, parsed, analyzed, or compiled
     */
    public CompilationResult compile(Path source, Path outputDirectory) {
        return compile(source, outputDirectory, EncodingContext.modernUtf8());
    }

    /**
     * Compiles a COBOL source file with no copybook paths.
     *
     * @param source the COBOL source file
     * @param outputDirectory the output directory; generated Java goes to {@code generated} and
     *     class files to {@code classes} below it
     * @param encodingContext the encoding profile of the generated programs
     * @return the compilation result
     * @throws CompilerException if the source cannot be read, parsed, analyzed, or compiled
     */
    public CompilationResult compile(
            Path source, Path outputDirectory, EncodingContext encodingContext) {
        return compile(source, outputDirectory, encodingContext, List.of());
    }

    /**
     * Compiles a COBOL source file, which may contain several programs, to Java sources and class
     * files. The result describes the first program in the file.
     *
     * @param source the COBOL source file
     * @param outputDirectory the output directory; generated Java goes to {@code generated} and
     *     class files to {@code classes} below it
     * @param encodingContext the encoding profile of the generated programs
     * @param copybookPaths the directories searched for {@code COPY} members
     * @return the compilation result
     * @throws CompilerException if the source cannot be read, parsed, analyzed, or compiled
     */
    public CompilationResult compile(
            Path source,
            Path outputDirectory,
            EncodingContext encodingContext,
            List<Path> copybookPaths) {
        List<SourceLine> lines = new SourceReader(copybookPaths).read(source);
        lines = new SourceReplacer().apply(lines);
        Path sourcePath = source.toAbsolutePath().normalize();
        Set<Path> copybookFiles = new LinkedHashSet<>();
        for (SourceLine line : lines) {
            String sourceFile = line.sourceFile();
            if (sourceFile == null || sourceFile.startsWith("<")) {
                continue;
            }
            Path dependency = Path.of(sourceFile).toAbsolutePath().normalize();
            if (!dependency.equals(sourcePath)) {
                copybookFiles.add(dependency);
            }
        }
        List<Ast.Program> programs = new Parser(new Lexer().lex(lines)).parseAll();
        Set<String> programIds = new HashSet<>();
        Map<String, Ast.Program> programsById = new java.util.LinkedHashMap<>();
        Map<String, List<Ast.DataItem>> globalsByProgram = new java.util.LinkedHashMap<>();
        Map<String, List<Ast.FileDefinition>> filesByProgram = new java.util.LinkedHashMap<>();
        Map<Ast.Program, List<Ast.DataItem>> inheritedByProgram =
                new java.util.IdentityHashMap<>();
        Map<Ast.Program, List<Ast.FileDefinition>> inheritedFilesByProgram =
                new java.util.IdentityHashMap<>();
        for (Ast.Program program : programs) {
            programsById.put(program.programId().toUpperCase(Locale.ROOT), program);
        }
        for (Ast.Program program : programs) {
            if (!programIds.add(program.programId().toUpperCase(Locale.ROOT))) {
                throw new CompilerException(
                        "Duplicate PROGRAM-ID in source: " + program.programId());
            }
            String programId = program.programId().toUpperCase(Locale.ROOT);
            List<Ast.DataItem> inherited = new ArrayList<>();
            List<Ast.FileDefinition> inheritedFiles = new ArrayList<>();
            String ancestorId = program.parentProgramId() == null
                    ? null : program.parentProgramId().toUpperCase(Locale.ROOT);
            while (ancestorId != null) {
                inherited.addAll(globalsByProgram.getOrDefault(ancestorId, List.of()));
                inheritedFiles.addAll(filesByProgram.getOrDefault(ancestorId, List.of()));
                Ast.Program ancestor = programsById.get(ancestorId);
                ancestorId = ancestor == null || ancestor.parentProgramId() == null
                        ? null : ancestor.parentProgramId().toUpperCase(Locale.ROOT);
            }
            inheritedByProgram.put(program, inherited);
            inheritedFilesByProgram.put(program, inheritedFiles);
            new SemanticAnalyzer().analyze(program, inherited, inheritedFiles);
            List<Ast.DataItem> ownGlobals = new ArrayList<>();
            for (Ast.DataItem item : program.dataItems()) {
                String key = item.sharedKey();
                if (key != null && key.startsWith(programId + ":")) {
                    ownGlobals.add(item);
                }
            }
            if (!ownGlobals.isEmpty()) {
                globalsByProgram.put(programId, ownGlobals);
            }
            List<Ast.FileDefinition> ownFiles = program.files().stream()
                    .filter(Ast.FileDefinition::global)
                    .toList();
            if (!ownFiles.isEmpty()) {
                filesByProgram.put(programId, ownFiles);
            }
        }

        Path generatedDirectory = outputDirectory.resolve("generated");
        Path classesDirectory = outputDirectory.resolve("classes");
        try {
            Files.createDirectories(generatedDirectory);
            Files.createDirectories(classesDirectory);
        } catch (IOException e) {
            throw new CompilerException("Cannot create compiler output directory", e);
        }

        JavaEmitter emitter = new JavaEmitter();
        List<Path> javaFiles = new ArrayList<>();
        List<String> classNameList = new ArrayList<>();
        List<Path> generatedJavaFiles = new ArrayList<>();
        List<GeneratedSource> generatedSources = new ArrayList<>();
        GeneratedSource main = null;
        for (Ast.Program program : programs) {
            GeneratedSource generated = emitter.emit(
                    program, generatedDirectory, encodingContext,
                    inheritedByProgram.getOrDefault(program, List.of()),
                    inheritedFilesByProgram.getOrDefault(program, List.of()));
            generatedSources.add(generated);
            if (main == null) {
                main = generated;
            }
            classNameList.addAll(generated.classNames());
            generatedJavaFiles.add(generated.javaFile());
            generatedJavaFiles.addAll(generated.additionalFiles());
            javaFiles.add(generated.javaFile());
            javaFiles.addAll(generated.additionalFiles());
        }
        new JavaSourceCompiler().compile(javaFiles, classesDirectory);
        applySourceDebugInfo(generatedSources, classesDirectory);
        CompilerListing listing = CompilerListing.build(
                programs.get(0), source, lines, main.javaFile());
        CrossReference crossReference = CrossReference.build(programs.get(0));

        return new CompilationResult(
                programs.get(0).programId(),
                main.className(),
                source,
                main.javaFile(),
                classesDirectory,
                main.sourceMap(),
                listing,
                crossReference,
                classNameList,
                generatedJavaFiles,
                List.copyOf(copybookFiles));
    }

    private static void applySourceDebugInfo(
            List<GeneratedSource> sources, Path classesDirectory) {
        for (GeneratedSource generated : sources) {
            String smap = SmapGenerator.generate(generated.sourceMap());
            if (smap == null) {
                continue;
            }
            Path classFile = classesDirectory.resolve(
                    generated.className().replace('.', '/') + ".class");
            if (!Files.isRegularFile(classFile)) {
                continue;
            }
            try {
                ClassDebugInfo.addSourceDebugExtension(classFile, smap);
            } catch (IOException e) {
                throw new CompilerException(
                        "Cannot add source debug information to " + classFile, e);
            }
        }
    }
}
