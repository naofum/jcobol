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
package io.github.naofum.jcobol.jcl;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Expands a job: in-stream and cataloged procedures, symbolic parameters, and EXEC and DD
 * overrides. Produces the steps to run and a listing of the expanded JCL.
 *
 * <p>Listing prefixes follow MVS: {@code //} for job statements, {@code XX} / {@code X/} for
 * cataloged procedure statements (as written / overridden), and {@code ++} / {@code +/} for
 * in-stream procedure statements.
 */
public final class JclExpander {

    /** The maximum number of steps in a job. */
    public static final int MAX_STEPS = 255;

    private static final Set<String> EXEC_KEYWORDS = Set.of(
            "PARM", "COND", "REGION", "TIME", "ACCT", "DPRTY", "RD", "ADDRSPC", "PERFORM",
            "DYNAMNBR");

    /** Listing prefix that keeps a card as written, for in-stream procedure definitions. */
    private static final String DEFINITION = "//";

    private static final Pattern PASSWORD = Pattern.compile("PASSWORD=[^,\\s]*");

    private final ProcedureLibrary library;

    /**
     * Creates an expander.
     *
     * @param library the source of cataloged procedures
     */
    public JclExpander(ProcedureLibrary library) {
        this.library = Objects.requireNonNull(library, "library");
    }

    /**
     * Reads and expands a job stream.
     *
     * @param content the JCL text
     * @param source the name of the file the text came from, used in messages
     * @return the expanded job
     * @throws JclException if the job cannot be read or expanded
     */
    public JclJob expand(String content, String source) {
        return expand(JclReader.forJob().read(content, source));
    }

    /**
     * Expands the statements of a job stream.
     *
     * @param statements the statements, as returned by {@link JclReader#forJob()}
     * @return the expanded job
     * @throws JclException if the job cannot be expanded
     */
    public JclJob expand(List<JclStatement> statements) {
        return new Run(statements).expand();
    }

    private final class Run {

        private final List<JclStatement> statements;
        private final List<String> listing = new ArrayList<>();
        private final List<String> messages = new ArrayList<>();
        private final Map<String, List<JclStatement>> inStreamProcedures = new HashMap<>();
        private final List<JclStep> steps = new ArrayList<>();
        private int number;

        Run(List<JclStatement> statements) {
            this.statements = statements;
        }

        JclJob expand() {
            int index = printComments(0);
            if (index >= statements.size()
                    || statements.get(index).kind() != JclStatement.Kind.JOB) {
                throw index < statements.size()
                        ? new JclException("The job must start with a JOB statement",
                                statements.get(index))
                        : new JclException("The input has no JOB statement");
            }
            JclStatement job = statements.get(index);
            if (job.name() == null) {
                throw new JclException("The JOB statement needs a job name", job);
            }
            print(job, null, true);
            index = printComments(index + 1);

            JclDd jobLib = null;
            if (index < statements.size() && isDd(statements.get(index), "JOBLIB")) {
                List<JclStatement> group = new ArrayList<>();
                group.add(statements.get(index++));
                while (index < statements.size() && isDd(statements.get(index), null)) {
                    group.add(statements.get(index++));
                }
                group.forEach(statement -> print(statement, null, true));
                jobLib = toDd(group);
            }

            while (index < statements.size()) {
                JclStatement statement = statements.get(index);
                switch (statement.kind()) {
                    case COMMENT, JES2 -> {
                        print(statement, null, true);
                        index++;
                    }
                    case JOB -> throw new JclException(
                            "Only one job per input is supported", statement);
                    case PROC -> index = defineProcedure(index);
                    case PEND -> throw new JclException(
                            "PEND without a matching PROC statement", statement);
                    case DD -> throw new JclException("JOBLIB".equals(statement.name())
                            ? "JOBLIB must directly follow the JOB statement"
                            : "DD statement before the first EXEC statement", statement);
                    case EXEC -> index = expandStep(index);
                    default -> throw new IllegalStateException(statement.kind().name());
                }
            }
            if (steps.isEmpty()) {
                throw new JclException("The job has no steps", job);
            }
            if (steps.size() > MAX_STEPS) {
                throw new JclException(
                        "The job has " + steps.size() + " steps; the limit is " + MAX_STEPS, job);
            }
            return new JclJob(job.name(), job.operands(), jobLib, steps, listing, messages);
        }

        private int printComments(int start) {
            int index = start;
            while (index < statements.size() && isComment(statements.get(index))) {
                print(statements.get(index), null, true);
                index++;
            }
            return index;
        }

        private int defineProcedure(int start) {
            JclStatement proc = statements.get(start);
            if (proc.name() == null) {
                throw new JclException("An in-stream PROC statement needs a procedure name", proc);
            }
            requireKeywordsOnly(proc);
            print(proc, DEFINITION, false);
            List<JclStatement> body = new ArrayList<>();
            body.add(proc);
            for (int index = start + 1; index < statements.size(); index++) {
                JclStatement statement = statements.get(index);
                switch (statement.kind()) {
                    case PEND -> {
                        print(statement, DEFINITION, false);
                        body.add(statement);
                        if (inStreamProcedures.putIfAbsent(proc.name(), body) != null) {
                            throw new JclException(
                                    "Procedure " + proc.name() + " is defined twice", proc);
                        }
                        return index + 1;
                    }
                    case PROC -> throw new JclException(
                            "A procedure cannot be defined inside procedure " + proc.name(),
                            statement);
                    case JOB -> throw new JclException(
                            "Procedure " + proc.name() + " has no PEND statement", proc);
                    default -> {
                        if (statement.inStream()) {
                            throw new JclException(
                                    "In-stream data is not allowed in a procedure", statement);
                        }
                        print(statement, DEFINITION, false);
                        body.add(statement);
                    }
                }
            }
            throw new JclException("Procedure " + proc.name() + " has no PEND statement", proc);
        }

        private int expandStep(int start) {
            JclStatement exec = statements.get(start);
            int index = start + 1;
            List<JclStatement> items = new ArrayList<>();
            while (index < statements.size()) {
                JclStatement statement = statements.get(index);
                if (statement.kind() != JclStatement.Kind.DD && !isComment(statement)) {
                    break;
                }
                items.add(statement);
                index++;
            }
            JclOperands operands = exec.operands();
            String program = operands.value("PGM").orElse(null);
            if (program != null) {
                if (program.startsWith("*")) {
                    throw new JclException(
                            "PGM=* backward references are not supported", exec);
                }
                print(exec, null, true);
                items.forEach(item -> print(item, null, true));
                List<JclStatement> dds = new ArrayList<>();
                for (JclStatement item : items) {
                    if (item.kind() == JclStatement.Kind.DD) {
                        if (item.name() != null && item.name().contains(".")) {
                            throw new JclException("Qualified ddname " + item.name()
                                    + " is only valid after a procedure call", item);
                        }
                        if ("JOBLIB".equals(item.name())) {
                            throw new JclException(
                                    "JOBLIB must directly follow the JOB statement", item);
                        }
                        dds.add(item);
                    }
                }
                steps.add(new JclStep(exec.name(), null, null, operands, groupDds(dds)));
                return index;
            }
            String procName = operands.value("PROC").orElse(null);
            if (procName == null && !operands.positional().isEmpty()
                    && !operands.positional().get(0).isEmpty()) {
                procName = operands.positional().get(0);
            }
            if (procName == null) {
                throw new JclException(
                        "EXEC must name a program (PGM=) or a procedure", exec);
            }
            expandProcedure(exec, procName, items);
            return index;
        }

        private void expandProcedure(JclStatement exec, String procName, List<JclStatement> items) {
            boolean inStream = inStreamProcedures.containsKey(procName);
            List<JclStatement> body = inStream
                    ? inStreamProcedures.get(procName)
                    : library.find(procName).orElseThrow(() -> new JclException(
                            "Procedure " + procName + " was not found", exec));
            String normal = inStream ? "++" : "XX";
            String overridden = inStream ? "+/" : "X/";

            print(exec, null, true);
            for (JclStatement item : items) {
                if (isComment(item)) {
                    print(item, null, true);
                }
            }

            JclStatement procStatement = null;
            Map<String, String> defaults = new LinkedHashMap<>();
            for (JclStatement statement : body) {
                if (isComment(statement)) {
                    continue;
                }
                if (statement.kind() == JclStatement.Kind.PROC) {
                    procStatement = statement;
                    requireKeywordsOnly(statement);
                    for (JclOperands.Parameter parameter : statement.operands().parameters()) {
                        defaults.put(parameter.key(), parameter.value());
                    }
                }
                break;
            }

            Map<String, String> values = new HashMap<>(defaults);
            Map<String, String> assigned = new LinkedHashMap<>();
            List<JclOperands.Parameter> overrides = new ArrayList<>();
            for (JclOperands.Parameter parameter : exec.operands().parameters()) {
                String key = parameter.key();
                if (key == null || key.equals("PGM") || key.equals("PROC")) {
                    continue;
                }
                int dot = key.indexOf('.');
                String base = dot < 0 ? key : key.substring(0, dot);
                if (EXEC_KEYWORDS.contains(base)) {
                    overrides.add(parameter);
                } else if (dot >= 0) {
                    throw new JclException(key + " is not an EXEC parameter", exec);
                } else {
                    String value = JclOperands.unquote(parameter.value());
                    values.put(key, value);
                    assigned.put(key, value);
                }
            }

            List<Entry> entries = new ArrayList<>();
            List<ProcStep> procSteps = new ArrayList<>();
            Set<String> used = new TreeSet<>();
            for (JclStatement statement : body) {
                switch (statement.kind()) {
                    case COMMENT, JES2 -> entries.add(new Entry(statement, null, -1, null, -1));
                    case PROC -> {
                        if (statement != procStatement) {
                            throw new JclException("Procedure " + procName
                                    + " contains a second PROC statement", statement);
                        }
                        entries.add(new Entry(statement, null, -1, null, -1));
                    }
                    case PEND -> entries.add(new Entry(statement, null, -1, null, -1));
                    case JOB -> throw new JclException(
                            "A procedure cannot contain a JOB statement", statement);
                    case EXEC -> {
                        JclSymbols.Result result =
                                JclSymbols.substitute(statement.operandText(), values);
                        used.addAll(result.used());
                        JclStatement substituted = statement.withOperandText(result.text());
                        requireValues(substituted, false);
                        if (!substituted.operands().contains("PGM")) {
                            throw new JclException("Procedure " + procName
                                    + " calls another procedure;"
                                    + " nested procedures are not supported", statement);
                        }
                        procSteps.add(new ProcStep(statement.name(), substituted.operands()));
                        entries.add(new Entry(statement, changed(statement, result),
                                procSteps.size() - 1, null, -1));
                    }
                    case DD -> {
                        if (procSteps.isEmpty()) {
                            throw new JclException("DD statement before the first EXEC"
                                    + " statement in procedure " + procName, statement);
                        }
                        JclSymbols.Result result =
                                JclSymbols.substitute(statement.operandText(), values);
                        used.addAll(result.used());
                        JclStatement substituted = statement.withOperandText(result.text());
                        requireValues(substituted, true);
                        ProcStep step = procSteps.get(procSteps.size() - 1);
                        Group group;
                        if (statement.name() != null) {
                            if (statement.name().contains(".")) {
                                throw new JclException(
                                        "Invalid ddname in a procedure: " + statement.name(),
                                        statement);
                            }
                            group = new Group(statement.name());
                            step.groups.add(group);
                        } else if (step.groups.isEmpty()) {
                            throw new JclException(
                                    "A concatenated DD needs a preceding named DD", statement);
                        } else {
                            group = step.groups.get(step.groups.size() - 1);
                        }
                        group.parts.add(new JclDd.Part(substituted.operands(), List.of()));
                        entries.add(new Entry(statement, changed(statement, result),
                                procSteps.size() - 1, group, group.parts.size() - 1));
                    }
                    default -> throw new IllegalStateException(statement.kind().name());
                }
            }
            if (procSteps.isEmpty()) {
                throw new JclException("Procedure " + procName + " has no steps", exec);
            }
            for (String key : assigned.keySet()) {
                if (!defaults.containsKey(key) && !used.contains(key)) {
                    throw new JclException("Symbolic parameter " + key
                            + " is not defined in procedure " + procName, exec);
                }
            }

            applyExecOverrides(exec, procName, procSteps, overrides);
            applyDdOverrides(procName, procSteps, items);

            boolean additionsPrinted = false;
            for (Entry entry : entries) {
                JclStatement statement = entry.statement;
                if (statement.kind() == JclStatement.Kind.EXEC && entry.step > 0) {
                    printAdditions(procSteps.get(entry.step - 1));
                }
                if (statement.kind() == JclStatement.Kind.PEND) {
                    printAdditions(procSteps.get(procSteps.size() - 1));
                    additionsPrinted = true;
                    continue;
                }
                if (isComment(statement)) {
                    print(statement, normal, true);
                    continue;
                }
                Group group = entry.group;
                if (group != null && group.overrides != null && entry.part < group.overrides.size()) {
                    print(group.overrides.get(entry.part), null, true);
                    print(statement, overridden, false);
                } else {
                    print(statement, normal, true);
                }
                if (entry.substitution != null) {
                    messages.add(String.format(
                            "%5d     IEF653I SUBSTITUTION JCL - %s", number, entry.substitution));
                }
                if (group != null && group.overrides != null && entry.part == group.originalCount - 1) {
                    for (int extra = group.originalCount; extra < group.overrides.size(); extra++) {
                        print(group.overrides.get(extra), null, true);
                    }
                }
            }
            if (!additionsPrinted) {
                printAdditions(procSteps.get(procSteps.size() - 1));
            }

            for (ProcStep step : procSteps) {
                List<JclDd> dds = new ArrayList<>();
                for (Group group : step.groups) {
                    dds.add(new JclDd(group.name, group.parts));
                }
                for (Addition addition : step.additions) {
                    JclDd dd = toDd(addition.statements);
                    dds.add(new JclDd(addition.name, dd.parts()));
                }
                steps.add(new JclStep(exec.name(), step.name, procName, step.parameters, dds));
            }
        }

        private void applyExecOverrides(
                JclStatement exec,
                String procName,
                List<ProcStep> procSteps,
                List<JclOperands.Parameter> overrides) {
            for (JclOperands.Parameter parameter : overrides) {
                String key = parameter.key();
                if (key.contains(".")) {
                    continue;
                }
                if (key.equals("PARM")) {
                    procSteps.get(0).set(key, parameter.value());
                    for (int index = 1; index < procSteps.size(); index++) {
                        procSteps.get(index).set(key, "");
                    }
                } else {
                    for (ProcStep step : procSteps) {
                        step.set(key, parameter.value());
                    }
                }
            }
            for (JclOperands.Parameter parameter : overrides) {
                String key = parameter.key();
                int dot = key.indexOf('.');
                if (dot < 0) {
                    continue;
                }
                String stepName = key.substring(dot + 1);
                ProcStep step = procSteps.get(stepIndex(procSteps, stepName, procName, exec));
                step.set(key.substring(0, dot), parameter.value());
            }
        }

        private void applyDdOverrides(
                String procName, List<ProcStep> procSteps, List<JclStatement> items) {
            List<List<JclStatement>> groups = new ArrayList<>();
            for (JclStatement item : items) {
                if (item.kind() != JclStatement.Kind.DD) {
                    continue;
                }
                if (item.name() != null) {
                    List<JclStatement> group = new ArrayList<>();
                    group.add(item);
                    groups.add(group);
                } else if (groups.isEmpty()) {
                    throw new JclException(
                            "A concatenated DD needs a preceding named DD", item);
                } else {
                    groups.get(groups.size() - 1).add(item);
                }
            }
            int lastStep = 0;
            for (List<JclStatement> group : groups) {
                JclStatement head = group.get(0);
                String name = head.name();
                String stepName = null;
                String ddName = name;
                int dot = name.indexOf('.');
                if (dot >= 0) {
                    stepName = name.substring(0, dot);
                    ddName = name.substring(dot + 1);
                    JclReader.validateName(stepName, head.cards().get(0));
                }
                JclReader.validateName(ddName, head.cards().get(0));
                int target = stepName == null
                        ? lastStep
                        : stepIndex(procSteps, stepName, procName, head);
                if (target < lastStep) {
                    throw new JclException("Override " + name + " is out of order;"
                            + " overrides must follow the order of the procedure steps", head);
                }
                ProcStep step = procSteps.get(target);
                int existing = -1;
                for (int index = 0; index < step.groups.size(); index++) {
                    if (step.groups.get(index).name.equals(ddName)) {
                        existing = index;
                        break;
                    }
                }
                if (existing >= 0) {
                    if (existing <= step.lastOverride) {
                        throw new JclException("Override " + name + " is out of order;"
                                + " overrides must follow the order of the DD statements"
                                + " in the procedure step", head);
                    }
                    step.lastOverride = existing;
                    step.groups.get(existing).override(group);
                } else {
                    for (Addition addition : step.additions) {
                        if (addition.name.equals(ddName)) {
                            throw new JclException("DD " + name + " is added twice", head);
                        }
                    }
                    step.additions.add(new Addition(ddName, group));
                }
                lastStep = target;
            }
        }

        private void printAdditions(ProcStep step) {
            if (step.additionsPrinted) {
                return;
            }
            step.additionsPrinted = true;
            for (Addition addition : step.additions) {
                addition.statements.forEach(statement -> print(statement, null, true));
            }
        }

        /**
         * Lists a statement. {@code prefix} replaces {@code //} ({@link #DEFINITION} keeps the card
         * as written); comment statements are listed as {@code ***} and are never numbered.
         */
        private void print(JclStatement statement, String prefix, boolean numbered) {
            boolean comment = isComment(statement);
            boolean first = true;
            for (JclCard card : statement.cards()) {
                String text = card.listingText();
                if (statement.kind() == JclStatement.Kind.COMMENT && !DEFINITION.equals(prefix)) {
                    text = "***" + text.substring(3);
                } else if (prefix != null && !DEFINITION.equals(prefix) && text.startsWith("//")) {
                    text = prefix + text.substring(2);
                }
                if (statement.kind() == JclStatement.Kind.JOB) {
                    text = PASSWORD.matcher(text).replaceAll("PASSWORD=");
                }
                if (first && numbered && !comment) {
                    listing.add(String.format("%5d     %s", ++number, text));
                } else {
                    listing.add("          " + text);
                }
                first = false;
            }
        }
    }

    private static int stepIndex(
            List<ProcStep> procSteps, String stepName, String procName, JclStatement statement) {
        for (int index = 0; index < procSteps.size(); index++) {
            if (stepName.equals(procSteps.get(index).name)) {
                return index;
            }
        }
        throw new JclException(
                "Procedure " + procName + " has no step " + stepName, statement);
    }

    private static String changed(JclStatement statement, JclSymbols.Result result) {
        return result.text().equals(statement.operandText()) ? null : result.text();
    }

    /** Fails on a symbolic parameter without a value; in DSN it names a temporary dataset. */
    private static void requireValues(JclStatement statement, boolean dd) {
        for (JclOperands.Parameter parameter : statement.operands().parameters()) {
            if (dd && ("DSN".equals(parameter.key()) || "DSNAME".equals(parameter.key()))) {
                continue;
            }
            List<String> references = JclSymbols.references(parameter.value());
            if (!references.isEmpty()) {
                throw new JclException(
                        "Symbolic parameter &" + references.get(0) + " has no value", statement);
            }
        }
    }

    private static void requireKeywordsOnly(JclStatement proc) {
        for (JclOperands.Parameter parameter : proc.operands().parameters()) {
            if (parameter.positional() && !parameter.value().isEmpty()) {
                throw new JclException(
                        "The PROC statement allows only keyword parameters", proc);
            }
        }
    }

    private static boolean isComment(JclStatement statement) {
        return statement.kind() == JclStatement.Kind.COMMENT
                || statement.kind() == JclStatement.Kind.JES2;
    }

    private static boolean isDd(JclStatement statement, String name) {
        return statement.kind() == JclStatement.Kind.DD && Objects.equals(statement.name(), name);
    }

    private static List<JclDd> groupDds(List<JclStatement> dds) {
        List<JclDd> result = new ArrayList<>();
        List<JclStatement> group = null;
        for (JclStatement dd : dds) {
            if (dd.name() != null) {
                if (group != null) {
                    result.add(toDd(group));
                }
                JclReader.validateName(dd.name(), dd.cards().get(0));
                group = new ArrayList<>();
                group.add(dd);
            } else if (group == null) {
                throw new JclException("A concatenated DD needs a preceding named DD", dd);
            } else {
                group.add(dd);
            }
        }
        if (group != null) {
            result.add(toDd(group));
        }
        return result;
    }

    private static JclDd toDd(List<JclStatement> group) {
        List<JclDd.Part> parts = new ArrayList<>();
        for (JclStatement statement : group) {
            parts.add(new JclDd.Part(statement.operands(), statement.data()));
        }
        String name = group.get(0).name();
        int dot = name.indexOf('.');
        return new JclDd(dot < 0 ? name : name.substring(dot + 1), parts);
    }

    /**
     * Merges an overriding DD statement into a procedure DD statement. Keyword parameters
     * replace those in the procedure; an empty value removes the parameter. A new data source
     * ({@code *}, {@code DATA}, {@code DUMMY}, {@code DSN}, or {@code SYSOUT}) replaces the old one.
     */
    static JclDd.Part merge(JclDd.Part original, JclStatement override) {
        JclOperands overriding = override.operands();
        if (overriding.isEmpty() && override.data().isEmpty()) {
            return original;
        }
        boolean newSource = !overriding.positional().isEmpty()
                || overriding.contains("SYSOUT")
                || overriding.contains("DSN")
                || overriding.contains("DSNAME");
        JclOperands result = original.parameters();
        if (newSource) {
            result = result.withoutPositional().without("SYSOUT").without("DSN").without("DSNAME");
        }
        for (JclOperands.Parameter parameter : overriding.parameters()) {
            if (parameter.positional()) {
                continue;
            }
            result = parameter.value().isEmpty()
                    ? result.without(parameter.key())
                    : result.with(parameter.key(), parameter.value());
        }
        if (!overriding.positional().isEmpty()) {
            result = result.withPositional(overriding.positional());
        }
        List<String> data = override.inStream()
                ? override.data()
                : newSource ? List.of() : original.data();
        return new JclDd.Part(result, data);
    }

    private static final class ProcStep {
        private final String name;
        private JclOperands parameters;
        private final List<Group> groups = new ArrayList<>();
        private final List<Addition> additions = new ArrayList<>();
        private int lastOverride = -1;
        private boolean additionsPrinted;

        ProcStep(String name, JclOperands parameters) {
            this.name = name;
            this.parameters = parameters;
        }

        void set(String key, String value) {
            parameters = value.isEmpty() ? parameters.without(key) : parameters.with(key, value);
        }
    }

    private static final class Group {
        private final String name;
        private final List<JclDd.Part> parts = new ArrayList<>();
        private int originalCount;
        private List<JclStatement> overrides;

        Group(String name) {
            this.name = name;
        }

        void override(List<JclStatement> statements) {
            overrides = statements;
            originalCount = parts.size();
            for (int index = 0; index < statements.size(); index++) {
                JclStatement statement = statements.get(index);
                if (index < originalCount) {
                    parts.set(index, merge(parts.get(index), statement));
                } else {
                    parts.add(new JclDd.Part(statement.operands(), statement.data()));
                }
            }
        }
    }

    private record Addition(String name, List<JclStatement> statements) {
    }

    private record Entry(
            JclStatement statement, String substitution, int step, Group group, int part) {
    }
}
