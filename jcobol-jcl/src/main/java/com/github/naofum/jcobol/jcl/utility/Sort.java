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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/**
 * A DFSORT subset for {@code PGM=SORT}, {@code ICEMAN}, and {@code DFSORT}.
 *
 * <p>Control statements (from {@code SYSIN}): {@code SORT}, {@code MERGE}, {@code OPTION},
 * {@code INCLUDE}, {@code OMIT}, {@code INREC}, {@code OUTREC}, {@code SUM}, {@code OUTFIL},
 * {@code RECORD}, and {@code END}. Input is {@code SORTIN} (or {@code SORTIN01}-{@code SORTIN99}
 * for {@code MERGE}); output is {@code SORTOUT} or the {@code OUTFIL} DD statements; messages go to
 * {@code SYSOUT}. Character data is compared byte by byte in the data encoding (not EBCDIC).
 */
final class Sort implements StepProgram {

    private static final int ERROR = 16;

    /** System property with the memory for records in a sort, such as {@code 256M}. */
    static final String MEMORY_PROPERTY = "jcobol.sort.memory";
    private static final long DEFAULT_MEMORY = 64L * 1024 * 1024;
    private static final int RDW = 4;
    private static final Set<String> FORMATS = Set.of("CH", "BI", "ZD", "PD", "FI", "AQ", "AC");
    private static final Set<String> OPERATORS = Set.of("EQ", "NE", "GT", "GE", "LT", "LE");
    private static final DateTimeFormatter STAMP =
            DateTimeFormatter.ofPattern("HH:mm 'ON' EEE MMM dd, yyyy", Locale.ENGLISH);

    /** A control statement error, reported with a DFSORT message. */
    private static final class SortError extends Exception {
        private static final long serialVersionUID = 1L;

        SortError(String message) {
            super(message);
        }
    }

    /** A sort or sum field: 0-based offset, length, format, ascending. */
    private record Field(int offset, int length, String format, boolean ascending) {
    }

    /** A record selection condition. */
    private interface Condition {
        boolean test(byte[] record);
    }

    /** One part of a reformatted record. */
    private interface Item {
        void append(byte[] record, ByteArrayOutputStream out);
    }

    /** One OUTFIL group. */
    private static final class OutFile {
        private final List<String> ddNames = new ArrayList<>();
        private final List<Output> outputs = new ArrayList<>();
        private Condition include;
        private boolean save;
        private List<Item> build;
        private long count;

        void write(byte[] record) throws IOException {
            byte[] output = build == null ? record : build(build, record);
            count++;
            for (Output target : outputs) {
                target.write(output);
            }
        }
    }

    /** The parsed control statements. */
    private static final class Control {
        private List<Field> sortFields;
        private boolean copy;
        private boolean merge;
        private Condition include;
        private List<Item> inrec;
        private List<Item> outrec;
        private List<Field> sumFields;
        private boolean sumNone;
        private long skip;
        private long stopAfter = Long.MAX_VALUE;
        private final List<OutFile> outFiles = new ArrayList<>();
    }

    @Override
    public int run(StepContext context) throws IOException {
        List<String> messages = new ArrayList<>();
        int returnCode;
        try {
            returnCode = sort(context, messages);
        } catch (SortError error) {
            messages.add(error.getMessage());
            messages.add("ICE052I 3 END OF DFSORT");
            returnCode = ERROR;
        }
        Optional<AllocatedDd> sysout = context.dd("SYSOUT");
        if (sysout.isPresent() && !sysout.get().dummy()) {
            Files.write(sysout.get().path(), messages, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        }
        return returnCode;
    }

    private int sort(StepContext context, List<String> messages) throws IOException, SortError {
        Charset charset = context.dataCharset();
        messages.add("ICE000I 1 - CONTROL STATEMENTS FOR JCOBOL SORT - "
                + context.time().format(STAMP).toUpperCase(Locale.ROOT) + " -");
        List<String> statements = new ArrayList<>();
        Optional<AllocatedDd> sysin = context.dd("SYSIN");
        if (sysin.isPresent() && !sysin.get().dummy()) {
            List<String> lines = new ArrayList<>();
            if (sysin.get().lines() != null) {
                lines.addAll(sysin.get().lines());
            } else {
                for (byte[] record : Records.read(sysin.get().path(), sysin.get().recordFormat(),
                        sysin.get().recordLength())) {
                    lines.add(new String(record, charset));
                }
            }
            for (String line : lines) {
                messages.add((line.length() > 71 ? line.substring(0, 71) : line).stripTrailing());
            }
            statements = statements(lines);
        }
        Control control = parse(statements, charset);
        if (control.sortFields == null && !control.copy) {
            throw new SortError("ICE010A 0 NO SORT OR MERGE CONTROL STATEMENT");
        }

        List<AllocatedDd> inputs = new ArrayList<>();
        if (control.merge) {
            for (int number = 1; number <= 99; number++) {
                context.dd(String.format("SORTIN%02d", number)).ifPresent(inputs::add);
            }
            if (inputs.isEmpty()) {
                throw new SortError("ICE056A 0 SORTIN01 NOT DEFINED");
            }
        } else {
            inputs.add(context.dd("SORTIN").orElseThrow(() -> new SortError("ICE056A 0 SORTIN NOT DEFINED")));
        }
        AllocatedDd first = inputs.get(0);
        String format = first.recordFormat();
        int length = first.recordLength();
        boolean variable = Records.family(format, length) == 'V';
        messages.add("ICE201I 0 RECORD TYPE IS " + (variable ? "V" : "F") + " - DATA STARTS IN POSITION "
                + (variable ? RDW + 1 : 1));

        Counts counts = new Counts();
        boolean reformatted = control.outrec != null || control.inrec != null;
        List<Output> outputs = new ArrayList<>();
        try {
            if (control.outFiles.isEmpty()) {
                AllocatedDd sortout = context.dd("SORTOUT")
                        .orElseThrow(() -> new SortError("ICE056A 0 SORTOUT NOT DEFINED"));
                outputs.add(new Output(context, sortout, format, length, reformatted));
            } else {
                for (OutFile outFile : control.outFiles) {
                    for (String ddName : outFile.ddNames) {
                        AllocatedDd dd = context.dd(ddName)
                                .orElseThrow(() -> new SortError("ICE056A 0 " + ddName + " NOT DEFINED"));
                        Output output = new Output(context, dd, format, length,
                                reformatted || outFile.build != null);
                        outFile.outputs.add(output);
                        outputs.add(output);
                    }
                }
            }
            int workFiles = 0;
            SortStreams.Source ordered;
            if (control.merge && !control.copy) {
                List<SortStreams.Source> sources = new ArrayList<>();
                for (AllocatedDd input : inputs) {
                    sources.add(input(List.of(input), control, variable, counts));
                }
                ordered = SortStreams.merge(sources, comparator(control.sortFields));
            } else if (control.copy) {
                ordered = input(inputs, control, variable, counts);
            } else {
                Path work = workDirectory(context);
                SortStreams.Sorted sorted = SortStreams.sort(input(inputs, control, variable, counts),
                        comparator(control.sortFields), memoryLimit(), work);
                ordered = sorted.source();
                workFiles = sorted.workFiles();
            }
            try (SortStreams.Source source = control.sumNone || control.sumFields != null
                    ? sum(ordered, control, counts) : ordered) {
                for (byte[] record = source.next(); record != null; record = source.next()) {
                    if (control.outrec != null) {
                        record = build(control.outrec, record);
                    }
                    if (variable) {
                        record = Arrays.copyOfRange(record, Math.min(RDW, record.length), record.length);
                    }
                    counts.out++;
                    distribute(record, control, outputs);
                }
            }
            for (Output output : outputs) {
                output.close();
            }
            outputs.clear();
            if (workFiles > 0) {
                messages.add("JCB010I SORT USED " + workFiles + " WORK FILES");
            }
        } finally {
            for (Output output : outputs) {
                output.abandon();
            }
        }
        if (counts.deleted > 0) {
            messages.add("ICE055I 0 INSERT 0, DELETE " + counts.deleted);
        }
        messages.add("ICE054I 0 RECORDS - IN: " + counts.in + ", OUT: " + counts.out);
        for (OutFile outFile : control.outFiles) {
            messages.add("ICE227I 0 " + String.join(",", outFile.ddNames) + " : RECORDS OUT " + outFile.count);
        }
        messages.add("ICE052I 0 END OF DFSORT");
        return 0;
    }

    /** Record counts for the messages. */
    private static final class Counts {
        private long in;
        private long out;
        private long deleted;
    }

    /**
     * The memory for records in a sort: {@code jcobol.sort.memory} bytes ({@code K}/{@code M}/{@code G}),
     * by default 64 MiB or a quarter of the maximum heap, whichever is smaller.
     */
    static long memoryLimit() {
        String value = System.getProperty(MEMORY_PROPERTY, "").strip().toUpperCase(Locale.ROOT);
        if (value.isEmpty()) {
            return defaultMemory();
        }
        long unit = switch (value.charAt(value.length() - 1)) {
            case 'K' -> 1024L;
            case 'M' -> 1024L * 1024;
            case 'G' -> 1024L * 1024 * 1024;
            default -> 1;
        };
        String digits = unit == 1 ? value : value.substring(0, value.length() - 1);
        try {
            return Math.max(1, Long.parseLong(digits.strip()) * unit);
        } catch (NumberFormatException e) {
            return defaultMemory();
        }
    }

    private static long defaultMemory() {
        return Math.min(DEFAULT_MEMORY, Runtime.getRuntime().maxMemory() / 4);
    }

    private static Path workDirectory(StepContext context) throws IOException {
        if (context.workDirectory() != null) {
            Path work = context.workDirectory().resolve("sortwork");
            Files.createDirectories(work);
            return work;
        }
        return Files.createTempDirectory("jcobol-sort");
    }

    /**
     * The input records after {@code SKIPREC}, {@code INCLUDE}/{@code OMIT}, {@code STOPAFT}, and
     * {@code INREC}, with the RDW positions for variable records.
     */
    private static SortStreams.Source input(List<AllocatedDd> inputs, Control control, boolean variable,
            Counts counts) {
        return new SortStreams.Source() {
            private int index;
            private Records.Reader reader;
            private long read;
            private long accepted;

            @Override
            public byte[] next() throws IOException {
                while (true) {
                    if (accepted >= control.stopAfter) {
                        return null;
                    }
                    if (reader == null) {
                        if (index >= inputs.size()) {
                            return null;
                        }
                        reader = Records.open(inputs.get(index++));
                    }
                    byte[] record = reader.next();
                    if (record == null) {
                        reader.close();
                        reader = null;
                        continue;
                    }
                    read++;
                    if (read <= control.skip) {
                        continue;
                    }
                    if (variable) {
                        record = withRdw(record);
                    }
                    counts.in++;
                    if (control.include != null && !control.include.test(record)) {
                        continue;
                    }
                    accepted++;
                    return control.inrec != null ? build(control.inrec, record) : record;
                }
            }

            @Override
            public void close() throws IOException {
                if (reader != null) {
                    reader.close();
                    reader = null;
                }
            }
        };
    }

    /** Writes a record to the OUTFIL groups (SAVE receives records no other group took), or SORTOUT. */
    private static void distribute(byte[] record, Control control, List<Output> outputs) throws IOException {
        if (control.outFiles.isEmpty()) {
            outputs.get(0).write(record);
            return;
        }
        boolean taken = false;
        for (OutFile outFile : control.outFiles) {
            if (!outFile.save && (outFile.include == null || outFile.include.test(record))) {
                outFile.write(record);
                taken = true;
            }
        }
        if (!taken) {
            for (OutFile outFile : control.outFiles) {
                if (outFile.save) {
                    outFile.write(record);
                }
            }
        }
    }

    private static byte[] withRdw(byte[] data) {
        byte[] result = new byte[data.length + RDW];
        int length = result.length;
        result[0] = (byte) (length >> 8);
        result[1] = (byte) length;
        System.arraycopy(data, 0, result, RDW, data.length);
        return result;
    }

    /**
     * One output DD. Records are written as they come. When the record length of a reformatted
     * fixed-length output is not coded, records go to a work file first and are written with the
     * length of the longest record at the end.
     */
    private static final class Output {
        private final StepContext context;
        private final AllocatedDd dd;
        private String format;
        private int length;
        private final Records.Writer writer;
        private final Path pending;
        private final java.io.DataOutputStream pendingOut;
        private int longest;

        Output(StepContext context, AllocatedDd dd, String inputFormat, int inputLength, boolean reformatted)
                throws IOException {
            this.context = context;
            this.dd = dd;
            Records.Writer created = null;
            Path waiting = null;
            java.io.DataOutputStream waitingOut = null;
            if (dd.dummy()) {
                format = null;
            } else if (dd.kind() == AllocatedDd.Kind.SYSOUT) {
                created = Records.create(dd.path(), null, 0, true);
            } else {
                format = dd.recordFormat();
                length = dd.recordLength();
                boolean coded = format != null || length > 0;
                if (!coded) {
                    format = inputFormat;
                    length = inputLength;
                }
                if (!coded && reformatted && Records.family(format, length) == 'F') {
                    waiting = Files.createTempFile(workDirectory(context), "sortout", ".tmp");
                    waitingOut = new java.io.DataOutputStream(new java.io.BufferedOutputStream(
                            Files.newOutputStream(waiting)));
                    longest = 0;
                } else {
                    created = Records.create(dd.path(), format, length, dd.append());
                    if (!coded && Records.family(format, length) != 'L') {
                        context.setRecordAttributes(dd.name(), format, length);
                    }
                }
            }
            this.writer = created;
            this.pending = waiting;
            this.pendingOut = waitingOut;
        }

        void write(byte[] record) throws IOException {
            if (writer != null) {
                writer.write(dd.kind() == AllocatedDd.Kind.SYSOUT ? Records.stripTrailing(record) : record);
            } else if (pendingOut != null) {
                pendingOut.writeInt(record.length);
                pendingOut.write(record);
                longest = Math.max(longest, record.length);
            }
        }

        void close() throws IOException {
            if (writer != null) {
                writer.close();
                return;
            }
            if (pendingOut == null) {
                return;
            }
            pendingOut.close();
            int fixed = longest > 0 ? longest : length;
            try (java.io.DataInputStream in = new java.io.DataInputStream(new java.io.BufferedInputStream(
                    Files.newInputStream(pending)));
                    Records.Writer out = Records.create(dd.path(), format, fixed, dd.append())) {
                while (true) {
                    int size;
                    try {
                        size = in.readInt();
                    } catch (java.io.EOFException e) {
                        break;
                    }
                    out.write(in.readNBytes(size));
                }
            } finally {
                Files.deleteIfExists(pending);
            }
            context.setRecordAttributes(dd.name(), format, fixed);
        }

        /** Releases files after a failure. */
        void abandon() {
            try {
                if (writer != null) {
                    writer.close();
                }
                if (pendingOut != null) {
                    pendingOut.close();
                    Files.deleteIfExists(pending);
                }
            } catch (IOException ignored) {
                // The step has already failed.
            }
        }
    }
    // Statements --------------------------------------------------------------------------

    /** Joins continuation lines; a statement continues after a trailing comma. */
    private static List<String> statements(List<String> lines) {
        List<String> result = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean continued = false;
        for (String raw : lines) {
            if (raw.startsWith("*")) {
                continue;
            }
            String line = (raw.length() > 71 ? raw.substring(0, 71) : raw);
            String text = continued ? line.strip() : stripLabel(line);
            if (text.isEmpty() && !continued) {
                continue;
            }
            text = removeComment(text, continued);
            current.append(text);
            continued = text.endsWith(",");
            if (!continued) {
                result.add(current.toString());
                current.setLength(0);
            }
        }
        if (current.length() > 0) {
            result.add(current.toString());
        }
        return result;
    }

    private static String stripLabel(String line) {
        if (!line.isEmpty() && line.charAt(0) != ' ') {
            int blank = line.indexOf(' ');
            return blank < 0 ? "" : line.substring(blank).strip();
        }
        return line.strip();
    }

    /** Removes the comment after the operands: text after the first blank outside apostrophes. */
    private static String removeComment(String text, boolean continued) {
        int operator = continued ? -1 : text.indexOf(' ');
        int start = operator < 0 ? 0 : operator;
        while (start < text.length() && text.charAt(start) == ' ') {
            start++;
        }
        boolean quoted = false;
        for (int index = start; index < text.length(); index++) {
            char character = text.charAt(index);
            if (character == '\'') {
                quoted = !quoted;
            } else if (character == ' ' && !quoted) {
                return text.substring(0, index);
            }
        }
        return text;
    }

    private Control parse(List<String> statements, Charset charset) throws SortError {
        Control control = new Control();
        for (String statement : statements) {
            int blank = statement.indexOf(' ');
            String verb = (blank < 0 ? statement : statement.substring(0, blank)).toUpperCase(Locale.ROOT);
            String operands = blank < 0 ? "" : statement.substring(blank).strip();
            Map<String, String> keywords = keywords(operands);
            switch (verb) {
                case "SORT", "MERGE" -> {
                    control.merge = verb.equals("MERGE");
                    String fields = keywords.get("FIELDS");
                    if (fields == null) {
                        throw new SortError("ICE007A 1 SYNTAX ERROR - FIELDS IS REQUIRED");
                    }
                    if (fields.equals("COPY")) {
                        control.copy = true;
                    } else {
                        control.sortFields = fields(fields, keywords.get("FORMAT"), true);
                    }
                }
                case "OPTION" -> {
                    for (String option : split(operands)) {
                        String upper = option.toUpperCase(Locale.ROOT);
                        if (upper.equals("COPY")) {
                            control.copy = true;
                        } else if (upper.startsWith("SKIPREC=")) {
                            control.skip = Long.parseLong(upper.substring(8));
                        } else if (upper.startsWith("STOPAFT=")) {
                            control.stopAfter = Long.parseLong(upper.substring(8));
                        }
                    }
                }
                case "INCLUDE", "OMIT" -> {
                    String cond = keywords.get("COND");
                    if (cond == null) {
                        throw new SortError("ICE007A 1 SYNTAX ERROR - COND IS REQUIRED");
                    }
                    Condition condition = condition(cond, keywords.get("FORMAT"), charset);
                    control.include = verb.equals("OMIT") ? record -> !condition.test(record) : condition;
                }
                case "INREC", "OUTREC" -> {
                    String fields = keywords.getOrDefault("BUILD", keywords.get("FIELDS"));
                    if (fields == null) {
                        throw new SortError("ICE007A 1 SYNTAX ERROR - BUILD OR FIELDS IS REQUIRED");
                    }
                    List<Item> items = items(fields, charset);
                    if (verb.equals("INREC")) {
                        control.inrec = items;
                    } else {
                        control.outrec = items;
                    }
                }
                case "SUM" -> {
                    String fields = keywords.get("FIELDS");
                    if ("NONE".equals(fields) || "(NONE)".equals(fields)) {
                        control.sumNone = true;
                    } else if (fields != null) {
                        control.sumFields = fields(fields, keywords.get("FORMAT"), false);
                    } else {
                        throw new SortError("ICE007A 1 SYNTAX ERROR - FIELDS IS REQUIRED");
                    }
                }
                case "OUTFIL" -> control.outFiles.add(outFile(keywords, operands, charset));
                case "RECORD", "END", "ALTSEQ", "DEBUG" -> {
                }
                default -> throw new SortError("ICE005A 0 STATEMENT DEFINER ERROR - " + verb);
            }
        }
        return control;
    }

    private OutFile outFile(Map<String, String> keywords, String operands, Charset charset) throws SortError {
        OutFile outFile = new OutFile();
        String names = keywords.getOrDefault("FNAMES", "SORTOUT");
        for (String name : JclLists.items(names)) {
            outFile.ddNames.add(name.toUpperCase(Locale.ROOT));
        }
        String include = keywords.get("INCLUDE");
        String omit = keywords.get("OMIT");
        if (include != null) {
            outFile.include = condition(include, null, charset);
        } else if (omit != null) {
            Condition condition = condition(omit, null, charset);
            outFile.include = record -> !condition.test(record);
        }
        for (String option : split(operands)) {
            if (option.equalsIgnoreCase("SAVE")) {
                outFile.save = true;
            }
        }
        String build = keywords.getOrDefault("BUILD", keywords.get("OUTREC"));
        if (build != null) {
            outFile.build = items(build, charset);
        }
        return outFile;
    }

    /** Keyword operands: {@code KEY=value}, where a value may be parenthesized. */
    private static Map<String, String> keywords(String operands) {
        Map<String, String> result = new TreeMap<>();
        for (String operand : split(operands)) {
            int equals = operand.indexOf('=');
            if (equals > 0) {
                String value = operand.substring(equals + 1);
                if (value.startsWith("(") && value.endsWith(")") && !value.equals("(NONE)")) {
                    value = value.substring(1, value.length() - 1);
                }
                result.put(operand.substring(0, equals).toUpperCase(Locale.ROOT), value);
            }
        }
        return result;
    }

    /** Splits at commas outside parentheses and apostrophes. */
    private static List<String> split(String text) {
        List<String> result = new ArrayList<>();
        int depth = 0;
        boolean quoted = false;
        int start = 0;
        for (int index = 0; index < text.length(); index++) {
            char character = text.charAt(index);
            if (character == '\'') {
                quoted = !quoted;
            } else if (!quoted && character == '(') {
                depth++;
            } else if (!quoted && character == ')') {
                depth--;
            } else if (!quoted && depth == 0 && character == ',') {
                result.add(text.substring(start, index).strip());
                start = index + 1;
            }
        }
        if (start < text.length()) {
            result.add(text.substring(start).strip());
        }
        return result;
    }

    private static List<Field> fields(String text, String defaultFormat, boolean order) throws SortError {
        List<String> items = split(text);
        List<Field> result = new ArrayList<>();
        int index = 0;
        while (index < items.size()) {
            int position = number(items.get(index++));
            int length = number(item(items, index++));
            String format = defaultFormat;
            if (index < items.size() && FORMATS.contains(items.get(index).toUpperCase(Locale.ROOT))) {
                format = items.get(index++).toUpperCase(Locale.ROOT);
            }
            if (format == null) {
                throw new SortError("ICE014A 0 FORMAT MISSING OR INVALID - " + text);
            }
            boolean ascending = true;
            if (order) {
                String direction = item(items, index++).toUpperCase(Locale.ROOT);
                if (!direction.equals("A") && !direction.equals("D")) {
                    throw new SortError("ICE017A 0 INVALID ORDER - " + direction);
                }
                ascending = direction.equals("A");
            }
            result.add(new Field(position - 1, length, format, ascending));
        }
        return result;
    }

    private static String item(List<String> items, int index) throws SortError {
        if (index >= items.size()) {
            throw new SortError("ICE007A 1 SYNTAX ERROR - " + String.join(",", items));
        }
        return items.get(index);
    }

    private static int number(String text) throws SortError {
        try {
            return Integer.parseInt(text.strip());
        } catch (NumberFormatException e) {
            throw new SortError("ICE007A 1 SYNTAX ERROR - " + text);
        }
    }

    // Comparison and summing -------------------------------------------------------------

    private static Comparator<byte[]> comparator(List<Field> fields) {
        return (left, right) -> {
            for (Field field : fields) {
                int result = compare(field(left, field.offset(), field.length()),
                        field(right, field.offset(), field.length()), field.format());
                if (result != 0) {
                    return field.ascending() ? result : -result;
                }
            }
            return 0;
        };
    }

    private static int compare(byte[] left, byte[] right, String format) {
        if (SortNumbers.numeric(format)) {
            return SortNumbers.decode(left, format).compareTo(SortNumbers.decode(right, format));
        }
        return Arrays.compareUnsigned(left, right);
    }

    private static byte[] field(byte[] record, int offset, int length) {
        byte[] result = new byte[length];
        Arrays.fill(result, (byte) ' ');
        if (offset < record.length) {
            System.arraycopy(record, offset, result, 0, Math.min(length, record.length - offset));
        }
        return result;
    }

    /** Keeps the first record of each key; with {@code SUM FIELDS}, adds the fields of the others to it. */
    private static SortStreams.Source sum(SortStreams.Source source, Control control, Counts counts) {
        Comparator<byte[]> keys = comparator(control.sortFields == null ? List.of() : control.sortFields);
        return new SortStreams.Source() {
            private byte[] pending;
            private boolean started;

            @Override
            public byte[] next() throws IOException {
                if (!started) {
                    started = true;
                    byte[] first = source.next();
                    pending = first == null ? null : first.clone();
                }
                byte[] current = pending;
                if (current == null) {
                    return null;
                }
                while (true) {
                    byte[] record = source.next();
                    if (record == null) {
                        pending = null;
                        return current;
                    }
                    if (keys.compare(current, record) != 0) {
                        pending = record.clone();
                        return current;
                    }
                    counts.deleted++;
                    if (control.sumFields != null) {
                        add(current, record, control.sumFields);
                    }
                }
            }

            @Override
            public void close() throws IOException {
                source.close();
            }
        };
    }

    private static void add(byte[] current, byte[] record, List<Field> fields) {
        for (Field field : fields) {
            BigInteger total = SortNumbers.decode(field(current, field.offset(), field.length()), field.format())
                    .add(SortNumbers.decode(field(record, field.offset(), field.length()), field.format()));
            byte[] encoded = SortNumbers.encode(total, field.length(), field.format());
            if (field.offset() + field.length() <= current.length) {
                System.arraycopy(encoded, 0, current, field.offset(), field.length());
            }
        }
    }
    // INCLUDE and OMIT conditions ---------------------------------------------------------

    private static Condition condition(String text, String defaultFormat, Charset charset) throws SortError {
        List<String> tokens = split(text);
        int[] position = {0};
        Condition result = or(tokens, position, defaultFormat, charset);
        if (position[0] != tokens.size()) {
            throw new SortError("ICE007A 1 SYNTAX ERROR - " + text);
        }
        return result;
    }

    private static Condition or(List<String> tokens, int[] position, String format, Charset charset)
            throws SortError {
        Condition left = and(tokens, position, format, charset);
        while (position[0] < tokens.size() && isOr(tokens.get(position[0]))) {
            position[0]++;
            Condition first = left;
            Condition second = and(tokens, position, format, charset);
            left = record -> first.test(record) || second.test(record);
        }
        return left;
    }

    private static Condition and(List<String> tokens, int[] position, String format, Charset charset)
            throws SortError {
        Condition left = primary(tokens, position, format, charset);
        while (position[0] < tokens.size() && isAnd(tokens.get(position[0]))) {
            position[0]++;
            Condition first = left;
            Condition second = primary(tokens, position, format, charset);
            left = record -> first.test(record) && second.test(record);
        }
        return left;
    }

    private static boolean isOr(String token) {
        return token.equalsIgnoreCase("OR") || token.equals("|");
    }

    private static boolean isAnd(String token) {
        return token.equalsIgnoreCase("AND") || token.equals("&");
    }

    private static Condition primary(List<String> tokens, int[] position, String defaultFormat, Charset charset)
            throws SortError {
        String token = item(tokens, position[0]);
        if (token.startsWith("(") && token.endsWith(")")) {
            position[0]++;
            return condition(token.substring(1, token.length() - 1), defaultFormat, charset);
        }
        int offset = number(item(tokens, position[0]++)) - 1;
        int length = number(item(tokens, position[0]++));
        String format = defaultFormat;
        if (FORMATS.contains(item(tokens, position[0]).toUpperCase(Locale.ROOT))) {
            format = tokens.get(position[0]++).toUpperCase(Locale.ROOT);
        }
        if (format == null) {
            throw new SortError("ICE014A 0 FORMAT MISSING OR INVALID");
        }
        String operator = item(tokens, position[0]++).toUpperCase(Locale.ROOT);
        if (!OPERATORS.contains(operator)) {
            throw new SortError("ICE007A 1 SYNTAX ERROR - INVALID OPERATOR " + operator);
        }
        String value = item(tokens, position[0]++);
        String fieldFormat = format;
        if (position[0] + 1 < tokens.size() && isInteger(value) && isInteger(tokens.get(position[0]))
                && position[0] + 1 < tokens.size()
                && FORMATS.contains(tokens.get(position[0] + 1).toUpperCase(Locale.ROOT))) {
            int otherOffset = Integer.parseInt(value) - 1;
            int otherLength = Integer.parseInt(tokens.get(position[0]++));
            String otherFormat = tokens.get(position[0]++).toUpperCase(Locale.ROOT);
            return record -> result(operator, compareFields(field(record, offset, length), fieldFormat,
                    field(record, otherOffset, otherLength), otherFormat));
        }
        if (SortNumbers.numeric(format) && isSignedInteger(value)) {
            BigInteger constant = new BigInteger(value.replace("+", ""));
            return record -> result(operator,
                    SortNumbers.decode(field(record, offset, length), fieldFormat).compareTo(constant));
        }
        byte[] constant = Records.fixed(constant(value, charset), length);
        return record -> result(operator, Arrays.compareUnsigned(field(record, offset, length), constant));
    }

    private static int compareFields(byte[] left, String leftFormat, byte[] right, String rightFormat) {
        if (SortNumbers.numeric(leftFormat) && SortNumbers.numeric(rightFormat)) {
            return SortNumbers.decode(left, leftFormat).compareTo(SortNumbers.decode(right, rightFormat));
        }
        int length = Math.max(left.length, right.length);
        return Arrays.compareUnsigned(Records.fixed(left, length), Records.fixed(right, length));
    }

    private static boolean result(String operator, int comparison) {
        return switch (operator) {
            case "EQ" -> comparison == 0;
            case "NE" -> comparison != 0;
            case "GT" -> comparison > 0;
            case "GE" -> comparison >= 0;
            case "LT" -> comparison < 0;
            default -> comparison <= 0;
        };
    }

    private static boolean isInteger(String text) {
        return !text.isEmpty() && text.chars().allMatch(Character::isDigit);
    }

    private static boolean isSignedInteger(String text) {
        String digits = text.startsWith("+") || text.startsWith("-") ? text.substring(1) : text;
        return isInteger(digits);
    }

    /** {@code C'text'} or {@code X'hex'}. */
    private static byte[] constant(String text, Charset charset) throws SortError {
        String upper = text.toUpperCase(Locale.ROOT);
        if ((upper.startsWith("C'") || upper.startsWith("X'")) && text.endsWith("'") && text.length() >= 3) {
            String body = text.substring(2, text.length() - 1);
            if (upper.startsWith("C'")) {
                return body.replace("''", "'").getBytes(charset);
            }
            if (body.length() % 2 != 0) {
                throw new SortError("ICE007A 1 SYNTAX ERROR - " + text);
            }
            byte[] result = new byte[body.length() / 2];
            for (int index = 0; index < result.length; index++) {
                result[index] = (byte) Integer.parseInt(body.substring(index * 2, index * 2 + 2), 16);
            }
            return result;
        }
        throw new SortError("ICE007A 1 SYNTAX ERROR - INVALID CONSTANT " + text);
    }

    // INREC, OUTREC, and OUTFIL BUILD ------------------------------------------------------

    private static List<Item> items(String text, Charset charset) throws SortError {
        List<String> tokens = split(text);
        List<Item> result = new ArrayList<>();
        int index = 0;
        while (index < tokens.size()) {
            String token = tokens.get(index++);
            int colon = token.indexOf(':');
            if (colon > 0 && isInteger(token.substring(0, colon))) {
                int column = Integer.parseInt(token.substring(0, colon));
                result.add((record, out) -> {
                    while (out.size() < column - 1) {
                        out.write(' ');
                    }
                });
                token = token.substring(colon + 1);
                if (token.isEmpty()) {
                    continue;
                }
            }
            if (isInteger(token)) {
                int offset = Integer.parseInt(token) - 1;
                if (index < tokens.size() && isInteger(tokens.get(index))) {
                    int length = Integer.parseInt(tokens.get(index++));
                    if (index < tokens.size() && FORMATS.contains(tokens.get(index).toUpperCase(Locale.ROOT))) {
                        throw new SortError("ICE007A 1 SYNTAX ERROR - EDITING IS NOT SUPPORTED: " + text);
                    }
                    result.add((record, out) -> out.writeBytes(field(record, offset, length)));
                } else {
                    result.add((record, out) -> {
                        if (offset < record.length) {
                            out.write(record, offset, record.length - offset);
                        }
                    });
                }
                continue;
            }
            String upper = token.toUpperCase(Locale.ROOT);
            int digits = 0;
            while (digits < upper.length() && Character.isDigit(upper.charAt(digits))) {
                digits++;
            }
            int repeat = digits == 0 ? 1 : Integer.parseInt(upper.substring(0, digits));
            String rest = token.substring(digits);
            String restUpper = upper.substring(digits);
            byte[] bytes;
            if (restUpper.equals("X")) {
                bytes = new byte[] {' '};
            } else if (restUpper.equals("Z")) {
                bytes = new byte[] {0};
            } else if (restUpper.startsWith("C'") || restUpper.startsWith("X'")) {
                bytes = constant(rest, charset);
            } else {
                throw new SortError("ICE007A 1 SYNTAX ERROR - " + token);
            }
            byte[] value = bytes;
            int times = repeat;
            result.add((record, out) -> {
                for (int count = 0; count < times; count++) {
                    out.writeBytes(value);
                }
            });
        }
        return result;
    }

    private static byte[] build(List<Item> items, byte[] record) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (Item item : items) {
            item.append(record, out);
        }
        return out.toByteArray();
    }

    /** Items of a parenthesized or single DD name list. */
    private static final class JclLists {
        private JclLists() {
        }

        static List<String> items(String text) {
            List<String> result = new ArrayList<>();
            for (String item : split(text.startsWith("(") && text.endsWith(")")
                    ? text.substring(1, text.length() - 1) : text)) {
                if (!item.isEmpty()) {
                    result.add(item);
                }
            }
            return result;
        }
    }
}
