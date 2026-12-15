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

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Finds the program for {@code EXEC PGM=name}. Launchers are asked in order; the first one that
 * finds the program runs it.
 */
@FunctionalInterface
public interface ProgramLauncher {

    /**
     * The program {@code name}, or empty when this launcher does not provide it.
     *
     * @param name the program name from {@code EXEC PGM=}
     * @param libraries program libraries of the step, in search order
     * @return the program, or empty
     */
    Optional<StepProgram> find(String name, List<Path> libraries);
}
