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

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Properties;

/**
 * The JCOBOL version of the runtime, and the check that a generated program was compiled by
 * the same version.
 *
 * <p>Generated programs call the runtime through many internal methods that can change between
 * versions, so a program must run with the runtime of the JCOBOL version that compiled it. Each
 * generated class records that version and calls {@link #check} when it is loaded.
 */
public final class CobolVersion {

    private static final String RESOURCE = "jcobol-version.properties";

    /** The JCOBOL version of this runtime, such as {@code 0.1.0}. */
    public static final String RUNTIME = read(CobolVersion.class, RESOURCE);

    private CobolVersion() {
    }

    /**
     * Verifies that a generated program was compiled by the JCOBOL version of this runtime.
     *
     * @param compiledWith the JCOBOL version that generated the program
     * @param programId the COBOL PROGRAM-ID, for the message
     * @throws CobolVersionException when the versions differ
     */
    public static void check(String compiledWith, String programId) {
        if (!RUNTIME.equals(compiledWith)) {
            throw new CobolVersionException(programId, compiledWith, RUNTIME);
        }
    }

    /**
     * Reads {@code version} from a resource next to {@code type}.
     *
     * @param type class whose package contains the resource
     * @param resource properties resource name, relative to {@code type}
     * @return the stripped {@code version} property
     * @throws IllegalStateException if the resource is missing or the version was not filled in by the build
     * @throws UncheckedIOException if the resource cannot be read
     */
    public static String read(Class<?> type, String resource) {
        try (InputStream in = type.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException("Missing JCOBOL version resource " + resource + " for "
                        + type.getName());
            }
            Properties properties = new Properties();
            properties.load(in);
            String version = properties.getProperty("version", "").strip();
            if (version.isEmpty() || version.startsWith("${")) {
                throw new IllegalStateException("JCOBOL version resource " + resource + " for "
                        + type.getName() + " was not filled in by the build");
            }
            return version;
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + resource, e);
        }
    }
}
