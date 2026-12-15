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
package io.github.naofum.jcobol.cli;

import io.github.naofum.jcobol.jcl.JclDd;
import io.github.naofum.jcobol.jcl.JclException;
import io.github.naofum.jcobol.jcl.JclExpander;
import io.github.naofum.jcobol.jcl.JclJob;
import io.github.naofum.jcobol.jcl.JclStep;
import io.github.naofum.jcobol.jcl.ProcedureLibrary;
import io.github.naofum.jcobol.jcl.exec.CobolProgramLauncher;
import io.github.naofum.jcobol.jcl.exec.CommandLauncher;
import io.github.naofum.jcobol.jcl.exec.SysoutOutput;
import io.github.naofum.jcobol.jcl.exec.JobResult;
import io.github.naofum.jcobol.jcl.exec.JobRunner;
import io.github.naofum.jcobol.jcl.exec.ProgramLauncher;
import io.github.naofum.jcobol.jcl.utility.Utilities;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;
import picocli.CommandLine.Model.CommandSpec;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

/**
 * JCL job commands.
 */
@Command(
        name = "job",
        description = "Work with MVS-compatible JCL jobs",
        subcommands = {JobCommand.Run.class, JobCommand.Expand.class})
public final class JobCommand implements Runnable {

    @Spec
    private CommandSpec spec;

    @Override
    public void run() {
        spec.commandLine().usage(System.out);
    }

    /** Runs a job and prints its job log. */
    @Command(name = "run", description = "Run a job: COND, DISP, datasets, COBOL programs, utilities")
    public static final class Run implements Callable<Integer> {

        @Parameters(index = "0", paramLabel = "JOB", description = "JCL job file")
        private Path job;

        @Option(
                names = "--datasets",
                paramLabel = "DIR",
                defaultValue = "datasets",
                description = "Dataset root directory (default: datasets)")
        private Path datasets;

        @Option(
                names = "--work",
                paramLabel = "DIR",
                defaultValue = "work",
                description = "Directory for job output (default: work)")
        private Path work;

        @Option(
                names = "--proclib",
                paramLabel = "DIR",
                description = "Procedure library directory (repeatable, searched in order)")
        private List<Path> procedureLibraries = new ArrayList<>();

        @Option(
                names = "--programs",
                paramLabel = "DIR",
                description = "Directory or JAR of compiled programs (repeatable), after STEPLIB/JOBLIB")
        private List<Path> programs = new ArrayList<>();

        @Option(
                names = "--commands",
                paramLabel = "FILE",
                description = "Registry of external commands (and BPXBATCH) that EXEC PGM= may run")
        private Path commands;

        @Option(
                names = "--sysout",
                paramLabel = "FILE",
                description = "SYSOUT routing: writers (such as PDF) by output class, run after the job")
        private Path sysout;

        @Option(
                names = "--legacy",
                description = "Use CP932 for record data such as in-stream data")
        private boolean legacy;

        @Override
        public Integer call() {
            try {
                String text = Files.readString(job, StandardCharsets.UTF_8);
                JclJob expanded = new JclExpander(ProcedureLibrary.directories(procedureLibraries))
                        .expand(text, job.toString());
                JobRunner.Options options = new JobRunner.Options(
                        datasets, work, programs,
                        legacy ? Charset.forName("Windows-31J") : StandardCharsets.UTF_8,
                        Clock.systemDefaultZone());
                List<ProgramLauncher> launchers = new ArrayList<>();
                launchers.add(new CobolProgramLauncher());
                if (commands != null) {
                    launchers.add(CommandLauncher.load(commands));
                }
                launchers.add(new Utilities());
                SysoutOutput output = sysout == null ? SysoutOutput.none() : SysoutOutput.load(sysout);
                JobResult result = new JobRunner(options, launchers, output).run(expanded);
                for (String log : List.of("JESMSGLG", "JESYSMSG")) {
                    Files.readAllLines(result.directory().resolve(log), StandardCharsets.UTF_8)
                            .forEach(System.out::println);
                }
                System.out.println();
                System.out.println("Job output: " + result.directory());
                return result.exitCode();
            } catch (JclException e) {
                System.err.println("jcobol: JCL error: " + e.getMessage());
                return JobResult.FAILURE_EXIT_CODE;
            } catch (IOException | RuntimeException e) {
                System.err.println("jcobol: " + e.getMessage());
                return JobResult.FAILURE_EXIT_CODE;
            }
        }
    }

    /** Expands a job like TYPRUN=SCAN and prints the expanded JCL and its steps. */
    @Command(name = "expand", description = "Expand procedures and print the job (no execution)")
    public static final class Expand implements Callable<Integer> {

        @Parameters(index = "0", paramLabel = "JOB", description = "JCL job file")
        private Path job;

        @Option(
                names = "--proclib",
                paramLabel = "DIR",
                description = "Procedure library directory (repeatable, searched in order)")
        private List<Path> procedureLibraries = new ArrayList<>();

        @Override
        public Integer call() {
            try {
                String text = Files.readString(job, StandardCharsets.UTF_8);
                JclJob expanded = new JclExpander(ProcedureLibrary.directories(procedureLibraries))
                        .expand(text, job.toString());
                print(expanded, System.out);
                return 0;
            } catch (JclException e) {
                System.err.println("jcobol: JCL error: " + e.getMessage());
                return 8;
            } catch (IOException | RuntimeException e) {
                System.err.println("jcobol: " + e.getMessage());
                return 1;
            }
        }

        static void print(JclJob job, PrintStream out) {
            job.listing().forEach(out::println);
            out.println();
            out.println("JOB " + job.name() + ": " + job.steps().size() + " step(s)");
            for (JclStep step : job.steps()) {
                String program = step.program() == null ? "" : step.program();
                String procedure = step.procName() == null ? "" : "  (PROC " + step.procName() + ")";
                out.println(String.format("  %-17s PGM=%-8s%s", step.displayName(), program, procedure)
                        .stripTrailing());
                for (JclDd dd : step.dds()) {
                    for (int index = 0; index < dd.parts().size(); index++) {
                        JclDd.Part part = dd.parts().get(index);
                        String label = index == 0 ? dd.name() : "";
                        String data = part.data().isEmpty()
                                ? ""
                                : "  [" + part.data().size() + " record(s)]";
                        out.printf("    %-8s %s%s%n", label, part.parameters().toText(), data);
                    }
                }
            }
        }
    }
}
