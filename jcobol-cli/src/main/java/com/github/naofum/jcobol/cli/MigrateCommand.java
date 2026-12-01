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

import com.github.naofum.jcobol.compiler.migrate.CharsetMigrator;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

import java.nio.charset.Charset;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

/**
 * Converts text files from a legacy character set to UTF-8 (or another charset).
 */
@Command(name = "migrate", description = "Convert text files between character sets")
public final class MigrateCommand implements Callable<Integer> {

    @Parameters(index = "0..*", arity = "1..*", paramLabel = "SOURCE", description = "Source files")
    private List<Path> sources = new ArrayList<>();

    @Option(
            names = {"-d", "--output-dir"},
            defaultValue = "build/migrated",
            description = "Output directory (default: build/migrated)")
    private Path outputDirectory;

    @Option(
            names = "--from",
            defaultValue = "MS932",
            description = "Source charset (default: MS932)")
    private String from;

    @Option(
            names = "--to",
            defaultValue = "UTF-8",
            description = "Target charset (default: UTF-8)")
    private String to;

    @Override
    public Integer call() {
        try {
            Charset sourceCharset = Charset.forName(from);
            Charset targetCharset = Charset.forName(to);
            CharsetMigrator migrator = new CharsetMigrator();
            for (Path source : sources) {
                Path output = migrator.migrate(
                        source, outputDirectory, sourceCharset, targetCharset);
                System.out.println("migrated: " + source + " -> " + output);
            }
            return 0;
        } catch (RuntimeException e) {
            System.err.println("jcobol: " + e.getMessage());
            return 1;
        }
    }
}
