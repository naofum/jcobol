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

import java.io.IOException;
import java.io.OutputStream;
import java.io.StringReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Runs registered external commands as job steps, and {@code BPXBATCH} when it is enabled.
 *
 * <p>Commands are registered in a properties file; only registered commands can run. For a
 * program {@code NAME}:
 *
 * <pre>
 * NAME.command   = program to start (no shell), found on PATH or relative to the file
 * NAME.args      = arguments; ${PARM}, ${DD:ddname}, ${JOBNAME}, ${STEPNAME}, ${JOBID}
 * NAME.workdir   = working directory (default: the current directory)
 * NAME.timeout   = time limit in seconds (EXEC TIME= also applies)
 * NAME.records   = fixed (default) or text: how in-stream data DD files are passed
 * NAME.encoding  = character encoding of the process (default: the data encoding)
 * NAME.log       = full (default), command, or none: what the job log shows
 * NAME.env.VAR   = environment variable
 * </pre>
 *
 * <p>Any key can have an operating-system variant, {@code NAME.command.windows} or
 * {@code NAME.command.unix}, that wins over the plain key. Without {@code args}, a non-empty PARM
 * is passed as the only argument.
 *
 * <p>The process gets {@code DD_<ddname>} for each DD statement; standard input is the
 * {@code STDIN} DD (or {@code SYSIN}) as text lines; standard output and error go to the
 * {@code STDOUT} and {@code STDERR} DD statements, or to the spool files
 * {@code <step>.STDOUT} and {@code <step>.STDERR}. The exit code is the return code. A
 * program that cannot be started ends with {@code S806}; one that exceeds its time limit is
 * stopped and ends with {@code S322}.
 *
 * <p>{@code BPXBATCH.enabled = true} enables {@code EXEC PGM=BPXBATCH}: {@code PARM='SH command'}
 * runs the command with the shell ({@code BPXBATCH.shell}, default {@code /bin/sh} or
 * {@code cmd.exe}, with {@code BPXBATCH.shellArgs}, default {@code -c} or {@code /c});
 * {@code PARM='PGM program args'} starts a program directly; without PARM the shell reads commands
 * from {@code STDIN}. {@code STDPARM} replaces PARM and {@code STDENV} adds environment variables,
 * as on z/OS.
 */
public final class CommandLauncher implements ProgramLauncher {

    /** The z/OS program that runs shell commands. */
    public static final String BPXBATCH = "BPXBATCH";

    private static final String NOT_STARTED = "S806";
    private static final String TIME_EXCEEDED = "S322";
    private static final String DD_MISSING = "U0016";
    private static final int RETURN_CODE_MASK = 0xFFF;
    private static final Pattern NAME = Pattern.compile("[A-Z@#$][A-Z0-9@#$]{0,7}");
    private static final Pattern VARIABLE = Pattern.compile("\\$\\{(PARM|JOBNAME|STEPNAME|JOBID|DD:([^}]+))}");
    private static final boolean WINDOWS =
            System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");

    private final Properties properties;
    private final Path base;
    private final boolean windows;

    private CommandLauncher(Properties properties, Path base, boolean windows) {
        this.properties = properties;
        this.base = base;
        this.windows = windows;
        for (String name : names()) {
            if (!NAME.matcher(name).matches()) {
                throw new IllegalArgumentException("Invalid program name in the command registry: " + name);
            }
            if (!name.equals(BPXBATCH) && value(name, "command") == null) {
                throw new IllegalArgumentException("Command " + name + " has no command");
            }
            String records = value(name, "records");
            if (records != null && !records.equals("text") && !records.equals("fixed")) {
                throw new IllegalArgumentException("Command " + name + ": records must be text or fixed");
            }
            String timeout = value(name, "timeout");
            if (timeout != null && !timeout.matches("[0-9]+")) {
                throw new IllegalArgumentException("Command " + name + ": timeout must be seconds");
            }
            String encoding = value(name, "encoding");
            if (encoding != null && !Charset.isSupported(encoding)) {
                throw new IllegalArgumentException("Command " + name + ": unknown encoding " + encoding);
            }
            String log = value(name, "log");
            if (log != null && !Set.of("full", "command", "none").contains(log)) {
                throw new IllegalArgumentException("Command " + name + ": log must be full, command, or none");
            }
            for (String key : List.of("command", "command.windows", "command.unix")) {
                String command = properties.getProperty(name + "." + key);
                if (command != null && isBatchFile(command)) {
                    throw new IllegalArgumentException("Command " + name + ": " + command
                            + " is a batch file, which Windows runs through cmd.exe so that its"
                            + " arguments can run other commands; register cmd.exe with /c instead");
                }
            }
        }
    }

    private static boolean isBatchFile(String command) {
        String lower = command.strip().toLowerCase(Locale.ROOT);
        return lower.endsWith(".bat") || lower.endsWith(".cmd");
    }

    /**
     * Reads a command registry. Relative paths in it are resolved against its directory.
     *
     * @param file the properties file
     * @return the launcher for the registered commands
     * @throws IOException if the file cannot be read
     * @throws IllegalArgumentException if the registry is invalid
     */
    public static CommandLauncher load(Path file) throws IOException {
        Properties properties = new Properties();
        String text = Files.readString(file, StandardCharsets.UTF_8);
        // Windows editors may start UTF-8 files with a byte order mark.
        properties.load(new StringReader(text.startsWith("\uFEFF") ? text.substring(1) : text));
        Path parent = file.toAbsolutePath().getParent();
        return new CommandLauncher(properties, parent, WINDOWS);
    }

    /**
     * A registry from properties, for tests and embedding.
     *
     * @param properties the registry entries
     * @param base the directory that relative paths are resolved against
     * @return the launcher for the registered commands
     * @throws IllegalArgumentException if the registry is invalid
     */
    public static CommandLauncher of(Properties properties, Path base) {
        return new CommandLauncher(properties, base.toAbsolutePath(), WINDOWS);
    }

    /**
     * The registered program names, including {@code BPXBATCH} when it is enabled.
     *
     * @return the program names, sorted
     */
    public java.util.Set<String> names() {
        java.util.Set<String> names = new TreeSet<>();
        for (String key : properties.stringPropertyNames()) {
            int dot = key.indexOf('.');
            if (dot > 0) {
                names.add(key.substring(0, dot));
            }
        }
        if (!"true".equalsIgnoreCase(value(BPXBATCH, "enabled"))) {
            names.remove(BPXBATCH);
        }
        return names;
    }

    @Override
    public Optional<StepProgram> find(String name, List<Path> libraries) {
        if (name.equals(BPXBATCH)) {
            return "true".equalsIgnoreCase(value(BPXBATCH, "enabled"))
                    ? Optional.of(this::runBpxbatch)
                    : Optional.empty();
        }
        if (value(name, "command") == null) {
            return Optional.empty();
        }
        return Optional.of(context -> runCommand(name, context));
    }

    private String value(String name, String key) {
        String variant = properties.getProperty(name + "." + key + (windows ? ".windows" : ".unix"));
        return variant != null ? variant : properties.getProperty(name + "." + key);
    }

    private int runCommand(String name, StepContext context) throws IOException, InterruptedException {
        Map<String, Path> files = ddFiles(name, context);
        List<String> command = new ArrayList<>();
        command.add(executable(value(name, "command")));
        String args = value(name, "args");
        if (args == null) {
            if (!context.parm().isEmpty()) {
                command.add(context.parm());
            }
        } else {
            for (String token : tokens(args)) {
                if (token.equals("${PARM}") && context.parm().isEmpty()) {
                    continue;
                }
                command.add(substitute(token, context, files));
            }
        }
        Optional<AllocatedDd> stdin = context.dd("STDIN").or(() -> context.dd("SYSIN"));
        return start(name, command, context, files, stdin, Map.of());
    }

    private int runBpxbatch(StepContext context) throws IOException, InterruptedException {
        Map<String, Path> files = ddFiles(BPXBATCH, context);
        String parm = context.parm();
        Optional<AllocatedDd> stdparm = context.dd("STDPARM");
        if (stdparm.isPresent() && !stdparm.get().dummy()) {
            List<String> parts = new ArrayList<>();
            for (String line : lines(stdparm.get(), context)) {
                if (!line.isBlank()) {
                    parts.add(line.strip());
                }
            }
            parm = String.join(" ", parts);
        }
        Map<String, String> environment = new LinkedHashMap<>();
        Optional<AllocatedDd> stdenv = context.dd("STDENV");
        if (stdenv.isPresent() && !stdenv.get().dummy()) {
            for (String line : lines(stdenv.get(), context)) {
                String entry = line.strip();
                int equals = entry.indexOf('=');
                if (equals > 0 && !entry.startsWith("#")) {
                    environment.put(entry.substring(0, equals), entry.substring(equals + 1));
                }
            }
        }
        String shell = Objects.requireNonNullElse(value(BPXBATCH, "shell"), windows ? "cmd.exe" : "/bin/sh");
        String shellArgs = Objects.requireNonNullElse(value(BPXBATCH, "shellArgs"), windows ? "/c" : "-c");
        List<String> command = new ArrayList<>();
        String trimmed = parm.strip();
        String upper = trimmed.toUpperCase(Locale.ROOT);
        if (upper.equals("SH") || upper.startsWith("SH ")) {
            command.add(executable(shell));
            String text = trimmed.substring(2).strip();
            if (!text.isEmpty()) {
                command.addAll(tokens(shellArgs));
                command.add(text);
            }
        } else if (upper.startsWith("PGM ")) {
            List<String> parts = tokens(trimmed.substring(4).strip());
            if (parts.isEmpty()) {
                throw new StepAbendException(NOT_STARTED, "BPXBATCH PGM needs a program name");
            }
            command.add(executable(parts.get(0)));
            command.addAll(parts.subList(1, parts.size()));
        } else if (trimmed.isEmpty()) {
            command.add(executable(shell));
        } else {
            throw new StepAbendException(NOT_STARTED, "BPXBATCH PARM must start with SH or PGM: " + parm);
        }
        return start(BPXBATCH, command, context, files, context.dd("STDIN"), environment);
    }

    private int start(
            String name,
            List<String> command,
            StepContext context,
            Map<String, Path> files,
            Optional<AllocatedDd> stdin,
            Map<String, String> extraEnvironment) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(command);
        String workdir = value(name, "workdir");
        builder.directory(workdir == null ? Path.of("").toAbsolutePath().toFile() : base.resolve(workdir).toFile());
        Map<String, String> environment = builder.environment();
        files.forEach((ddName, path) -> environment.put("DD_" + ddName, path.toString()));
        environment.put("JCOBOL_JOBNAME", context.jobName());
        environment.put("JCOBOL_STEPNAME", context.stepName());
        environment.put("JCOBOL_JOBID", context.jobId());
        String prefix = name + ".env.";
        for (String key : properties.stringPropertyNames()) {
            if (key.startsWith(prefix) && !key.endsWith(".windows") && !key.endsWith(".unix")) {
                String variable = key.substring(prefix.length());
                environment.put(variable, value(name, "env." + variable));
            }
        }
        environment.putAll(extraEnvironment);

        Path work = workDirectory(context);
        Path input = Files.createTempFile(work, "stdin", ".txt");
        Charset encoding = encoding(name, context);
        if (stdin.isPresent() && !stdin.get().dummy()) {
            writeLines(stdin.get(), context, input, encoding);
        }
        builder.redirectInput(input.toFile());
        Output stdout = output(context, "STDOUT", work, encoding);
        Output stderr = output(context, "STDERR", work, encoding);
        builder.redirectOutput(stdout.redirect());
        builder.redirectError(stderr.redirect());

        String log = Objects.requireNonNullElse(value(name, "log"), "full");
        if (!log.equals("none")) {
            context.systemMessage("JCB001I " + name + " STARTED - "
                    + (log.equals("full") ? display(command) : display(command.subList(0, 1))));
        }
        Process process;
        try {
            process = builder.start();
        } catch (IOException e) {
            cleanUp(stdout, stderr, input);
            throw new StepAbendException(NOT_STARTED, "Cannot start " + command.get(0) + ": " + e.getMessage(), e);
        }
        track(process);
        try {
            Duration limit = timeLimit(name, context);
            boolean finished;
            if (limit == null) {
                process.waitFor();
                finished = true;
            } else {
                finished = process.waitFor(limit.toMillis(), TimeUnit.MILLISECONDS);
            }
            if (!finished) {
                stop(process);
                if (!log.equals("none")) {
                    context.systemMessage("JCB003I " + name + " STOPPED - TIME LIMIT " + limit.toSeconds()
                            + " SECONDS EXCEEDED");
                }
                throw new StepAbendException(TIME_EXCEEDED, name + " exceeded its time limit of " + limit);
            }
            int exit = process.exitValue();
            if (!log.equals("none")) {
                context.systemMessage("JCB002I " + name + " ENDED - EXIT CODE " + exit);
            }
            return exit & RETURN_CODE_MASK;
        } catch (InterruptedException e) {
            stop(process);
            throw e;
        } finally {
            RUNNING.remove(process);
            cleanUp(stdout, stderr, input);
        }
    }

    /** Processes still running; they are stopped when the JVM exits, for example on Ctrl+C. */
    private static final java.util.Set<Process> RUNNING = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static final java.util.concurrent.atomic.AtomicBoolean HOOK =
            new java.util.concurrent.atomic.AtomicBoolean();

    /** Registers the shutdown hook when the first process starts, not when the class loads. */
    private static void track(Process process) {
        if (HOOK.compareAndSet(false, true)) {
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                for (Process running : RUNNING) {
                    running.descendants().forEach(ProcessHandle::destroyForcibly);
                    running.destroyForcibly();
                }
            }, "jcobol-command-cleanup"));
        }
        RUNNING.add(process);
    }

    /** The command line as shown in the job log, with arguments that contain blanks quoted. */
    private static String display(List<String> command) {
        List<String> parts = new ArrayList<>();
        for (String part : command) {
            parts.add(part.isEmpty() || part.chars().anyMatch(Character::isWhitespace) ? "\"" + part + "\"" : part);
        }
        return String.join(" ", parts);
    }

    /** The character encoding of the process: {@code encoding}, or the data encoding of the job. */
    private Charset encoding(String name, StepContext context) {
        String encoding = value(name, "encoding");
        return encoding == null ? context.dataCharset() : Charset.forName(encoding);
    }

    /** Copies captured output to the spool and removes work files; failures do not hide the result. */
    private static void cleanUp(Output stdout, Output stderr, Path input) {
        for (Output output : List.of(stdout, stderr)) {
            try {
                output.finish();
            } catch (IOException e) {
                // The output stays in the work directory, which is removed at job end.
            }
        }
        try {
            Files.deleteIfExists(input);
        } catch (IOException e) {
            // Removed with the work directory at job end.
        }
    }

    private Duration timeLimit(String name, StepContext context) {
        String timeout = value(name, "timeout");
        Duration limit = timeout == null ? null : Duration.ofSeconds(Long.parseLong(timeout));
        Duration step = context.timeLimit().orElse(null);
        if (limit == null) {
            return step;
        }
        return step == null || limit.compareTo(step) < 0 ? limit : step;
    }

    private static void stop(Process process) throws InterruptedException {
        process.descendants().forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly();
        process.waitFor(10, TimeUnit.SECONDS);
    }

    /**
     * The file passed for each DD statement: the allocated file, or for in-stream data with
     * {@code records=text}, a copy as text lines.
     */
    private Map<String, Path> ddFiles(String name, StepContext context) throws IOException {
        boolean text = "text".equals(value(name, "records"));
        Map<String, Path> files = new LinkedHashMap<>();
        for (AllocatedDd dd : context.dds().values()) {
            Path path = dd.path();
            if (text && dd.lines() != null) {
                path = Path.of(dd.path() + ".txt");
                StringBuilder content = new StringBuilder();
                for (String line : dd.lines()) {
                    content.append(line).append(System.lineSeparator());
                }
                Files.write(path, content.toString().getBytes(encoding(name, context)));
            }
            files.put(dd.name(), path.toAbsolutePath());
        }
        return files;
    }

    /** Writes the records of a DD as text lines in {@code encoding}, one record at a time. */
    private static void writeLines(AllocatedDd dd, StepContext context, Path target, Charset encoding)
            throws IOException {
        try (java.io.BufferedWriter writer = Files.newBufferedWriter(target, encoding)) {
            if (dd.lines() != null) {
                for (String line : dd.lines()) {
                    writer.write(line);
                    writer.write(System.lineSeparator());
                }
                return;
            }
            try (Records.Reader reader = Records.open(dd)) {
                for (byte[] record = reader.next(); record != null; record = reader.next()) {
                    writer.write(new String(record, context.dataCharset()));
                    writer.write(System.lineSeparator());
                }
            }
        }
    }

    private static List<String> lines(AllocatedDd dd, StepContext context) throws IOException {
        if (dd.lines() != null) {
            return dd.lines();
        }
        List<String> lines = new ArrayList<>();
        for (byte[] record : Records.read(dd.path(), dd.recordFormat(), dd.recordLength())) {
            lines.add(new String(record, context.dataCharset()));
        }
        return lines;
    }

    private String substitute(String token, StepContext context, Map<String, Path> files) {
        Matcher matcher = VARIABLE.matcher(token);
        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            String replacement;
            if (matcher.group(2) != null) {
                String ddName = matcher.group(2).toUpperCase(Locale.ROOT);
                Path path = files.get(ddName);
                if (path == null) {
                    context.systemMessage(String.format("IEC130I %-8s DD STATEMENT MISSING", ddName));
                    throw new StepAbendException(DD_MISSING, "The command needs DD " + ddName);
                }
                replacement = path.toString();
            } else {
                replacement = switch (matcher.group(1)) {
                    case "PARM" -> context.parm();
                    case "JOBNAME" -> context.jobName();
                    case "STEPNAME" -> context.stepName();
                    default -> context.jobId();
                };
            }
            matcher.appendReplacement(result, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(result);
        return result.toString();
    }

    /** A command path with a directory part is relative to the registry file. */
    private String executable(String command) {
        if ((command.contains("/") || command.contains("\\")) && !Path.of(command).isAbsolute()) {
            return base.resolve(command).normalize().toString();
        }
        return command;
    }

    private static Path workDirectory(StepContext context) throws IOException {
        if (context.workDirectory() != null) {
            Files.createDirectories(context.workDirectory());
            return context.workDirectory();
        }
        return Files.createTempDirectory("jcobol-command");
    }

    /** Splits at blanks; double or single quotes group a token. */
    static List<String> tokens(String text) {
        List<String> result = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inToken = false;
        char quote = 0;
        for (int index = 0; index < text.length(); index++) {
            char character = text.charAt(index);
            if (quote != 0) {
                if (character == quote) {
                    quote = 0;
                } else {
                    current.append(character);
                }
            } else if (character == '"' || character == '\'') {
                quote = character;
                inToken = true;
            } else if (Character.isWhitespace(character)) {
                if (inToken) {
                    result.add(current.toString());
                    current.setLength(0);
                    inToken = false;
                }
            } else {
                current.append(character);
                inToken = true;
            }
        }
        if (inToken) {
            result.add(current.toString());
        }
        return result;
    }

    /**
     * Where a standard output stream goes. The process writes to a temporary file; when it ends,
     * the output is converted from the process encoding and written to its DD (a dataset in the
     * data encoding, SYSOUT in UTF-8) or, without a DD, to a spool file if it is not empty.
     */
    private record Output(
            ProcessBuilder.Redirect redirect,
            Path temporary,
            StepContext context,
            String name,
            AllocatedDd dd,
            Charset encoding) {

        void finish() throws IOException {
            if (temporary == null) {
                return;
            }
            try {
                if (dd == null) {
                    if (Files.size(temporary) == 0) {
                        return;
                    }
                    Path spool = context.spool(name);
                    if (spool != null) {
                        try (OutputStream out = Files.newOutputStream(spool)) {
                            convert(out, StandardCharsets.UTF_8);
                        }
                    } else {
                        convert(System.out, StandardCharsets.UTF_8);
                        System.out.flush();
                    }
                    return;
                }
                boolean sysout = dd.kind() == AllocatedDd.Kind.SYSOUT;
                try (OutputStream out = Files.newOutputStream(dd.path(), StandardOpenOption.CREATE,
                        StandardOpenOption.WRITE,
                        sysout || dd.append() ? StandardOpenOption.APPEND : StandardOpenOption.TRUNCATE_EXISTING)) {
                    convert(out, sysout ? StandardCharsets.UTF_8 : context.dataCharset());
                }
            } finally {
                Files.deleteIfExists(temporary);
            }
        }

        /** Copies the captured output to {@code out}, converting it from the process encoding. */
        private void convert(OutputStream out, Charset target) throws IOException {
            if (encoding.equals(target)) {
                Files.copy(temporary, out);
                return;
            }
            try (java.io.Reader reader = Files.newBufferedReader(temporary, encoding)) {
                java.io.Writer writer = new java.io.OutputStreamWriter(out, target);
                reader.transferTo(writer);
                writer.flush();
            }
        }
    }

    private static Output output(StepContext context, String ddName, Path work, Charset encoding)
            throws IOException {
        AllocatedDd dd = context.dd(ddName).orElse(null);
        if (dd != null && dd.dummy()) {
            return new Output(ProcessBuilder.Redirect.DISCARD, null, context, ddName, dd, encoding);
        }
        Path temporary = Files.createTempFile(work, ddName.toLowerCase(Locale.ROOT), ".txt");
        return new Output(ProcessBuilder.Redirect.to(temporary.toFile()), temporary, context, ddName, dd, encoding);
    }
}
