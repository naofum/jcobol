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

plugins {
    `java-gradle-plugin`
    id("com.gradle.plugin-publish")
}

dependencies {
    implementation(project(":jcobol-compiler"))
    implementation(project(":jcobol-runtime"))

    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(libs.assertj.core)
    testImplementation(gradleTestKit())
}

gradlePlugin {
    website.set("https://github.com/naofum/jcobol")
    vcsUrl.set("https://github.com/naofum/jcobol.git")
    plugins {
        create("jcobol") {
            id = "io.github.naofum.jcobol"
            implementationClass = "io.github.naofum.jcobol.gradle.JcobolPlugin"
            displayName = "JCOBOL"
            description = "Compiles COBOL sources to JVM classes with JCOBOL"
            tags.set(listOf("cobol", "compiler", "mainframe", "migration"))
        }
    }
}
