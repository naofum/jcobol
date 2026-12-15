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

import io.github.naofum.jcobol.jcl.JclException;

import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Datasets under one root directory, with flat names: {@code A.B.C} is the file or directory
 * {@code <root>/A.B.C}. A GDG base {@code A.B.G} is the file {@code <root>/A.B.G.gdg}; its
 * generations are {@code A.B.G.GnnnnV00}.
 */
public final class DatasetStore {

    /** Suffix of the file that defines a GDG base. */
    public static final String GDG_SUFFIX = ".gdg";

    private static final Pattern LIMIT = Pattern.compile("(?m)^\\s*LIMIT\\s*=\\s*([0-9]+)\\s*$");
    private static final int MAX_LIMIT = 255;
    private static final int MAX_GENERATION = 9999;

    private final Path root;

    /**
     * Creates a store for a root directory.
     *
     * @param root the dataset root directory; it need not exist yet
     */
    public DatasetStore(Path root) {
        this.root = root.toAbsolutePath().normalize();
    }

    /**
     * The root directory.
     *
     * @return the absolute, normalized root directory
     */
    public Path root() {
        return root;
    }

    /**
     * The file or directory of a dataset.
     *
     * @param name the dataset name
     * @return the path {@code <root>/name}, whether or not it exists
     */
    public Path path(String name) {
        return root.resolve(name);
    }

    /**
     * Whether a dataset exists.
     *
     * @param name the dataset name
     * @return true when the file or directory of the dataset exists
     */
    public boolean exists(String name) {
        return Files.exists(path(name));
    }

    /**
     * Whether a GDG base is defined.
     *
     * @param name the GDG base name
     * @return true when the file {@code <root>/name.gdg} exists
     */
    public boolean isGdgBase(String name) {
        return Files.isRegularFile(root.resolve(name + GDG_SUFFIX));
    }

    /**
     * The generation limit of a GDG base: {@code LIMIT=n} in the base file, default 255.
     *
     * @param base the GDG base name
     * @return the limit, 1-255
     * @throws io.github.naofum.jcobol.jcl.JclException if the limit is out of range
     * @throws UncheckedIOException if the base file cannot be read
     */
    public int limit(String base) {
        try {
            String text = Files.readString(root.resolve(base + GDG_SUFFIX), StandardCharsets.UTF_8);
            Matcher matcher = LIMIT.matcher(text);
            if (!matcher.find()) {
                return MAX_LIMIT;
            }
            int limit = Integer.parseInt(matcher.group(1));
            if (limit < 1 || limit > MAX_LIMIT) {
                throw new JclException("GDG " + base + " has an invalid LIMIT: " + limit);
            }
            return limit;
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read GDG base " + base, e);
        }
    }

    /**
     * Absolute generation numbers of a GDG base present on disk, oldest first.
     *
     * @param base the GDG base name
     * @return the generation numbers, in ascending order
     * @throws UncheckedIOException if the root directory cannot be listed
     */
    public List<Integer> generations(String base) {
        Pattern pattern = Pattern.compile(Pattern.quote(base) + "\\.G([0-9]{4})V00");
        List<Integer> result = new ArrayList<>();
        try (Stream<Path> files = Files.list(root)) {
            files.forEach(file -> {
                Matcher matcher = pattern.matcher(file.getFileName().toString());
                if (matcher.matches()) {
                    result.add(Integer.parseInt(matcher.group(1)));
                }
            });
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot list datasets in " + root, e);
        }
        result.sort(Comparator.naturalOrder());
        return result;
    }

    /**
     * The dataset name of an absolute generation: {@code base.GnnnnV00}.
     *
     * @param base the GDG base name
     * @param generation the absolute generation number, 1-9999
     * @return the generation dataset name
     * @throws io.github.naofum.jcobol.jcl.JclException if the generation is out of range
     */
    public static String generationName(String base, int generation) {
        if (generation < 1 || generation > MAX_GENERATION) {
            throw new JclException("GDG " + base + " generation out of range: " + generation);
        }
        return String.format("%s.G%04dV00", base, generation);
    }

    /**
     * Deletes the oldest generations beyond the limit; returns the names of deleted ones.
     *
     * @param base the GDG base name
     * @return the names of the deleted generations, oldest first
     * @throws IOException if a generation cannot be deleted
     */
    public List<String> rollOff(String base) throws IOException {
        List<Integer> generations = generations(base);
        int limit = limit(base);
        List<String> deleted = new ArrayList<>();
        for (int index = 0; index < generations.size() - limit; index++) {
            String name = generationName(base, generations.get(index));
            delete(name);
            deleted.add(name);
        }
        return deleted;
    }

    /**
     * Deletes a dataset, the index and journal files of a VSAM cluster, and its attributes.
     * A missing dataset is ignored.
     *
     * @param name the dataset name
     * @throws IOException if a file cannot be deleted
     */
    public void delete(String name) throws IOException {
        deleteRecursively(path(name));
        Files.deleteIfExists(root.resolve(name + ".idx"));
        Files.deleteIfExists(root.resolve(name + ".journal"));
        int alternate = 1;
        while (Files.deleteIfExists(root.resolve(name + ".alt" + alternate + ".idx"))) {
            alternate++;
        }
        Files.deleteIfExists(attributesPath(name));
    }

    /**
     * Defines a GDG base: the file {@code NAME.gdg} with {@code LIMIT=n}.
     *
     * @param name the GDG base name
     * @param limit the generation limit, 1-255
     * @param scratch true for {@code SCRATCH}, false for {@code NOSCRATCH}
     * @throws IOException if the base file cannot be written
     * @throws io.github.naofum.jcobol.jcl.JclException if the limit is out of range
     */
    public void defineGdg(String name, int limit, boolean scratch) throws IOException {
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new JclException("GDG " + name + " has an invalid LIMIT: " + limit);
        }
        Files.createDirectories(root);
        Files.write(root.resolve(name + GDG_SUFFIX),
                List.of("LIMIT=" + limit, scratch ? "SCRATCH" : "NOSCRATCH"), StandardCharsets.UTF_8);
    }

    /**
     * Deletes the file of a GDG base, but not its generations. A missing base is ignored.
     *
     * @param name the GDG base name
     * @throws IOException if the base file cannot be deleted
     */
    public void deleteGdgBase(String name) throws IOException {
        Files.deleteIfExists(root.resolve(name + GDG_SUFFIX));
    }

    /**
     * True for a VSAM cluster defined by IDCAMS.
     *
     * @param name the dataset name
     * @return whether the attributes of the dataset have an organization
     */
    public boolean isCluster(String name) {
        return attributes(name).map(attributes -> attributes.organization() != null).orElse(false);
    }

    /**
     * Dataset and GDG base names matching a name with {@code *} for one qualifier.
     *
     * @param pattern the dataset name, where a qualifier {@code *} matches any one qualifier
     * @return the matching names, sorted; empty when the root directory does not exist
     * @throws IOException if the root directory cannot be listed
     */
    public List<String> matching(String pattern) throws IOException {
        StringBuilder regex = new StringBuilder();
        for (String part : pattern.split("\\.", -1)) {
            if (regex.length() > 0) {
                regex.append("\\.");
            }
            regex.append(part.equals("*") ? "[^.]+" : Pattern.quote(part));
        }
        Pattern compiled = Pattern.compile(regex.toString());
        List<String> result = new ArrayList<>();
        if (!Files.isDirectory(root)) {
            return result;
        }
        try (Stream<Path> files = Files.list(root)) {
            for (Path file : (Iterable<Path>) files::iterator) {
                String name = file.getFileName().toString();
                if (name.endsWith(GDG_SUFFIX)) {
                    name = name.substring(0, name.length() - GDG_SUFFIX.length());
                } else if (!name.equals(name.toUpperCase(java.util.Locale.ROOT))) {
                    continue;
                }
                if (compiled.matcher(name).matches() && !result.contains(name)) {
                    result.add(name);
                }
            }
        }
        result.sort(Comparator.naturalOrder());
        return result;
    }

    /**
     * The record attributes of a dataset, kept in {@code <root>/.attributes/NAME} as MVS keeps
     * them in the dataset label.
     *
     * @param name the dataset name
     * @return the attributes, or empty when none are recorded or they cannot be read
     */
    public Optional<Attributes> attributes(String name) {
        Path path = attributesPath(name);
        if (!Files.isRegularFile(path)) {
            return Optional.empty();
        }
        try {
            Properties properties = new Properties();
            try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
                properties.load(reader);
            }
            String format = properties.getProperty("RECFM");
            int length = Integer.parseInt(properties.getProperty("LRECL", "0"));
            return Optional.of(new Attributes(format, length, properties.getProperty("ORG"),
                    Integer.parseInt(properties.getProperty("KEYOFF", "0")),
                    Integer.parseInt(properties.getProperty("KEYLEN", "0"))));
        } catch (IOException | NumberFormatException e) {
            return Optional.empty();
        }
    }

    /**
     * Records the attributes of a dataset in {@code <root>/.attributes/NAME}.
     *
     * @param name the dataset name
     * @param attributes the attributes
     * @throws IOException if the attributes file cannot be written
     */
    public void setAttributes(String name, Attributes attributes) throws IOException {
        Path path = attributesPath(name);
        Files.createDirectories(path.getParent());
        List<String> lines = new ArrayList<>();
        if (attributes.recordFormat() != null) {
            lines.add("RECFM=" + attributes.recordFormat());
        }
        if (attributes.recordLength() > 0) {
            lines.add("LRECL=" + attributes.recordLength());
        }
        if (attributes.organization() != null) {
            lines.add("ORG=" + attributes.organization());
            lines.add("KEYOFF=" + attributes.keyOffset());
            lines.add("KEYLEN=" + attributes.keyLength());
        }
        Files.write(path, lines, StandardCharsets.UTF_8);
    }

    private Path attributesPath(String name) {
        return root.resolve(".attributes").resolve(name);
    }

    /**
     * Attributes of a dataset: {@code RECFM} (or {@code null}) and {@code LRECL} (or 0); for a
     * VSAM cluster, its organization ({@code KSDS} or {@code ESDS}) and key position.
     *
     * @param recordFormat {@code RECFM}, or {@code null}
     * @param recordLength {@code LRECL}, or 0
     * @param organization {@code KSDS} or {@code ESDS} for a VSAM cluster, otherwise {@code null}
     * @param keyOffset the 0-based offset of the key of a KSDS, otherwise 0
     * @param keyLength the length of the key of a KSDS, otherwise 0
     */
    public record Attributes(
            String recordFormat, int recordLength, String organization, int keyOffset, int keyLength) {

        /**
         * Attributes of a dataset that is not a VSAM cluster.
         *
         * @param recordFormat {@code RECFM}, or {@code null}
         * @param recordLength {@code LRECL}, or 0
         */
        public Attributes(String recordFormat, int recordLength) {
            this(recordFormat, recordLength, null, 0, 0);
        }

        /**
         * Whether no attribute is set.
         *
         * @return true without a record format, a record length, and an organization
         */
        public boolean isEmpty() {
            return recordFormat == null && recordLength <= 0 && organization == null;
        }

        /**
         * Whether the dataset is a key-sequenced cluster.
         *
         * @return true for {@code KSDS}
         */
        public boolean keySequenced() {
            return "KSDS".equals(organization);
        }
    }

    /**
     * Deletes a file or a directory tree; a missing path is ignored.
     *
     * @param path the file or directory
     * @throws IOException if a file cannot be deleted
     */
    public static void deleteRecursively(Path path) throws IOException {
        if (!Files.exists(path)) {
            return;
        }
        if (Files.isDirectory(path)) {
            try (Stream<Path> tree = Files.walk(path)) {
                List<Path> paths = tree.sorted(Comparator.reverseOrder()).toList();
                for (Path item : paths) {
                    Files.deleteIfExists(item);
                }
            }
        } else {
            Files.deleteIfExists(path);
        }
    }
}
