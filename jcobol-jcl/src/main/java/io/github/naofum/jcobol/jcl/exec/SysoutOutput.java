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

import java.io.IOException;
import java.io.StringReader;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.ServiceLoader;
import java.util.regex.Pattern;

/**
 * Routes SYSOUT datasets to {@link SysoutWriter}s by output class after a job ends.
 *
 * <p>The routing file is a properties file:
 *
 * <pre>
 * # Jars or directories with writers, separated by commas, relative to this file
 * classpath = tools/lineprinter-pdf-jcobol-all.jar
 * # Output class A is printed as PDF
 * A.writer  = pdf
 * A.font    = fonts/ipag.ttf
 * # Settings for every class, unless the class sets them
 * *.form    = greenbar
 * </pre>
 *
 * <p>{@code CLASS.writer} selects the writer of a class ({@code A}-{@code Z}, {@code 0}-{@code 9})
 * by its {@link SysoutWriter#name() name}; the other {@code CLASS.key} and {@code *.key} entries
 * are its {@link SysoutSettings}. Classes without a writer stay in the spool only.
 */
public final class SysoutOutput {

    private static final Pattern CLASS = Pattern.compile("[A-Z0-9]");
    private static final String ALL = "*";
    private static final String WRITER = "writer";

    private final Map<String, Route> routes;

    /** A writer and its settings for one output class. */
    record Route(SysoutWriter writer, SysoutSettings settings) {
    }

    private SysoutOutput(Map<String, Route> routes) {
        this.routes = routes;
    }

    /**
     * No writers: SYSOUT stays in the spool files.
     *
     * @return the routing
     */
    public static SysoutOutput none() {
        return new SysoutOutput(Map.of());
    }

    /**
     * Reads a routing file and loads the writers on its {@code classpath} and on the class path
     * of JCOBOL. The class loader of the writers stays open while the process runs.
     *
     * @param file the properties file
     * @return the routing
     * @throws IOException if the file cannot be read
     * @throws IllegalArgumentException if the file is invalid or names an unknown writer
     */
    public static SysoutOutput load(Path file) throws IOException {
        Properties properties = new Properties();
        String text = Files.readString(file, StandardCharsets.UTF_8);
        // Windows editors may start UTF-8 files with a byte order mark.
        properties.load(new StringReader(text.startsWith("\uFEFF") ? text.substring(1) : text));
        Path directory = file.toAbsolutePath().getParent();
        List<URL> urls = new ArrayList<>();
        String classpath = properties.getProperty("classpath", "").strip();
        if (!classpath.isEmpty()) {
            for (String entry : classpath.split("\\s*,\\s*")) {
                Path path = directory.resolve(entry);
                if (!Files.exists(path)) {
                    throw new IllegalArgumentException("SYSOUT writer class path not found: " + path);
                }
                try {
                    urls.add(path.toUri().toURL());
                } catch (MalformedURLException e) {
                    throw new IllegalArgumentException("Invalid class path entry: " + entry, e);
                }
            }
        }
        ClassLoader parent = SysoutWriter.class.getClassLoader();
        ClassLoader loader = urls.isEmpty() ? parent : new URLClassLoader(urls.toArray(URL[]::new), parent);
        List<SysoutWriter> writers = new ArrayList<>();
        ServiceLoader.load(SysoutWriter.class, loader).forEach(writers::add);
        return of(properties, directory, writers);
    }

    /**
     * A routing from properties and given writers, for tests and embedding. The
     * {@code classpath} key is ignored.
     *
     * @param properties the routing entries
     * @param directory the directory that relative paths in settings are resolved against
     * @param writers the available writers
     * @return the routing
     * @throws IllegalArgumentException if an entry is invalid or names an unknown writer
     */
    public static SysoutOutput of(Properties properties, Path directory, List<SysoutWriter> writers) {
        Map<String, SysoutWriter> byName = new HashMap<>();
        for (SysoutWriter writer : writers) {
            byName.putIfAbsent(writer.name().toLowerCase(Locale.ROOT), writer);
        }
        Map<String, String> defaults = new HashMap<>();
        Map<String, Map<String, String>> classes = new LinkedHashMap<>();
        for (String key : properties.stringPropertyNames()) {
            if (key.equals("classpath")) {
                continue;
            }
            int dot = key.indexOf('.');
            String prefix = dot > 0 ? key.substring(0, dot) : "";
            if (dot < 0 || dot == key.length() - 1
                    || !prefix.equals(ALL) && !CLASS.matcher(prefix).matches()) {
                throw new IllegalArgumentException("Invalid SYSOUT routing key: " + key
                        + " (expected CLASS.key with a class A-Z or 0-9, or *.key)");
            }
            String name = key.substring(dot + 1);
            String value = properties.getProperty(key);
            if (prefix.equals(ALL)) {
                defaults.put(name, value);
            } else {
                classes.computeIfAbsent(prefix, k -> new HashMap<>()).put(name, value);
            }
        }
        Map<String, Route> routes = new HashMap<>();
        for (Map.Entry<String, Map<String, String>> entry : classes.entrySet()) {
            Map<String, String> values = new HashMap<>(defaults);
            values.putAll(entry.getValue());
            String writerName = values.remove(WRITER);
            if (writerName == null || writerName.isBlank()) {
                continue;
            }
            SysoutWriter writer = byName.get(writerName.strip().toLowerCase(Locale.ROOT));
            if (writer == null) {
                throw new IllegalArgumentException("Unknown SYSOUT writer " + writerName.strip() + " for class "
                        + entry.getKey() + "; known writers: " + new java.util.TreeSet<>(byName.keySet()));
            }
            routes.put(entry.getKey(), new Route(writer, new SysoutSettings(values, directory)));
        }
        return new SysoutOutput(Map.copyOf(routes));
    }

    /**
     * Whether any class has a writer.
     *
     * @return false when SYSOUT stays in the spool files
     */
    public boolean isEmpty() {
        return routes.isEmpty();
    }

    /** The writer of an output class. */
    Optional<Route> route(String sysoutClass) {
        return Optional.ofNullable(routes.get(sysoutClass));
    }
}
