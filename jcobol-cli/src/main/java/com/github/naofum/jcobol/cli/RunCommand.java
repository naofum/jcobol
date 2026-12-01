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
import com.github.naofum.jcobol.runtime.CobolProgram;
import com.github.naofum.jcobol.runtime.CobolRuntime;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

/**
 * Compiles and immediately runs one COBOL source file.
 */
@Command(name = "run", description = "Compile and run a COBOL source file")
public final class RunCommand implements Callable<Integer> {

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
            names = "--sub",
            paramLabel = "SOURCE",
            description = "COBOL subprogram compiled into the same output directory (repeatable)")
    private List<Path> subprograms = new ArrayList<>();

    @Option(
            names = "--sql-url",
            paramLabel = "JDBC_URL",
            description = "JDBC URL for EXEC SQL (default: COB_SQL_URL)")
    private String sqlUrl;

    @Option(
            names = "--sql-user",
            paramLabel = "USER",
            description = "JDBC user for EXEC SQL (default: COB_SQL_USER)")
    private String sqlUser;

    @Option(
            names = "--sql-password",
            paramLabel = "PASSWORD",
            description = "JDBC password for EXEC SQL (default: COB_SQL_PASSWORD)")
    private String sqlPassword;

    @Option(
            names = "--sql-driver",
            paramLabel = "CLASS",
            description = "JDBC driver class (default: COB_SQL_DRIVER)")
    private String sqlDriver;

    @Option(
            names = "--sql-autocommit",
            arity = "0..1",
            fallbackValue = "true",
            description = "Enable JDBC auto-commit (default: true)")
    private Boolean sqlAutoCommit;

    @Option(
            names = "--sql-dialect",
            paramLabel = "DIALECT",
            description = "SQLCODE dialect: auto, generic, db2, oracle, h2 (default: auto)")
    private String sqlDialect;

    @Parameters(
            index = "1..*",
            arity = "0..*",
            paramLabel = "ARG",
            description = "Command-line arguments passed to the program")
    private List<String> arguments = new ArrayList<>();

    @Override
    public Integer call() {
        try {
            EncodingContext encodingContext =
                    legacy ? EncodingContext.legacyCp932() : EncodingContext.modernUtf8();
            JcobolCompiler compiler = new JcobolCompiler();
            for (Path subprogram : subprograms) {
                compiler.compile(subprogram, outputDirectory, encodingContext);
            }
            CompilationResult result = compiler.compile(source, outputDirectory, encodingContext);
            if (sqlUrl != null) {
                com.github.naofum.jcobol.runtime.SqlRuntime.configure(
                        sqlUrl, sqlUser, sqlPassword, sqlDriver, sqlAutoCommit);
            }
            if (sqlDialect != null) {
                com.github.naofum.jcobol.runtime.SqlRuntime.configureDialect(
                        sqlDialect);
            }
            CobolRuntime.setCommandLine(arguments.toArray(String[]::new));
            int returnCode;
            try (CobolProgram program = CobolRuntime.load(result.classesDir(), result.programId())) {
                program.run();
                returnCode = program.returnCode();
            }
            return returnCode;
        } catch (RuntimeException e) {
            System.err.println("jcobol: " + e.getMessage());
            return 1;
        }
    }
}
