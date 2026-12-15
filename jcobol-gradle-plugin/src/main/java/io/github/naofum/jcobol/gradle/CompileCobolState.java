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
package io.github.naofum.jcobol.gradle;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.stream.Stream;

/**
 * Persistent compilation state for one COBOL source set.
 *
 * <p>The manifest maps source files to the class files they produced. Listing
 * and cross-reference fragments are stored separately so an incremental build
 * can rebuild the aggregate reports without recompiling every source.
 */
final class CompileCobolState {

    /** State format and compiler version: a new compiler version recompiles every source. */
    private static final String VERSION = "3:" + io.github.naofum.jcobol.compiler.JcobolCompiler.VERSION;
    private static final String MANIFEST = "manifest.properties";

    /** Output files produced by compiling one source file. */
    record SourceOutput(
            String sourcePath,
            List<String> classNames,
            List<String> generatedFiles,
            List<String> copybooks) {

        SourceOutput {
            classNames = List.copyOf(classNames);
            generatedFiles = List.copyOf(generatedFiles);
            copybooks = List.copyOf(copybooks);
        }
    }

    private final Path directory;
    private final Map<String, SourceOutput> sources = new LinkedHashMap<>();

    private CompileCobolState(Path directory) {
        this.directory = directory;
    }

    static CompileCobolState empty(Path directory) {
        return new CompileCobolState(directory);
    }

    static CompileCobolState load(Path directory) {
        Path manifest = directory.resolve(MANIFEST);
        if (!Files.isRegularFile(manifest)) {
            return null;
        }
        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(manifest)) {
            properties.load(input);
        } catch (IOException | RuntimeException e) {
            return null;
        }
        if (!VERSION.equals(properties.getProperty("version"))) {
            return null;
        }
        int count;
        try {
            count = Integer.parseInt(properties.getProperty("count", "-1"));
        } catch (NumberFormatException e) {
            return null;
        }
        if (count < 0) {
            return null;
        }
        CompileCobolState state = new CompileCobolState(directory);
        for (int index = 0; index < count; index++) {
            String prefix = "source." + index + ".";
            String path = properties.getProperty(prefix + "path");
            if (path == null) {
                return null;
            }
            state.sources.put(path, new SourceOutput(
                    path,
                    split(properties.getProperty(prefix + "classes")),
                    split(properties.getProperty(prefix + "generated")),
                    splitLines(properties.getProperty(prefix + "copybooks"))));
        }
        return state;
    }

    static String key(Path source) {
        return source.toAbsolutePath().normalize().toString();
    }

    void put(SourceOutput source) {
        sources.put(source.sourcePath(), source);
    }

    SourceOutput get(String sourcePath) {
        return sources.get(sourcePath);
    }

    SourceOutput remove(String sourcePath) {
        return sources.remove(sourcePath);
    }

    Collection<SourceOutput> sources() {
        return sources.values();
    }

    Path listingFragment(String sourcePath) {
        return fragment(sourcePath, "listing");
    }

    Path xrefFragment(String sourcePath) {
        return fragment(sourcePath, "xref");
    }

    void clear() throws IOException {
        deleteRecursively(directory);
        Files.createDirectories(directory);
    }

    void save() throws IOException {
        Files.createDirectories(directory);
        Properties properties = new Properties();
        properties.setProperty("version", VERSION);
        properties.setProperty("count", Integer.toString(sources.size()));
        int index = 0;
        for (SourceOutput source : sources.values()) {
            String prefix = "source." + index++ + ".";
            properties.setProperty(prefix + "path", source.sourcePath());
            properties.setProperty(prefix + "classes",
                    String.join(",", source.classNames()));
            properties.setProperty(prefix + "generated",
                    String.join(",", source.generatedFiles()));
            properties.setProperty(prefix + "copybooks",
                    String.join("\n", source.copybooks()));
        }
        Path manifest = directory.resolve(MANIFEST);
        Path temporary = directory.resolve(MANIFEST + ".tmp");
        try (OutputStream output = Files.newOutputStream(temporary)) {
            properties.store(output, "jcobol compilation state");
        }
        try {
            Files.move(temporary, manifest, StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temporary, manifest, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    static void deleteRecursively(Path path) throws IOException {
        if (!Files.exists(path)) {
            return;
        }
        try (Stream<Path> stream = Files.walk(path)) {
            for (Path entry : stream.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(entry);
            }
        }
    }

    private Path fragment(String sourcePath, String type) {
        return directory.resolve(type).resolve(hash(sourcePath) + ".txt");
    }

    private static List<String> split(String value) {
        if (value == null || value.isEmpty()) {
            return List.of();
        }
        return List.of(value.split(",", -1));
    }

    private static List<String> splitLines(String value) {
        if (value == null || value.isEmpty()) {
            return List.of();
        }
        return List.of(value.split("\n", -1));
    }

    private static String hash(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
