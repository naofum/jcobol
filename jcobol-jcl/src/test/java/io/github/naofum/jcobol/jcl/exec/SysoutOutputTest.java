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
package io.github.naofum.jcobol.jcl.exec;

import io.github.naofum.jcobol.jcl.JclExpander;
import io.github.naofum.jcobol.jcl.ProcedureLibrary;
import io.github.naofum.jcobol.jcl.utility.Utilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SysoutOutputTest {

    @TempDir
    private Path directory;

    /** Copies each dataset to {@code <spool>.out} and remembers what it was given. */
    private static final class Recorder implements SysoutWriter {
        private final List<SysoutDataset> datasets = new ArrayList<>();
        private final List<SysoutSettings> settings = new ArrayList<>();

        @Override
        public String name() {
            return "rec";
        }

        @Override
        public Path write(SysoutDataset sysout, SysoutSettings classSettings) throws IOException {
            if (sysout.ddName().equals("BAD")) {
                throw new IOException("printer jammed");
            }
            datasets.add(sysout);
            settings.add(classSettings);
            Path out = sysout.outputPath("out");
            Files.copy(sysout.path(), out);
            return out;
        }
    }

    private final Recorder recorder = new Recorder();

    private JobResult run(Properties routing, String... lines) throws IOException {
        StepProgram print = context -> {
            for (AllocatedDd dd : context.dds().values()) {
                if (dd.kind() == AllocatedDd.Kind.SYSOUT && !dd.name().equals("EMPTY")) {
                    Files.writeString(dd.path(), "LINE OF " + dd.name() + "\n");
                }
            }
            context.display().write("DISPLAYED\n".getBytes(StandardCharsets.UTF_8));
            return 0;
        };
        ProgramLauncher fake = (name, libraries) -> Optional.of(print);
        JobRunner.Options options = new JobRunner.Options(
                directory.resolve("datasets"), directory.resolve("work"), List.of(), StandardCharsets.UTF_8,
                Clock.fixed(Instant.parse("2026-12-16T01:02:03Z"), ZoneOffset.UTC));
        SysoutOutput output = SysoutOutput.of(routing, directory, List.of(recorder));
        String text = String.join("\n", lines) + "\n";
        return new JobRunner(options, List.of(fake, new Utilities()), output)
                .run(new JclExpander(ProcedureLibrary.none()).expand(text, "JOB"));
    }

    private static Properties properties(String... entries) {
        Properties properties = new Properties();
        for (int index = 0; index < entries.length; index += 2) {
            properties.setProperty(entries[index], entries[index + 1]);
        }
        return properties;
    }

    @Test
    void passesSysoutOfRoutedClassesToTheWriterAfterTheJob() throws IOException {
        JobResult result = run(properties("A.writer", "REC", "A.font", "fonts/ipag.ttf", "*.form", "greenbar",
                        "B.writer", "rec", "B.form", "plain", "*.copies", "1"),
                "//MYJOB JOB MSGCLASS=B",
                "//S1 EXEC PGM=PRINT",
                "//REPORT DD SYSOUT=(A,,INV1),FCB=STD1,COPIES=(2,(1,1)),",
                "//          DCB=(RECFM=FBA,LRECL=133)",
                "//ALL DD SYSOUT=*",
                "//HELD DD SYSOUT=H",
                "//EMPTY DD SYSOUT=A");

        assertThat(recorder.datasets).extracting(SysoutDataset::ddName).containsExactly("REPORT", "ALL", "SYSOUT");
        SysoutDataset report = recorder.datasets.get(0);
        assertThat(report.jobName()).isEqualTo("MYJOB");
        assertThat(report.jobId()).isEqualTo(result.jobId());
        assertThat(report.stepName()).isEqualTo("S1");
        assertThat(report.sysoutClass()).isEqualTo("A");
        assertThat(report.recordFormat()).isEqualTo("FBA");
        assertThat(report.recordLength()).isEqualTo(133);
        assertThat(report.parameter("FCB")).hasValue("STD1");
        assertThat(report.forms()).hasValue("INV1");
        assertThat(report.copies()).isEqualTo(2);
        assertThat(recorder.datasets.get(1).sysoutClass()).isEqualTo("B");
        SysoutDataset display = recorder.datasets.get(2);
        assertThat(display.sysoutClass()).isEqualTo("B");
        assertThat(display.parameters().isEmpty()).isTrue();
        assertThat(display.copies()).isEqualTo(1);
        assertThat(Files.readString(display.outputPath("out"))).isEqualTo("DISPLAYED\n");

        SysoutSettings a = recorder.settings.get(0);
        assertThat(a.values()).containsOnlyKeys("font", "form", "copies");
        assertThat(a.path("font")).hasValue(directory.resolve("fonts/ipag.ttf"));
        assertThat(recorder.settings.get(1).value("form")).hasValue("plain");
        assertThat(Files.readAllLines(result.directory().resolve("JESYSMSG"), StandardCharsets.UTF_8))
                .contains("JCB010I S1.REPORT CLASS A - WRITTEN BY REC TO S1.REPORT.out",
                        "JCB010I S1.SYSOUT CLASS B - WRITTEN BY REC TO S1.SYSOUT.out");
    }

    @Test
    void reportsWriterErrorsWithoutChangingTheJobResult() throws IOException {
        JobResult result = run(properties("A.writer", "rec"),
                "//MYJOB JOB",
                "//S1 EXEC PGM=PRINT",
                "//BAD DD SYSOUT=A",
                "//GOOD DD SYSOUT=A");

        assertThat(result.exitCode()).isZero();
        assertThat(recorder.datasets).extracting(SysoutDataset::ddName).containsExactly("GOOD", "SYSOUT");
        assertThat(Files.readAllLines(result.directory().resolve("JESYSMSG"), StandardCharsets.UTF_8))
                .contains("JCB011E S1.BAD CLASS A - NOT WRITTEN BY REC: printer jammed");
    }

    @Test
    void rejectsInvalidRoutings() {
        assertThatThrownBy(() -> SysoutOutput.of(properties("A.writer", "pdf"), directory, List.of(recorder)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Unknown SYSOUT writer pdf");
        assertThatThrownBy(() -> SysoutOutput.of(properties("AB.writer", "rec"), directory, List.of(recorder)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("AB.writer");
        assertThat(SysoutOutput.of(properties("*.form", "x"), directory, List.of(recorder)).isEmpty()).isTrue();
        assertThat(SysoutOutput.none().isEmpty()).isTrue();
    }

    @Test
    void loadsWritersWithTheServiceLoaderFromTheClassPathOfTheRoutingFile() throws IOException {
        Path file = directory.resolve("sysout.properties");
        Files.writeString(file, "classpath = missing.jar\nA.writer = rec\n");
        assertThatThrownBy(() -> SysoutOutput.load(file)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("missing.jar");

        Files.createDirectories(directory.resolve("writers"));
        Files.writeString(file, "classpath = writers\nA.writer = rec\n");
        assertThatThrownBy(() -> SysoutOutput.load(file)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unknown SYSOUT writer rec");

        Files.writeString(file, "# no writers\n*.form = plain\n");
        assertThat(SysoutOutput.load(file).isEmpty()).isTrue();
    }
}
