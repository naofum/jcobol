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

import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;

/** Per-source-set COBOL configuration. */
public abstract class JcobolSourceSet {

    private final String name;

    /**
     * Creates the configuration for a source set.
     *
     * @param name the Java source-set name
     */
    public JcobolSourceSet(String name) {
        this.name = name;
    }

    /**
     * Returns the Java source-set name.
     *
     * @return the name
     */
    public String getName() {
        return name;
    }

    /**
     * Returns the COBOL source directories. Defaults to {@code src/<name>/cobol}, or the
     * extension's {@code sourceDirs} for {@code main}.
     *
     * @return the source directories
     */
    public abstract ConfigurableFileCollection getSourceDirs();

    /**
     * Returns the copybook directories. Defaults to {@code src/<name>/copybooks}, or the
     * extension's {@code copybookDirs} for {@code main}.
     *
     * @return the copybook directories
     */
    public abstract ConfigurableFileCollection getCopybookDirs();

    /**
     * Returns the data encoding: {@code UTF-8} or {@code CP932} (also {@code MS932},
     * {@code windows-31j}). Defaults to the extension's {@code encoding}.
     *
     * @return the encoding property
     */
    public abstract Property<String> getEncoding();

    /**
     * Returns whether to use the CP932 legacy data profile. Defaults to the extension's
     * {@code legacy}.
     *
     * @return the legacy property
     */
    public abstract Property<Boolean> getLegacy();

    /**
     * Returns the output directory. Defaults to {@code build/classes/cobol/<name>}, or the
     * extension's {@code outputDirectory} for {@code main}.
     *
     * @return the output directory property
     */
    public abstract DirectoryProperty getOutputDirectory();

    /**
     * Returns the optional compiler listing file.
     *
     * @return the listing file property
     */
    public abstract RegularFileProperty getListingFile();

    /**
     * Returns the optional cross-reference file.
     *
     * @return the cross-reference file property
     */
    public abstract RegularFileProperty getXrefFile();

    /**
     * Returns the PROGRAM-ID run by the source set's run task. Defaults to the extension's
     * {@code programId} for {@code main}.
     *
     * @return the program ID property
     */
    public abstract Property<String> getProgramId();

    /**
     * Returns the command-line arguments passed by the source set's run task. Defaults to the
     * extension's {@code args} for {@code main}.
     *
     * @return the arguments property
     */
    public abstract ListProperty<String> getArgs();

    /**
     * Returns the environment variables set by the source set's run task. Defaults to the
     * extension's {@code environment} for {@code main}.
     *
     * @return the environment property
     */
    public abstract MapProperty<String, String> getEnvironment();
}
