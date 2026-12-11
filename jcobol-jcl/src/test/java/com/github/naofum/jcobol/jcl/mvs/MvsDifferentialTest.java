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
package com.github.naofum.jcobol.jcl.mvs;

import com.github.naofum.jcobol.jcl.JclExpander;
import com.github.naofum.jcobol.jcl.ProcedureLibrary;
import com.github.naofum.jcobol.jcl.exec.JobResult;
import com.github.naofum.jcobol.jcl.exec.JobRunner;
import com.github.naofum.jcobol.jcl.utility.Utilities;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs each job in {@code tools/mvs/cases} with the JCOBOL runner and compares its transcript with
 * the one recorded from MVS 3.8j by {@link MvsRecorder}.
 */
class MvsDifferentialTest {

    /** System libraries that exist on MVS and that the cases refer to. */
    private static final List<String> SYSTEM_LIBRARIES = List.of("SYS1.SORTLIB", "SYS1.MACLIB");

    @TempDir
    private Path directory;

    @TestFactory
    Stream<DynamicTest> matchesMvs() throws Exception {
        List<Path> cases;
        try (Stream<Path> files = Files.list(MvsCases.directory())) {
            cases = files.filter(file -> file.getFileName().toString().endsWith(".jcl")).sorted().toList();
        }
        assertThat(cases).isNotEmpty();
        return cases.stream().map(job -> DynamicTest.dynamicTest(job.getFileName().toString(), () -> {
            Path expected = job.resolveSibling(job.getFileName().toString().replaceFirst("\\.jcl$", ".expected"));
            assertThat(expected).as("recorded MVS transcript").exists();
            Path root = directory.resolve(job.getFileName().toString());
            for (String library : SYSTEM_LIBRARIES) {
                Files.createDirectories(root.resolve("datasets").resolve(library));
            }
            JobRunner.Options options = new JobRunner.Options(
                    root.resolve("datasets"), root.resolve("work"), List.of(), StandardCharsets.UTF_8,
                    Clock.fixed(Instant.parse("2026-12-11T01:02:03Z"), ZoneOffset.UTC));
            String jcl = Files.readString(job, StandardCharsets.US_ASCII);
            JobResult result = new JobRunner(options, List.of(new Utilities()))
                    .run(new JclExpander(ProcedureLibrary.none()).expand(jcl, job.toString()));
            String actual = Transcript.fromLocal(result);
            Path actualFile = Path.of("build", "mvs", job.getFileName().toString().replaceFirst("\\.jcl$", ".actual"));
            Files.createDirectories(actualFile.getParent());
            Files.writeString(actualFile, actual, StandardCharsets.UTF_8);
            assertThat(actual)
                    .isEqualTo(Files.readString(expected, StandardCharsets.UTF_8).replace("\r\n", "\n"));
        }));
    }
}
