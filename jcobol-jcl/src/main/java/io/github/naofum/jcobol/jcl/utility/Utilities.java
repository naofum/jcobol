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
package io.github.naofum.jcobol.jcl.utility;

import io.github.naofum.jcobol.jcl.exec.ProgramLauncher;
import io.github.naofum.jcobol.jcl.exec.StepProgram;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The built-in utility programs.
 */
public final class Utilities implements ProgramLauncher {

    private static final Map<String, StepProgram> PROGRAMS = Map.of(
            "IEFBR14", context -> 0,
            "IEBGENER", new Iebgener(),
            "IDCAMS", new Idcams(),
            "SORT", new Sort(),
            "ICEMAN", new Sort(),
            "DFSORT", new Sort());

    /** Creates the launcher. */
    public Utilities() {
    }

    @Override
    public Optional<StepProgram> find(String name, List<Path> libraries) {
        return Optional.ofNullable(PROGRAMS.get(name));
    }

    /**
     * Names of the built-in utilities.
     *
     * @return the program names
     */
    public static java.util.Set<String> names() {
        return PROGRAMS.keySet();
    }
}
