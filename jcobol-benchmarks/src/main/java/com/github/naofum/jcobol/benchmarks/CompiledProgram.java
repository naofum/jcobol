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
package com.github.naofum.jcobol.benchmarks;

import com.github.naofum.jcobol.compiler.CompilationResult;
import com.github.naofum.jcobol.compiler.JcobolCompiler;
import com.github.naofum.jcobol.runtime.CobolProgram;

import java.lang.reflect.Constructor;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Compiles a COBOL source once and creates fresh program instances. */
final class CompiledProgram {

    private final Constructor<?> constructor;

    private CompiledProgram(Constructor<?> constructor) {
        this.constructor = constructor;
    }

    static CompiledProgram compile(String programId, String source) {
        try {
            Path directory = Files.createTempDirectory("jcobol-jmh-");
            Path cobol = directory.resolve(programId + ".cob");
            Files.writeString(cobol, source, StandardCharsets.UTF_8);
            CompilationResult result = new JcobolCompiler().compile(
                    cobol, directory.resolve("out"));
            URLClassLoader loader = new URLClassLoader(
                    new URL[] {result.classesDir().toUri().toURL()},
                    CompiledProgram.class.getClassLoader());
            Class<?> type = Class.forName(
                    "com.github.naofum.jcobol.generated." + result.programId(),
                    true, loader);
            return new CompiledProgram(type.getDeclaredConstructor());
        } catch (Exception e) {
            throw new IllegalStateException(
                    "Cannot compile benchmark program " + programId, e);
        }
    }

    CobolProgram newInstance() {
        try {
            return (CobolProgram) constructor.newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(
                    "Cannot instantiate benchmark program", e);
        }
    }
}
