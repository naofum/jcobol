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
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;

/**
 * The settings of an output class for a {@link SysoutWriter}: the keys of the class in the
 * SYSOUT routing file, after the defaults given for all classes.
 *
 * @param values the settings by key, such as {@code font} or {@code fcb.STD1}; keys are as
 *     written in the file, without the class prefix
 * @param directory the directory of the routing file, which relative paths are resolved
 *     against
 */
public record SysoutSettings(Map<String, String> values, Path directory) {

    /** Validates the components and copies {@code values}. */
    public SysoutSettings {
        values = java.util.Collections.unmodifiableMap(new TreeMap<>(values));
        Objects.requireNonNull(directory, "directory");
    }

    /**
     * A setting.
     *
     * @param key the key
     * @return its value, trimmed, or empty when it is not set or blank
     */
    public Optional<String> value(String key) {
        return Optional.ofNullable(values.get(key)).map(String::strip).filter(value -> !value.isEmpty());
    }

    /**
     * A setting that names a file.
     *
     * @param key the key
     * @return the file, resolved against the directory of the routing file, or empty when it is
     *     not set
     */
    public Optional<Path> path(String key) {
        return value(key).map(directory::resolve);
    }
}
