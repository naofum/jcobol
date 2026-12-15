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

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Source of cataloged procedures.
 */
@FunctionalInterface
public interface ProcedureLibrary {

    /**
     * The statements of procedure {@code name}, or empty when it does not exist.
     *
     * @param name the procedure (member) name
     * @return the statements of the procedure, or empty
     */
    Optional<List<JclStatement>> find(String name);

    /**
     * A library without procedures.
     *
     * @return a library that finds no procedure
     */
    static ProcedureLibrary none() {
        return name -> Optional.empty();
    }

    /**
     * Procedure library directories searched in order. Member {@code NAME} is the file
     * {@code NAME} or {@code NAME.jcl}.
     *
     * @param directories the directories, in search order
     * @return a library reading procedures from the directories
     */
    static ProcedureLibrary directories(List<Path> directories) {
        List<Path> copy = List.copyOf(directories);
        return name -> {
            for (Path directory : copy) {
                for (Path candidate : List.of(
                        directory.resolve(name), directory.resolve(name + ".jcl"))) {
                    if (Files.isRegularFile(candidate)) {
                        try {
                            String text = Files.readString(candidate, StandardCharsets.UTF_8);
                            return Optional.of(
                                    JclReader.forProcedure().read(text, candidate.toString()));
                        } catch (IOException e) {
                            throw new UncheckedIOException(
                                    "Cannot read procedure " + candidate, e);
                        }
                    }
                }
            }
            return Optional.empty();
        };
    }
}
