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

import com.github.naofum.jcobol.gradle.JcobolExtension

plugins {
    java
    application
    checkstyle
    id("com.github.naofum.jcobol")
}

dependencies {
    implementation("com.github.naofum:jcobol-cics-servlet:0.1.0-SNAPSHOT")
    implementation("com.github.naofum:jcobol-runtime:0.1.0-SNAPSHOT")
    implementation("org.eclipse.jetty:jetty-server:12.1.15")
    implementation("org.eclipse.jetty.ee11:jetty-ee11-servlet:12.1.15")
    implementation("jakarta.servlet:jakarta.servlet-api:6.1.0")
}

application {
    mainClass.set("com.github.naofum.jcobol.examples.cics.DemoServer")
}

distributions {
    main {
        contents {
            from(file("../../LICENSE"))
            from(file("../../THIRD-PARTY-NOTICES.md"))
        }
    }
}

checkstyle {
    toolVersion = "14.5.0"
    configFile = file("../../config/checkstyle/checkstyle.xml")
    configProperties = mapOf("charset" to "UTF-8")
    maxWarnings = 0
}

configure<JcobolExtension> {
    programId.set("CICSDEMO")
}

tasks.named<JavaExec>("run") {
    dependsOn("compileCobol")
    systemProperty(
        "demo.port",
        providers.gradleProperty("demoPort").getOrElse("8080"))
    systemProperty(
        "demo.host",
        providers.gradleProperty("demoHost").getOrElse("127.0.0.1"))
}
