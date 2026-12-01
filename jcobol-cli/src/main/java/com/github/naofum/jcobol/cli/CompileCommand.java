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
package com.github.naofum.jcobol.cli;

import com.github.naofum.jcobol.compiler.CompilationResult;
import com.github.naofum.jcobol.compiler.JcobolCompiler;
import com.github.naofum.jcobol.encoding.EncodingContext;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.Callable;

/**
 * Compiles one COBOL source file to Java source and JVM class files.
 */
@Command(name = "compile", description = "Compile a COBOL source file")
public final class CompileCommand implements Callable<Integer> {

    @Parameters(index = "0", paramLabel = "SOURCE", description = "COBOL source file")
    private Path source;

    @Option(
            names = {"-d", "--output-dir"},
            defaultValue = "build/jcobol",
            description = "Output directory (default: build/jcobol)")
    private Path outputDirectory;

    @Option(
            names = "--legacy",
            description = "Use the CP932 legacy encoding profile for data items")
    private boolean legacy;

    @Option(
            names = "--source-map",
            paramLabel = "FILE",
            description = "Write a JSON source map to FILE")
    private Path sourceMap;

    @Option(
            names = "--listing",
            paramLabel = "FILE",
            description = "Write a text compiler listing to FILE")
    private Path listing;

    @Option(
            names = "--listing-format",
            defaultValue = "auto",
            description = "Listing format: auto, text, html (default: auto)")
    private String listingFormat;

    @Option(
            names = "--xref",
            paramLabel = "FILE",
            description = "Write a text cross-reference to FILE")
    private Path crossReference;

    @Option(
            names = "--xref-format",
            defaultValue = "auto",
            description = "Cross-reference format: auto, text, html (default: auto)")
    private String crossReferenceFormat;

    @Override
    public Integer call() {
        try {
            CompilationResult result = new JcobolCompiler().compile(
                    source,
                    outputDirectory,
                    legacy ? EncodingContext.legacyCp932() : EncodingContext.modernUtf8());
            System.out.println("program:   " + result.programId());
            System.out.println("generated: " + result.generatedJava());
            System.out.println("classes:   " + result.classesDir());
            if (sourceMap != null) {
                result.sourceMap().write(sourceMap);
                System.out.println("sourceMap: " + sourceMap);
            }
            if (listing != null && result.listing() != null) {
                writeReport(listing,
                        isHtml(listing, listingFormat)
                                ? result.listing().toHtml()
                                : result.listing().toText());
                System.out.println("listing:   " + listing);
            }
            if (crossReference != null && result.crossReference() != null) {
                writeReport(crossReference,
                        isHtml(crossReference, crossReferenceFormat)
                                ? result.crossReference().toHtml()
                                : result.crossReference().toText());
                System.out.println("xref:      " + crossReference);
            }
            return 0;
        } catch (RuntimeException e) {
            System.err.println("jcobol: " + e.getMessage());
            return 1;
        } catch (java.io.IOException e) {
            System.err.println("jcobol: " + e.getMessage());
            return 1;
        }
    }

    private static boolean isHtml(Path path, String format) {
        String value = format == null ? "auto" : format.trim().toLowerCase(Locale.ROOT);
        if (value.equals("html")) {
            return true;
        }
        if (value.equals("text")) {
            return false;
        }
        String name = path.toString().toLowerCase(Locale.ROOT);
        return name.endsWith(".html") || name.endsWith(".htm");
    }

    private static void writeReport(Path path, String text)
            throws java.io.IOException {
        Path parent = path.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.writeString(path, text, StandardCharsets.UTF_8);
    }
}
