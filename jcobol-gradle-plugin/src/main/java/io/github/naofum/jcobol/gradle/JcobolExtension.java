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

import org.gradle.api.NamedDomainObjectContainer;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;

import javax.inject.Inject;

/** Gradle DSL for the jcobol compiler. */
public abstract class JcobolExtension {

    private final NamedDomainObjectContainer<JcobolSourceSet> sourceSets;

    /**
     * Creates the extension.
     *
     * @param objects the object factory used to create the source-set container
     */
    @Inject
    public JcobolExtension(ObjectFactory objects) {
        this.sourceSets = objects.domainObjectContainer(JcobolSourceSet.class);
    }

    /**
     * Returns the per-source-set configurations, keyed by Java source-set name.
     *
     * @return the source-set container
     */
    public NamedDomainObjectContainer<JcobolSourceSet> getSourceSets() {
        return sourceSets;
    }

    /**
     * Returns the COBOL source directories of the {@code main} source set. Defaults to
     * {@code src/main/cobol}.
     *
     * @return the source directories
     */
    public abstract ConfigurableFileCollection getSourceDirs();

    /**
     * Returns the copybook directories of the {@code main} source set. Defaults to
     * {@code src/main/copybooks}.
     *
     * @return the copybook directories
     */
    public abstract ConfigurableFileCollection getCopybookDirs();

    /**
     * Returns the default data encoding for all source sets: {@code UTF-8} (default) or
     * {@code CP932} (also {@code MS932}, {@code windows-31j}).
     *
     * @return the encoding property
     */
    public abstract Property<String> getEncoding();

    /**
     * Returns whether all source sets use the CP932 legacy data profile by default. Defaults to
     * {@code false}.
     *
     * @return the legacy property
     */
    public abstract Property<Boolean> getLegacy();

    /**
     * Returns the PROGRAM-ID run by {@code cobolRun}.
     *
     * @return the program ID property
     */
    public abstract Property<String> getProgramId();

    /**
     * Returns the command-line arguments passed by {@code cobolRun}.
     *
     * @return the arguments property
     */
    public abstract ListProperty<String> getArgs();

    /**
     * Returns the environment variables set by {@code cobolRun}.
     *
     * @return the environment property
     */
    public abstract MapProperty<String, String> getEnvironment();

    /**
     * Returns the output directory of the {@code main} source set. Defaults to
     * {@code build/classes/cobol}.
     *
     * @return the output directory property
     */
    public abstract DirectoryProperty getOutputDirectory();
}
