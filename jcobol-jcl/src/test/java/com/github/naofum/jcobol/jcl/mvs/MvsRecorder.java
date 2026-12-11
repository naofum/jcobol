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

import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Submits the differential test jobs to MVS 3.8j (TK5 on Hercules) and records their normalized
 * transcripts as the expected results.
 *
 * <p>Arguments: {@code TK5_DIR [CASES_DIR] [HOST] [PORT]}. The jobs are sent to the ASCII socket
 * card reader (default {@code localhost:3505}); their output is read from the class A printer
 * file {@code TK5_DIR/prt/prt00e.txt}. Raw printouts are written next to the expected files with
 * the suffix {@code .mvs.txt}, which is not committed.
 */
public final class MvsRecorder {

    private static final long TIMEOUT_MILLIS = 180_000;

    private MvsRecorder() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            System.err.println("usage: MvsRecorder TK5_DIR [CASES_DIR] [HOST] [PORT]");
            System.exit(2);
        }
        Path printer = Path.of(args[0], "prt", "prt00e.txt");
        Path cases = args.length > 1 ? Path.of(args[1]) : MvsCases.directory();
        String host = args.length > 2 ? args[2] : "localhost";
        int port = args.length > 3 ? Integer.parseInt(args[3]) : 3505;
        List<Path> jobs;
        try (Stream<Path> files = Files.list(cases)) {
            jobs = files.filter(file -> file.getFileName().toString().endsWith(".jcl")).sorted().toList();
        }
        for (Path job : jobs) {
            String jcl = Files.readString(job, StandardCharsets.US_ASCII);
            String printout = run(jcl, printer, host, port);
            String base = job.getFileName().toString().replaceFirst("\\.jcl$", "");
            Files.writeString(job.resolveSibling(base + ".mvs.txt"), printout, StandardCharsets.UTF_8);
            Files.writeString(job.resolveSibling(base + ".expected"), Transcript.fromMvs(printout),
                    StandardCharsets.UTF_8);
            System.out.println("recorded " + base);
        }
    }

    /** Submits a job and returns its printout from the START banner to the last END banner line. */
    static String run(String jcl, Path printer, String host, int port) throws IOException, InterruptedException {
        Matcher name = Pattern.compile("(?m)^//(\\S+)\\s+JOB\\b").matcher(jcl);
        if (!name.find()) {
            throw new IllegalArgumentException("The JCL has no JOB statement");
        }
        String jobName = name.group(1);
        long start = Files.size(printer);
        try (Socket socket = new Socket(host, port); OutputStream out = socket.getOutputStream()) {
            String text = jcl.replace("\r\n", "\n");
            out.write((text.endsWith("\n") ? text : text + "\n").getBytes(StandardCharsets.US_ASCII));
            out.flush();
        }
        Pattern end = Pattern.compile("\\*{4}A\\s+END\\s+JOB\\s+(\\d+)\\s+" + Pattern.quote(jobName) + "\\s");
        long deadline = System.currentTimeMillis() + TIMEOUT_MILLIS;
        while (System.currentTimeMillis() < deadline) {
            Thread.sleep(1000);
            String output = read(printer, start);
            Matcher matcher = end.matcher(output);
            if (matcher.find()) {
                Thread.sleep(2000);
                output = read(printer, start);
                String number = matcher.group(1);
                Matcher first = Pattern.compile("\\*{4}A\\s+START\\s+JOB\\s+" + number + "\\s").matcher(output);
                Matcher last = Pattern.compile("\\*{4}A\\s+END\\s+JOB\\s+" + number + "\\s[^\\r\\n]*")
                        .matcher(output);
                int stop = -1;
                while (last.find()) {
                    stop = last.end();
                }
                if (!first.find() || stop < 0) {
                    throw new IllegalStateException("Cannot find the output of job " + jobName);
                }
                return output.substring(first.start(), stop);
            }
        }
        throw new IllegalStateException("Job " + jobName + " did not finish in time");
    }

    private static String read(Path printer, long start) throws IOException {
        try (RandomAccessFile file = new RandomAccessFile(printer.toFile(), "r")) {
            long length = file.length() - start;
            byte[] bytes = new byte[(int) Math.max(0, length)];
            file.seek(start);
            file.readFully(bytes);
            return new String(bytes, StandardCharsets.ISO_8859_1);
        }
    }
}
