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
package com.github.naofum.jcobol.gradle;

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

    @Inject
    public JcobolExtension(ObjectFactory objects) {
        this.sourceSets = objects.domainObjectContainer(JcobolSourceSet.class);
    }

    public NamedDomainObjectContainer<JcobolSourceSet> getSourceSets() {
        return sourceSets;
    }

    public abstract ConfigurableFileCollection getSourceDirs();

    public abstract ConfigurableFileCollection getCopybookDirs();

    public abstract Property<String> getEncoding();

    public abstract Property<Boolean> getLegacy();

    public abstract Property<String> getProgramId();

    public abstract ListProperty<String> getArgs();

    public abstract MapProperty<String, String> getEnvironment();

    public abstract DirectoryProperty getOutputDirectory();
}
