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

import io.github.naofum.jcobol.jcl.JclDd;
import io.github.naofum.jcobol.jcl.JclException;
import io.github.naofum.jcobol.jcl.JclJob;
import io.github.naofum.jcobol.jcl.JclOperands;
import io.github.naofum.jcobol.jcl.JclStep;

import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Runs an expanded job: evaluates {@code COND}, allocates DD statements, starts the step
 * programs, applies {@code DISP}, and writes the job log.
 */
public final class JobRunner {

    /** Default record length of in-stream data. */
    public static final int CARD_LENGTH = 80;

    private static final int MAX_PARM = 100;
    private static final int MAX_RETURN_CODE = 0xFFF;
    private static final Pattern JOB_DIRECTORY = Pattern.compile("(?:.+\\.)?JOB([0-9]{5})");
    private static final int MAX_JOB_NUMBER = 99999;
    private static final int TEMP_DELETE_ATTEMPTS = 10;
    private static final long TEMP_DELETE_DELAY_MILLIS = 200;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH.mm.ss", Locale.ROOT);
    private static final Set<String> UNSUPPORTED_DD = Set.of("SUBSYS", "DDNAME");

    /**
     * Runner settings.
     *
     * @param datasets the dataset root directory
     * @param work the directory that receives job output directories
     * @param programs program directories searched after STEPLIB or JOBLIB
     * @param dataCharset charset of record data, such as in-stream data
     * @param clock the clock for job log times and temporary dataset names
     */
    public record Options(
            Path datasets, Path work, List<Path> programs, Charset dataCharset, Clock clock) {

        /** Validates the components and copies {@code programs}. */
        public Options {
            Objects.requireNonNull(datasets, "datasets");
            Objects.requireNonNull(work, "work");
            programs = List.copyOf(programs);
            Objects.requireNonNull(dataCharset, "dataCharset");
            Objects.requireNonNull(clock, "clock");
        }

        /**
         * Settings with UTF-8 record data and the system clock.
         *
         * @param datasets the dataset root directory
         * @param work the directory that receives job output directories
         * @param programs program directories searched after STEPLIB or JOBLIB
         * @return the settings
         */
        public static Options of(Path datasets, Path work, List<Path> programs) {
            return new Options(
                    datasets, work, programs, StandardCharsets.UTF_8, Clock.systemDefaultZone());
        }
    }

    private final Options options;
    private final List<ProgramLauncher> launchers;
    private final SysoutOutput sysoutOutput;

    /**
     * Creates a runner that leaves SYSOUT in the spool files.
     *
     * @param options the runner settings
     * @param launchers the program launchers, asked in order for each {@code EXEC PGM=}
     */
    public JobRunner(Options options, List<ProgramLauncher> launchers) {
        this(options, launchers, SysoutOutput.none());
    }

    /**
     * Creates a runner that passes SYSOUT datasets to writers by output class after each job.
     *
     * @param options the runner settings
     * @param launchers the program launchers, asked in order for each {@code EXEC PGM=}
     * @param sysoutOutput the writers of output classes
     */
    public JobRunner(Options options, List<ProgramLauncher> launchers, SysoutOutput sysoutOutput) {
        this.options = Objects.requireNonNull(options, "options");
        this.launchers = List.copyOf(launchers);
        this.sysoutOutput = Objects.requireNonNull(sysoutOutput, "sysoutOutput");
    }

    /**
     * Runs a job. A JCL error found before the job starts (an invalid {@code COND} or
     * {@code RESTART}) is thrown; one found while a step is allocated ends the job and is
     * reported in the result.
     *
     * @param job the expanded job
     * @return the outcome of the job
     * @throws IOException if the job output or a dataset cannot be read or written
     * @throws io.github.naofum.jcobol.jcl.JclException for a JCL error found before the job starts
     */
    public JobResult run(JclJob job) throws IOException {
        return new Run(job).run();
    }

    /** One file of a concatenation, with its record attributes. */
    private record Part(Path path, String recordFormat, int recordLength) {
    }

    /** A dataset as known to the job. */
    private record Dataset(String key, String display, Path path, boolean temporary, String gdgBase) {
    }

    /** One allocated DD statement (one part of a concatenation). */
    private record Allocation(
            AllocatedDd.Kind kind,
            Path programPath,
            Dataset dataset,
            Disposition disposition,
            boolean created,
            boolean append,
            String recordFormat,
            int recordLength,
            List<String> lines) {
    }

    /** What the output writers need to know about a spool file. */
    private static final class Spool {
        private final String stepName;
        private final String ddName;
        private JclOperands parameters = JclOperands.empty();
        private String recordFormat;
        private int recordLength;
        private Charset charset = StandardCharsets.UTF_8;

        Spool(String stepName, String ddName) {
            this.stepName = stepName;
            this.ddName = ddName;
        }
    }

    /** An allocation that cannot be satisfied; the message is an MVS-style job log line. */
    private static final class AllocationFailure extends Exception {
        private static final long serialVersionUID = 1L;

        AllocationFailure(String message) {
            super(message);
        }
    }

    private final class Run {

        private final JclJob job;
        private final List<JclStep> steps;
        private final DatasetStore store;
        private final LocalDateTime start;
        private final List<String> messageLog = new ArrayList<>();
        private final List<String> systemMessages = new ArrayList<>();
        private final Map<String, Dataset> passed = new LinkedHashMap<>();
        private final Map<String, Dataset> temporaries = new HashMap<>();
        private final Map<String, DatasetStore.Attributes> temporaryAttributes = new HashMap<>();
        private final Set<String> createdInJob = new HashSet<>();
        private final Map<String, Integer> latestGeneration = new HashMap<>();
        private final Map<String, List<Integer>> generationSnapshot = new HashMap<>();
        private final List<Map<String, List<Allocation>>> stepAllocations = new ArrayList<>();
        private final Set<String> spoolNames = new HashSet<>();
        private final List<Path> sysout = new ArrayList<>();
        private final Map<Path, Spool> spools = new LinkedHashMap<>();
        private final StepResult[] results;
        private String jobId;
        private Path directory;
        private Path temp;
        private int fileNumber;
        private int unnamedTemporary;

        Run(JclJob job) {
            this.job = job;
            this.steps = job.steps();
            this.store = new DatasetStore(options.datasets());
            this.start = LocalDateTime.now(options.clock());
            this.results = new StepResult[steps.size()];
        }

        JobResult run() throws IOException {
            List<Condition> conditions = new ArrayList<>();
            for (int index = 0; index < steps.size(); index++) {
                Condition condition = Condition.parseStep(
                        steps.get(index).parameters().value("COND").orElse(null));
                for (Condition.Test test : condition.tests()) {
                    if (test.step() != null && resolveStep(index, test.step()) < 0) {
                        throw new JclException("COND of step " + steps.get(index).displayName()
                                + " refers to " + test.step() + ", which is not an earlier step");
                    }
                }
                conditions.add(condition);
            }
            Condition jobCondition = Condition.parseJob(job.parameters().value("COND").orElse(null));
            int restart = restartIndex();
            boolean scan = job.parameters().value("TYPRUN").map("SCAN"::equals).orElse(false);

            Files.createDirectories(options.work());
            Files.createDirectories(store.root());
            jobId = nextJobId();
            directory = options.work().resolve(job.name() + "." + jobId);
            Files.createDirectories(directory);
            temp = directory.resolve("temp");
            List<String> listing = new ArrayList<>(job.listing());
            if (!listing.isEmpty()) {
                listing.set(0, String.format("%-82sJOB%5d", listing.get(0), jobNumber()));
            }
            Files.write(directory.resolve("JESJCL"), listing, StandardCharsets.UTF_8);
            if (!job.messages().isEmpty()) {
                system(" STMT NO. MESSAGE");
                job.messages().forEach(this::system);
            }
            if (scan) {
                log("$HASP108 " + job.name() + " TYPRUN=SCAN - JOB NOT RUN");
                writeLogs();
                return new JobResult(job.name(), jobId, directory, List.of(), false, List.of());
            }

            log(String.format("$HASP373 %-8s STARTED", job.name()));
            log("IEF403I " + job.name() + " - STARTED - TIME=" + time());
            boolean jclError = false;
            boolean endedByCondition = false;
            try {
                List<Path> jobLibraries = jobLibraries();
                boolean abended = false;
                boolean ended = false;
                for (int index = 0; index < steps.size(); index++) {
                    stepAllocations.add(new LinkedHashMap<>());
                    if (index < restart) {
                        continue;
                    }
                    JclStep step = steps.get(index);
                    if (jclError) {
                        results[index] = result(step, StepResult.Status.JCL_ERROR, 0, null);
                        continue;
                    }
                    Condition condition = conditions.get(index);
                    if (ended) {
                        results[index] = result(step, StepResult.Status.NOT_EXECUTED, 0, null);
                        continue;
                    }
                    boolean allowed = abended ? condition.even() || condition.only() : !condition.only();
                    if (!allowed) {
                        if (!abended) {
                            system("IEF202I " + job.name() + " " + label(step)
                                    + " - STEP WAS NOT RUN BECAUSE OF COND=ONLY");
                        }
                        system("IEF272I " + job.name() + " " + label(step) + " - STEP WAS NOT EXECUTED.");
                        results[index] = result(step, StepResult.Status.NOT_EXECUTED, 0, null);
                        continue;
                    }
                    if (bypassed(index, condition)) {
                        system("IEF202I " + job.name() + " " + label(step)
                                + " - STEP WAS NOT RUN BECAUSE OF CONDITION CODES");
                        system("IEF272I " + job.name() + " " + label(step) + " - STEP WAS NOT EXECUTED.");
                        results[index] = result(step, StepResult.Status.BYPASSED, 0, null);
                        continue;
                    }
                    StepResult result = execute(index, jobLibraries);
                    results[index] = result;
                    switch (result.status()) {
                        case ABENDED -> abended = true;
                        case JCL_ERROR -> jclError = true;
                        case EXECUTED -> {
                            for (Condition.Test test : jobCondition.tests()) {
                                if (!ended && test.holds(result.returnCode())) {
                                    ended = true;
                                    log(String.format("IEF451I %s %s - ENDED BY CC %04d - TIME=%s",
                                            job.name(), label(step), result.returnCode(), time()));
                                }
                            }
                        }
                        default -> {
                        }
                    }
                }
                endedByCondition = ended;
            } catch (AllocationFailure failure) {
                system(failure.getMessage());
                jclError = true;
            }
            if (jclError) {
                log("IEF453I " + job.name() + " - JOB FAILED - JCL ERROR - TIME=" + time());
            }
            endOfJob();
            if (!jclError && !endedByCondition) {
                log("IEF404I " + job.name() + " - ENDED - TIME=" + time());
            }
            log(String.format("$HASP395 %-8s ENDED", job.name()));
            writeSysout();
            writeLogs();
            deleteTemporaryFiles();
            List<StepResult> list = new ArrayList<>();
            for (StepResult result : results) {
                if (result != null) {
                    list.add(result);
                }
            }
            return new JobResult(job.name(), jobId, directory, list, jclError, sysout);
        }

        private int restartIndex() {
            String restart = job.parameters().value("RESTART").orElse(null);
            if (restart == null || restart.equals("*")) {
                return 0;
            }
            String[] parts = restart.split("\\.", -1);
            for (int index = 0; index < steps.size(); index++) {
                JclStep step = steps.get(index);
                if (parts[0].equals(step.name())
                        && (parts.length == 1 || parts[1].equals(step.procStepName()))) {
                    return index;
                }
            }
            throw new JclException("RESTART step " + restart + " is not in the job");
        }

        /** The index of an earlier step named {@code stepname} or {@code stepname.procstep}. */
        private int resolveStep(int current, String reference) {
            int dot = reference.indexOf('.');
            if (dot >= 0) {
                String name = reference.substring(0, dot);
                String procStep = reference.substring(dot + 1);
                for (int index = current - 1; index >= 0; index--) {
                    JclStep step = steps.get(index);
                    if (name.equals(step.name()) && procStep.equals(step.procStepName())) {
                        return index;
                    }
                }
                return -1;
            }
            JclStep step = steps.get(current);
            if (step.procName() != null) {
                for (int index = current - 1; index >= 0 && sameInvocation(steps.get(index), step); index--) {
                    if (reference.equals(steps.get(index).procStepName())) {
                        return index;
                    }
                }
            }
            for (int index = current - 1; index >= 0; index--) {
                if (reference.equals(steps.get(index).name())) {
                    return index;
                }
            }
            return -1;
        }

        private boolean sameInvocation(JclStep a, JclStep b) {
            return Objects.equals(a.name(), b.name()) && Objects.equals(a.procName(), b.procName());
        }

        private boolean bypassed(int index, Condition condition) {
            for (Condition.Test test : condition.tests()) {
                if (test.step() == null) {
                    for (int earlier = 0; earlier < index; earlier++) {
                        StepResult result = results[earlier];
                        if (result != null && result.status() == StepResult.Status.EXECUTED
                                && test.holds(result.returnCode())) {
                            return true;
                        }
                    }
                } else {
                    StepResult result = results[resolveStep(index, test.step())];
                    if (result != null && result.status() == StepResult.Status.EXECUTED
                            && test.holds(result.returnCode())) {
                        return true;
                    }
                }
            }
            return false;
        }

        private StepResult execute(int index, List<Path> jobLibraries)
                throws IOException, AllocationFailure {
            JclStep step = steps.get(index);
            String label = label(step);
            Map<String, List<Allocation>> allocations = stepAllocations.get(index);
            Map<String, AllocatedDd> dds = new LinkedHashMap<>();
            try {
                for (JclDd dd : step.dds()) {
                    List<Allocation> parts = new ArrayList<>();
                    allocations.put(dd.name(), parts);
                    for (JclDd.Part part : dd.parts()) {
                        parts.add(allocate(index, dd.name(), part));
                    }
                    dds.put(dd.name(), combine(dd.name(), dd.parameters(), parts));
                }
            } catch (AllocationFailure | JclException failure) {
                undo(allocations);
                system(failure instanceof AllocationFailure
                        ? failure.getMessage()
                        : "JCL ERROR - " + failure.getMessage());
                system("IEF272I " + job.name() + " " + label + " - STEP WAS NOT EXECUTED.");
                return result(step, StepResult.Status.JCL_ERROR, 0, null);
            }
            system("IEF236I ALLOC. FOR " + job.name() + " " + label);

            List<Path> libraries = new ArrayList<>();
            List<Allocation> stepLib = allocations.get("STEPLIB");
            if (stepLib != null) {
                stepLib.forEach(allocation -> libraries.add(allocation.programPath()));
            } else {
                libraries.addAll(jobLibraries);
            }
            libraries.addAll(options.programs());

            String program = step.program();
            int returnCode = 0;
            String abend = null;
            Optional<StepProgram> found = Optional.empty();
            for (ProgramLauncher launcher : launchers) {
                found = launcher.find(program, libraries);
                if (found.isPresent()) {
                    break;
                }
            }
            if (found.isEmpty()) {
                String text = String.format("IEA703I 806- 4 %-8s %-8s MODULE ACCESSED %s", job.name(),
                        step.procStepName() != null ? step.procStepName() : nullToEmpty(step.name()), program);
                log(text);
                system(text);
                abend = StepAbendException.PROGRAM_NOT_FOUND;
            } else {
                String parm;
                java.time.Duration limit;
                try {
                    parm = parm(step);
                    limit = timeLimit(step);
                } catch (JclException e) {
                    undo(allocations);
                    system("JCL ERROR - " + e.getMessage());
                    system("IEF272I " + job.name() + " " + label + " - STEP WAS NOT EXECUTED.");
                    return result(step, StepResult.Status.JCL_ERROR, 0, null);
                }
                try (LazyFile display = new LazyFile(() -> spool(step, "SYSOUT"))) {
                    StepContext context = new StepContext(job.name(), step.displayName(), parm, dds,
                            libraries, options.dataCharset(), display, store, LocalDateTime.now(options.clock()));
                    context.setSystemLog(this::system);
                    context.setJobId(jobId);
                    Files.createDirectories(temp);
                    context.setWorkDirectory(temp);
                    context.setTimeLimit(limit);
                    context.setSpool(name -> {
                        Path path = spool(step, name);
                        try {
                            Files.createFile(path);
                        } catch (IOException e) {
                            throw new java.io.UncheckedIOException(e);
                        }
                        return path;
                    });
                    try {
                        returnCode = found.get().run(context) & MAX_RETURN_CODE;
                    } catch (StepAbendException e) {
                        abend = e.code();
                        report(display, e);
                    } catch (Exception e) {
                        abend = StepAbendException.COBOL_ERROR;
                        report(display, e);
                    }
                    for (Map.Entry<String, String[]> entry : context.recordAttributes().entrySet()) {
                        List<Allocation> parts = allocations.get(entry.getKey());
                        if (parts != null && parts.get(0).dataset() != null) {
                            String[] value = entry.getValue();
                            learnAttributes(parts.get(0).dataset(),
                                    new DatasetStore.Attributes(value[0], Integer.parseInt(value[1])));
                        }
                    }
                }
            }
            if (abend != null) {
                boolean system = abend.startsWith("S");
                String systemCode = system ? abend.substring(1) : "000";
                String userCode = system ? "0000" : abend.substring(1);
                system("IEF472I " + job.name() + " " + label + " - COMPLETION CODE - SYSTEM="
                        + systemCode + " USER=" + userCode);
                log("IEF450I " + job.name() + " " + label + " - ABEND S" + systemCode + " U" + userCode
                        + " - TIME=" + time());
            } else {
                system(String.format("IEF142I %s %s - STEP WAS EXECUTED - COND CODE %04d",
                        job.name(), label, returnCode));
            }
            dispose(allocations, abend != null);
            return abend != null
                    ? result(step, StepResult.Status.ABENDED, 0, abend)
                    : result(step, StepResult.Status.EXECUTED, returnCode, null);
        }

        private void report(OutputStream display, Exception e) throws IOException {
            StringWriter text = new StringWriter();
            try (PrintWriter writer = new PrintWriter(text)) {
                writer.println("JCOBOL: step ended abnormally: " + e);
                Throwable cause = e.getCause();
                while (cause != null) {
                    writer.println("  caused by: " + cause);
                    cause = cause.getCause();
                }
            }
            display.write(text.toString().getBytes(StandardCharsets.UTF_8));
        }

        private String parm(JclStep step) {
            String value = step.parameters().value("PARM").orElse("");
            String text;
            if (value.startsWith("(")) {
                List<String> parts = new ArrayList<>();
                for (String part : JclOperands.subparameters(value)) {
                    parts.add(JclOperands.unquote(part));
                }
                text = String.join(",", parts);
            } else {
                text = JclOperands.unquote(value);
            }
            if (text.length() > MAX_PARM) {
                throw new JclException("PARM of step " + step.displayName()
                        + " is longer than 100 characters");
            }
            return text;
        }

        private List<Path> jobLibraries() throws AllocationFailure {
            List<Path> libraries = new ArrayList<>();
            if (job.jobLib() == null) {
                return libraries;
            }
            for (JclDd.Part part : job.jobLib().parts()) {
                String dsn = dsn(part.parameters());
                if (dsn == null) {
                    throw new JclException("JOBLIB must name a dataset");
                }
                DatasetName name = DatasetName.parse(dsn);
                if (name.temporary() || name.backwardReference() || name.generation() != null) {
                    throw new JclException("JOBLIB must name a cataloged dataset: " + dsn);
                }
                if (!store.exists(name.name())) {
                    throw new AllocationFailure("IEF212I " + job.name() + " JOBLIB - DATA SET NOT FOUND");
                }
                libraries.add(store.path(name.name()));
            }
            return libraries;
        }

        private Allocation allocate(int index, String ddName, JclDd.Part part)
                throws IOException, AllocationFailure {
            JclOperands parameters = part.parameters();
            for (String key : UNSUPPORTED_DD) {
                if (parameters.contains(key)) {
                    throw new JclException(key + " is not supported on DD " + ddName);
                }
            }
            if (parameters.value("UNIT").map(value -> value.startsWith("AFF=")).orElse(false)
                    || parameters.value("VOL").map(value -> value.contains("REF=")).orElse(false)) {
                throw new JclException("UNIT=AFF and VOL=REF are not supported on DD " + ddName);
            }
            String recordFormat = dcb(parameters, "RECFM");
            String lrecl = dcb(parameters, "LRECL");
            int recordLength = 0;
            if (lrecl != null) {
                try {
                    recordLength = Integer.parseInt(lrecl);
                } catch (NumberFormatException e) {
                    throw new JclException("Invalid LRECL on DD " + ddName + ": " + lrecl);
                }
            }
            List<String> positional = parameters.positional();
            String first = positional.isEmpty() ? "" : positional.get(0);
            String dsn = dsn(parameters);
            if (first.equals("*") || first.equals("DATA")) {
                int length = recordLength > 0 ? recordLength : CARD_LENGTH;
                Path path = tempFile("instream");
                List<byte[]> records = new ArrayList<>();
                for (String line : part.data()) {
                    records.add(line.getBytes(options.dataCharset()));
                }
                Records.write(path, records, "FB", length, false);
                return new Allocation(AllocatedDd.Kind.IN_STREAM, path, null, null, false, false,
                        "FB", length, part.data());
            }
            if (first.equals("DUMMY") || "NULLFILE".equals(dsn)) {
                Path path = tempFile("dummy");
                Files.createFile(path);
                return new Allocation(AllocatedDd.Kind.DUMMY, path, null, null, false, false,
                        recordFormat, recordLength, null);
            }
            if (!first.isEmpty()) {
                throw new JclException("Invalid positional parameter on DD " + ddName + ": " + first);
            }
            if (parameters.contains("SYSOUT")) {
                Path path = spool(steps.get(index), ddName);
                Files.createFile(path);
                Spool spool = spools.get(path);
                spool.parameters = parameters;
                spool.recordFormat = recordFormat;
                spool.recordLength = recordLength;
                spool.charset = options.dataCharset();
                return new Allocation(AllocatedDd.Kind.SYSOUT, path, null, null, false, false,
                        recordFormat, recordLength, null);
            }
            if (dsn == null) {
                dsn = "&&" + String.format("R%07d", ++unnamedTemporary);
            }
            return allocateDataset(index, ddName, dsn, parameters, recordFormat, recordLength);
        }

        private Allocation allocateDataset(
                int index,
                String ddName,
                String dsn,
                JclOperands parameters,
                String recordFormat,
                int recordLength) throws IOException, AllocationFailure {
            String label = label(steps.get(index));
            DatasetName name = DatasetName.parse(dsn);
            Disposition disposition = Disposition.parse(parameters.value("DISP").orElse(null));
            String member = name.member();
            Dataset dataset;
            if (name.backwardReference()) {
                Allocation referenced = backwardReference(index, name.name());
                dataset = referenced.dataset();
                if (referenced.programPath() != null && !referenced.programPath().equals(dataset.path())) {
                    member = referenced.programPath().getFileName().toString();
                }
            } else if (name.temporary()) {
                String key = "&&" + name.name();
                dataset = temporaries.computeIfAbsent(key, ignored -> new Dataset(
                        key, temporaryDisplay(name.name()), temp.resolve("datasets").resolve(name.name()),
                        true, null));
            } else if (name.generation() != null) {
                if (!store.isGdgBase(name.name())) {
                    throw new JclException(name.name() + " is not a GDG base (no "
                            + name.name() + DatasetStore.GDG_SUFFIX + " file)");
                }
                String generation = generation(name.name(), name.generation(), ddName);
                dataset = new Dataset(generation, generation, store.path(generation), false, name.name());
            } else if (member == null && store.isGdgBase(name.name())) {
                return allGenerations(name.name(), disposition, recordFormat, recordLength, ddName);
            } else {
                dataset = new Dataset(name.name(), name.name(), store.path(name.name()), false, null);
            }

            boolean library = member != null || directoryBlocks(parameters)
                    || parameters.value("DSNTYPE").map(value -> value.equals("PDS")
                            || value.equals("LIBRARY")).orElse(false);
            boolean exists = Files.exists(dataset.path());
            boolean created = false;
            boolean append = false;
            switch (disposition.status()) {
                case "NEW" -> {
                    if (exists) {
                        throw new AllocationFailure("IEF253I " + job.name() + " " + label + " " + ddName
                                + " - DUPLICATE NAME ON DIRECT ACCESS VOLUME");
                    }
                    create(dataset, library);
                    created = true;
                }
                case "MOD" -> {
                    if (exists) {
                        append = true;
                    } else {
                        create(dataset, library);
                        created = true;
                    }
                }
                default -> {
                    if (!exists) {
                        throw new AllocationFailure("IEF212I " + job.name() + " " + label + " " + ddName
                                + " - DATA SET NOT FOUND");
                    }
                }
            }
            if (created) {
                createdInJob.add(dataset.key());
            }
            DatasetStore.Attributes coded = new DatasetStore.Attributes(recordFormat, recordLength);
            String format = recordFormat;
            int length = recordLength;
            if (coded.isEmpty()) {
                DatasetStore.Attributes known = attributes(dataset).orElse(null);
                if (known != null) {
                    format = known.recordFormat();
                    length = known.recordLength();
                }
            } else if (created) {
                learnAttributes(dataset, coded);
            }
            passed.remove(dataset.key());
            Path programPath = member == null ? dataset.path() : dataset.path().resolve(member);
            return new Allocation(AllocatedDd.Kind.DATASET, programPath, dataset, disposition, created,
                    append, format, length, null);
        }

        private Optional<DatasetStore.Attributes> attributes(Dataset dataset) {
            if (dataset.temporary()) {
                return Optional.ofNullable(temporaryAttributes.get(dataset.key()));
            }
            return store.attributes(dataset.key());
        }

        /** Records the attributes of a dataset that has none yet. */
        private void learnAttributes(Dataset dataset, DatasetStore.Attributes attributes) throws IOException {
            if (attributes.isEmpty() || attributes(dataset).isPresent()) {
                return;
            }
            if (dataset.temporary()) {
                temporaryAttributes.put(dataset.key(), attributes);
            } else {
                store.setAttributes(dataset.key(), attributes);
            }
        }

        private void delete(Dataset dataset) throws IOException {
            if (dataset.temporary()) {
                DatasetStore.deleteRecursively(dataset.path());
                temporaryAttributes.remove(dataset.key());
            } else {
                store.delete(dataset.key());
            }
        }

        private Allocation allGenerations(
                String base, Disposition disposition, String recordFormat, int recordLength, String ddName)
                throws IOException, AllocationFailure {
            if (!disposition.status().equals("OLD") && !disposition.status().equals("SHR")) {
                throw new JclException("A GDG base name without a generation is input only: " + base);
            }
            List<Integer> generations = new ArrayList<>(store.generations(base));
            if (generations.isEmpty()) {
                throw new AllocationFailure("IEF212I " + job.name() + " " + ddName + " - DATA SET NOT FOUND");
            }
            Path path = tempFile("gdg");
            Files.createFile(path);
            if (recordFormat == null && recordLength == 0) {
                Optional<DatasetStore.Attributes> newest = store.attributes(
                        DatasetStore.generationName(base, generations.get(generations.size() - 1)));
                if (newest.isPresent()) {
                    recordFormat = newest.get().recordFormat();
                    recordLength = newest.get().recordLength();
                }
            }
            List<Part> parts = new ArrayList<>();
            for (int index = generations.size() - 1; index >= 0; index--) {
                String name = DatasetStore.generationName(base, generations.get(index));
                Path generation = store.path(name);
                if (Files.isRegularFile(generation)) {
                    DatasetStore.Attributes attributes = store.attributes(name)
                            .orElse(new DatasetStore.Attributes(recordFormat, recordLength));
                    parts.add(new Part(generation, attributes.recordFormat(), attributes.recordLength()));
                }
            }
            concatenate(path, parts, recordFormat, recordLength);
            return new Allocation(AllocatedDd.Kind.DATASET, path, null, null, false, false,
                    recordFormat, recordLength, null);
        }

        /** The absolute generation name of a relative generation, resolved once per job. */
        private String generation(String base, int relative, String ddName) {
            List<Integer> snapshot = generationSnapshot.computeIfAbsent(base, store::generations);
            int latest = latestGeneration.computeIfAbsent(
                    base, ignored -> snapshot.isEmpty() ? 0 : snapshot.get(snapshot.size() - 1));
            if (relative > 0) {
                return DatasetStore.generationName(base, latest + relative);
            }
            int position = snapshot.size() - 1 + relative;
            if (position < 0) {
                throw new JclException("GDG " + base + " has no generation (" + relative + ") for DD "
                        + ddName);
            }
            return DatasetStore.generationName(base, snapshot.get(position));
        }

        private Allocation backwardReference(int index, String reference) {
            int dot = reference.lastIndexOf('.');
            String stepReference = reference.substring(0, dot);
            String ddName = reference.substring(dot + 1);
            int step = resolveStep(index, stepReference);
            if (step < 0) {
                throw new JclException("Backward reference *." + reference + " names no earlier step");
            }
            List<Allocation> allocations = step < stepAllocations.size()
                    ? stepAllocations.get(step).get(ddName)
                    : null;
            if (allocations == null || allocations.isEmpty() || allocations.get(0).dataset() == null) {
                throw new JclException("Backward reference *." + reference
                        + " does not refer to an allocated dataset");
            }
            return allocations.get(0);
        }

        private void create(Dataset dataset, boolean library) throws IOException {
            if (library) {
                Files.createDirectories(dataset.path());
            } else {
                Files.createDirectories(dataset.path().getParent());
                Files.createFile(dataset.path());
            }
        }

        private AllocatedDd combine(String ddName, JclOperands parameters, List<Allocation> parts)
                throws IOException {
            Allocation first = parts.get(0);
            if (parts.size() == 1) {
                Dataset dataset = first.dataset();
                String datasetName = dataset != null && !dataset.temporary() ? dataset.key() : null;
                return new AllocatedDd(ddName, first.kind(), first.programPath(), first.recordFormat(),
                        first.recordLength(), first.lines(), first.append(), datasetName, parameters);
            }
            Path path = tempFile("concat");
            Files.createFile(path);
            List<String> lines = new ArrayList<>();
            boolean inStream = true;
            List<Part> files = new ArrayList<>();
            for (Allocation part : parts) {
                if (part.kind() != AllocatedDd.Kind.DUMMY && Files.isRegularFile(part.programPath())) {
                    files.add(new Part(part.programPath(), part.recordFormat(), part.recordLength()));
                }
            }
            concatenate(path, files, first.recordFormat(), first.recordLength());
            for (Allocation part : parts) {
                if (part.lines() == null) {
                    inStream = false;
                } else {
                    lines.addAll(part.lines());
                }
            }
            return new AllocatedDd(ddName, AllocatedDd.Kind.DATASET, path, first.recordFormat(),
                    first.recordLength(), inStream ? lines : null, false, null, parameters);
        }

        /**
         * Writes the parts of a concatenation to one file, streaming. Parts in the record format
         * of the concatenation are copied as bytes; others are converted record by record, as the
         * access method presents them to the program in the attributes of the first DD.
         */
        private void concatenate(Path target, List<Part> parts, String recordFormat, int recordLength)
                throws IOException {
            char family = Records.family(recordFormat, recordLength);
            try (OutputStream out = Files.newOutputStream(target, StandardOpenOption.APPEND)) {
                for (Part part : parts) {
                    boolean same = Records.family(part.recordFormat(), part.recordLength()) == family
                            && (family != 'F' || part.recordLength() == recordLength);
                    if (same) {
                        Files.copy(part.path(), out);
                        continue;
                    }
                    out.flush();
                    try (Records.Reader reader = Records.open(part.path(), part.recordFormat(), part.recordLength());
                            Records.Writer writer = Records.create(target, recordFormat, recordLength, true)) {
                        Records.copy(reader, writer);
                    }
                }
            }
        }

        private void undo(Map<String, List<Allocation>> allocations) throws IOException {
            for (List<Allocation> parts : allocations.values()) {
                for (Allocation allocation : parts) {
                    if (allocation.created()) {
                        delete(allocation.dataset());
                        createdInJob.remove(allocation.dataset().key());
                    }
                }
            }
            allocations.clear();
        }

        private void dispose(Map<String, List<Allocation>> allocations, boolean abend) throws IOException {
            for (List<Allocation> parts : allocations.values()) {
                for (Allocation allocation : parts) {
                    Dataset dataset = allocation.dataset();
                    if (dataset == null || allocation.disposition() == null) {
                        continue;
                    }
                    Disposition coded = allocation.disposition();
                    String disposition = "PASS".equals(coded.normal())
                            ? "PASS"
                            : coded.effective(abend, allocation.created());
                    if (dataset.temporary() && !disposition.equals("DELETE")) {
                        disposition = "PASS";
                    }
                    switch (disposition) {
                        case "DELETE" -> {
                            delete(dataset);
                            passed.remove(dataset.key());
                            if (!dataset.temporary() && !allocation.created()) {
                                disposed(dataset, "UNCATALOGED");
                            }
                            disposed(dataset, "DELETED");
                        }
                        case "PASS" -> {
                            passed.put(dataset.key(), dataset);
                            disposed(dataset, "PASSED");
                        }
                        case "CATLG" -> {
                            disposed(dataset, "CATALOGED");
                            if (dataset.gdgBase() != null) {
                                for (String name : store.rollOff(dataset.gdgBase())) {
                                    system(String.format("IEF285I   %-44s %s", name, "DELETED"));
                                }
                            }
                        }
                        case "UNCATLG" -> disposed(dataset, "UNCATALOGED");
                        default -> disposed(dataset, "KEPT");
                    }
                }
            }
        }

        private void endOfJob() throws IOException {
            for (Dataset dataset : passed.values()) {
                if (dataset.temporary() || createdInJob.contains(dataset.key())) {
                    delete(dataset);
                    disposed(dataset, "DELETED");
                } else {
                    disposed(dataset, "KEPT");
                }
            }
            passed.clear();
        }

        private void disposed(Dataset dataset, String disposition) {
            system(String.format("IEF285I   %-44s %s", dataset.display(), disposition));
        }

        private String temporaryDisplay(String name) {
            return String.format("SYS%02d%03d.T%02d%02d%02d.RA000.%s.%s",
                    start.getYear() % 100, start.getDayOfYear(),
                    start.getHour(), start.getMinute(), start.getSecond(), job.name(), name);
        }

        private Path tempFile(String kind) throws IOException {
            Path directory = temp.resolve(kind);
            Files.createDirectories(directory);
            return directory.resolve(String.format("D%07d", ++fileNumber));
        }

        /** A new spool file for a SYSOUT DD in the job directory: {@code step.ddname}. */
        private Path spool(JclStep step, String ddName) {
            String stepName = step.displayName().isEmpty()
                    ? "STEP" + (steps.indexOf(step) + 1)
                    : step.displayName();
            String name = stepName + "." + ddName;
            String unique = name;
            for (int number = 2; !spoolNames.add(unique); number++) {
                unique = name + "." + number;
            }
            Path path = directory.resolve(unique);
            sysout.add(path);
            spools.put(path, new Spool(stepName, ddName));
            return path;
        }

        /**
         * Deletes the job's temporary files. On Windows, a process that was just stopped can
         * hold its files for a moment, so deleting is retried; files that stay are left behind
         * rather than failing a finished job.
         */
        private void deleteTemporaryFiles() {
            for (int attempt = 1; ; attempt++) {
                try {
                    DatasetStore.deleteRecursively(temp);
                    return;
                } catch (IOException e) {
                    if (attempt == TEMP_DELETE_ATTEMPTS) {
                        return;
                    }
                    try {
                        Thread.sleep(TEMP_DELETE_DELAY_MILLIS);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
            }
        }

        /** Passes the SYSOUT datasets that are not empty to the writers of their classes. */
        private void writeSysout() {
            if (sysoutOutput.isEmpty()) {
                return;
            }
            String messageClass = job.parameters().value("MSGCLASS")
                    .map(value -> JclOperands.subparameters(value).get(0)).filter(value -> !value.isEmpty())
                    .orElse("A");
            for (Map.Entry<Path, Spool> entry : spools.entrySet()) {
                Path path = entry.getKey();
                Spool spool = entry.getValue();
                String sysoutClass = spool.parameters.value("SYSOUT")
                        .map(value -> JclOperands.subparameters(value).get(0))
                        .filter(value -> !value.isEmpty() && !value.equals("*"))
                        .orElse(messageClass);
                Optional<SysoutOutput.Route> route = sysoutOutput.route(sysoutClass);
                try {
                    if (route.isEmpty() || !Files.isRegularFile(path) || Files.size(path) == 0) {
                        continue;
                    }
                } catch (IOException e) {
                    continue;
                }
                SysoutWriter writer = route.get().writer();
                String label = path.getFileName() + " CLASS " + sysoutClass;
                String name = writer.name().toUpperCase(Locale.ROOT);
                try {
                    Path written = writer.write(new SysoutDataset(job.name(), jobId, spool.stepName, spool.ddName,
                            sysoutClass, path, spool.recordFormat, spool.recordLength, spool.charset,
                            spool.parameters), route.get().settings());
                    if (written != null) {
                        Path shown = written.startsWith(directory) ? directory.relativize(written) : written;
                        system("JCB010I " + label + " - WRITTEN BY " + name + " TO " + shown);
                    }
                } catch (IOException | RuntimeException e) {
                    system("JCB011E " + label + " - NOT WRITTEN BY " + name + ": " + e.getMessage());
                }
            }
        }

        /**
         * The next job identifier, reserved atomically with a marker directory
         * {@code <work>/.jobid/JOBnnnnn}, so that jobs started at the same time with the same work
         * directory get different identifiers.
         */
        private String nextJobId() throws IOException {
            int highest = 0;
            Path reserved = options.work().resolve(".jobid");
            Files.createDirectories(reserved);
            for (Path directory : List.of(options.work(), reserved)) {
                try (Stream<Path> entries = Files.list(directory)) {
                    for (Path entry : (Iterable<Path>) entries::iterator) {
                        Matcher matcher = JOB_DIRECTORY.matcher(entry.getFileName().toString());
                        if (matcher.matches()) {
                            highest = Math.max(highest, Integer.parseInt(matcher.group(1)));
                        }
                    }
                }
            }
            for (int attempt = 0; attempt < MAX_JOB_NUMBER; attempt++) {
                String id = String.format("JOB%05d", (highest + attempt) % MAX_JOB_NUMBER + 1);
                try {
                    Files.createDirectory(reserved.resolve(id));
                    return id;
                } catch (java.nio.file.FileAlreadyExistsException e) {
                    // Another job took this number; try the next one.
                }
            }
            throw new IOException("No free job identifier in " + options.work());
        }

        private String time() {
            return LocalDateTime.now(options.clock()).format(TIME);
        }

        private void log(String message) {
            LocalDateTime now = LocalDateTime.now(options.clock());
            messageLog.add(String.format("%2d.%02d.%02d JOB%5d  %s",
                    now.getHour(), now.getMinute(), now.getSecond(), jobNumber(), message));
        }

        private int jobNumber() {
            return Integer.parseInt(jobId.substring(3));
        }

        private void system(String message) {
            systemMessages.add(message);
        }

        private void writeLogs() throws IOException {
            Files.write(directory.resolve("JESMSGLG"), messageLog, StandardCharsets.UTF_8);
            Files.write(directory.resolve("JESYSMSG"), systemMessages, StandardCharsets.UTF_8);
        }

        private StepResult result(JclStep step, StepResult.Status status, int returnCode, String abend) {
            return new StepResult(step.name(), step.procStepName(), status, returnCode, abend);
        }
    }

    /** The step name in messages: {@code procstep stepname} for a procedure step. */
    static String label(JclStep step) {
        String name = step.name() == null ? "" : step.name();
        return step.procStepName() == null ? name : step.procStepName() + " " + name;
    }

    /**
     * The step time limit from {@code TIME=minutes} or {@code TIME=(minutes,seconds)}; none for
     * {@code 1440}, {@code NOLIMIT}, {@code MAXIMUM}, or no {@code TIME}.
     */
    static java.time.Duration timeLimit(JclStep step) {
        String value = step.parameters().value("TIME").orElse(null);
        if (value == null || value.equals("NOLIMIT") || value.equals("MAXIMUM")) {
            return null;
        }
        List<String> parts = JclOperands.subparameters(value);
        try {
            long minutes = parts.get(0).isEmpty() ? 0 : Long.parseLong(parts.get(0));
            long seconds = parts.size() > 1 && !parts.get(1).isEmpty() ? Long.parseLong(parts.get(1)) : 0;
            if (minutes >= 1440 || (minutes == 0 && seconds == 0)) {
                return null;
            }
            return java.time.Duration.ofMinutes(minutes).plusSeconds(seconds);
        } catch (NumberFormatException e) {
            throw new JclException("Invalid TIME on step " + step.displayName() + ": " + value);
        }
    }

    private static String nullToEmpty(String text) {
        return text == null ? "" : text;
    }

    private static String dsn(JclOperands parameters) {
        return parameters.value("DSN").or(() -> parameters.value("DSNAME")).orElse(null);
    }

    /** A DCB subparameter coded in {@code DCB=(...)} or directly on the DD statement. */
    private static String dcb(JclOperands parameters, String key) {
        Optional<String> direct = parameters.value(key);
        if (direct.isPresent()) {
            return direct.get();
        }
        String dcb = parameters.value("DCB").orElse(null);
        if (dcb == null) {
            return null;
        }
        for (String item : JclOperands.subparameters(dcb)) {
            if (item.startsWith(key + "=")) {
                return item.substring(key.length() + 1);
            }
        }
        return null;
    }

    /** True when {@code SPACE} asks for directory blocks: {@code SPACE=(TRK,(1,1,5))}. */
    private static boolean directoryBlocks(JclOperands parameters) {
        String space = parameters.value("SPACE").orElse(null);
        if (space == null) {
            return false;
        }
        List<String> parts = JclOperands.subparameters(space);
        if (parts.size() < 2) {
            return false;
        }
        List<String> quantities = JclOperands.subparameters(parts.get(1));
        return quantities.size() >= 3 && quantities.get(2).matches("[0-9]+")
                && Integer.parseInt(quantities.get(2)) > 0;
    }

    /** An output stream that creates its file on the first write. */
    private static final class LazyFile extends OutputStream {

        private final java.util.function.Supplier<Path> path;
        private OutputStream out;

        LazyFile(java.util.function.Supplier<Path> path) {
            this.path = path;
        }

        private OutputStream out() throws IOException {
            if (out == null) {
                out = Files.newOutputStream(path.get(),
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            }
            return out;
        }

        @Override
        public void write(int b) throws IOException {
            out().write(b);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            if (len > 0) {
                out().write(b, off, len);
            }
        }

        @Override
        public void flush() throws IOException {
            if (out != null) {
                out.flush();
            }
        }

        @Override
        public void close() throws IOException {
            if (out != null) {
                out.close();
            }
        }
    }
}
