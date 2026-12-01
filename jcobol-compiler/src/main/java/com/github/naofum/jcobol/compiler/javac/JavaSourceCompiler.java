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
package com.github.naofum.jcobol.compiler.javac;

import com.github.naofum.jcobol.compiler.CompilerException;
import com.github.naofum.jcobol.encoding.EncodingContext;
import com.github.naofum.jcobol.runtime.CobolRuntime;

import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.StandardLocation;
import javax.tools.ToolProvider;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * Compiles generated Java source to JVM class files through the JDK compiler API.
 */
public final class JavaSourceCompiler {

    public void compile(Path javaFile, Path classesDirectory) {
        compile(List.of(javaFile), classesDirectory);
    }

    public void compile(List<Path> javaFiles, Path classesDirectory) {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            throw new CompilerException(
                    "No system Java compiler is available. Run JCOBOL with a JDK, not a JRE.");
        }

        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        try (StandardJavaFileManager fileManager = compiler.getStandardFileManager(
                diagnostics, Locale.ROOT, StandardCharsets.UTF_8)) {
            java.nio.file.Files.createDirectories(classesDirectory);
            fileManager.setLocationFromPaths(StandardLocation.CLASS_OUTPUT, List.of(classesDirectory));

            Iterable<? extends JavaFileObject> units =
                    fileManager.getJavaFileObjectsFromPaths(javaFiles);
            List<String> options = new ArrayList<>();
            options.add("--release");
            options.add("17");
            options.add("-encoding");
            options.add("UTF-8");
            options.add("-classpath");
            options.add(compileClasspath());

            boolean success = compiler.getTask(
                    null, fileManager, diagnostics, options, null, units).call();
            if (!success) {
                String errors = diagnostics.getDiagnostics().stream()
                        .filter(diagnostic -> diagnostic.getKind() == Diagnostic.Kind.ERROR)
                        .map(diagnostic -> "  line " + diagnostic.getLineNumber()
                                + ": " + diagnostic.getMessage(Locale.ROOT))
                        .collect(Collectors.joining("\n"));
                throw new CompilerException(
                        "javac failed for " + javaFiles + ":\n" + errors);
            }
        } catch (IOException e) {
            throw new CompilerException("Cannot compile generated Java source", e);
        }
    }

    private static String compileClasspath() {
        LinkedHashSet<String> entries = new LinkedHashSet<>();
        String property = System.getProperty("java.class.path");
        if (property != null) {
            for (String entry : property.split(File.pathSeparator)) {
                if (!entry.isBlank()) {
                    entries.add(entry);
                }
            }
        }
        addCodeSource(entries, JavaSourceCompiler.class);
        addCodeSource(entries, CobolRuntime.class);
        addCodeSource(entries, EncodingContext.class);
        return String.join(File.pathSeparator, entries);
    }

    private static void addCodeSource(
            LinkedHashSet<String> entries, Class<?> type) {
        var source = type.getProtectionDomain().getCodeSource();
        if (source == null || source.getLocation() == null) {
            return;
        }
        try {
            entries.add(Path.of(source.getLocation().toURI()).toString());
        } catch (java.net.URISyntaxException ignored) {
            // Ignore malformed code source locations.
        }
    }
}
