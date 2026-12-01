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

import org.gradle.testkit.runner.GradleRunner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.github.naofum.jcobol.encoding.EncodingContext;
import com.github.naofum.jcobol.runtime.CobolRuntime;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
class JcobolPluginTest {

    @TempDir
    Path projectDir;

    @Test
    void compilesCobolAndWritesReports() throws Exception {
        Files.writeString(projectDir.resolve("settings.gradle.kts"),
                "rootProject.name = \"demo\"\n", StandardCharsets.UTF_8);
        Files.writeString(projectDir.resolve("build.gradle.kts"), """
                import com.github.naofum.jcobol.gradle.CompileCobolTask

                plugins {
                    id("com.github.naofum.jcobol")
                }

                tasks.named<CompileCobolTask>("compileCobol") {
                    listingFile.set(layout.buildDirectory.file("reports/HELLO.lst"))
                    xrefFile.set(layout.buildDirectory.file("reports/HELLO.xref"))
                }
                """, StandardCharsets.UTF_8);
        Path sourceDirectory = projectDir.resolve("src/main/cobol");
        Files.createDirectories(sourceDirectory);
        Files.writeString(sourceDirectory.resolve("HELLO.cob"), """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. HELLO.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-COUNT PIC 9(3) VALUE 0.
                PROCEDURE DIVISION.
                MAIN.
                    MOVE 1 TO WS-COUNT.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        GradleRunner.create()
                .withProjectDir(projectDir.toFile())
                .withPluginClasspath()
                .withArguments("compileCobol", "--console=plain")
                .build();

        assertThat(projectDir.resolve(
                "build/classes/cobol/classes/com/github/naofum/jcobol/generated/HELLO.class"))
                .exists();
        assertThat(projectDir.resolve("build/reports/HELLO.lst"))
                .exists()
                .content(StandardCharsets.UTF_8)
                .contains("PROGRAM-ID: HELLO");
        assertThat(projectDir.resolve("build/reports/HELLO.xref"))
                .exists()
                .content(StandardCharsets.UTF_8)
                .contains("WS-COUNT");
    }

    @Test
    void runsGeneratedProgram() throws Exception {
        Files.writeString(projectDir.resolve("settings.gradle.kts"),
                "rootProject.name = \"demo\"\n", StandardCharsets.UTF_8);
        Files.writeString(projectDir.resolve("build.gradle.kts"), """
                plugins {
                    java
                    id("com.github.naofum.jcobol")
                }

                dependencies {
                    implementation(files("%s"))
                    implementation(files("%s"))
                }

                jcobol {
                    programId.set("HELLORUN")
                    args.add("ARGVALUE")
                    environment.put("JCOBOL_TEST_ENV", "ENVVALUE")
                }
                """.formatted(
                        codeSource(CobolRuntime.class),
                        codeSource(EncodingContext.class)),
                StandardCharsets.UTF_8);
        Path sourceDirectory = projectDir.resolve("src/main/cobol");
        Files.createDirectories(sourceDirectory);
        Files.writeString(sourceDirectory.resolve("HELLORUN.cob"), """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. HELLORUN.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-CMD PIC X(20) VALUE SPACES.
                01 WS-ENV PIC X(20) VALUE SPACES.
                PROCEDURE DIVISION.
                MAIN.
                    ACCEPT WS-CMD FROM COMMAND-LINE.
                    ACCEPT WS-ENV FROM ENVIRONMENT "JCOBOL_TEST_ENV".
                    DISPLAY "CMD=" WS-CMD.
                    DISPLAY "ENV=" WS-ENV.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        var result = GradleRunner.create()
                .withProjectDir(projectDir.toFile())
                .withPluginClasspath()
                .withArguments("cobolRun")
                .build();

        assertThat(result.getOutput())
                .contains("CMD=ARGVALUE")
                .contains("ENV=ENVVALUE");
    }

    @Test
    void compilesAdditionalSourceSets() throws Exception {
        Files.writeString(projectDir.resolve("settings.gradle.kts"),
                "rootProject.name = \"demo\"\n", StandardCharsets.UTF_8);
        Files.writeString(projectDir.resolve("build.gradle.kts"), """
                plugins {
                    java
                    id("com.github.naofum.jcobol")
                }
                """, StandardCharsets.UTF_8);
        Path sourceDirectory = projectDir.resolve("src/test/cobol");
        Files.createDirectories(sourceDirectory);
        Files.writeString(sourceDirectory.resolve("TESTPROG.cob"), """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. TESTPROG.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-COUNT PIC 9(3) VALUE 0.
                PROCEDURE DIVISION.
                MAIN.
                    MOVE 1 TO WS-COUNT.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        GradleRunner.create()
                .withProjectDir(projectDir.toFile())
                .withPluginClasspath()
                .withArguments("compileTestCobol")
                .build();

        assertThat(projectDir.resolve(
                "build/classes/cobol/test/classes/com/github/naofum/jcobol/generated/TESTPROG.class"))
                .exists();
    }

    @Test
    void configuresPerSourceSetOptions() throws Exception {
        Files.writeString(projectDir.resolve("settings.gradle.kts"),
                "rootProject.name = \"demo\"\n", StandardCharsets.UTF_8);
        Files.writeString(projectDir.resolve("build.gradle.kts"), """
                import com.github.naofum.jcobol.gradle.CompileCobolTask
                import com.github.naofum.jcobol.gradle.JcobolExtension

                plugins {
                    java
                    id("com.github.naofum.jcobol")
                }

                configure<JcobolExtension> {
                    sourceSets.getByName("main").apply {
                        listingFile.set(
                            layout.buildDirectory.file("reports/main.lst"))
                        xrefFile.set(
                            layout.buildDirectory.file("reports/main.xref"))
                    }
                    sourceSets.getByName("test").apply {
                        sourceDirs.setFrom("cobol/test")
                        copybookDirs.setFrom("copybooks/test")
                        outputDirectory.set(
                            layout.buildDirectory.dir("cobol-out/test"))
                        encoding.set("CP932")
                        legacy.set(true)
                        listingFile.set(
                            layout.buildDirectory.file("reports/test.lst"))
                        xrefFile.set(
                            layout.buildDirectory.file("reports/test.xref"))
                    }
                }

                tasks.register("verifyJcobolSourceSets") {
                    val mainCompile = tasks.named<CompileCobolTask>("compileCobol")
                    val testCompile = tasks.named<CompileCobolTask>("compileTestCobol")
                    dependsOn(mainCompile, testCompile)
                    doLast {
                        check(mainCompile.get().encoding.get() == "UTF-8")
                        check(!mainCompile.get().legacy.get())
                        check(testCompile.get().encoding.get() == "CP932")
                        check(testCompile.get().legacy.get())
                    }
                }
                """, StandardCharsets.UTF_8);
        Path mainSource = projectDir.resolve("src/main/cobol");
        Files.createDirectories(mainSource);
        Files.createDirectories(projectDir.resolve("src/main/copybooks"));
        Files.writeString(projectDir.resolve("src/main/copybooks/MAINCOPY.cpy"), """
                01 WS-MAIN-COUNT PIC 9(3) VALUE 0.
                """, StandardCharsets.UTF_8);
        Files.writeString(mainSource.resolve("MAINPROG.cob"), """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. MAINPROG.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                COPY MAINCOPY.
                PROCEDURE DIVISION.
                MAIN.
                    MOVE 1 TO WS-MAIN-COUNT.
                    STOP RUN.
                """, StandardCharsets.UTF_8);
        Path testSource = projectDir.resolve("cobol/test");
        Files.createDirectories(testSource);
        Files.createDirectories(projectDir.resolve("copybooks/test"));
        Files.writeString(projectDir.resolve("copybooks/test/TESTCOPY.cpy"), """
                01 WS-TEST-COUNT PIC 9(3) VALUE 0.
                """, StandardCharsets.UTF_8);
        Files.writeString(testSource.resolve("TESTPROG.cob"), """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. TESTPROG.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                COPY TESTCOPY.
                PROCEDURE DIVISION.
                MAIN.
                    MOVE 2 TO WS-TEST-COUNT.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        GradleRunner.create()
                .withProjectDir(projectDir.toFile())
                .withPluginClasspath()
                .withArguments("verifyJcobolSourceSets")
                .build();

        assertThat(projectDir.resolve(
                "build/classes/cobol/classes/com/github/naofum/jcobol/generated/MAINPROG.class"))
                .exists();
        assertThat(projectDir.resolve(
                "build/cobol-out/test/classes/com/github/naofum/jcobol/generated/TESTPROG.class"))
                .exists();
        assertThat(projectDir.resolve("build/reports/main.lst"))
                .exists()
                .content(StandardCharsets.UTF_8)
                .contains("PROGRAM-ID: MAINPROG");
        assertThat(projectDir.resolve("build/reports/main.xref"))
                .exists()
                .content(StandardCharsets.UTF_8)
                .contains("WS-MAIN-COUNT");
        assertThat(projectDir.resolve("build/reports/test.lst"))
                .exists()
                .content(StandardCharsets.UTF_8)
                .contains("PROGRAM-ID: TESTPROG");
        assertThat(projectDir.resolve("build/reports/test.xref"))
                .exists()
                .content(StandardCharsets.UTF_8)
                .contains("WS-TEST-COUNT");
    }

    @Test
    void configuresSourceSetDeclaredBeforeJavaSourceSet() throws Exception {
        Files.writeString(projectDir.resolve("settings.gradle.kts"),
                "rootProject.name = \"demo\"\n", StandardCharsets.UTF_8);
        Files.writeString(projectDir.resolve("build.gradle.kts"), """
                import com.github.naofum.jcobol.gradle.JcobolExtension

                plugins {
                    java
                    id("com.github.naofum.jcobol")
                }

                configure<JcobolExtension> {
                    sourceSets.maybeCreate("integrationTest").apply {
                        sourceDirs.from("cobol/integration")
                        listingFile.set(
                            layout.buildDirectory.file("reports/integration.lst"))
                    }
                }

                sourceSets {
                    create("integrationTest")
                }
                """, StandardCharsets.UTF_8);
        Path sourceDirectory = projectDir.resolve("cobol/integration");
        Files.createDirectories(sourceDirectory);
        Files.writeString(sourceDirectory.resolve("INTEGPROG.cob"), """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. INTEGPROG.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-COUNT PIC 9(3) VALUE 0.
                PROCEDURE DIVISION.
                MAIN.
                    MOVE 3 TO WS-COUNT.
                    STOP RUN.
                """, StandardCharsets.UTF_8);
        Path conventionDirectory = projectDir.resolve("src/integrationTest/cobol");
        Files.createDirectories(conventionDirectory);
        Files.writeString(conventionDirectory.resolve("DEFAULTPROG.cob"), """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. DEFAULTPROG.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-COUNT PIC 9(3) VALUE 0.
                PROCEDURE DIVISION.
                MAIN.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        GradleRunner.create()
                .withProjectDir(projectDir.toFile())
                .withPluginClasspath()
                .withArguments("compileIntegrationTestCobol")
                .build();

        assertThat(projectDir.resolve(
                "build/classes/cobol/integrationTest/classes/com/github/naofum/jcobol/generated/INTEGPROG.class"))
                .exists();
        assertThat(projectDir.resolve(
                "build/classes/cobol/integrationTest/classes/com/github/naofum/jcobol/generated/DEFAULTPROG.class"))
                .doesNotExist();
        assertThat(projectDir.resolve("build/reports/integration.lst"))
                .exists()
                .content(StandardCharsets.UTF_8)
                .contains("PROGRAM-ID: INTEGPROG");
        assertThat(projectDir.resolve("build/reports/integration.lst"))
                .content(StandardCharsets.UTF_8)
                .doesNotContain("PROGRAM-ID: DEFAULTPROG");
    }

    @Test
    void configuresPerSourceSetOptionsFromGroovyBuild() throws Exception {
        Files.writeString(projectDir.resolve("settings.gradle"),
                "rootProject.name = 'demo'\n", StandardCharsets.UTF_8);
        Files.writeString(projectDir.resolve("build.gradle"), """
                plugins {
                    id 'java'
                    id 'com.github.naofum.jcobol'
                }

                jcobol {
                    sourceSets {
                        test {
                            sourceDirs.setFrom('cobol/groovy-test')
                            copybookDirs.setFrom('copybooks/groovy-test')
                            outputDirectory.set(
                                layout.buildDirectory.dir('groovy-out/test'))
                            listingFile.set(
                                layout.buildDirectory.file('reports/groovy-test.lst'))
                        }
                    }
                }
                """, StandardCharsets.UTF_8);
        Path sourceDirectory = projectDir.resolve("cobol/groovy-test");
        Files.createDirectories(sourceDirectory);
        Files.createDirectories(projectDir.resolve("copybooks/groovy-test"));
        Files.writeString(projectDir.resolve(
                "copybooks/groovy-test/GROOVYCOPY.cpy"), """
                01 WS-GROOVY-COUNT PIC 9(3) VALUE 0.
                """, StandardCharsets.UTF_8);
        Files.writeString(sourceDirectory.resolve("GROOVYPROG.cob"), """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. GROOVYPROG.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                COPY GROOVYCOPY.
                PROCEDURE DIVISION.
                MAIN.
                    MOVE 4 TO WS-GROOVY-COUNT.
                    STOP RUN.
                """, StandardCharsets.UTF_8);

        GradleRunner.create()
                .withProjectDir(projectDir.toFile())
                .withPluginClasspath()
                .withArguments("compileTestCobol")
                .build();

        assertThat(projectDir.resolve(
                "build/groovy-out/test/classes/com/github/naofum/jcobol/generated/GROOVYPROG.class"))
                .exists();
        assertThat(projectDir.resolve("build/reports/groovy-test.lst"))
                .exists()
                .content(StandardCharsets.UTF_8)
                .contains("PROGRAM-ID: GROOVYPROG")
                .contains("WS-GROOVY-COUNT");
    }

    @Test
    void recompilesOnlyChangedSourceAndKeepsReports() throws Exception {
        writeIncrementalBuild();
        Path first = projectDir.resolve("src/main/cobol/FIRST.cob");
        Path second = projectDir.resolve("src/main/cobol/SECOND.cob");
        writeProgram(first, "FIRSTPROG", "1");
        writeProgram(second, "SECONDPROG", "2");

        GradleRunner.create()
                .withProjectDir(projectDir.toFile())
                .withPluginClasspath()
                .withArguments("compileCobol", "--info", "--console=plain")
                .build();
        var upToDate = GradleRunner.create()
                .withProjectDir(projectDir.toFile())
                .withPluginClasspath()
                .withArguments("compileCobol", "--info", "--console=plain")
                .build();
        assertThat(upToDate.getOutput()).contains("> Task :compileCobol UP-TO-DATE");

        writeProgram(second, "SECONDPROG", "3");
        var result = GradleRunner.create()
                .withProjectDir(projectDir.toFile())
                .withPluginClasspath()
                .withArguments("compileCobol", "--info", "--console=plain")
                .build();

        assertThat(compileLines(result.getOutput())).hasSize(1);
        assertThat(compileLines(result.getOutput()).get(0)).contains("SECOND.cob");
        assertThat(projectDir.resolve(
                "build/classes/cobol/classes/com/github/naofum/jcobol/generated/FIRSTPROG.class"))
                .exists();
        assertThat(projectDir.resolve("build/reports/cobol.lst"))
                .content(StandardCharsets.UTF_8)
                .contains("PROGRAM-ID: FIRSTPROG")
                .contains("PROGRAM-ID: SECONDPROG");
        assertThat(projectDir.resolve("build/reports/cobol.xref"))
                .content(StandardCharsets.UTF_8)
                .contains("WS-FIRST")
                .contains("WS-SECOND");
    }

    @Test
    void removesStaleClassesWhenProgramIdChangesOrSourceIsDeleted() throws Exception {
        writeIncrementalBuild();
        Path first = projectDir.resolve("src/main/cobol/FIRST.cob");
        Path second = projectDir.resolve("src/main/cobol/SECOND.cob");
        writeProgram(first, "FIRSTPROG", "1");
        writeProgram(second, "SECONDPROG", "2");

        GradleRunner.create()
                .withProjectDir(projectDir.toFile())
                .withPluginClasspath()
                .withArguments("compileCobol", "--console=plain")
                .build();

        writeProgram(first, "RENAMEDPROG", "1");
        GradleRunner.create()
                .withProjectDir(projectDir.toFile())
                .withPluginClasspath()
                .withArguments("compileCobol", "--console=plain")
                .build();

        Path classes = projectDir.resolve(
                "build/classes/cobol/classes/com/github/naofum/jcobol/generated");
        Path generated = projectDir.resolve("build/classes/cobol/generated");
        assertThat(classes.resolve("RENAMEDPROG.class")).exists();
        assertThat(classes.resolve("FIRSTPROG.class")).doesNotExist();
        assertThat(generated.resolve("RENAMEDPROG.java")).exists();
        assertThat(generated.resolve("FIRSTPROG.java")).doesNotExist();

        Files.delete(second);
        GradleRunner.create()
                .withProjectDir(projectDir.toFile())
                .withPluginClasspath()
                .withArguments("compileCobol", "--console=plain")
                .build();
        assertThat(classes.resolve("SECONDPROG.class")).doesNotExist();
        assertThat(classes.resolve("RENAMEDPROG.class")).exists();

        Files.delete(first);
        GradleRunner.create()
                .withProjectDir(projectDir.toFile())
                .withPluginClasspath()
                .withArguments("compileCobol", "--console=plain")
                .build();
        assertThat(countClassFiles(classes)).isZero();
    }

    @Test
    void recompilesOnlySourcesUsingChangedCopybook() throws Exception {
        writeIncrementalBuild();
        Path first = projectDir.resolve("src/main/cobol/FIRST.cob");
        Path second = projectDir.resolve("src/main/cobol/SECOND.cob");
        Path copybook = projectDir.resolve("src/main/copybooks/SHARED.cpy");
        Files.createDirectories(copybook.getParent());
        Files.writeString(copybook, "01 WS-SHARED PIC 9(3) VALUE 0.\n",
                StandardCharsets.UTF_8);
        Files.writeString(first, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. FIRSTPROG.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                COPY SHARED.
                PROCEDURE DIVISION.
                MAIN.
                    MOVE 1 TO WS-SHARED.
                    STOP RUN.
                """, StandardCharsets.UTF_8);
        writeProgram(second, "SECONDPROG", "2");

        GradleRunner.create()
                .withProjectDir(projectDir.toFile())
                .withPluginClasspath()
                .withArguments("compileCobol", "--console=plain")
                .build();

        Files.writeString(copybook, "01 WS-SHARED PIC 9(3) VALUE 1.\n",
                StandardCharsets.UTF_8);
        var result = GradleRunner.create()
                .withProjectDir(projectDir.toFile())
                .withPluginClasspath()
                .withArguments("compileCobol", "--info", "--console=plain")
                .build();

        assertThat(compileLines(result.getOutput())).hasSize(1);
        assertThat(compileLines(result.getOutput()).get(0)).contains("FIRST.cob");

        Files.writeString(
                projectDir.resolve("src/main/copybooks/EXTRA.cpy"),
                "01 WS-EXTRA PIC X VALUE SPACE.\n", StandardCharsets.UTF_8);
        var added = GradleRunner.create()
                .withProjectDir(projectDir.toFile())
                .withPluginClasspath()
                .withArguments("compileCobol", "--info", "--console=plain")
                .build();

        assertThat(compileLines(added.getOutput())).hasSize(2);
    }

    @Test
    void restoresCompilationFromBuildCache() throws Exception {
        Files.writeString(projectDir.resolve("settings.gradle.kts"), """
                rootProject.name = "cachetest"

                buildCache {
                    local {
                        directory = file("build-cache")
                    }
                }
                """, StandardCharsets.UTF_8);
        Files.writeString(projectDir.resolve("build.gradle.kts"), """
                plugins {
                    java
                    id("com.github.naofum.jcobol")
                }
                """, StandardCharsets.UTF_8);
        Path source = projectDir.resolve("src/main/cobol/CACHEDPROG.cob");
        Files.createDirectories(source.getParent());
        writeProgram(source, "CACHEDPROG", "1");

        GradleRunner.create()
                .withProjectDir(projectDir.toFile())
                .withPluginClasspath()
                .withArguments("compileCobol", "--build-cache", "--console=plain")
                .build();
        GradleRunner.create()
                .withProjectDir(projectDir.toFile())
                .withPluginClasspath()
                .withArguments("clean", "--console=plain")
                .build();
        var result = GradleRunner.create()
                .withProjectDir(projectDir.toFile())
                .withPluginClasspath()
                .withArguments("compileCobol", "--build-cache", "--console=plain")
                .build();

        assertThat(result.getOutput()).contains("FROM-CACHE");
        assertThat(projectDir.resolve(
                "build/classes/cobol/classes/com/github/naofum/jcobol/generated/CACHEDPROG.class"))
                .exists();
    }

    @Test
    void doesNotCacheCompilationWithReports() throws Exception {
        writeIncrementalBuild();
        writeProgram(projectDir.resolve("src/main/cobol/REPORTPROG.cob"),
                "REPORTPROG", "1");

        GradleRunner.create()
                .withProjectDir(projectDir.toFile())
                .withPluginClasspath()
                .withArguments("compileCobol", "--build-cache", "--console=plain")
                .build();
        GradleRunner.create()
                .withProjectDir(projectDir.toFile())
                .withPluginClasspath()
                .withArguments("clean", "--console=plain")
                .build();
        var result = GradleRunner.create()
                .withProjectDir(projectDir.toFile())
                .withPluginClasspath()
                .withArguments("compileCobol", "--build-cache", "--console=plain")
                .build();

        assertThat(result.getOutput()).doesNotContain("FROM-CACHE");
    }

    private void writeIncrementalBuild() throws Exception {
        Files.writeString(projectDir.resolve("settings.gradle.kts"),
                "rootProject.name = \"demo\"\n", StandardCharsets.UTF_8);
        Files.writeString(projectDir.resolve("build.gradle.kts"), """
                import com.github.naofum.jcobol.gradle.CompileCobolTask

                plugins {
                    java
                    id("com.github.naofum.jcobol")
                }

                tasks.named<CompileCobolTask>("compileCobol") {
                    listingFile.set(layout.buildDirectory.file("reports/cobol.lst"))
                    xrefFile.set(layout.buildDirectory.file("reports/cobol.xref"))
                }
                """, StandardCharsets.UTF_8);
        Files.createDirectories(projectDir.resolve("src/main/cobol"));
    }

    private static void writeProgram(Path path, String programId, String value)
            throws Exception {
        String name = programId.replace("PROG", "").toUpperCase(java.util.Locale.ROOT);
        Files.writeString(path, """
                IDENTIFICATION DIVISION.
                PROGRAM-ID. %s.
                DATA DIVISION.
                WORKING-STORAGE SECTION.
                01 WS-%s PIC 9(3) VALUE 0.
                PROCEDURE DIVISION.
                MAIN.
                    MOVE %s TO WS-%s.
                    STOP RUN.
                """.formatted(programId, name, value, name),
                StandardCharsets.UTF_8);
    }

    private static java.util.List<String> compileLines(String output) {
        return output.lines()
                .filter(line -> line.contains("jcobol: compiled"))
                .toList();
    }

    private static long countClassFiles(Path directory) throws Exception {
        if (!Files.isDirectory(directory)) {
            return 0;
        }
        try (var stream = Files.walk(directory)) {
            return stream.filter(path -> path.toString().endsWith(".class"))
                    .count();
        }
    }

    private static String codeSource(Class<?> type) {
        try {
            return Path.of(type.getProtectionDomain()
                            .getCodeSource().getLocation().toURI())
                    .toString().replace('\\', '/');
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
