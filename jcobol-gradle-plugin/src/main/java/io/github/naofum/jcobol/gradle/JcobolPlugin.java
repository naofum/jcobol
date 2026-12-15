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

import io.github.naofum.jcobol.compiler.JcobolCompiler;
import org.gradle.api.GradleException;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.plugins.JavaPlugin;
import org.gradle.api.plugins.JavaPluginExtension;
import org.gradle.api.tasks.JavaExec;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.TaskProvider;

import java.util.List;
import java.util.Map;

/** Gradle plugin for compiling COBOL sources. */
public final class JcobolPlugin implements Plugin<Project> {

    /** Creates the plugin. */
    public JcobolPlugin() {
    }

    /**
     * Registers the {@code jcobol} extension and the {@code compileCobol} and {@code cobolRun} tasks.
     * With the Java plugin, also registers {@code compile<Name>Cobol} and {@code cobolRun<Name>} for
     * every other source set and adds the generated classes to each source set's output.
     *
     * @param project the project to configure
     */
    @Override
    public void apply(Project project) {
        JcobolExtension extension = project.getExtensions().create(
                "jcobol", JcobolExtension.class);
        extension.getSourceDirs().from("src/main/cobol");
        extension.getCopybookDirs().from("src/main/copybooks");
        extension.getEncoding().convention("UTF-8");
        extension.getLegacy().convention(false);
        extension.getOutputDirectory().convention(
                project.getLayout().getBuildDirectory().dir("classes/cobol"));

        JcobolSourceSet mainConfig = configureSourceSet(
                project, extension, SourceSet.MAIN_SOURCE_SET_NAME, true);
        TaskProvider<CompileCobolTask> compile = registerCompile(
                project, mainConfig,
                "compileCobol", "Compile COBOL sources to JVM classes");
        registerRun(project, "cobolRun", mainConfig, compile);

        project.getPlugins().withType(JavaPlugin.class, java -> {
            JavaPluginExtension javaExtension = project.getExtensions()
                    .getByType(JavaPluginExtension.class);
            SourceSet main = javaExtension.getSourceSets()
                    .getByName(SourceSet.MAIN_SOURCE_SET_NAME);
            main.getOutput().dir(compile.flatMap(compileTask ->
                    compileTask.getOutputDirectory().dir("classes")));
            project.getTasks().named("classes").configure(task ->
                    task.dependsOn(compile));
            project.getTasks().named("cobolRun", JavaExec.class)
                    .configure(task -> task.classpath(main.getRuntimeClasspath()));

            javaExtension.getSourceSets().all(sourceSet -> {
                if (sourceSet.getName().equals(SourceSet.MAIN_SOURCE_SET_NAME)) {
                    return;
                }
                JcobolSourceSet sourceSetConfig = configureSourceSet(
                        project, extension, sourceSet.getName(), false);
                String suffix = taskSuffix(sourceSet.getName());
                TaskProvider<CompileCobolTask> sourceCompile =
                        registerCompile(
                                project, sourceSetConfig,
                                "compile" + suffix + "Cobol",
                                "Compile " + sourceSet.getName()
                                        + " COBOL sources");
                sourceSet.getOutput().dir(sourceCompile.flatMap(
                        compileTask -> compileTask.getOutputDirectory()
                                .dir("classes")));
                project.getTasks().named(sourceSet.getClassesTaskName())
                        .configure(task -> task.dependsOn(sourceCompile));

                TaskProvider<JavaExec> sourceRun = registerRun(
                        project, "cobolRun" + suffix,
                        sourceSetConfig, sourceCompile);
                sourceRun.configure(task ->
                        task.classpath(sourceSet.getRuntimeClasspath()));
            });
        });
    }

    private static JcobolSourceSet configureSourceSet(
            Project project,
            JcobolExtension extension,
            String name,
            boolean main) {
        JcobolSourceSet config = extension.getSourceSets().maybeCreate(name);
        if (main) {
            config.getSourceDirs().convention(extension.getSourceDirs());
            config.getCopybookDirs().convention(extension.getCopybookDirs());
            config.getOutputDirectory().convention(
                    extension.getOutputDirectory());
            config.getProgramId().convention(extension.getProgramId());
            config.getArgs().convention(extension.getArgs());
            config.getEnvironment().convention(extension.getEnvironment());
        } else {
            config.getSourceDirs().convention(project.file(
                    "src/" + name + "/cobol"));
            config.getCopybookDirs().convention(project.file(
                    "src/" + name + "/copybooks"));
            config.getOutputDirectory().convention(
                    project.getLayout().getBuildDirectory()
                            .dir("classes/cobol/" + name));
        }
        config.getEncoding().convention(extension.getEncoding());
        config.getLegacy().convention(extension.getLegacy());
        return config;
    }

    private static TaskProvider<CompileCobolTask> registerCompile(
            Project project,
            JcobolSourceSet config,
            String taskName,
            String description) {
        return project.getTasks().register(taskName, CompileCobolTask.class, task -> {
            task.setGroup("build");
            task.setDescription(description);
            task.getSources().from(
                    config.getSourceDirs().getAsFileTree().matching(
                            pattern -> pattern.include(
                                    "**/*.cob", "**/*.cbl")));
            task.getCopybookDirs().from(config.getCopybookDirs());
            task.getCopybookFiles().from(
                    config.getCopybookDirs().getAsFileTree());
            task.getEncoding().convention(config.getEncoding());
            task.getLegacy().convention(config.getLegacy());
            task.getOutputDirectory().convention(
                    config.getOutputDirectory());
            task.getListingFile().convention(config.getListingFile());
            task.getXrefFile().convention(config.getXrefFile());
            task.getStateDirectory().convention(
                    project.getLayout().getBuildDirectory()
                            .dir("tmp/" + taskName + "/jcobol"));
            task.getOutputs().doNotCacheIf(
                    "COBOL reports contain output paths",
                    candidate -> {
                        CompileCobolTask cobol = (CompileCobolTask) candidate;
                        return cobol.getListingFile().isPresent()
                                || cobol.getXrefFile().isPresent();
                    });
        });
    }

    private static TaskProvider<JavaExec> registerRun(
            Project project,
            String taskName,
            JcobolSourceSet config,
            TaskProvider<CompileCobolTask> compile) {
        return project.getTasks().register(taskName, JavaExec.class, task -> {
            task.setGroup("application");
            task.setDescription("Run a generated COBOL program");
            task.dependsOn(compile);
            task.classpath(compile.flatMap(compileTask ->
                    compileTask.getOutputDirectory().dir("classes")));
            task.setWorkingDir(project.getProjectDir());
            task.getMainClass().set(config.getProgramId().map(programId ->
                    "io.github.naofum.jcobol.generated."
                            + JcobolCompiler.generatedClassName(programId)));
            task.doFirst(ignored -> {
                if (!config.getProgramId().isPresent()) {
                    throw new GradleException(
                            "jcobol programId is required for " + taskName);
                }
                task.setArgs(config.getArgs().getOrElse(List.of()));
                task.environment(config.getEnvironment().getOrElse(Map.of()));
            });
        });
    }

    private static String taskSuffix(String sourceSetName) {
        StringBuilder suffix = new StringBuilder();
        for (int index = 0; index < sourceSetName.length(); index++) {
            char character = sourceSetName.charAt(index);
            if (Character.isLetterOrDigit(character)) {
                suffix.append(index == 0
                        ? Character.toUpperCase(character) : character);
            }
        }
        return suffix.isEmpty() ? "Custom" : suffix.toString();
    }
}
