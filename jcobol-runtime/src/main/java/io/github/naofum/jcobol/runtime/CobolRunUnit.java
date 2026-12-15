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

import java.io.BufferedReader;
import java.io.PrintStream;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A COBOL run unit bound to the current thread: a CICS task, a batch job step, or a test.
 *
 * <p>While a run unit is active, the state that is otherwise shared by the whole JVM belongs to
 * it: file name mappings ({@link CobolRuntime#setFileName}), {@code DISP=MOD} append settings,
 * {@code DISPLAY} and {@code ACCEPT} streams, programs cached by {@code CALL}, {@code SWITCH}
 * settings, and {@code EXTERNAL} storage. Run units on different threads do not see each other's
 * state, so several can run at the same time in one JVM. Lookups fall back to the JVM-wide
 * settings for what the run unit does not set.
 *
 * <pre>
 * try (CobolRunUnit unit = CobolRunUnit.begin()) {
 *     CobolRuntime.setFileName("INFILE", path);
 *     ...
 * }
 * </pre>
 */
public final class CobolRunUnit implements AutoCloseable {

    private static final ThreadLocal<CobolRunUnit> CURRENT = new ThreadLocal<>();

    final Map<String, CobolProgram> calledPrograms = new ConcurrentHashMap<>();
    final Map<String, String> fileNames = new ConcurrentHashMap<>();
    final Set<String> appendOutput = ConcurrentHashMap.newKeySet();
    final CobolExternalStorage.Store external = new CobolExternalStorage.Store();
    final boolean[] switches;
    PrintStream out;
    PrintStream err;
    BufferedReader in;
    boolean inputBomPending = true;
    private final Thread owner;
    private boolean closed;

    private CobolRunUnit() {
        this.switches = CobolRuntime.globalSwitches();
        this.owner = Thread.currentThread();
    }

    /**
     * Starts a run unit on the current thread. Run units do not nest.
     *
     * @return the new run unit, to be closed when the work ends
     * @throws IllegalStateException if a run unit is already active on this thread
     */
    public static CobolRunUnit begin() {
        if (CURRENT.get() != null) {
            throw new IllegalStateException("A COBOL run unit is already active on this thread");
        }
        CobolRunUnit unit = new CobolRunUnit();
        CURRENT.set(unit);
        return unit;
    }

    /**
     * The run unit of the current thread, or {@code null}.
     *
     * @return the active run unit, or {@code null} when none is active
     */
    public static CobolRunUnit current() {
        return CURRENT.get();
    }

    /** Ends the run unit: closes the programs it called and its EXTERNAL files. */
    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        if (Thread.currentThread() == owner && CURRENT.get() == this) {
            CURRENT.remove();
        }
        CobolRuntime.closePrograms(calledPrograms);
        external.reset();
    }
}
