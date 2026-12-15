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

dependencies {
    api(project(":jcobol-runtime"))
    api(project(":jcobol-encoding"))
    implementation(libs.asm)

    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(libs.assertj.core)
    testImplementation(libs.h2)
}

tasks.processResources {
    val version = project.version.toString()
    inputs.property("version", version)
    filesMatching("**/jcobol-version.properties") {
        expand("version" to version)
    }
}

tasks.javadoc {
    // The API is the root package and migrate; the other packages are compiler internals.
    listOf("ast", "cics", "codegen", "debug", "javac", "lexer", "parser", "semantics", "source", "sql").forEach {
        exclude("io/github/naofum/jcobol/compiler/$it/**")
    }
}
