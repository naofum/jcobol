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

/**
 * A generated program was compiled by another JCOBOL version than the runtime that loads it.
 * Recompile the program with the compiler of the runtime's version, or use the runtime of the
 * compiler's version.
 */
public final class CobolVersionException extends IllegalStateException {

    private static final long serialVersionUID = 1L;

    private final String programId;
    private final String compiledWith;
    private final String runtime;

    public CobolVersionException(String programId, String compiledWith, String runtime) {
        super("COBOL program " + programId + " was compiled by JCOBOL " + compiledWith
                + " but the runtime is JCOBOL " + runtime
                + "; recompile it, or use the runtime of the same version");
        this.programId = programId;
        this.compiledWith = compiledWith;
        this.runtime = runtime;
    }

    public String programId() {
        return programId;
    }

    /** The JCOBOL version that compiled the program. */
    public String compiledWith() {
        return compiledWith;
    }

    /** The JCOBOL version of the runtime. */
    public String runtime() {
        return runtime;
    }
}
