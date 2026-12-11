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

import com.github.naofum.jcobol.jcl.exec.JobResult;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A normalized job transcript that can be compared between MVS 3.8j and the JCOBOL runner.
 *
 * <p>It keeps the messages that the runner models (job start and end, abnormal ends, the JCL
 * listing, step and disposition messages) and the SYSOUT datasets, and drops what depends on
 * the system: times, job numbers, units, volumes, accounting, and JES datasets.
 */
public final class Transcript {

    private static final Pattern LOG_MESSAGE = Pattern.compile(
            "^\\s?\\d{1,2}\\.\\d{2}\\.\\d{2} JOB\\s*\\d+\\s+((?:IEF4\\d\\dI|IEA703I) .*)$");
    private static final Pattern TIME_SUFFIX = Pattern.compile(" - TIME=\\d{2}\\.\\d{2}\\.\\d{2}$");
    private static final Pattern SYSTEM_MESSAGE = Pattern.compile(
            "^(IEF236I|IEF142I|IEF202I|IEF272I|IEF285I|IEF212I|IEF253I|IEF472I|IEA703I) .*");
    private static final Pattern STATEMENT_MESSAGE = Pattern.compile("^\\s*\\d+\\s{5}IE[FA]\\d{3}I .*");
    private static final Pattern LISTING = Pattern.compile(
            "^(\\s*\\d+\\s{5}|\\s{10})(//|\\*\\*\\*|\\+\\+|\\+/|XX|X/).*");
    private static final Pattern JOB_NUMBER = Pattern.compile("\\s+JOB\\s*\\d+$");
    private static final Pattern TEMPORARY = Pattern.compile(
            "SYS\\d{5}\\.T\\d{6}\\.RA000\\.[A-Z@#$][A-Z0-9@#$]*\\.([A-Z@#$][A-Z0-9@#$]*)");
    private static final Pattern IGNORED_DATASET = Pattern.compile(
            "^IEF285I\\s+(SYS1\\.UCAT\\.|JES2\\.|VOL SER|&&R\\d{7}\\s).*");
    private static final Pattern DISPOSITION_SUFFIX = Pattern.compile("\\s+\\*-+\\d+$");
    private static final String IDCAMS_HEADER = "IDCAMS  SYSTEM SERVICES";
    private static final Pattern IDCAMS_IGNORED = Pattern.compile(
            "^(IDC0508I|IDC0509I|IDC0512I|IDC0550I ENTRY \\([DI]\\)) .*");
    private static final Pattern HEX_KEY = Pattern.compile("X'[0-9A-F]+'");

    private Transcript() {
    }

    /** The transcript of a job printed by MVS: the printer output from its START to END banner. */
    public static String fromMvs(String printout) {
        String[] pages = printout.split("\f");
        List<String> log = new ArrayList<>();
        List<String> listing = new ArrayList<>();
        List<String> system = new ArrayList<>();
        List<List<String>> sysout = new ArrayList<>();
        boolean listingSeen = false;
        boolean systemDone = false;
        for (String page : pages) {
            List<String> lines = lines(page);
            String first = lines.stream().filter(line -> !line.isBlank()).findFirst().orElse("");
            if (page.contains("****A  START") || page.contains("****A   END")) {
                continue;
            }
            if (page.contains("J E S 2   J O B   L O G")) {
                log.addAll(lines);
            } else if (!listingSeen && LISTING.matcher(first).matches()) {
                listing.addAll(lines);
                listingSeen = true;
            } else if (listingSeen && !systemDone) {
                system.addAll(lines);
                systemDone = page.contains("IEF376I");
            } else if (systemDone && !lines.stream().allMatch(String::isBlank)) {
                if (first.startsWith(IDCAMS_HEADER) && !first.matches(".*PAGE\\s+1\\s*$") && !sysout.isEmpty()) {
                    sysout.get(sysout.size() - 1).addAll(lines);
                } else {
                    sysout.add(new ArrayList<>(lines));
                }
            }
        }
        return format(log, listing, system, sysout);
    }

    /** The transcript of a job run by the JCOBOL runner. */
    public static String fromLocal(JobResult result) throws IOException {
        Path directory = result.directory();
        List<List<String>> sysout = new ArrayList<>();
        for (Path file : result.sysout()) {
            if (Files.isRegularFile(file) && Files.size(file) > 0) {
                sysout.add(lines(Files.readString(file, StandardCharsets.UTF_8)));
            }
        }
        return format(
                read(directory.resolve("JESMSGLG")),
                read(directory.resolve("JESJCL")),
                read(directory.resolve("JESYSMSG")),
                sysout);
    }

    private static List<String> read(Path file) throws IOException {
        return Files.exists(file) ? lines(Files.readString(file, StandardCharsets.UTF_8)) : List.of();
    }

    private static String format(
            List<String> log, List<String> listing, List<String> system, List<List<String>> sysout) {
        StringBuilder text = new StringBuilder();
        text.append("== JESMSGLG\n");
        for (String line : log) {
            Matcher matcher = LOG_MESSAGE.matcher(line);
            if (matcher.matches()) {
                text.append(TIME_SUFFIX.matcher(matcher.group(1)).replaceFirst("")).append('\n');
            }
        }
        text.append("== JESJCL\n");
        boolean firstStatement = true;
        for (String line : listing) {
            if (LISTING.matcher(line).matches()) {
                String kept = firstStatement ? JOB_NUMBER.matcher(line).replaceFirst("") : line;
                text.append(kept.stripTrailing()).append('\n');
                firstStatement = false;
            }
        }
        text.append("== JESYSMSG\n");
        for (String line : system) {
            if (STATEMENT_MESSAGE.matcher(line).matches()) {
                text.append(line.stripTrailing()).append('\n');
                continue;
            }
            if (!SYSTEM_MESSAGE.matcher(line).matches()) {
                continue;
            }
            String kept = TEMPORARY.matcher(line).replaceAll("&&$1");
            if (kept.startsWith("IEF285I")) {
                if (IGNORED_DATASET.matcher(kept + " ").matches()) {
                    continue;
                }
                kept = DISPOSITION_SUFFIX.matcher(kept.stripTrailing()).replaceFirst("");
                kept = kept.replaceAll("\\s+", " ");
            }
            text.append(kept.stripTrailing()).append('\n');
        }
        int number = 0;
        for (List<String> dataset : sysout) {
            text.append("== SYSOUT ").append(++number).append('\n');
            List<String> kept = new ArrayList<>();
            boolean idcams = dataset.stream().filter(line -> !line.isBlank()).findFirst()
                    .map(line -> line.startsWith(IDCAMS_HEADER)).orElse(false);
            for (String line : dataset) {
                String trimmed = line.stripTrailing();
                if (idcams) {
                    if (trimmed.isEmpty() || trimmed.startsWith(IDCAMS_HEADER)
                            || IDCAMS_IGNORED.matcher(trimmed).matches()) {
                        continue;
                    }
                    trimmed = HEX_KEY.matcher(trimmed).replaceAll("X'*'");
                }
                kept.add(trimmed);
            }
            while (!kept.isEmpty() && kept.get(kept.size() - 1).isEmpty()) {
                kept.remove(kept.size() - 1);
            }
            while (!kept.isEmpty() && kept.get(0).isEmpty()) {
                kept.remove(0);
            }
            kept.forEach(line -> text.append(line).append('\n'));
        }
        return text.toString();
    }

    private static List<String> lines(String text) {
        List<String> result = new ArrayList<>();
        for (String line : text.split("\r?\n", -1)) {
            result.add(line.replace("\r", ""));
        }
        return result;
    }
}
