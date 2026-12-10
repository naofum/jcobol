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
    application
}

application {
    mainClass.set("com.github.naofum.jcobol.cli.Main")
    applicationName = "jcobol"
}

distributions {
    main {
        contents {
            from(rootProject.file("LICENSE"))
            from(rootProject.file("THIRD-PARTY-NOTICES.md"))
        }
    }
}

dependencies {
    implementation(project(":jcobol-compiler"))
    implementation(project(":jcobol-runtime"))
    implementation(project(":jcobol-jcl"))
    implementation(libs.picocli)
    runtimeOnly(libs.h2)

    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(libs.assertj.core)
}

tasks.named<JavaExec>("run") {
    workingDir = rootProject.projectDir
}
