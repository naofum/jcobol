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
package io.github.naofum.jcobol.runtime;

import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Entry point for loading and running generated COBOL programs.
 */
public final class CobolRuntime {

    /** Java package of generated program classes. */
    public static final String GENERATED_PACKAGE = "io.github.naofum.jcobol.generated";

    private static final PrintStream DEFAULT_OUT =
            new PrintStream(new FileOutputStream(FileDescriptor.out), true, StandardCharsets.UTF_8);
    private static final PrintStream DEFAULT_ERR =
            new PrintStream(new FileOutputStream(FileDescriptor.err), true, StandardCharsets.UTF_8);

    private static final Map<String, Supplier<CobolProgram>> REGISTRY = new ConcurrentHashMap<>();
    private static final Map<String, CobolCallHandler> HANDLERS = new ConcurrentHashMap<>();
    private static final Map<String, CobolProgram> CALLED_PROGRAMS = new ConcurrentHashMap<>();
    private static final ThreadLocal<ClassLoader> CALL_LOADER = new ThreadLocal<>();
    private static final ThreadLocal<CobolCall> CURRENT_CALL = new ThreadLocal<>();
    private static final ThreadLocal<java.util.Deque<CobolProgram>> PROGRAM_STACK =
            ThreadLocal.withInitial(java.util.ArrayDeque::new);
    private static final ThreadLocal<String[]> COMMAND_LINE =
            ThreadLocal.withInitial(() -> new String[0]);
    private static final Map<String, String> FILE_NAMES = new ConcurrentHashMap<>();
    private static final java.util.Set<String> APPEND_OUTPUT = ConcurrentHashMap.newKeySet();
    private static final ThreadLocal<Boolean> INPUT_BOM_PENDING =
            ThreadLocal.withInitial(() -> true);

    private static volatile PrintStream out = DEFAULT_OUT;
    private static volatile PrintStream err = DEFAULT_ERR;
    private static volatile BufferedReader input =
            new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));

    private CobolRuntime() {
    }

    /**
     * Registers a factory for a COBOL program, used by {@link #load(String)} and {@code CALL}.
     *
     * @param programId COBOL program name, matched case-insensitively
     * @param supplier creates a new program instance
     */
    public static void register(String programId, Supplier<CobolProgram> supplier) {
        REGISTRY.put(programId.toUpperCase(Locale.ROOT), Objects.requireNonNull(supplier, "supplier"));
    }

    /**
     * Starts a run unit for a concurrent CICS request on the current thread; see
     * {@link CobolRunUnit}.
     *
     * @throws IllegalStateException if a run unit is already active on this thread
     */
    public static void beginRequest() {
        if (CobolRunUnit.current() != null) {
            throw new IllegalStateException(
                    "A COBOL request scope is already active");
        }
        CobolRunUnit.begin();
    }

    /** Ends the run unit of the current request: closes its called programs and clears its state. */
    public static void endRequest() {
        CobolRunUnit unit = CobolRunUnit.current();
        if (unit != null) {
            unit.close();
        }
    }

    /**
     * Marks a program as active so contained programs can reach GLOBAL declarations.
     *
     * <p>Internal: used by generated programs (see {@link Internal}).
     *
     * @param program the program being entered
     */
    @Internal
    public static void enterProgram(CobolProgram program) {
        PROGRAM_STACK.get().push(Objects.requireNonNull(program, "program"));
    }

    /**
     * Removes the innermost active program.
     *
     * <p>Internal: used by generated programs (see {@link Internal}).
     */
    @Internal
    public static void leaveProgram() {
        java.util.Deque<CobolProgram> stack = PROGRAM_STACK.get();
        if (!stack.isEmpty()) {
            stack.pop();
        }
        if (stack.isEmpty()) {
            PROGRAM_STACK.remove();
        }
    }

    /**
     * Asks the active programs, innermost first, to run a GLOBAL USE declarative for a file.
     *
     * <p>Internal: used by generated programs (see {@link Internal}).
     *
     * @param file the COBOL file name whose operation failed
     * @param mode the file's open mode name, such as {@code INPUT}; {@code null} is treated as empty
     * @return {@code true} when an active program ran a matching declarative
     */
    @Internal
    public static boolean invokeGlobalDeclarative(String file, String mode) {
        for (CobolProgram program : PROGRAM_STACK.get()) {
            if (program.invokeGlobalDeclarative(file, mode == null ? "" : mode)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Registers a Java handler for a COBOL {@code CALL} target. Handlers take precedence over
     * registered and generated programs of the same name.
     *
     * @param programId CALL target name, matched case-insensitively
     * @param handler the handler
     */
    public static void register(String programId, CobolCallHandler handler) {
        HANDLERS.put(programId.toUpperCase(Locale.ROOT), Objects.requireNonNull(handler, "handler"));
    }

    /**
     * Invokes a COBOL CALL target: a registered Java handler, a registered COBOL program, or a
     * generated program class visible to the active class loader. BY REFERENCE arguments are
     * written back after the call.
     *
     * @param call the invocation
     * @throws CobolCallException if the program name is blank or the target cannot be found
     */
    public static void call(CobolCall call) {
        Objects.requireNonNull(call, "call");
        String name = call.program().trim();
        if (name.isEmpty()) {
            throw new CobolCallException("CALL requires a program name");
        }
        String registryName = name.toUpperCase(Locale.ROOT);
        CobolCall previous = CURRENT_CALL.get();
        CURRENT_CALL.set(call);
        try {
            CobolCallHandler handler = HANDLERS.get(registryName);
            if (handler != null) {
                handler.call(call);
            } else {
                Supplier<CobolProgram> supplier = REGISTRY.get(registryName);
                if (supplier != null) {
                    try (CobolProgram program = supplier.get()) {
                        program.run(call);
                        call.setReturnCode(program.returnCode());
                    }
                } else {
                    Map<String, CobolProgram> calledPrograms = calledPrograms();
                    CobolProgram program = calledPrograms.get(registryName);
                    if (program == null) {
                        program = instantiateForCall(
                                name.contains(".") ? name : registryName);
                        calledPrograms.put(registryName, program);
                    }
                    program.run(call);
                    call.setReturnCode(program.returnCode());
                }
            }
        } finally {
            if (previous == null) {
                CURRENT_CALL.remove();
            } else {
                CURRENT_CALL.set(previous);
            }
        }
        call.writeBack();
    }

    /**
     * Removes a registered Java handler or COBOL program factory. Generated classes cannot be
     * unloaded from the JVM, so a cancelled generated program can still be loaded again. A cached
     * instance of the program is closed, so the next {@code CALL} starts in its initial state.
     *
     * @param programName program name, matched case-insensitively
     */
    public static void cancel(String programName) {
        Objects.requireNonNull(programName, "programName");
        String name = programName.trim().toUpperCase(Locale.ROOT);
        HANDLERS.remove(name);
        REGISTRY.remove(name);
        CobolProgram cached = CALLED_PROGRAMS.remove(name);
        if (cached != null) {
            cached.close();
        }
        CobolRunUnit unit = CobolRunUnit.current();
        if (unit != null) {
            CobolProgram scoped = unit.calledPrograms.remove(name);
            if (scoped != null) {
                scoped.close();
            }
        }
    }

    /**
     * Sets the class loader used on the current thread to find generated programs for {@code CALL}.
     *
     * @param loader the class loader, or {@code null} to use the default
     */
    public static void setCallClassLoader(ClassLoader loader) {
        if (loader == null) {
            CALL_LOADER.remove();
        } else {
            CALL_LOADER.set(loader);
        }
    }

    /**
     * Sets the command-line arguments returned by {@code ACCEPT ... FROM COMMAND-LINE} on the
     * current thread.
     *
     * @param arguments the arguments, joined with spaces; {@code null} means none
     */
    public static void setCommandLine(String... arguments) {
        COMMAND_LINE.set(arguments == null ? new String[0] : arguments.clone());
    }

    /**
     * Returns the command-line arguments of the current thread, joined with spaces.
     *
     * <p>Internal: used by generated programs (see {@link Internal}).
     *
     * @return the command line, or an empty string
     */
    @Internal
    public static String commandLine() {
        return String.join(" ", COMMAND_LINE.get());
    }

    private static final boolean[] SWITCHES = new boolean[8];
    private static final boolean DEBUGGING = !"OFF".equalsIgnoreCase(
            System.getenv().getOrDefault("COB_DEBUG", "ON"));

    /**
     * Object-time debugging switch. Debugging procedures run when this is true.
     *
     * <p>Internal: used by generated programs (see {@link Internal}).
     *
     * @return {@code false} when the {@code COB_DEBUG} environment variable is {@code OFF}
     */
    @Internal
    public static boolean debuggingEnabled() {
        return DEBUGGING;
    }

    static {
        for (int i = 1; i <= SWITCHES.length; i++) {
            String value = System.getenv("COB_SWITCH_" + i);
            SWITCHES[i - 1] = value != null
                    && (value.equalsIgnoreCase("ON")
                            || value.equalsIgnoreCase("TRUE")
                            || value.equals("1"));
        }
    }

    /**
     * State of COBOL SPECIAL-NAMES switch {@code number} (1-based). Initial values come from the
     * {@code COB_SWITCH_<n>} environment variables.
     *
     * @param number switch number, from 1 to 8
     * @return {@code true} if the switch is on; {@code false} for an out-of-range number
     */
    public static boolean switchState(int number) {
        if (number < 1 || number > SWITCHES.length) {
            return false;
        }
        return switches()[number - 1];
    }

    /**
     * Sets a switch for the current run unit, or for the JVM outside a run unit.
     *
     * @param number switch number, from 1 to 8; other numbers are ignored
     * @param value {@code true} for on
     */
    public static void setSwitch(int number, boolean value) {
        if (number >= 1 && number <= SWITCHES.length) {
            switches()[number - 1] = value;
        }
    }

    private static boolean[] switches() {
        CobolRunUnit unit = CobolRunUnit.current();
        return unit != null ? unit.switches : SWITCHES;
    }

    /** A copy of the JVM-wide switches, the initial switches of a run unit. */
    static boolean[] globalSwitches() {
        synchronized (SWITCHES) {
            return SWITCHES.clone();
        }
    }

    /**
     * Evaluates a COBOL class condition (NUMERIC / ALPHABETIC / ...) for a value.
     *
     * <p>Internal: used by generated programs (see {@link Internal}).
     *
     * @param value the value to test; trailing spaces are ignored
     * @param kind {@code NUMERIC}, {@code ALPHABETIC}, {@code ALPHABETIC-LOWER} or {@code ALPHABETIC-UPPER}
     * @return {@code true} if the value belongs to the class
     */
    @Internal
    public static boolean classTest(String value, String kind) {
        String text = value == null ? "" : value;
        int end = text.length();
        while (end > 0 && text.charAt(end - 1) == ' ') {
            end--;
        }
        text = text.substring(0, end);
        if (text.isEmpty()) {
            return kind.startsWith("ALPHABETIC");
        }
        return switch (kind) {
            case "NUMERIC" -> numericClass(text);
            case "ALPHABETIC" -> alphabeticClass(text, 0);
            case "ALPHABETIC-LOWER" -> alphabeticClass(text, -1);
            case "ALPHABETIC-UPPER" -> alphabeticClass(text, 1);
            default -> false;
        };
    }

    /**
     * Tests a user-defined class declared in SPECIAL-NAMES. The ranges array contains
     * alternating from/to single-character strings.
     *
     * <p>Internal: used by generated programs (see {@link Internal}).
     *
     * @param value the value to test; trailing spaces are ignored
     * @param ranges alternating from / to characters of the class
     * @return {@code true} if the value is not empty and every character is in a range
     */
    @Internal
    public static boolean userClassTest(String value, String... ranges) {
        String text = value == null ? "" : value;
        int end = text.length();
        while (end > 0 && text.charAt(end - 1) == ' ') {
            end--;
        }
        text = text.substring(0, end);
        if (text.isEmpty()) {
            return false;
        }
        for (int i = 0; i < text.length(); i++) {
            char character = text.charAt(i);
            boolean matched = false;
            for (int j = 0; j + 1 < ranges.length; j += 2) {
                if (ranges[j].isEmpty() || ranges[j + 1].isEmpty()) {
                    continue;
                }
                char from = ranges[j].charAt(0);
                char to = ranges[j + 1].charAt(0);
                if (from <= to
                        ? character >= from && character <= to
                        : character >= to && character <= from) {
                    matched = true;
                    break;
                }
            }
            if (!matched) {
                return false;
            }
        }
        return true;
    }

    private static boolean numericClass(String text) {
        if (text.isEmpty()) {
            return false;
        }
        for (int i = 0; i < text.length(); i++) {
            if (!Character.isDigit(text.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    private static boolean alphabeticClass(String text, int requiredCase) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == ' ') {
                continue;
            }
            if (!Character.isLetter(c)) {
                return false;
            }
            if (requiredCase > 0 && !Character.isUpperCase(c)) {
                return false;
            }
            if (requiredCase < 0 && !Character.isLowerCase(c)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Values of the HIGH-VALUE / LOW-VALUE / QUOTE figurative constants.
     *
     * <p>Internal: used by generated programs (see {@link Internal}).
     *
     * @param kind {@code LOW_VALUE}, {@code HIGH_VALUE} or {@code QUOTE}; other values give spaces
     * @param length number of characters; negative values give an empty string
     * @return the constant repeated {@code length} times
     */
    @Internal
    public static String specialString(String kind, int length) {
        int size = Math.max(length, 0);
        return switch (kind) {
            case "LOW_VALUE" -> "\u0000".repeat(size);
            // US-ASCII and UTF-8 decoders both map an invalid 0xFF byte to U+FFFD.
            case "HIGH_VALUE" -> "\uFFFD".repeat(size);
            case "QUOTE" -> "\"".repeat(size);
            default -> " ".repeat(size);
        };
    }

    /**
     * Repeats a literal to fill a field for an ALL literal comparison.
     *
     * <p>Internal: used by generated programs (see {@link Internal}).
     *
     * @param pattern the literal to repeat
     * @param length length of the result
     * @return the literal repeated and truncated to {@code length}, or an empty string
     */
    @Internal
    public static String allLiteral(String pattern, int length) {
        if (pattern == null || pattern.isEmpty() || length <= 0) {
            return "";
        }
        StringBuilder result = new StringBuilder(length);
        while (result.length() < length) {
            int remaining = length - result.length();
            result.append(remaining >= pattern.length()
                    ? pattern : pattern.substring(0, remaining));
        }
        return result.toString();
    }

    /**
     * Resolves an unquoted ASSIGN name. An explicit override set by
     * {@link #setFileName(String, String)} wins, then the value of the environment variable
     * with that name (or {@code DD_<name>}); otherwise the name itself is used as the path.
     *
     * @param name the ASSIGN name
     * @return the resolved file path
     */
    public static String resolveFileName(String name) {
        String key = name.toUpperCase(Locale.ROOT);
        String value = fileName(key);
        if (value != null) {
            return value;
        }
        value = System.getenv("DD_" + name);
        if (value == null || value.isEmpty()) {
            value = System.getenv(name);
        }
        if (value == null || value.isEmpty()) {
            String ddName = mvsDdName(key);
            if (ddName != null) {
                value = fileName(ddName);
                if (value == null) {
                    value = System.getenv("DD_" + ddName);
                }
            }
        }
        return value == null || value.isEmpty() ? name : value;
    }

    /**
     * The ddname in an MVS assignment name such as {@code UT-S-INFILE}, {@code S-INFILE}, or
     * {@code UT-INFILE}, or {@code null} when the name has no such prefix.
     */
    static String mvsDdName(String name) {
        java.util.regex.Matcher matcher = MVS_ASSIGNMENT.matcher(name);
        return matcher.matches() ? matcher.group(1) : null;
    }

    private static final java.util.regex.Pattern MVS_ASSIGNMENT = java.util.regex.Pattern.compile(
            "(?:[A-Z0-9]+-)*?(?:UT|DA|S|AS)-([A-Z@#$][A-Z0-9@#$]{0,7})");

    /** A mapping of the current run unit, then of the JVM. */
    private static String fileName(String key) {
        CobolRunUnit unit = CobolRunUnit.current();
        if (unit != null) {
            String value = unit.fileNames.get(key);
            if (value != null) {
                return value;
            }
        }
        return FILE_NAMES.get(key);
    }

    /**
     * Overrides the path of an unquoted ASSIGN name for the current run unit, or for the JVM
     * outside a run unit.
     *
     * @param name the ASSIGN name, matched case-insensitively
     * @param path the file path to use
     */
    public static void setFileName(String name, String path) {
        fileNames().put(name.toUpperCase(Locale.ROOT), path);
    }

    /** Clears the file name and append settings of the current run unit (or of the JVM). */
    public static void clearFileNames() {
        fileNames().clear();
        appendOutput().clear();
    }

    private static Map<String, String> fileNames() {
        CobolRunUnit unit = CobolRunUnit.current();
        return unit != null ? unit.fileNames : FILE_NAMES;
    }

    private static java.util.Set<String> appendOutput() {
        CobolRunUnit unit = CobolRunUnit.current();
        return unit != null ? unit.appendOutput : APPEND_OUTPUT;
    }

    /**
     * Makes {@code OPEN OUTPUT} of a sequential file at this path append instead of replacing
     * the file, as for an MVS dataset allocated with {@code DISP=MOD}.
     *
     * @param path the file path
     */
    public static void setAppendOutput(Path path) {
        appendOutput().add(path.toAbsolutePath().normalize().toString());
    }

    /**
     * Returns whether {@code OPEN OUTPUT} of the file at this path appends; see
     * {@link #setAppendOutput(Path)}.
     *
     * <p>Internal: used by generated programs (see {@link Internal}).
     *
     * @param path the file path
     * @return {@code true} if output to the file appends
     */
    @Internal
    public static boolean appendsOutput(Path path) {
        String key = path.toAbsolutePath().normalize().toString();
        CobolRunUnit unit = CobolRunUnit.current();
        if (unit != null && unit.appendOutput.contains(key)) {
            return true;
        }
        return !APPEND_OUTPUT.isEmpty() && APPEND_OUTPUT.contains(key);
    }

    /**
     * The Java class name generated for a COBOL program name.
     *
     * @param programId COBOL program name; a name containing {@code .} is returned unchanged
     * @return the fully qualified class name
     */
    public static String programClassName(String programId) {
        return className(programId);
    }

    /**
     * Creates a program from the registry, or from a generated class on the runtime's class
     * path. Programs cached by earlier {@code CALL}s are closed first.
     *
     * @param programId COBOL program name or fully qualified class name
     * @return a new program instance
     * @throws IllegalArgumentException if the program cannot be found
     */
    public static CobolProgram load(String programId) {
        Objects.requireNonNull(programId, "programId");
        clearCalledPrograms();
        Supplier<CobolProgram> supplier = REGISTRY.get(programId.toUpperCase(Locale.ROOT));
        if (supplier != null) {
            return supplier.get();
        }
        try {
            return instantiate(className(programId), CobolRuntime.class.getClassLoader());
        } catch (ClassNotFoundException e) {
            throw new IllegalArgumentException("Unknown COBOL program: " + programId, e);
        }
    }

    /**
     * Loads a program from a directory of compiled classes or a JAR file.
     *
     * @param classesDir directory or JAR file containing the generated classes
     * @param programId COBOL program name or fully qualified class name
     * @return a new program instance
     * @throws IllegalArgumentException if the program cannot be found
     */
    public static CobolProgram load(Path classesDir, String programId) {
        Objects.requireNonNull(classesDir, "classesDir");
        return load(java.util.List.of(classesDir), programId);
    }

    /**
     * Loads a program from a class path of directories and JAR files. Programs it calls are
     * looked up on the same class path.
     *
     * @param classPath directories and JAR files containing the generated classes
     * @param programId COBOL program name or fully qualified class name
     * @return a new program instance
     * @throws IllegalArgumentException if a class path entry is invalid or the program cannot be found
     */
    public static CobolProgram load(java.util.List<Path> classPath, String programId) {
        Objects.requireNonNull(classPath, "classPath");
        Objects.requireNonNull(programId, "programId");
        clearCalledPrograms();
        Path current = null;
        try {
            URL[] urls = new URL[classPath.size()];
            for (int index = 0; index < urls.length; index++) {
                current = classPath.get(index);
                urls[index] = current.toUri().toURL();
            }
            URLClassLoader loader = new URLClassLoader(urls, CobolRuntime.class.getClassLoader());
            CALL_LOADER.set(loader);
            return instantiate(className(programId), loader);
        } catch (MalformedURLException e) {
            throw new IllegalArgumentException("Invalid classes directory: " + current, e);
        } catch (ClassNotFoundException e) {
            throw new IllegalArgumentException("Unknown COBOL program: " + programId, e);
        }
    }

    /**
     * Removes all registered programs and handlers, closes cached called programs, ends the
     * current run unit, and resets the call class loader of the current thread.
     */
    public static void clearRegistry() {
        REGISTRY.clear();
        HANDLERS.clear();
        clearCalledPrograms();
        CobolRunUnit unit = CobolRunUnit.current();
        if (unit != null) {
            unit.close();
        }
        CALL_LOADER.remove();
        CURRENT_CALL.remove();
    }

    private static Map<String, CobolProgram> calledPrograms() {
        CobolRunUnit unit = CobolRunUnit.current();
        return unit != null ? unit.calledPrograms : CALLED_PROGRAMS;
    }

    private static void clearCalledPrograms() {
        closePrograms(calledPrograms());
    }

    static void closePrograms(Map<String, CobolProgram> programs) {
        if (programs == null) {
            return;
        }
        for (CobolProgram program : programs.values()) {
            try {
                program.close();
            } catch (RuntimeException ignored) {
                // Keep cleanup best-effort.
            }
        }
        programs.clear();
    }

    /**
     * Control-flow helper used by generated code. Declared as a normal void method so javac does
     * not mark following COBOL statements as unreachable.
     *
     * <p>Internal: used by generated programs (see {@link Internal}).
     *
     * @param target name of the paragraph or section to go to
     */
    @Internal
    public static void goTo(String target) {
        throw new CobolGotoException(target);
    }

    /**
     * Control-flow helper used by generated code for STOP RUN and GOBACK.
     *
     * <p>Internal: used by generated programs (see {@link Internal}).
     */
    @Internal
    public static void stopRun() {
        throw new CobolStopRunException();
    }

    /**
     * Control-flow helper for EXIT PARAGRAPH. Declared as void so generated statements after it
     * remain reachable for javac.
     *
     * <p>Internal: used by generated programs (see {@link Internal}).
     */
    @Internal
    public static void exitParagraph() {
        throw new CobolExitParagraphException();
    }

    /**
     * Control-flow helper for EXIT SECTION.
     *
     * <p>Internal: used by generated programs (see {@link Internal}).
     *
     * @param section name of the section to exit
     */
    @Internal
    public static void exitSection(String section) {
        throw new CobolExitSectionException(section);
    }

    /**
     * Control-flow helper for EXIT PERFORM.
     *
     * <p>Internal: used by generated programs (see {@link Internal}).
     */
    @Internal
    public static void exitPerform() {
        throw new CobolExitPerformException();
    }

    /**
     * Control-flow helper for EXIT PERFORM CYCLE.
     *
     * <p>Internal: used by generated programs (see {@link Internal}).
     */
    @Internal
    public static void exitPerformCycle() {
        throw new CobolExitPerformCycleException();
    }

    /**
     * Control-flow helper for GOBACK. When called as a CALL target, an optional value becomes the
     * CALL RETURNING value.
     *
     * <p>Internal: used by generated programs (see {@link Internal}).
     */
    @Internal
    public static void goBack() {
        throw new CobolStopRunException();
    }

    /**
     * Control-flow helper for GOBACK RETURNING: sets the RETURNING value of the current CALL.
     *
     * <p>Internal: used by generated programs (see {@link Internal}).
     *
     * @param returnValue the RETURNING bytes
     */
    @Internal
    public static void goBack(byte[] returnValue) {
        CobolCall call = CURRENT_CALL.get();
        if (call != null) {
            call.setReturnValue(returnValue);
        }
        throw new CobolStopRunException();
    }

    /**
     * Control-flow helper for NEXT SENTENCE. Returning true keeps the generated break reachable
     * from javac's point of view.
     *
     * <p>Internal: used by generated programs (see {@link Internal}).
     *
     * @return always {@code true}
     */
    @Internal
    public static boolean nextSentence() {
        return true;
    }

    /**
     * Returns the {@code DISPLAY} output of the current run unit, or of the JVM.
     *
     * @return the output stream; UTF-8 standard output by default
     */
    public static PrintStream out() {
        CobolRunUnit unit = CobolRunUnit.current();
        return unit != null && unit.out != null ? unit.out : out;
    }

    /**
     * Sets the {@code DISPLAY} output of the current run unit, or of the JVM outside one.
     *
     * @param stream the output stream
     */
    public static void setOut(PrintStream stream) {
        Objects.requireNonNull(stream, "stream");
        CobolRunUnit unit = CobolRunUnit.current();
        if (unit != null) {
            unit.out = stream;
        } else {
            out = stream;
        }
    }

    /** Restores the default {@code DISPLAY} output of the current run unit, or of the JVM. */
    public static void resetOut() {
        CobolRunUnit unit = CobolRunUnit.current();
        if (unit != null) {
            unit.out = null;
        } else {
            out = DEFAULT_OUT;
        }
    }

    /**
     * Returns the error output of the current run unit, or of the JVM.
     *
     * @return the error stream; UTF-8 standard error by default
     */
    public static PrintStream err() {
        CobolRunUnit unit = CobolRunUnit.current();
        return unit != null && unit.err != null ? unit.err : err;
    }

    /**
     * Sets the error output of the current run unit, or of the JVM outside one.
     *
     * @param stream the error stream
     */
    public static void setErr(PrintStream stream) {
        Objects.requireNonNull(stream, "stream");
        CobolRunUnit unit = CobolRunUnit.current();
        if (unit != null) {
            unit.err = stream;
        } else {
            err = stream;
        }
    }

    /** Restores the default error output of the current run unit, or of the JVM. */
    public static void resetErr() {
        CobolRunUnit unit = CobolRunUnit.current();
        if (unit != null) {
            unit.err = null;
        } else {
            err = DEFAULT_ERR;
        }
    }

    /**
     * Sets the {@code ACCEPT} input of the current run unit, or of the JVM outside one. The
     * stream is read as UTF-8.
     *
     * @param stream the input stream
     */
    public static void setIn(InputStream stream) {
        Objects.requireNonNull(stream, "stream");
        BufferedReader reader = new BufferedReader(new InputStreamReader(
                stream, StandardCharsets.UTF_8));
        CobolRunUnit unit = CobolRunUnit.current();
        if (unit != null) {
            unit.in = reader;
            unit.inputBomPending = true;
        } else {
            input = reader;
            INPUT_BOM_PENDING.set(true);
        }
    }

    /** Restores standard input as the {@code ACCEPT} input of the current run unit, or of the JVM. */
    public static void resetIn() {
        CobolRunUnit unit = CobolRunUnit.current();
        if (unit != null) {
            unit.in = null;
            unit.inputBomPending = true;
        } else {
            input = new BufferedReader(new InputStreamReader(
                    System.in, StandardCharsets.UTF_8));
            INPUT_BOM_PENDING.set(true);
        }
    }

    /**
     * Reads a line of {@code ACCEPT} input, removing a leading byte order mark.
     *
     * <p>Internal: used by generated programs (see {@link Internal}).
     *
     * @return the line, or {@code null} at end of input
     */
    @Internal
    public static String readLine() {
        CobolRunUnit unit = CobolRunUnit.current();
        BufferedReader reader = unit != null && unit.in != null ? unit.in : input;
        boolean scoped = unit != null && unit.in != null;
        try {
            String line = reader.readLine();
            boolean pending = scoped ? unit.inputBomPending : INPUT_BOM_PENDING.get();
            if (line != null && pending) {
                if (scoped) {
                    unit.inputBomPending = false;
                } else {
                    INPUT_BOM_PENDING.set(false);
                }
                if (line.startsWith("\uFEFF")) {
                    line = line.substring(1);
                }
            }
            return line;
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read from standard input", e);
        }
    }

    /**
     * Pads or truncates a byte sequence to a fixed record length with spaces.
     *
     * <p>Internal: used by generated programs (see {@link Internal}).
     *
     * @param value the record bytes
     * @param length the record length
     * @return a new array of {@code length} bytes
     */
    @Internal
    public static byte[] padRecord(byte[] value, int length) {
        Objects.requireNonNull(value, "value");
        if (length < 0) {
            throw new IllegalArgumentException("length must be >= 0");
        }
        byte[] result = new byte[length];
        java.util.Arrays.fill(result, (byte) ' ');
        System.arraycopy(value, 0, result, 0, Math.min(value.length, length));
        return result;
    }

    private static String className(String programId) {
        if (programId.contains(".")) {
            return programId;
        }
        String name = programId.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9_]", "_");
        if (name.isEmpty()) {
            name = "ITEM";
        }
        if (Character.isDigit(name.charAt(0))) {
            name = "_" + name;
        }
        return GENERATED_PACKAGE + "." + name;
    }

    private static CobolProgram instantiateForCall(String programName) {
        String className = className(programName);
        ClassLoader loader = CALL_LOADER.get();
        if (loader == null) {
            loader = Thread.currentThread().getContextClassLoader();
        }
        ClassNotFoundException firstFailure;
        try {
            return instantiate(className, loader);
        } catch (ClassNotFoundException e) {
            firstFailure = e;
        }
        try {
            return instantiate(className, CobolRuntime.class.getClassLoader());
        } catch (ClassNotFoundException e) {
            firstFailure.addSuppressed(e);
            throw new CobolCallException("Unknown COBOL program: " + programName, firstFailure);
        }
    }

    private static CobolProgram instantiate(String className, ClassLoader loader)
            throws ClassNotFoundException {
        Class<?> type;
        try {
            type = Class.forName(className, true, loader);
        } catch (ExceptionInInitializerError e) {
            if (e.getCause() instanceof CobolVersionException version) {
                throw version;
            }
            throw e;
        }
        if (!CobolProgram.class.isAssignableFrom(type)) {
            throw new IllegalArgumentException(className + " does not implement CobolProgram");
        }
        try {
            return (CobolProgram) type.getDeclaredConstructor().newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot instantiate " + className, e);
        }
    }
}
