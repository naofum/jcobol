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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RecordsTest {

    @TempDir
    private Path directory;

    private static List<String> text(List<byte[]> records) {
        return records.stream().map(record -> new String(record, StandardCharsets.US_ASCII)).toList();
    }

    @Test
    void streamsEveryRecordFormat() throws IOException {
        List<byte[]> records = List.of("A".getBytes(StandardCharsets.US_ASCII),
                "BBBB".getBytes(StandardCharsets.US_ASCII), new byte[0]);
        for (String format : new String[] {"FB", "VB", null}) {
            Path file = directory.resolve("data-" + format);
            Records.write(file, records, format, 3, false);
            List<String> read = text(Records.read(file, format, 3));
            switch (String.valueOf(format)) {
                case "FB" -> assertThat(read).containsExactly("A  ", "BBB", "   ");
                case "VB" -> assertThat(read).containsExactly("A", "BBBB", "");
                default -> assertThat(read).containsExactly("A", "BBBB", "");
            }
        }
        Files.writeString(directory.resolve("crlf"), "ONE\r\nTWO");
        assertThat(text(Records.read(directory.resolve("crlf"), null, 0))).containsExactly("ONE", "TWO");
        Files.write(directory.resolve("short"), "ABCDE".getBytes(StandardCharsets.US_ASCII));
        assertThat(text(Records.read(directory.resolve("short"), "F", 3))).containsExactly("ABC", "DE ");
        assertThat(Records.read(directory.resolve("missing"), "F", 3)).isEmpty();
    }

    @Test
    void concatenatesDatasetsOfOtherFormatsInTheFormatOfTheFirst() throws IOException {
        Path datasets = directory.resolve("datasets");
        JobRunner runner = new JobRunner(JobRunner.Options.of(datasets, directory.resolve("work"), List.of()),
                List.of(new Utilities()));
        String jcl = String.join("\n",
                "//MYJOB JOB",
                "//MAKE1 EXEC PGM=IEBGENER",
                "//SYSIN DD DUMMY",
                "//SYSUT1 DD *",
                "FIXED",
                "/*",
                "//SYSUT2 DD DSN=MY.FIXED,DISP=(NEW,CATLG),DCB=(RECFM=FB,LRECL=10)",
                "//MAKE2 EXEC PGM=IEBGENER",
                "//SYSIN DD DUMMY",
                "//SYSUT1 DD *",
                "VARIABLE RECORD",
                "/*",
                "//SYSUT2 DD DSN=MY.VAR,DISP=(NEW,CATLG),DCB=(RECFM=VB,LRECL=84)",
                "//SHOW EXEC PGM=IEBGENER",
                "//SYSIN DD DUMMY",
                "//SYSUT1 DD DSN=MY.FIXED,DISP=SHR",
                "//       DD DSN=MY.VAR,DISP=SHR",
                "//       DD *",
                "INSTREAM",
                "/*",
                "//SYSUT2 DD SYSOUT=*",
                "");

        JobResult result = runner.run(new JclExpander(ProcedureLibrary.none()).expand(jcl, "JOB"));

        assertThat(result.maxReturnCode()).isZero();
        assertThat(Files.readAllLines(result.directory().resolve("SHOW.SYSUT2")))
                .containsExactly("FIXED", "VARIABLE R", "INSTREAM");
    }
}
