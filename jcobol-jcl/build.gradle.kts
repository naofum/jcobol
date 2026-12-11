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
    implementation(project(":jcobol-runtime"))
    testImplementation(project(":jcobol-compiler"))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(libs.assertj.core)
}

tasks.register<JavaExec>("recordMvs") {
    group = "verification"
    description = "Records MVS 3.8j transcripts of tools/mvs/cases. Needs a running TK5: -Ptk5Dir=DIR"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.github.naofum.jcobol.jcl.mvs.MvsRecorder")
    args(
        providers.gradleProperty("tk5Dir").orElse("").get(),
        rootProject.file("tools/mvs/cases").path)
}
