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

import io.github.naofum.jcobol.compiler.CompilationResult;
import io.github.naofum.jcobol.compiler.JcobolCompiler;
import io.github.naofum.jcobol.encoding.EncodingContext;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.LocalState;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.ChangeType;
import org.gradle.work.FileChange;
import org.gradle.work.Incremental;
import org.gradle.work.InputChanges;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Compiles COBOL sources into a class directory. */
@CacheableTask
public abstract class CompileCobolTask extends DefaultTask {

    /** Creates the task; Gradle instantiates it and implements the abstract properties. */
    public CompileCobolTask() {
    }

    /**
     * Returns the COBOL source files to compile.
     *
     * @return the source files
     */
    @Incremental
    @InputFiles
    @PathSensitive(PathSensitivity.ABSOLUTE)
    public abstract ConfigurableFileCollection getSources();

    /**
     * Returns the directories searched for copybooks, in search order.
     *
     * @return the copybook directories
     */
    @Internal
    public abstract ConfigurableFileCollection getCopybookDirs();

    /**
     * Returns the copybook files tracked for incremental compilation.
     *
     * @return the copybook files
     */
    @Incremental
    @InputFiles
    @PathSensitive(PathSensitivity.ABSOLUTE)
    public abstract ConfigurableFileCollection getCopybookFiles();

    /**
     * Returns the data encoding: {@code UTF-8} (default) or {@code CP932} (also {@code MS932},
     * {@code windows-31j}), which selects the legacy profile. Other values fail the build.
     *
     * @return the encoding property
     */
    @Input
    public abstract Property<String> getEncoding();

    /**
     * Returns whether to use the CP932 legacy data profile.
     *
     * @return the legacy property
     */
    @Input
    public abstract Property<Boolean> getLegacy();

    /**
     * Returns the output directory. Generated Java and class files go to its {@code generated} and
     * {@code classes} subdirectories.
     *
     * @return the output directory property
     */
    @OutputDirectory
    public abstract DirectoryProperty getOutputDirectory();

    /**
     * Returns the optional compiler listing file, combined from all sources.
     *
     * @return the listing file property
     */
    @Optional
    @OutputFile
    public abstract RegularFileProperty getListingFile();

    /**
     * Returns the optional cross-reference file, combined from all sources.
     *
     * @return the cross-reference file property
     */
    @Optional
    @OutputFile
    public abstract RegularFileProperty getXrefFile();

    /**
     * Returns the directory holding the incremental compilation state.
     *
     * @return the state directory property
     */
    @LocalState
    public abstract DirectoryProperty getStateDirectory();

    /**
     * Compiles the changed sources, or all sources when an incremental build is not possible, and
     * rewrites the listing and cross-reference reports.
     *
     * @param inputChanges the changes since the previous execution
     * @throws IOException if output or state files cannot be read or written
     */
    @TaskAction
    public void compile(InputChanges inputChanges) throws IOException {
        if (!getStateDirectory().isPresent()) {
            throw new GradleException(
                    "jcobol stateDirectory is required for " + getName());
        }
        Path output = getOutputDirectory().get().getAsFile().toPath()
                .toAbsolutePath().normalize();
        Files.createDirectories(output);
        Path stateDirectory = getStateDirectory().get().getAsFile().toPath()
                .toAbsolutePath().normalize();
        List<Path> copybookPaths = copybookPaths();
        EncodingContext encodingContext = encodingContext();
        List<File> sources = currentSources();

        List<FileChange> sourceChanges = new ArrayList<>();
        List<FileChange> copybookChanges = new ArrayList<>();
        if (inputChanges.isIncremental()) {
            inputChanges.getFileChanges(getSources()).forEach(sourceChanges::add);
            inputChanges.getFileChanges(getCopybookFiles())
                    .forEach(copybookChanges::add);
        }
        Set<String> modifiedCopybooks = new HashSet<>();
        boolean copybookStructureChanged = false;
        for (FileChange change : copybookChanges) {
            if (change.getChangeType() == ChangeType.MODIFIED) {
                modifiedCopybooks.add(
                        CompileCobolState.key(change.getFile().toPath()));
            } else {
                copybookStructureChanged = true;
            }
        }

        CompileCobolState state = inputChanges.isIncremental()
                ? CompileCobolState.load(stateDirectory) : null;
        Set<String> recompile = state == null
                ? Set.of()
                : affectedSources(
                        state, sourceChanges, modifiedCopybooks, sources);
        if (state == null
                || copybookStructureChanged
                || !canUseIncremental(
                        state, sourceChanges, sources, output, recompile)) {
            state = CompileCobolState.empty(stateDirectory);
            state.clear();
            CompileCobolState.deleteRecursively(output.resolve("classes"));
            CompileCobolState.deleteRecursively(output.resolve("generated"));
            for (File source : sources) {
                state.put(compileSource(
                        source, output, copybookPaths, encodingContext, state));
            }
        } else {
            applyChanges(state, sourceChanges, recompile, sources, output,
                    copybookPaths, encodingContext);
        }

        state.save();
        writeReports(state, sources);
    }

    private static Set<String> affectedSources(
            CompileCobolState state,
            List<FileChange> sourceChanges,
            Set<String> modifiedCopybooks,
            List<File> sources) {
        Set<String> recompile = new HashSet<>();
        for (FileChange change : sourceChanges) {
            if (change.getChangeType() == ChangeType.ADDED
                    || change.getChangeType() == ChangeType.MODIFIED) {
                recompile.add(CompileCobolState.key(change.getFile().toPath()));
            }
        }
        if (!modifiedCopybooks.isEmpty()) {
            for (File source : sources) {
                String key = CompileCobolState.key(source.toPath());
                if (recompile.contains(key)) {
                    continue;
                }
                CompileCobolState.SourceOutput previous = state.get(key);
                if (previous != null && previous.copybooks().stream()
                        .anyMatch(modifiedCopybooks::contains)) {
                    recompile.add(key);
                }
            }
        }
        return recompile;
    }

    private void applyChanges(
            CompileCobolState state,
            List<FileChange> changes,
            Set<String> recompile,
            List<File> currentSources,
            Path output,
            List<Path> copybookPaths,
            EncodingContext encodingContext) throws IOException {
        for (FileChange change : changes) {
            if (change.getChangeType() == ChangeType.REMOVED) {
                removeSource(state, change.getFile(), output);
            }
        }
        for (String key : recompile) {
            CompileCobolState.SourceOutput previous = state.remove(key);
            if (previous != null) {
                deleteOutputs(output, previous, state.sources());
            }
            Files.deleteIfExists(state.listingFragment(key));
            Files.deleteIfExists(state.xrefFragment(key));
        }
        Map<String, File> sourcesByKey = new HashMap<>();
        for (File source : currentSources) {
            sourcesByKey.put(CompileCobolState.key(source.toPath()), source);
        }
        for (String key : recompile.stream().sorted().toList()) {
            File source = sourcesByKey.get(key);
            if (source != null) {
                state.put(compileSource(
                        source, output, copybookPaths, encodingContext, state));
            }
        }
    }

    private CompileCobolState.SourceOutput compileSource(
            File source,
            Path output,
            List<Path> copybookPaths,
            EncodingContext encodingContext,
            CompileCobolState state) throws IOException {
        CompilationResult result = new JcobolCompiler().compile(
                source.toPath(), output, encodingContext, copybookPaths);
        getLogger().info("jcobol: compiled {} -> {}",
                source, result.classesDir());
        String key = CompileCobolState.key(source.toPath());
        writeFragment(state.listingFragment(key),
                result.listing() == null ? "" : result.listing().toText());
        writeFragment(state.xrefFragment(key),
                result.crossReference() == null
                        ? "" : result.crossReference().toText());
        List<String> generatedFiles = new ArrayList<>();
        for (Path generated : result.generatedJavaFiles()) {
            String relative = relativeTo(output, generated);
            if (relative != null) {
                generatedFiles.add(relative);
            }
        }
        List<String> copybooks = new ArrayList<>();
        for (Path copybook : result.copybookFiles()) {
            copybooks.add(CompileCobolState.key(copybook));
        }
        return new CompileCobolState.SourceOutput(
                key, result.classNames(), generatedFiles, copybooks);
    }

    private static void removeSource(
            CompileCobolState state, File source, Path output)
            throws IOException {
        String key = CompileCobolState.key(source.toPath());
        CompileCobolState.SourceOutput previous = state.remove(key);
        if (previous == null) {
            return;
        }
        deleteOutputs(output, previous, state.sources());
        Files.deleteIfExists(state.listingFragment(key));
        Files.deleteIfExists(state.xrefFragment(key));
    }

    private static void deleteOutputs(
            Path output,
            CompileCobolState.SourceOutput previous,
            Iterable<CompileCobolState.SourceOutput> remaining)
            throws IOException {
        Set<String> classesInUse = new HashSet<>();
        Set<String> generatedInUse = new HashSet<>();
        for (CompileCobolState.SourceOutput source : remaining) {
            classesInUse.addAll(source.classNames());
            generatedInUse.addAll(source.generatedFiles());
        }
        for (String className : previous.classNames()) {
            if (!classesInUse.contains(className)) {
                deleteClass(output.resolve("classes"), className);
            }
        }
        for (String generated : previous.generatedFiles()) {
            if (generatedInUse.contains(generated)) {
                continue;
            }
            Path path = output.resolve(generated).normalize();
            if (path.startsWith(output)) {
                Files.deleteIfExists(path);
            }
        }
    }

    private static void deleteClass(Path classesDirectory, String className)
            throws IOException {
        Path classFile = classesDirectory.resolve(
                className.replace('.', '/') + ".class");
        Files.deleteIfExists(classFile);
        Path directory = classFile.getParent();
        if (directory == null || !Files.isDirectory(directory)) {
            return;
        }
        String fileName = classFile.getFileName().toString();
        String prefix = fileName.substring(
                0, fileName.length() - ".class".length()) + "$";
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(
                directory, prefix + "*.class")) {
            for (Path inner : stream) {
                Files.deleteIfExists(inner);
            }
        }
    }

    private boolean canUseIncremental(
            CompileCobolState state,
            List<FileChange> changes,
            List<File> sources,
            Path output,
            Set<String> recompile) {
        for (FileChange change : changes) {
            String key = CompileCobolState.key(change.getFile().toPath());
            if (change.getChangeType() == ChangeType.REMOVED
                    && state.get(key) == null) {
                return false;
            }
            if (change.getChangeType() == ChangeType.MODIFIED
                    && state.get(key) == null) {
                return false;
            }
        }
        for (File source : sources) {
            String key = CompileCobolState.key(source.toPath());
            if (recompile.contains(key)) {
                continue;
            }
            CompileCobolState.SourceOutput previous = state.get(key);
            if (previous == null
                    || !Files.isRegularFile(state.listingFragment(key))
                    || !Files.isRegularFile(state.xrefFragment(key))
                    || !classesPresent(output, previous)) {
                return false;
            }
        }
        return true;
    }

    private static boolean classesPresent(
            Path output, CompileCobolState.SourceOutput source) {
        for (String className : source.classNames()) {
            Path classFile = output.resolve("classes").resolve(
                    className.replace('.', '/') + ".class");
            if (!Files.isRegularFile(classFile)) {
                return false;
            }
        }
        return true;
    }

    private void writeReports(
            CompileCobolState state, List<File> sources) throws IOException {
        if (getListingFile().isPresent()) {
            writeReport(getListingFile().get().getAsFile().toPath(),
                    state, sources, true);
        }
        if (getXrefFile().isPresent()) {
            writeReport(getXrefFile().get().getAsFile().toPath(),
                    state, sources, false);
        }
    }

    private static void writeReport(
            Path target,
            CompileCobolState state,
            List<File> sources,
            boolean listing) throws IOException {
        StringBuilder text = new StringBuilder();
        for (File source : sources) {
            String key = CompileCobolState.key(source.toPath());
            Path fragment = listing
                    ? state.listingFragment(key) : state.xrefFragment(key);
            if (!Files.isRegularFile(fragment)) {
                throw new GradleException(
                        "Missing jcobol incremental state for " + source
                                + ". Run with --rerun-tasks or clean the "
                                + "build directory.");
            }
            text.append(Files.readString(fragment, StandardCharsets.UTF_8))
                    .append('\n');
        }
        write(target, text);
    }

    private static void writeFragment(Path path, String text)
            throws IOException {
        Path parent = path.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.writeString(path, text, StandardCharsets.UTF_8);
    }

    private List<File> currentSources() {
        List<File> sources = new ArrayList<>(getSources().getFiles());
        sources.removeIf(file -> !file.isFile());
        sources.sort(Comparator.comparing(File::getAbsolutePath));
        return sources;
    }

    private List<Path> copybookPaths() {
        List<Path> copybookPaths = new ArrayList<>();
        for (File directory : getCopybookDirs().getFiles()) {
            if (directory.isDirectory()) {
                copybookPaths.add(directory.toPath());
            }
        }
        return copybookPaths;
    }

    private static String relativeTo(Path output, Path file) {
        Path absolute = file.toAbsolutePath().normalize();
        if (!absolute.startsWith(output)) {
            return null;
        }
        return output.relativize(absolute).toString().replace('\\', '/');
    }

    private EncodingContext encodingContext() {
        String encoding = getEncoding().getOrElse("UTF-8");
        String normalized = encoding.toUpperCase(Locale.ROOT)
                .replace("-", "")
                .replace("_", "");
        boolean cp932 = normalized.equals("CP932")
                || normalized.equals("MS932")
                || normalized.equals("WINDOWS31J");
        if (!cp932 && !normalized.equals("UTF8")) {
            throw new org.gradle.api.InvalidUserDataException(
                    "Unsupported jcobol encoding '" + encoding
                            + "'. Use UTF-8 or CP932 (MS932, windows-31j).");
        }
        return getLegacy().getOrElse(false) || cp932
                ? EncodingContext.legacyCp932()
                : EncodingContext.modernUtf8();
    }

    private static void write(Path path, StringBuilder text)
            throws IOException {
        Path parent = path.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.writeString(path, text.toString(), StandardCharsets.UTF_8);
    }
}
