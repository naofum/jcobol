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

import com.github.naofum.jcobol.jcl.exec.AllocatedDd;
import com.github.naofum.jcobol.jcl.exec.Records;
import com.github.naofum.jcobol.jcl.exec.StepContext;
import com.github.naofum.jcobol.jcl.exec.StepProgram;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * IEBGENER: copies {@code SYSUT1} to {@code SYSUT2}. Only the copy without control statements
 * ({@code SYSIN DD DUMMY}) is supported.
 *
 * <p>Records are read in the format of {@code SYSUT1} (in-stream data is {@code FB} 80) and
 * written in the format of {@code SYSUT2}, which defaults to that of {@code SYSUT1}. A SYSOUT
 * {@code SYSUT2} receives text lines without trailing spaces.
 */
final class Iebgener implements StepProgram {

    static final int ERROR = 12;

    @Override
    public int run(StepContext context) throws IOException {
        Optional<AllocatedDd> sysprint = context.dd("SYSPRINT");
        List<String> messages = new ArrayList<>();
        messages.add(String.format("%-98sPAGE 0001", "DATA SET UTILITY - GENERATE"));
        int returnCode = copy(context, messages);
        if (sysprint.isPresent() && !sysprint.get().dummy()) {
            Files.write(sysprint.get().path(), messages, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        }
        return returnCode;
    }

    private static int copy(StepContext context, List<String> messages) throws IOException {
        Optional<AllocatedDd> sysin = context.dd("SYSIN");
        Optional<AllocatedDd> input = context.dd("SYSUT1");
        Optional<AllocatedDd> output = context.dd("SYSUT2");
        messages.add("");
        messages.add("");
        for (String name : List.of("SYSIN", "SYSUT1", "SYSUT2")) {
            if (context.dd(name).isEmpty()) {
                messages.add(String.format("IEB316I DDNAME %-8s CANNOT BE OPENED", name));
                return ERROR;
            }
        }
        if (!sysin.get().dummy() && hasStatements(sysin.get())) {
            messages.add("JCOBOL IEBGENER SUPPORTS ONLY SYSIN DD DUMMY; CONTROL STATEMENTS ARE NOT SUPPORTED");
            return ERROR;
        }
        AllocatedDd from = input.get();
        AllocatedDd to = output.get();
        boolean copied = to.recordFormat() == null && to.recordLength() <= 0;
        if (copied) {
            messages.add("IEB352I WARNING : OUTPUT RECFM/LRECL/BLKSIZE COPIED FROM INPUT");
            if (from.dummy() && from.recordFormat() == null && from.recordLength() <= 0) {
                messages.add("IEB317I JOB TERMINATED,NO INPUT BLKSIZE/LRECL");
                return ERROR;
            }
        }
        messages.add("");
        messages.add("PROCESSING ENDED AT EOD");
        if (to.dummy()) {
            return 0;
        }
        if (to.kind() == AllocatedDd.Kind.SYSOUT) {
            try (Records.Reader reader = Records.open(from);
                    Records.Writer writer = Records.create(to.path(), null, 0, true)) {
                for (byte[] record = reader.next(); record != null; record = reader.next()) {
                    writer.write(Records.stripTrailing(record));
                }
            }
            return 0;
        }
        boolean outputFormat = to.recordFormat() != null || to.recordLength() > 0;
        String format = to.recordFormat() != null ? to.recordFormat() : from.recordFormat();
        int length = to.recordLength() > 0 ? to.recordLength() : from.recordLength();
        if (!outputFormat && from.recordFormat() == null && from.kind() == AllocatedDd.Kind.DATASET) {
            try (OutputStream out = Files.newOutputStream(to.path(), StandardOpenOption.CREATE,
                    StandardOpenOption.WRITE,
                    to.append() ? StandardOpenOption.APPEND : StandardOpenOption.TRUNCATE_EXISTING)) {
                Files.copy(from.path(), out);
            }
            return 0;
        }
        try (Records.Reader reader = Records.open(from);
                Records.Writer writer = Records.create(to.path(), format, length, to.append())) {
            Records.copy(reader, writer);
        }
        if (Records.family(format, length) != 'L') {
            context.setRecordAttributes("SYSUT2", format, length);
        }
        return 0;
    }

    private static boolean hasStatements(AllocatedDd sysin) throws IOException {
        try (Records.Reader reader = Records.open(sysin)) {
            for (byte[] record = reader.next(); record != null; record = reader.next()) {
                if (Records.stripTrailing(record).length > 0) {
                    return true;
                }
            }
        }
        return false;
    }
}
