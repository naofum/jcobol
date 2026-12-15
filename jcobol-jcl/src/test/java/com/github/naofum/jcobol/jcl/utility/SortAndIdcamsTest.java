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
package com.github.naofum.jcobol.jcl.utility;

import com.github.naofum.jcobol.jcl.JclExpander;
import com.github.naofum.jcobol.jcl.ProcedureLibrary;
import com.github.naofum.jcobol.jcl.exec.JobResult;
import com.github.naofum.jcobol.jcl.exec.JobRunner;
import com.github.naofum.jcobol.jcl.exec.StepResult;
import com.github.naofum.jcobol.runtime.CobolIndexedFile;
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

import static org.assertj.core.api.Assertions.assertThat;

class SortAndIdcamsTest {

    private static final String DATA = String.join("\n",
            "C003 CHARLIE 0300",
            "A001 ALPHA   0100",
            "B002 BRAVO   0200",
            "A001 ALPHA2  0050",
            "/*");

    @TempDir
    private Path directory;

    private JobResult run(String... lines) throws IOException {
        JobRunner.Options options = new JobRunner.Options(
                directory.resolve("datasets"), directory.resolve("work"), List.of(), StandardCharsets.UTF_8,
                Clock.fixed(Instant.parse("2026-12-11T01:02:03Z"), ZoneOffset.UTC));
        String jcl = String.join("\n", lines) + "\n";
        return new JobRunner(options, List.of(new Utilities()))
                .run(new JclExpander(ProcedureLibrary.none()).expand(jcl, "JOB"));
    }

    private static List<String> spool(JobResult result, String name) throws IOException {
        return Files.readAllLines(result.directory().resolve(name), StandardCharsets.UTF_8);
    }

    private static String sortStep(String name, String... statements) {
        List<String> lines = new ArrayList<>(List.of(
                "//" + name + " EXEC PGM=SORT",
                "//SYSOUT   DD SYSOUT=*",
                "//SORTIN   DD *",
                DATA,
                "//SORTOUT  DD SYSOUT=*",
                "//SYSIN    DD *"));
        lines.addAll(List.of(statements));
        lines.add("/*");
        return String.join("\n", lines);
    }

    @Test
    void sortsWithCharacterAndZonedKeys() throws IOException {
        JobResult result = run("//MYJOB JOB", sortStep("S1", " SORT FIELDS=(1,4,CH,A,14,4,ZD,D)", " END"));

        assertThat(result.maxReturnCode()).isZero();
        assertThat(spool(result, "S1.SORTOUT")).containsExactly(
                "A001 ALPHA   0100", "A001 ALPHA2  0050", "B002 BRAVO   0200", "C003 CHARLIE 0300");
        assertThat(spool(result, "S1.SYSOUT")).contains(
                " SORT FIELDS=(1,4,CH,A,14,4,ZD,D)",
                "ICE201I 0 RECORD TYPE IS F - DATA STARTS IN POSITION 1",
                "ICE054I 0 RECORDS - IN: 4, OUT: 4",
                "ICE052I 0 END OF DFSORT");
    }

    @Test
    void selectsAndReformatsRecords() throws IOException {
        JobResult result = run("//MYJOB JOB",
                sortStep("S1",
                        " SORT FIELDS=(1,4,CH,D)",
                        " INCLUDE COND=(1,1,CH,NE,C'B',AND,14,4,ZD,GT,60)",
                        " OUTREC FIELDS=(6,8,C'|',1,4,2X,C'END')"),
                sortStep("S2",
                        " OPTION COPY",
                        " OMIT COND=((1,1,CH,EQ,C'A'),OR,(1,1,CH,EQ,X'43'))",
                        " INREC BUILD=(1,4,10:6,5)"));

        assertThat(spool(result, "S1.SORTOUT")).containsExactly(
                "CHARLIE |C003  END", "ALPHA   |A001  END");
        assertThat(spool(result, "S2.SORTOUT")).containsExactly("B002     BRAVO");
    }

    @Test
    void sumsRecordsWithEqualKeys() throws IOException {
        JobResult result = run("//MYJOB JOB",
                sortStep("S1", " SORT FIELDS=(1,4,CH,A)", " SUM FIELDS=(14,4,ZD)"),
                sortStep("S2", " SORT FIELDS=(1,4,CH,A)", " SUM FIELDS=NONE"));

        assertThat(spool(result, "S1.SORTOUT")).containsExactly(
                "A001 ALPHA   0150", "B002 BRAVO   0200", "C003 CHARLIE 0300");
        assertThat(spool(result, "S2.SORTOUT")).hasSize(3);
        assertThat(spool(result, "S1.SYSOUT")).contains("ICE055I 0 INSERT 0, DELETE 1");
    }

    @Test
    void writesOutfilGroupsAndMerges() throws IOException {
        JobResult result = run("//MYJOB JOB",
                "//S1 EXEC PGM=SORT",
                "//SYSOUT   DD SYSOUT=*",
                "//SORTIN   DD *",
                DATA,
                "//AONLY    DD SYSOUT=*",
                "//REST     DD SYSOUT=*",
                "//SYSIN    DD *",
                " SORT FIELDS=(1,4,CH,A)",
                " OUTFIL FNAMES=AONLY,INCLUDE=(1,1,CH,EQ,C'A'),BUILD=(6,7)",
                " OUTFIL FNAMES=REST,SAVE",
                "/*",
                "//S2 EXEC PGM=ICEMAN",
                "//SYSOUT   DD SYSOUT=*",
                "//SORTIN01 DD *",
                "A1",
                "C1",
                "/*",
                "//SORTIN02 DD *",
                "B2",
                "D2",
                "/*",
                "//SORTOUT  DD SYSOUT=*",
                "//SYSIN    DD *",
                " MERGE FIELDS=(1,1,CH,A)",
                "/*");

        assertThat(spool(result, "S1.AONLY")).containsExactly("ALPHA", "ALPHA2");
        assertThat(spool(result, "S1.REST")).containsExactly("B002 BRAVO   0200", "C003 CHARLIE 0300");
        assertThat(spool(result, "S1.SYSOUT")).contains("ICE227I 0 AONLY : RECORDS OUT 2");
        assertThat(spool(result, "S2.SORTOUT")).containsExactly("A1", "B2", "C1", "D2");
    }

    @Test
    void reportsControlStatementErrors() throws IOException {
        JobResult result = run("//MYJOB JOB", sortStep("S1", " SORT FIELDS=(1,4,XX,A)"));

        assertThat(result.steps()).extracting(StepResult::returnCode).containsExactly(16);
        assertThat(spool(result, "S1.SYSOUT")).contains("ICE052I 3 END OF DFSORT");
    }

    @Test
    void sortsWithWorkFilesWhenRecordsExceedTheMemoryLimit() throws IOException {
        StringBuilder data = new StringBuilder();
        List<String> expected = new ArrayList<>();
        int count = 300;
        for (int index = 0; index < count; index++) {
            int key = (index * 37) % 50;
            String record = String.format("%04d SEQ%05d", key, index);
            data.append(record).append('\n');
            expected.add(record);
        }
        expected.sort(java.util.Comparator.comparing(record -> record.substring(0, 4)));
        String previous = System.getProperty(Sort.MEMORY_PROPERTY);
        System.setProperty(Sort.MEMORY_PROPERTY, "100");
        try {
            JobResult result = run("//MYJOB JOB",
                    "//S1 EXEC PGM=SORT",
                    "//SYSOUT   DD SYSOUT=*",
                    "//SORTIN   DD *",
                    data + "/*",
                    "//SORTOUT  DD SYSOUT=*",
                    "//SYSIN    DD *",
                    " SORT FIELDS=(1,4,CH,A)",
                    "/*",
                    "//S2 EXEC PGM=SORT",
                    "//SYSOUT   DD SYSOUT=*",
                    "//SORTIN   DD *",
                    data + "/*",
                    "//SORTOUT  DD SYSOUT=*",
                    "//SYSIN    DD *",
                    " SORT FIELDS=(1,4,CH,D)",
                    " SUM FIELDS=NONE",
                    "/*");

            assertThat(spool(result, "S1.SORTOUT")).containsExactlyElementsOf(expected);
            assertThat(spool(result, "S1.SYSOUT"))
                    .anyMatch(line -> line.startsWith("JCB010I SORT USED ") && line.endsWith(" WORK FILES"))
                    .contains("ICE054I 0 RECORDS - IN: " + count + ", OUT: " + count);
            List<String> summed = spool(result, "S2.SORTOUT");
            assertThat(summed).hasSize(50);
            assertThat(summed.get(0)).startsWith("0049 SEQ");
            assertThat(summed.get(49)).isEqualTo("0000 SEQ00000");
            assertThat(spool(result, "S2.SYSOUT")).contains("ICE055I 0 INSERT 0, DELETE " + (count - 50));
            assertThat(result.directory().resolve("temp")).doesNotExist();
        } finally {
            if (previous == null) {
                System.clearProperty(Sort.MEMORY_PROPERTY);
            } else {
                System.setProperty(Sort.MEMORY_PROPERTY, previous);
            }
        }
    }

    @Test
    void reformatsFixedOutputToTheLongestRecordWithoutDcb() throws IOException {
        JobResult result = run("//MYJOB JOB",
                "//S1 EXEC PGM=SORT",
                "//SYSOUT   DD SYSOUT=*",
                "//SORTIN   DD *",
                DATA,
                "//SORTOUT  DD DSN=MY.OUT,DISP=(NEW,CATLG)",
                "//SYSIN    DD *",
                " SORT FIELDS=(1,4,CH,A)",
                " OUTREC FIELDS=(6,8)",
                "/*",
                "//S2 EXEC PGM=IEBGENER",
                "//SYSIN    DD DUMMY",
                "//SYSUT1   DD DSN=MY.OUT,DISP=SHR",
                "//         DD DSN=MY.OUT,DISP=SHR",
                "//SYSUT2   DD SYSOUT=*");

        assertThat(Files.size(directory.resolve("datasets").resolve("MY.OUT"))).isEqualTo(4 * 8);
        assertThat(spool(result, "S2.SYSUT2")).hasSize(8).startsWith("ALPHA", "ALPHA2");
    }

    @Test
    void decodesPackedAndZonedNumbers() {
        assertThat(SortNumbers.decode(new byte[] {0x12, 0x3D}, "PD")).hasToString("-123");
        assertThat(SortNumbers.encode(new java.math.BigInteger("-123"), 2, "PD")).containsExactly(0x12, 0x3D);
        assertThat(SortNumbers.decode("012L".getBytes(StandardCharsets.US_ASCII), "ZD")).hasToString("-123");
        assertThat(new String(SortNumbers.encode(new java.math.BigInteger("-120"), 4, "ZD"),
                StandardCharsets.US_ASCII)).isEqualTo("012}");
    }

    @Test
    void definesAndLoadsClustersUsableByCobolPrograms() throws IOException {
        JobResult result = run("//MYJOB JOB",
                "//S1 EXEC PGM=IDCAMS",
                "//SYSPRINT DD SYSOUT=*",
                "//IN       DD *",
                "KEY1 FIRST",
                "KEY2 SECOND",
                "/*",
                "//SYSIN    DD *",
                "  DEFINE CLUSTER (NAME(MY.KSDS) INDEXED /* KSDS */ -",
                "         KEYS(4 0) RECORDSIZE(20 20))",
                "  DEFINE CLUSTER (NAME(MY.ESDS) NONINDEXED RECORDSIZE(10 10))",
                "  REPRO INFILE(IN) OUTDATASET(MY.KSDS)",
                "  REPRO INFILE(IN) OUTDATASET(MY.ESDS)",
                "  REPRO INFILE(IN) OUTDATASET(MY.KSDS) REPLACE",
                "  PRINT INDATASET(MY.ESDS) COUNT(1)",
                "  LISTCAT ENTRIES(MY.KSDS)",
                "/*");

        List<String> sysprint = spool(result, "S1.SYSPRINT");
        assertThat(result.steps()).extracting(StepResult::returnCode).containsExactly(12);
        assertThat(sysprint.get(0)).startsWith("IDCAMS  SYSTEM SERVICES").endsWith("PAGE   1");
        assertThat(sysprint).contains(
                "RBA OF RECORD - 0",
                "JCOBOL IDCAMS DOES NOT SUPPORT LISTCAT",
                "IDC0002I IDCAMS PROCESSING COMPLETE. MAXIMUM CONDITION CODE WAS 12");
        assertThat(sysprint).anyMatch(line -> line.startsWith("000000  4B455931 20464952 5354 ")
                && line.endsWith("  *KEY1 FIRST*"));
        Path ksds = directory.resolve("datasets").resolve("MY.KSDS");
        try (CobolIndexedFile file = new CobolIndexedFile(ksds.toString(), 20, 0, 4)) {
            assertThat(file.openInput()).isEqualTo("00");
            assertThat(new String(file.read("KEY2".getBytes(StandardCharsets.US_ASCII)),
                    StandardCharsets.US_ASCII)).isEqualTo("KEY2 SECOND         ");
        }
        assertThat(Files.size(directory.resolve("datasets").resolve("MY.ESDS"))).isEqualTo(20);

        run("//MYJOB JOB",
                "//S1 EXEC PGM=IDCAMS",
                "//SYSPRINT DD SYSOUT=*",
                "//SYSIN    DD *",
                "  DELETE MY.* CLUSTER",
                "/*");
        try (var files = Files.list(directory.resolve("datasets"))) {
            assertThat(files.map(path -> path.getFileName().toString())).containsOnly(".attributes");
        }
    }
}
