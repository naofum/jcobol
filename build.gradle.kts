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
    java
    checkstyle
    id("com.vanniktech.maven.publish") version "0.37.0" apply false
    id("com.gradle.plugin-publish") version "2.2.1" apply false
}

allprojects {
    group = "io.github.naofum"
    // The version is the "version" property in gradle.properties.

    repositories {
        mavenCentral()
    }
}

subprojects {
    apply(plugin = "java-library")
    apply(plugin = "checkstyle")

    extensions.configure<org.gradle.api.plugins.JavaPluginExtension> {
        toolchain {
            languageVersion.set(org.gradle.jvm.toolchain.JavaLanguageVersion.of(21))
        }
    }

    extensions.configure<org.gradle.api.plugins.quality.CheckstyleExtension> {
        toolVersion = "14.5.0"
        configFile = rootProject.file("config/checkstyle/checkstyle.xml")
        configProperties = mapOf("charset" to "UTF-8")
        maxWarnings = 0
    }

    tasks.withType<org.gradle.api.tasks.compile.JavaCompile>().configureEach {
        options.encoding = "UTF-8"
        options.release.set(17)
    }

    tasks.withType<org.gradle.jvm.tasks.Jar>().configureEach {
        from(rootProject.file("LICENSE")) {
            into("META-INF")
        }
        from(rootProject.file("THIRD-PARTY-NOTICES.md")) {
            into("META-INF")
        }
    }

    tasks.withType<Javadoc>().configureEach {
        val javadocOptions = options as StandardJavadocDocletOptions
        javadocOptions.encoding = "UTF-8"
        javadocOptions.addStringOption("Xmaxwarns", "10000")
        javadocOptions.jFlags("-Duser.language=en", "-Duser.country=US")
        // Classes annotated @Internal are public only for generated programs; they are not API.
        exclude { element ->
            !element.isDirectory && element.name.endsWith(".java") &&
                element.file.readText().contains("\n@Internal\n")
        }
    }

    tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
        useJUnitPlatform()
    }
}

/** Modules published to Maven Central, with their POM name and description. */
val publishedModules = mapOf(
    "jcobol-encoding" to ("JCOBOL Encoding" to "UTF-8 and CP932 data encodings and national characters for JCOBOL"),
    "jcobol-runtime" to ("JCOBOL Runtime" to "Runtime for COBOL programs compiled by JCOBOL: data, files, SQL, CICS"),
    "jcobol-compiler" to ("JCOBOL Compiler" to "COBOL-85 subset compiler that generates Java and JVM classes"),
    "jcobol-cics-servlet" to ("JCOBOL CICS Servlet" to "Jakarta Servlet adapter for JCOBOL EXEC CICS programs"),
    "jcobol-jcl" to ("JCOBOL JCL" to "Local MVS-compatible JCL job runner with IDCAMS and DFSORT subsets"),
    "jcobol-gradle-plugin" to ("JCOBOL Gradle Plugin" to "Gradle plugin that compiles COBOL sources with JCOBOL"),
)

configure(subprojects.filter { it.name in publishedModules }) {
    apply(plugin = "com.vanniktech.maven.publish")
    val (title, text) = publishedModules.getValue(name)
    description = text

    // The published API must stay fully documented: any javadoc warning fails the build.
    tasks.withType<Javadoc>().configureEach {
        (options as StandardJavadocDocletOptions).addBooleanOption("Werror", true)
    }

    tasks.named<Jar>("jar") {
        manifest {
            attributes(
                "Automatic-Module-Name" to "io.github.naofum.jcobol." +
                    project.name.removePrefix("jcobol-").replace("-plugin", "").replace('-', '.'),
                "Implementation-Title" to title,
                "Implementation-Version" to project.version.toString(),
            )
        }
    }

    extensions.configure<com.vanniktech.maven.publish.MavenPublishBaseExtension> {
        publishToMavenCentral()
        // Central requires signatures; local builds without a key publish unsigned to mavenLocal.
        if (providers.gradleProperty("signingInMemoryKey").isPresent ||
            providers.gradleProperty("signing.keyId").isPresent
        ) {
            signAllPublications()
        }
        coordinates(project.group.toString(), project.name, project.version.toString())
        pom {
            name.set(title)
            description.set(text)
            inceptionYear.set("2026")
            url.set("https://github.com/naofum/jcobol")
            licenses {
                license {
                    name.set("The Apache License, Version 2.0")
                    url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
                    distribution.set("repo")
                }
            }
            developers {
                developer {
                    id.set("naofum")
                    name.set("Naofumi Fukue")
                    url.set("https://github.com/naofum/")
                }
            }
            scm {
                url.set("https://github.com/naofum/jcobol")
                connection.set("scm:git:git://github.com/naofum/jcobol.git")
                developerConnection.set("scm:git:ssh://git@github.com/naofum/jcobol.git")
            }
            issueManagement {
                system.set("GitHub")
                url.set("https://github.com/naofum/jcobol/issues")
            }
        }
    }
}
