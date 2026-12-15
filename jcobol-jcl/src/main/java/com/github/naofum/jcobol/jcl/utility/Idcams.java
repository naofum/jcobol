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
import com.github.naofum.jcobol.jcl.exec.DatasetStore;
import com.github.naofum.jcobol.jcl.exec.Records;
import com.github.naofum.jcobol.jcl.exec.StepContext;
import com.github.naofum.jcobol.jcl.exec.StepProgram;
import com.github.naofum.jcobol.runtime.CobolIndexedFile;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * IDCAMS (access method services) subset: {@code DELETE}, {@code DEFINE CLUSTER} (KSDS and ESDS,
 * stored as JCOBOL indexed and sequential files), {@code DEFINE GDG}, {@code REPRO},
 * {@code PRINT}, {@code SET}, and {@code IF}/{@code THEN}/{@code ELSE}/{@code DO}/{@code END}.
 * Messages follow MVS 3.8j.
 */
final class Idcams implements StepProgram {

    private static final int ERROR = 12;
    private static final int SEVERE = 16;
    private static final int DEFAULT_RECORD_SIZE = 4089;
    private static final int DEFAULT_KEY_LENGTH = 64;
    private static final int LINE = 120;
    private static final int DUMP_BYTES = 32;
    private static final Set<String> UNSUPPORTED = Set.of(
            "LISTCAT", "ALTER", "VERIFY", "EXPORT", "IMPORT", "BLDINDEX", "EXAMINE", "DIAGNOSE",
            "PARM", "CNVTCAT", "LISTCRA", "RESETCAT", "EXPORTRA", "IMPORTRA", "CHKLIST");
    private static final Pattern SET = Pattern.compile(
            "SET\\s+(MAXCC|LASTCC)\\s*(?:=|EQ)\\s*(\\d+)\\s*", Pattern.CASE_INSENSITIVE);
    private static final Pattern IF = Pattern.compile(
            "IF\\s+(MAXCC|LASTCC)\\s*(=|\\^=|¬=|>=|<=|>|<|EQ|NE|GT|LT|GE|LE)\\s*(\\d+)\\s+THEN\\b\\s*(.*)",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern ELSE = Pattern.compile("ELSE\\b\\s*(.*)", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("MM/dd/yy", Locale.ROOT);

    /** A command with its input lines as echoed in SYSPRINT. */
    private record Statement(List<String> echo, String text) {

        String verb() {
            int end = 0;
            while (end < text.length() && Character.isLetterOrDigit(text.charAt(end))) {
                end++;
            }
            return AmsSyntax.keyword(text.substring(0, end));
        }
    }

    /** A dataset to read or write. */
    private record Data(String name, Path path, String organization, String recordFormat, int recordLength,
            int keyOffset, int keyLength, AllocatedDd dd) {

        boolean keySequenced() {
            return "KSDS".equals(organization);
        }

        boolean entrySequenced() {
            return "ESDS".equals(organization);
        }
    }

    /** A failure that ends a command with condition code 12; the lines are its messages. */
    private static final class Failure extends Exception {
        private static final long serialVersionUID = 1L;
        private final transient List<String> lines;

        Failure(String... lines) {
            super(lines.length == 0 ? "" : lines[0]);
            this.lines = List.of(lines);
        }
    }

    @Override
    public int run(StepContext context) throws IOException {
        Optional<AllocatedDd> sysprint = context.dd("SYSPRINT");
        if (sysprint.isEmpty()) {
            return SEVERE;
        }
        try (java.io.BufferedWriter writer = sysprint.get().dummy() ? null : Files.newBufferedWriter(
                sysprint.get().path(), StandardCharsets.UTF_8, StandardOpenOption.CREATE,
                StandardOpenOption.APPEND)) {
            Lines out = new Lines(line -> {
                if (writer != null) {
                    try {
                        writer.write(line);
                        writer.newLine();
                    } catch (IOException e) {
                        throw new java.io.UncheckedIOException(e);
                    }
                }
            });
            return run(context, out);
        } catch (java.io.UncheckedIOException e) {
            throw e.getCause();
        }
    }

    private static int run(StepContext context, Lines out) throws IOException {
        Session session = new Session(context, out);
        session.out.add(String.format("%-66sTIME: %s        %s     PAGE %3d", "IDCAMS  SYSTEM SERVICES",
                context.time().format(TIME), context.time().format(DATE), 1));
        session.out.add("");
        session.out.add("");
        Optional<AllocatedDd> sysin = context.dd("SYSIN");
        if (sysin.isEmpty()) {
            session.out.add("IEC130I SYSIN    DD STATEMENT MISSING");
            session.maxcc = SEVERE;
        } else if (!sysin.get().dummy()) {
            session.execute(statements(inputLines(sysin.get(), context.dataCharset())));
        }
        session.out.add("IDC0002I IDCAMS PROCESSING COMPLETE. MAXIMUM CONDITION CODE WAS " + session.maxcc);
        return session.maxcc;
    }

    /**
     * SYSPRINT lines, written as they are added so that a large {@code PRINT} does not stay in
     * memory. {@link #size()} counts the lines added.
     */
    private static final class Lines extends java.util.AbstractList<String> {
        private final java.util.function.Consumer<String> sink;
        private int count;

        Lines(java.util.function.Consumer<String> sink) {
            this.sink = sink;
        }

        @Override
        public boolean add(String line) {
            sink.accept(line);
            count++;
            return true;
        }

        @Override
        public void add(int index, String line) {
            add(line);
        }

        @Override
        public String get(int index) {
            throw new UnsupportedOperationException("SYSPRINT lines are not kept");
        }

        @Override
        public int size() {
            return count;
        }
    }

    private static List<String> inputLines(AllocatedDd sysin, Charset charset) throws IOException {
        if (sysin.lines() != null) {
            return sysin.lines();
        }
        List<String> lines = new ArrayList<>();
        for (byte[] record : Records.read(sysin.path(), sysin.recordFormat(), sysin.recordLength())) {
            lines.add(new String(record, charset));
        }
        return lines;
    }

    /** Joins continued lines ({@code -} and {@code +}) and removes comments. */
    static List<Statement> statements(List<String> lines) {
        List<Statement> result = new ArrayList<>();
        List<String> echo = new ArrayList<>();
        StringBuilder text = new StringBuilder();
        boolean comment = false;
        for (String raw : lines) {
            String line = (raw.length() > 72 ? raw.substring(0, 72) : raw).stripTrailing();
            StringBuilder content = new StringBuilder();
            int index = 0;
            while (index < line.length()) {
                if (comment) {
                    int end = line.indexOf("*/", index);
                    if (end < 0) {
                        index = line.length();
                    } else {
                        comment = false;
                        index = end + 2;
                    }
                } else if (line.startsWith("/*", index)) {
                    comment = true;
                    index += 2;
                } else {
                    content.append(line.charAt(index));
                    index++;
                }
            }
            String part = content.toString().stripTrailing();
            if (part.isBlank() && echo.isEmpty()) {
                continue;
            }
            echo.add(line);
            if (part.endsWith("-")) {
                text.append(part, 0, part.length() - 1).append(' ');
                continue;
            }
            if (part.endsWith("+")) {
                text.append(part, 0, part.length() - 1);
                continue;
            }
            text.append(part);
            if (!text.toString().isBlank()) {
                result.add(new Statement(List.copyOf(echo), text.toString().trim()));
            }
            echo.clear();
            text.setLength(0);
        }
        if (!text.toString().isBlank()) {
            result.add(new Statement(List.copyOf(echo), text.toString().trim()));
        }
        return result;
    }

    private static final class Session {

        private final StepContext context;
        private final DatasetStore store;
        private final Lines out;
        private int lastcc;
        private int maxcc;
        private boolean stopped;

        Session(StepContext context, Lines out) {
            this.context = context;
            this.out = out;
            this.store = context.datasets() != null
                    ? context.datasets()
                    : new DatasetStore(Path.of("datasets"));
        }

        void execute(List<Statement> statements) {
            int index = 0;
            while (index < statements.size() && !stopped) {
                index = statement(statements, index, true);
            }
        }

        /** Runs (or, when not active, only lists) the statement at {@code index}; returns the next index. */
        private int statement(List<Statement> statements, int index, boolean active) {
            Statement statement = statements.get(index);
            out.addAll(statement.echo());
            String verb = statement.verb();
            if (verb.equals("IF")) {
                Matcher matcher = IF.matcher(statement.text());
                if (!matcher.matches()) {
                    if (active) {
                        failSyntax(statement.text());
                    }
                    return index + 1;
                }
                boolean condition = holds(matcher.group(1), matcher.group(2), Integer.parseInt(matcher.group(3)));
                int next = branch(statements, index + 1, matcher.group(4).trim(), active && condition);
                if (next < statements.size() && statements.get(next).verb().equals("ELSE") && !stopped) {
                    Statement otherwise = statements.get(next);
                    out.addAll(otherwise.echo());
                    Matcher elseMatcher = ELSE.matcher(otherwise.text());
                    String rest = elseMatcher.matches() ? elseMatcher.group(1).trim() : "";
                    next = branch(statements, next + 1, rest, active && !condition);
                }
                return next;
            }
            if (verb.equals("END") || verb.equals("ELSE") || verb.equals("DO")) {
                return index + 1;
            }
            if (active) {
                command(statement.text());
            } else {
                out.add("");
            }
            return index + 1;
        }

        /** Runs the THEN or ELSE clause; returns the index after it. */
        private int branch(List<Statement> statements, int index, String clause, boolean active) {
            if (clause.equalsIgnoreCase("DO")) {
                int next = index;
                while (next < statements.size() && !stopped) {
                    if (statements.get(next).verb().equals("END")) {
                        out.addAll(statements.get(next).echo());
                        return next + 1;
                    }
                    next = statement(statements, next, active);
                }
                return next;
            }
            if (clause.isEmpty()) {
                return index < statements.size() ? statement(statements, index, active) : index;
            }
            if (active) {
                command(clause);
            }
            return index;
        }

        private boolean holds(String register, String operator, int value) {
            int actual = register.equalsIgnoreCase("MAXCC") ? maxcc : lastcc;
            return switch (operator.toUpperCase(Locale.ROOT)) {
                case "=", "EQ" -> actual == value;
                case "^=", "¬=", "NE" -> actual != value;
                case ">", "GT" -> actual > value;
                case "<", "LT" -> actual < value;
                case ">=", "GE" -> actual >= value;
                default -> actual <= value;
            };
        }

        private void command(String text) {
            String verb = new Statement(List.of(), text).verb();
            if (verb.equals("SET")) {
                Matcher matcher = SET.matcher(text);
                if (!matcher.matches()) {
                    failSyntax(text);
                    return;
                }
                int value = Integer.parseInt(matcher.group(2));
                if (matcher.group(1).equalsIgnoreCase("MAXCC")) {
                    maxcc = value;
                } else {
                    lastcc = value;
                    maxcc = Math.max(maxcc, value);
                }
                out.add("");
                if (maxcc >= SEVERE) {
                    out.add("IDC3207I REMAINDER OF COMMAND INPUT STREAM IGNORED");
                    stopped = true;
                }
                return;
            }
            if (!Set.of("DELETE", "DEFINE", "REPRO", "PRINT").contains(verb)) {
                if (UNSUPPORTED.contains(verb)) {
                    finish(List.of("JCOBOL IDCAMS DOES NOT SUPPORT " + verb), ERROR);
                } else {
                    out.add("IDC3219I VERB NAME '" + verb + "' UNKNOWN");
                    out.add("IDC3202I ABOVE TEXT BYPASSED UNTIL NEXT COMMAND. CONDITION CODE IS 12");
                    out.add("");
                    setCode(ERROR);
                }
                return;
            }
            String operands = text.substring(Math.min(text.length(), text.indexOf(' ') < 0
                    ? text.length() : text.indexOf(' '))).trim();
            out.add("");
            Lines messages = new Lines(out::add);
            int code;
            try {
                code = switch (verb) {
                    case "DELETE" -> delete(operands, messages);
                    case "DEFINE" -> define(operands, messages);
                    case "REPRO" -> repro(operands, messages);
                    default -> print(operands, messages);
                };
            } catch (Failure failure) {
                messages.addAll(failure.lines);
                code = ERROR;
            } catch (IOException | RuntimeException e) {
                messages.add("JCOBOL IDCAMS ERROR: " + e.getMessage());
                code = ERROR;
            }
            end(messages.size() > 0, code);
        }

        private void finish(List<String> messages, int code) {
            out.add("");
            out.addAll(messages);
            end(!messages.isEmpty(), code);
        }

        private void end(boolean messages, int code) {
            if (messages) {
                out.add("");
            }
            out.add(code >= ERROR
                    ? "IDC3003I FUNCTION TERMINATED. CONDITION CODE IS " + code
                    : "IDC0001I FUNCTION COMPLETED, HIGHEST CONDITION CODE WAS " + code);
            out.add("");
            out.add("");
            setCode(code);
        }

        private void failSyntax(String text) {
            out.add("IDC3211I KEYWORD IS IMPROPER");
            out.add("IDC3202I ABOVE TEXT BYPASSED UNTIL NEXT COMMAND. CONDITION CODE IS 12");
            out.add("");
            setCode(ERROR);
        }

        private void setCode(int code) {
            lastcc = code;
            maxcc = Math.max(maxcc, code);
            if (maxcc >= SEVERE) {
                stopped = true;
            }
        }

        // DELETE -----------------------------------------------------------------------------

        private int delete(String operands, List<String> messages) throws IOException, Failure {
            String first = AmsSyntax.split(operands).isEmpty() ? "" : AmsSyntax.split(operands).get(0);
            List<AmsSyntax.Parameter> options = AmsSyntax.parse(operands.substring(first.length()));
            List<String> names = first.startsWith("(")
                    ? AmsSyntax.split(first.substring(1, first.length() - 1))
                    : List.of(first);
            String type = null;
            for (AmsSyntax.Parameter option : options) {
                switch (option.keyword()) {
                    case "CLUSTER", "NONVSAM", "GDG", "GENERATIONDATAGROUP" -> type = option.keyword()
                            .replace("GENERATIONDATAGROUP", "GDG");
                    case "PURGE", "NOPURGE", "ERASE", "NOERASE", "SCRATCH", "NOSCRATCH", "FORCE", "NOFORCE",
                         "CATALOG" -> {
                    }
                    default -> throw new Failure("JCOBOL IDCAMS DOES NOT SUPPORT DELETE " + option.keyword());
                }
            }
            boolean force = AmsSyntax.has(options, "FORCE");
            int code = 0;
            for (String pattern : names) {
                String upper = pattern.toUpperCase(Locale.ROOT);
                List<String> entries = upper.contains("*") ? store.matching(upper) : List.of(upper);
                boolean found = false;
                for (String name : entries) {
                    String actual = store.isGdgBase(name) ? "GDG"
                            : store.isCluster(name) ? "CLUSTER"
                            : store.exists(name) ? "NONVSAM" : null;
                    if (actual == null || (type != null && !type.equals(actual))) {
                        continue;
                    }
                    found = true;
                    code = Math.max(code, deleteEntry(name, actual, force, messages));
                }
                if (!found) {
                    messages.add("IDC3012I ENTRY " + upper + " NOT FOUND");
                    messages.add("IDC3009I ** VSAM CATALOG RETURN CODE IS 8 - REASON CODE IS IGG0CLAG-6");
                    messages.add("IDC0551I **ENTRY " + upper + " NOT DELETED");
                    code = Math.max(code, 8);
                }
            }
            return code;
        }

        private int deleteEntry(String name, String type, boolean force, List<String> messages) throws IOException {
            switch (type) {
                case "GDG" -> {
                    List<Integer> generations = store.generations(name);
                    if (!generations.isEmpty() && !force) {
                        messages.add("JCOBOL IDCAMS: GDG " + name + " HAS GENERATIONS - SPECIFY FORCE");
                        messages.add("IDC0551I **ENTRY " + name + " NOT DELETED");
                        return 8;
                    }
                    for (int generation : generations) {
                        String generationName = DatasetStore.generationName(name, generation);
                        store.delete(generationName);
                        messages.add("IDC0550I ENTRY (A) " + generationName + " DELETED");
                    }
                    store.deleteGdgBase(name);
                    messages.add("IDC0550I ENTRY (B) " + name + " DELETED");
                }
                case "CLUSTER" -> {
                    boolean indexed = store.attributes(name).map(DatasetStore.Attributes::keySequenced).orElse(false);
                    store.delete(name);
                    context.dynamicallyAllocated(name);
                    messages.add("IDC0550I ENTRY (D) " + name + ".DATA DELETED");
                    if (indexed) {
                        messages.add("IDC0550I ENTRY (I) " + name + ".INDEX DELETED");
                    }
                    messages.add("IDC0550I ENTRY (C) " + name + " DELETED");
                }
                default -> {
                    store.delete(name);
                    context.dynamicallyAllocated(name);
                    messages.add("IDC0550I ENTRY (A) " + name + " DELETED");
                }
            }
            return 0;
        }

        // DEFINE -----------------------------------------------------------------------------

        private int define(String operands, List<String> messages) throws IOException, Failure {
            List<AmsSyntax.Parameter> parameters = AmsSyntax.parse(operands);
            if (parameters.isEmpty()) {
                throw new Failure("IDC3211I KEYWORD IS IMPROPER");
            }
            AmsSyntax.Parameter object = parameters.get(0);
            return switch (object.keyword()) {
                case "GDG", "GENERATIONDATAGROUP" -> defineGdg(object.parameters());
                case "CLUSTER" -> defineCluster(object.parameters(),
                        AmsSyntax.find(parameters, "DATA").map(AmsSyntax.Parameter::parameters).orElse(List.of()));
                default -> throw new Failure("JCOBOL IDCAMS DOES NOT SUPPORT DEFINE " + object.keyword());
            };
        }

        private int defineGdg(List<AmsSyntax.Parameter> parameters) throws IOException, Failure {
            String name = name(parameters);
            int limit = AmsSyntax.find(parameters, "LIMIT").map(parameter -> number(parameter.value()))
                    .orElseThrow(() -> new Failure("IDC3216I ABOVE TEXT BYPASSED - LIMIT IS REQUIRED"));
            if (store.isGdgBase(name) || store.exists(name)) {
                throw duplicate();
            }
            store.defineGdg(name, limit, AmsSyntax.has(parameters, "SCRATCH"));
            return 0;
        }

        private int defineCluster(List<AmsSyntax.Parameter> cluster, List<AmsSyntax.Parameter> data)
                throws IOException, Failure {
            List<AmsSyntax.Parameter> all = new ArrayList<>(cluster);
            all.addAll(data);
            String name = name(cluster);
            if (AmsSyntax.has(all, "NUMBERED") || AmsSyntax.has(all, "LINEAR")) {
                throw new Failure("JCOBOL IDCAMS SUPPORTS ONLY INDEXED AND NONINDEXED CLUSTERS");
            }
            boolean indexed = !AmsSyntax.has(all, "NONINDEXED");
            List<String> size = AmsSyntax.find(all, "RECORDSIZE").map(AmsSyntax.Parameter::values).orElse(List.of());
            int maximum = size.size() >= 2 ? number(size.get(1)) : DEFAULT_RECORD_SIZE;
            List<String> keys = AmsSyntax.find(all, "KEYS").map(AmsSyntax.Parameter::values).orElse(List.of());
            int keyLength = keys.isEmpty() ? DEFAULT_KEY_LENGTH : number(keys.get(0));
            int keyOffset = keys.size() >= 2 ? number(keys.get(1)) : 0;
            if (indexed && keyOffset + keyLength > maximum) {
                throw new Failure("IDC3206I KEY FIELD EXTENDS BEYOND THE RECORD");
            }
            if (store.isGdgBase(name) || store.exists(name)) {
                throw duplicate();
            }
            Path path = store.path(name);
            Files.createDirectories(path.getParent());
            if (indexed) {
                try (CobolIndexedFile file = new CobolIndexedFile(path.toString(), maximum, keyOffset, keyLength)) {
                    String status = file.openOutput();
                    if (!status.startsWith("0")) {
                        throw new Failure("JCOBOL IDCAMS: CANNOT CREATE " + name + " - FILE STATUS " + status);
                    }
                }
                store.setAttributes(name, new DatasetStore.Attributes(null, maximum, "KSDS", keyOffset, keyLength));
            } else {
                Files.createFile(path);
                store.setAttributes(name, new DatasetStore.Attributes("F", maximum, "ESDS", 0, 0));
            }
            return 0;
        }

        private Failure duplicate() {
            return new Failure("IDC3013I DUPLICATE DATA SET NAME",
                    "IDC3009I ** VSAM CATALOG RETURN CODE IS 8 - REASON CODE IS IGG0CLAT-8");
        }

        private String name(List<AmsSyntax.Parameter> parameters) throws Failure {
            return AmsSyntax.find(parameters, "NAME").map(parameter -> parameter.value().toUpperCase(Locale.ROOT))
                    .orElseThrow(() -> new Failure("IDC3216I ABOVE TEXT BYPASSED - NAME IS REQUIRED"));
        }

        // REPRO and PRINT --------------------------------------------------------------------

        private int repro(String operands, List<String> messages) throws IOException, Failure {
            List<AmsSyntax.Parameter> parameters = AmsSyntax.parse(operands);
            Data input = data(parameters, "INFILE", "INDATASET", messages);
            Data output = data(parameters, "OUTFILE", "OUTDATASET", messages);
            boolean replace = AmsSyntax.has(parameters, "REPLACE");
            long written = 0;
            int errors = 0;
            try (SortStreams.Source records = select(input, parameters)) {
                if (output.keySequenced()) {
                    try (CobolIndexedFile file = new CobolIndexedFile(
                            output.path().toString(), output.recordLength(), output.keyOffset(), output.keyLength())) {
                        String status = file.openIO();
                        if (!status.startsWith("0")) {
                            throw new Failure("JCOBOL IDCAMS: CANNOT OPEN " + output.name()
                                    + " - FILE STATUS " + status);
                        }
                        byte[] last = null;
                        for (byte[] record = records.next(); record != null; record = records.next()) {
                            byte[] fixed = Records.fixed(record, output.recordLength());
                            byte[] key = Arrays.copyOfRange(fixed, output.keyOffset(),
                                    output.keyOffset() + output.keyLength());
                            if (last != null && Arrays.compareUnsigned(key, last) <= 0) {
                                messages.add("IDC3302I  ACTION ERROR ON " + output.name());
                                messages.add("IDC3314I **RECORD X'" + hex(key) + "'   OUT OF SEQUENCE");
                                errors++;
                                continue;
                            }
                            last = key;
                            if (file.write(fixed)) {
                                written++;
                            } else if (replace && file.rewrite(fixed)) {
                                written++;
                            } else {
                                messages.add("IDC3302I  ACTION ERROR ON " + output.name());
                                messages.add("IDC3308I **DUPLICATE RECORD X'" + hex(key) + "'");
                                errors++;
                            }
                        }
                    }
                } else if (output.entrySequenced()) {
                    try (Records.Writer writer = Records.create(output.path(), "F", output.recordLength(), true)) {
                        written = Records.copy(records, writer);
                    }
                } else {
                    written = writeSequential(input, output, records);
                }
            }
            messages.add("IDC0005I NUMBER OF RECORDS PROCESSED WAS " + written);
            return errors > 0 ? 8 : 0;
        }

        private long writeSequential(Data input, Data output, SortStreams.Source records) throws IOException {
            AllocatedDd dd = output.dd();
            if (dd != null && dd.dummy()) {
                long count = 0;
                while (records.next() != null) {
                    count++;
                }
                return count;
            }
            if (dd != null && dd.kind() == AllocatedDd.Kind.SYSOUT) {
                long count = 0;
                try (Records.Writer writer = Records.create(output.path(), null, 0, true)) {
                    for (byte[] record = records.next(); record != null; record = records.next()) {
                        writer.write(Records.stripTrailing(record));
                        count++;
                    }
                }
                return count;
            }
            String format = output.recordFormat();
            int length = output.recordLength();
            if (format == null && length <= 0) {
                format = input.keySequenced() || input.entrySequenced() ? "FB" : input.recordFormat();
                length = input.recordLength();
                if (Records.family(format, length) != 'L') {
                    if (dd != null) {
                        context.setRecordAttributes(dd.name(), format, length);
                    } else if (output.name() != null) {
                        store.setAttributes(output.name(), new DatasetStore.Attributes(format, length));
                    }
                }
            }
            try (Records.Writer writer = Records.create(output.path(), format, length, dd != null && dd.append())) {
                return Records.copy(records, writer);
            }
        }

        private int print(String operands, List<String> messages) throws IOException, Failure {
            List<AmsSyntax.Parameter> parameters = AmsSyntax.parse(operands);
            Data input = data(parameters, "INFILE", "INDATASET", messages);
            String format = AmsSyntax.has(parameters, "CHARACTER") ? "CHARACTER"
                    : AmsSyntax.has(parameters, "HEX") ? "HEX" : "DUMP";
            int skip = AmsSyntax.find(parameters, "SKIP").map(parameter -> number(parameter.value())).orElse(0);
            messages.add("LISTING OF DATA SET -" + (input.name() != null ? input.name() : input.dd().name()));
            messages.add("");
            long number = skip;
            long printed = 0;
            try (SortStreams.Source records = select(input, parameters)) {
                for (byte[] record = records.next(); record != null; record = records.next()) {
                    number++;
                    printed++;
                    if (input.keySequenced()) {
                        byte[] key = Arrays.copyOfRange(record, input.keyOffset(),
                                Math.min(record.length, input.keyOffset() + input.keyLength()));
                        messages.add("KEY OF RECORD - " + printable(key));
                    } else if (input.entrySequenced()) {
                        messages.add("RBA OF RECORD - " + (long) (number - 1) * input.recordLength());
                    } else {
                        messages.add("RECORD SEQUENCE NUMBER - " + number);
                    }
                    switch (format) {
                        case "CHARACTER" -> chunks(printable(record), LINE, messages);
                        case "HEX" -> chunks(hex(record), LINE, messages);
                        default -> dump(record, messages);
                    }
                    messages.add("");
                }
            }
            messages.add("IDC0005I NUMBER OF RECORDS PROCESSED WAS " + printed);
            return 0;
        }

        /** The records of the input after FROMKEY, TOKEY, SKIP, and COUNT, read as needed. */
        private SortStreams.Source select(Data input, List<AmsSyntax.Parameter> parameters)
                throws IOException, Failure {
            byte[] from = AmsSyntax.find(parameters, "FROMKEY")
                    .map(parameter -> AmsSyntax.bytes(parameter.value(), context.dataCharset())).orElse(null);
            byte[] to = AmsSyntax.find(parameters, "TOKEY")
                    .map(parameter -> AmsSyntax.bytes(parameter.value(), context.dataCharset())).orElse(null);
            long skip = AmsSyntax.find(parameters, "SKIP").map(parameter -> number(parameter.value())).orElse(0);
            long count = AmsSyntax.find(parameters, "COUNT").map(parameter -> (long) number(parameter.value()))
                    .orElse(Long.MAX_VALUE);
            boolean keyed = input.keySequenced() && (from != null || to != null);
            SortStreams.Source all = read(input);
            return new SortStreams.Source() {
                private long skipped;
                private long returned;
                private boolean done;

                @Override
                public byte[] next() throws IOException {
                    while (!done) {
                        if (returned >= count) {
                            done = true;
                            break;
                        }
                        byte[] record = all.next();
                        if (record == null) {
                            done = true;
                            break;
                        }
                        if (keyed) {
                            byte[] key = Arrays.copyOfRange(record, input.keyOffset(),
                                    input.keyOffset() + input.keyLength());
                            if (from != null && comparePrefix(key, from) < 0) {
                                continue;
                            }
                            if (to != null && comparePrefix(key, to) > 0) {
                                done = true;
                                break;
                            }
                        }
                        if (skipped < skip) {
                            skipped++;
                            continue;
                        }
                        returned++;
                        return record;
                    }
                    return null;
                }

                @Override
                public void close() throws IOException {
                    all.close();
                }
            };
        }

        private SortStreams.Source read(Data input) throws IOException, Failure {
            if (input.dd() != null && input.dd().dummy()) {
                return SortStreams.of(List.of());
            }
            if (input.keySequenced()) {
                CobolIndexedFile file = new CobolIndexedFile(
                        input.path().toString(), input.recordLength(), input.keyOffset(), input.keyLength());
                String status = file.openInput();
                if (!status.startsWith("0")) {
                    file.close();
                    throw new Failure("JCOBOL IDCAMS: CANNOT OPEN " + input.name() + " - FILE STATUS " + status);
                }
                return new SortStreams.Source() {
                    @Override
                    public byte[] next() {
                        return file.readNext();
                    }

                    @Override
                    public void close() {
                        file.close();
                    }
                };
            }
            Records.Reader reader = Records.open(input.path(), input.entrySequenced() ? "F" : input.recordFormat(),
                    input.recordLength());
            return new SortStreams.Source() {
                @Override
                public byte[] next() throws IOException {
                    return reader.next();
                }

                @Override
                public void close() throws IOException {
                    reader.close();
                }
            };
        }
        private Data data(List<AmsSyntax.Parameter> parameters, String file, String dataset, List<String> messages)
                throws Failure {
            Optional<AmsSyntax.Parameter> byFile = AmsSyntax.find(parameters, file);
            if (byFile.isPresent()) {
                String ddName = byFile.get().value().toUpperCase(Locale.ROOT);
                AllocatedDd dd = context.dd(ddName).orElseThrow(() -> new Failure(
                        String.format("IEC130I %-8s DD STATEMENT MISSING", ddName)));
                String name = dd.datasetName();
                if (name != null && store.isCluster(name)) {
                    return cluster(name, dd.path(), dd);
                }
                return new Data(name, dd.path(), null, dd.recordFormat(), dd.recordLength(), 0, 0, dd);
            }
            Optional<AmsSyntax.Parameter> byName = AmsSyntax.find(parameters, dataset);
            if (byName.isEmpty()) {
                throw new Failure("IDC3203I ITEM '" + file + "' OR '" + dataset + "' IS REQUIRED");
            }
            String name = byName.get().value().toUpperCase(Locale.ROOT);
            if (!store.exists(name)) {
                messages.add("IKJ56228I DATA SET " + name + " NOT IN CATALOG OR CATALOG CAN NOT");
                messages.add("IKJ56228I BE ACCESSED");
                messages.add("IDC0005I NUMBER OF RECORDS PROCESSED WAS 0");
                throw new Failure();
            }
            context.dynamicallyAllocated(name);
            if (store.isCluster(name)) {
                return cluster(name, store.path(name), null);
            }
            DatasetStore.Attributes attributes = store.attributes(name)
                    .orElse(new DatasetStore.Attributes(null, 0));
            return new Data(name, store.path(name), null, attributes.recordFormat(), attributes.recordLength(),
                    0, 0, null);
        }

        private Data cluster(String name, Path path, AllocatedDd dd) {
            DatasetStore.Attributes attributes = store.attributes(name).orElseThrow();
            return new Data(name, path, attributes.organization(), attributes.recordFormat(),
                    attributes.recordLength(), attributes.keyOffset(), attributes.keyLength(), dd);
        }

        private String printable(byte[] bytes) {
            String text = new String(bytes, context.dataCharset());
            StringBuilder result = new StringBuilder(text.length());
            text.codePoints().forEach(codePoint -> result.appendCodePoint(
                    Character.isISOControl(codePoint) ? '.' : codePoint));
            return result.toString();
        }

        private void dump(byte[] record, List<String> messages) {
            for (int offset = 0; offset < record.length; offset += DUMP_BYTES) {
                byte[] part = Arrays.copyOfRange(record, offset, Math.min(record.length, offset + DUMP_BYTES));
                StringBuilder line = new StringBuilder(String.format("%06X ", offset));
                for (int group = 0; group < DUMP_BYTES; group += 4) {
                    line.append(' ');
                    for (int index = group; index < group + 4; index++) {
                        line.append(index < part.length ? String.format("%02X", part[index] & 0xFF) : "  ");
                    }
                }
                StringBuilder characters = new StringBuilder();
                for (byte value : part) {
                    characters.append(value >= 0x20 && value < 0x7F ? (char) value : '.');
                }
                messages.add(line + "  *" + characters + "*");
            }
        }
    }

    private static void chunks(String text, int width, List<String> lines) {
        if (text.isEmpty()) {
            lines.add("");
        }
        for (int start = 0; start < text.length(); start += width) {
            lines.add(text.substring(start, Math.min(text.length(), start + width)));
        }
    }

    private static int comparePrefix(byte[] key, byte[] prefix) {
        int length = Math.min(prefix.length, key.length);
        return Arrays.compareUnsigned(Arrays.copyOf(key, length), Arrays.copyOf(prefix, length));
    }

    private static String hex(byte[] bytes) {
        return HexFormat.of().withUpperCase().formatHex(bytes);
    }

    private static int number(String value) {
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid number: " + value, e);
        }
    }
}
