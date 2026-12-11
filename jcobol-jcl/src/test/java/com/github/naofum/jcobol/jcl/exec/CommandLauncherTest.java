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
package com.github.naofum.jcobol.jcl.exec;

import com.github.naofum.jcobol.jcl.JclExpander;
import com.github.naofum.jcobol.jcl.ProcedureLibrary;
import com.github.naofum.jcobol.jcl.utility.Utilities;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CommandLauncherTest {

    private static final boolean WINDOWS =
            System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");

    /** A Java program run with the single-file source launcher, so the test works on every OS. */
    private static final String PROBE = String.join("\n",
            "import java.nio.file.*;",
            "public class Probe {",
            "    public static void main(String[] args) throws Exception {",
            "        if (args[0].equals(\"sleep\")) { Thread.sleep(60_000); }",
            "        if (args[0].equals(\"sjis\")) {",
            "            System.out.write(\"\\u65e5\\u672c\\u8a9e\\n\".getBytes(\"MS932\"));",
            "            System.out.flush();",
            "            System.exit(0);",
            "        }",
            "        for (int i = 1; i < args.length; i++) { System.out.println(\"arg:\" + args[i]); }",
            "        System.out.println(\"in-size:\" + Files.size(Path.of(System.getenv(\"DD_IN\"))));",
            "        System.out.println(\"step:\" + System.getenv(\"JCOBOL_STEPNAME\") + \"/\"",
            "                + System.getenv(\"JCOBOL_JOBID\") + \"/\" + System.getenv(\"GREETING\"));",
            "        var in = new java.io.BufferedReader(new java.io.InputStreamReader(System.in));",
            "        for (String line = in.readLine(); line != null; line = in.readLine()) {",
            "            System.out.println(\"stdin:\" + line);",
            "        }",
            "        Files.writeString(Path.of(System.getenv(\"DD_OUT\")), \"written\");",
            "        System.err.println(\"warning\");",
            "        System.exit(3);",
            "    }",
            "}",
            "");

    @TempDir
    private Path directory;

    private Path probe;
    private final Properties registry = new Properties();

    @BeforeEach
    void setUp() throws IOException {
        probe = directory.resolve("Probe.java");
        Files.writeString(probe, PROBE, StandardCharsets.UTF_8);
        String java = ProcessHandle.current().info().command().orElse("java");
        registry.setProperty("PROBE.command", java);
        registry.setProperty("PROBE.args", "\"" + probe + "\" echo ${PARM} ${STEPNAME}");
        registry.setProperty("PROBE.env.GREETING", "hello");
        registry.setProperty("PROBETXT.command", java);
        registry.setProperty("PROBETXT.args", "\"" + probe + "\" echo");
        registry.setProperty("PROBETXT.records", "text");
        registry.setProperty("SLOW.command", java);
        registry.setProperty("SLOW.args", "\"" + probe + "\" sleep");
        registry.setProperty("SLOW.timeout", "2");
        registry.setProperty("BROKEN.command", "no-such-program-for-jcobol");
        registry.setProperty("SJIS.command", java);
        registry.setProperty("SJIS.args", "\"" + probe + "\" sjis");
        registry.setProperty("SJIS.encoding", "MS932");
        registry.setProperty("SJIS.log", "none");
    }

    private JobResult run(String... lines) throws IOException {
        JobRunner.Options options = new JobRunner.Options(
                directory.resolve("datasets"), directory.resolve("work"), List.of(), StandardCharsets.UTF_8,
                Clock.fixed(Instant.parse("2026-12-11T01:02:03Z"), ZoneOffset.UTC));
        return new JobRunner(options, List.of(CommandLauncher.of(registry, directory), new Utilities()))
                .run(new JclExpander(ProcedureLibrary.none()).expand(String.join("\n", lines) + "\n", "JOB"));
    }

    private static List<String> spool(JobResult result, String name) throws IOException {
        return Files.readAllLines(result.directory().resolve(name), StandardCharsets.UTF_8);
    }

    private static String inStreamJob(String program) {
        return String.join("\n",
                "//MYJOB JOB",
                "//S1 EXEC PGM=" + program + ",PARM='A B'",
                "//IN DD *",
                "LINE1",
                "LINE2",
                "/*",
                "//SYSIN DD *",
                "INPUT1",
                "/*",
                "//OUT DD DSN=MY.OUT,DISP=(NEW,CATLG)",
                "//S2 EXEC PGM=IEFBR14,COND=(3,NE,S1)");
    }

    @Test
    void runsRegisteredCommandWithDdFilesParmAndStandardStreams() throws IOException {
        JobResult result = run(inStreamJob("PROBE"));

        assertThat(result.steps()).extracting(StepResult::status)
                .containsExactly(StepResult.Status.EXECUTED, StepResult.Status.EXECUTED);
        assertThat(result.steps().get(0).returnCode()).isEqualTo(3);
        assertThat(spool(result, "S1.STDOUT")).containsExactly(
                "arg:A B", "arg:S1", "in-size:160", "step:S1/JOB00001/hello", "stdin:INPUT1");
        assertThat(spool(result, "S1.STDERR")).containsExactly("warning");
        assertThat(directory.resolve("datasets").resolve("MY.OUT")).hasContent("written");
    }

    @Test
    void passesInStreamDataAsTextLinesWhenConfigured() throws IOException {
        JobResult result = run(inStreamJob("PROBETXT"));

        int expected = 2 * ("LINE1".length() + System.lineSeparator().length());
        assertThat(spool(result, "S1.STDOUT")).contains("in-size:" + expected);
    }

    @Test
    void endsStepsThatCannotStartOrExceedTheirTimeLimit() throws IOException {
        JobResult result = run(
                "//MYJOB JOB",
                "//S1 EXEC PGM=BROKEN",
                "//S2 EXEC PGM=SLOW,COND=EVEN",
                "//IN DD DUMMY",
                "//OUT DD DUMMY");

        assertThat(result.steps()).extracting(StepResult::abendCode).containsExactly("S806", "S322");
    }

    @Test
    void appliesExecTimeLimit() {
        assertThat(JobRunner.timeLimit(new JclExpander(ProcedureLibrary.none())
                .expand("//J JOB\n//S1 EXEC PGM=X,TIME=(1,30)\n", "JOB").steps().get(0)))
                .hasSeconds(90);
        assertThat(JobRunner.timeLimit(new JclExpander(ProcedureLibrary.none())
                .expand("//J JOB\n//S1 EXEC PGM=X,TIME=1440\n", "JOB").steps().get(0))).isNull();
    }

    @Test
    void runsBpxbatchOnlyWhenEnabled() throws IOException {
        JobResult disabled = run("//MYJOB JOB", "//S1 EXEC PGM=BPXBATCH,PARM='SH echo hello'");
        assertThat(disabled.steps().get(0).abendCode()).isEqualTo("S806");

        registry.setProperty("BPXBATCH.enabled", "true");
        String variable = WINDOWS ? "%COLOR%" : "$COLOR";
        String program = WINDOWS ? "PGM cmd.exe /c echo direct" : "PGM /bin/echo direct";
        JobResult result = run(
                "//MYJOB JOB",
                "//S1 EXEC PGM=BPXBATCH,PARM='SH echo hello'",
                "//STDOUT DD SYSOUT=*",
                "//S2 EXEC PGM=BPXBATCH,PARM='SH exit 5'",
                "//S3 EXEC PGM=BPXBATCH",
                "//STDPARM DD *",
                "SH echo",
                variable,
                "/*",
                "//STDENV DD *",
                "COLOR=blue",
                "/*",
                "//S4 EXEC PGM=BPXBATCH,PARM='" + program + "'");

        assertThat(result.steps()).extracting(StepResult::returnCode).containsExactly(0, 5, 0, 0);
        assertThat(spool(result, "S1.STDOUT")).containsExactly("hello");
        assertThat(spool(result, "S3.STDOUT")).containsExactly("blue");
        assertThat(spool(result, "S4.STDOUT")).containsExactly("direct");
    }

    @Test
    void convertsOutputFromTheProcessEncodingAndLogsCommands() throws IOException {
        JobResult result = run(
                "//MYJOB JOB",
                "//S1 EXEC PGM=SJIS",
                "//S2 EXEC PGM=SJIS",
                "//STDOUT DD DSN=MY.TEXT,DISP=(NEW,CATLG)",
                "//S3 EXEC PGM=PROBE",
                "//IN DD DUMMY",
                "//OUT DD DUMMY");

        assertThat(spool(result, "S1.STDOUT")).containsExactly("\u65e5\u672c\u8a9e");
        assertThat(directory.resolve("datasets").resolve("MY.TEXT"))
                .hasContent("\u65e5\u672c\u8a9e");
        List<String> messages = Files.readAllLines(result.directory().resolve("JESYSMSG"));
        assertThat(messages).noneMatch(line -> line.contains("JCB001I SJIS"));
        assertThat(messages).anyMatch(line -> line.startsWith("JCB001I PROBE STARTED - ")
                && line.contains("Probe.java") && line.endsWith(" echo S3"));
        assertThat(messages).contains("JCB002I PROBE ENDED - EXIT CODE 3");
    }

    @Test
    void rejectsBatchFiles() {
        Properties batch = new Properties();
        batch.setProperty("RUN.command.windows", "scripts\\run.cmd");
        batch.setProperty("RUN.command", "run.sh");
        assertThatThrownBy(() -> CommandLauncher.of(batch, directory))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("batch file");
    }

    @Test
    void validatesTheRegistry() {
        Properties bad = new Properties();
        bad.setProperty("TOOLONGNAME.command", "x");
        assertThatThrownBy(() -> CommandLauncher.of(bad, directory))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Invalid program name");
        Properties missing = new Properties();
        missing.setProperty("X.args", "a");
        assertThatThrownBy(() -> CommandLauncher.of(missing, directory))
                .hasMessageContaining("has no command");
        assertThat(CommandLauncher.tokens("a \"b c\" 'd e' f")).containsExactly("a", "b c", "d e", "f");
    }
}
