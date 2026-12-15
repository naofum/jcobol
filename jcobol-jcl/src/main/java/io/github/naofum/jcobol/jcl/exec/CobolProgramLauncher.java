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
package io.github.naofum.jcobol.jcl.exec;

import io.github.naofum.jcobol.runtime.CobolCall;
import io.github.naofum.jcobol.runtime.CobolRunUnit;
import io.github.naofum.jcobol.runtime.CobolProgram;
import io.github.naofum.jcobol.runtime.CobolRuntime;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Optional;
import java.util.zip.ZipFile;

/**
 * Runs COBOL programs compiled by JCOBOL. A program library is a directory of compiled classes
 * or a JAR file.
 *
 * <p>For a step, each DD name is mapped with {@link CobolRuntime#setFileName}, {@code SYSIN}
 * becomes the input of {@code ACCEPT}, {@code SYSOUT} receives {@code DISPLAY}, and {@code PARM}
 * is the command line and, for a program with {@code PROCEDURE DIVISION USING}, its first
 * parameter in the MVS layout (a halfword length followed by the text).
 */
public final class CobolProgramLauncher implements ProgramLauncher {

    /** Creates the launcher. */
    public CobolProgramLauncher() {
    }

    @Override
    public Optional<StepProgram> find(String name, List<Path> libraries) {
        String resource = CobolRuntime.programClassName(name).replace('.', '/') + ".class";
        for (Path library : libraries) {
            if (contains(library, resource)) {
                return Optional.of(context -> run(name, context));
            }
        }
        return Optional.empty();
    }

    private static boolean contains(Path library, String resource) {
        if (Files.isDirectory(library)) {
            return Files.isRegularFile(library.resolve(resource));
        }
        if (Files.isRegularFile(library)) {
            try (ZipFile jar = new ZipFile(library.toFile())) {
                return jar.getEntry(resource) != null;
            } catch (IOException e) {
                return false;
            }
        }
        return false;
    }

    /**
     * Runs the program in its own {@link CobolRunUnit}, so steps of jobs that run at the same
     * time on other threads have their own file names, streams, and EXTERNAL storage.
     */
    private static int run(String name, StepContext context) throws IOException {
        try (CobolRunUnit unit = CobolRunUnit.begin()) {
            return runInUnit(name, context);
        }
    }

    private static int runInUnit(String name, StepContext context) throws IOException {
        for (AllocatedDd dd : context.dds().values()) {
            CobolRuntime.setFileName(dd.name(), dd.path().toString());
            if (dd.append()) {
                CobolRuntime.setAppendOutput(dd.path());
            }
        }
        String parm = context.parm();
        CobolRuntime.setCommandLine(parm.isEmpty() ? new String[0] : new String[] {parm});
        InputStream in = input(context);
        CobolRuntime.setIn(in);
        OutputStream target = output(context);
        PrintStream display = new PrintStream(target, true, StandardCharsets.UTF_8);
        CobolRuntime.setOut(display);
        CobolRuntime.setErr(display);
        try (CobolProgram program = CobolRuntime.load(context.libraries(), name)) {
            program.run(new CobolCall(name, new CobolCall.Argument(
                    parmArgument(parm, context), CobolCall.Mode.REFERENCE)));
            return program.returnCode();
        } catch (RuntimeException e) {
            throw new StepAbendException(StepAbendException.COBOL_ERROR,
                    "COBOL program " + name + " ended abnormally", e);
        } finally {
            display.flush();
            in.close();
            CobolRuntime.setCommandLine();
            CobolRuntime.setCallClassLoader(null);
            if (target != context.display()) {
                target.close();
            }
        }
    }

    /** The PARM argument: a big-endian halfword length followed by the text. */
    private static byte[] parmArgument(String parm, StepContext context) {
        byte[] text = parm.getBytes(context.dataCharset());
        byte[] result = new byte[2 + text.length];
        result[0] = (byte) (text.length >> 8);
        result[1] = (byte) text.length;
        System.arraycopy(text, 0, result, 2, text.length);
        return result;
    }

    /** SYSIN records as UTF-8 lines for {@code ACCEPT}, read as the program accepts them. */
    private static InputStream input(StepContext context) throws IOException {
        Optional<AllocatedDd> sysin = context.dd("SYSIN");
        if (sysin.isEmpty() || sysin.get().dummy()) {
            return InputStream.nullInputStream();
        }
        AllocatedDd dd = sysin.get();
        if (dd.lines() != null) {
            StringBuilder text = new StringBuilder();
            dd.lines().forEach(line -> text.append(line).append('\n'));
            return new ByteArrayInputStream(text.toString().getBytes(StandardCharsets.UTF_8));
        }
        return new LineStream(Records.open(dd), context.dataCharset());
    }

    /** Presents records as text lines, converted from the data encoding to UTF-8, one record at a time. */
    private static final class LineStream extends InputStream {
        private final Records.Reader reader;
        private final java.nio.charset.Charset charset;
        private byte[] line = new byte[0];
        private int position;
        private boolean done;

        LineStream(Records.Reader reader, java.nio.charset.Charset charset) {
            this.reader = reader;
            this.charset = charset;
        }

        private boolean fill() throws IOException {
            while (position >= line.length) {
                if (done) {
                    return false;
                }
                byte[] record = reader.next();
                if (record == null) {
                    done = true;
                    return false;
                }
                line = (new String(record, charset) + "\n").getBytes(StandardCharsets.UTF_8);
                position = 0;
            }
            return true;
        }

        @Override
        public int read() throws IOException {
            return fill() ? line[position++] & 0xFF : -1;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            if (length == 0) {
                return 0;
            }
            if (!fill()) {
                return -1;
            }
            int count = Math.min(length, line.length - position);
            System.arraycopy(line, position, buffer, offset, count);
            position += count;
            return count;
        }

        @Override
        public void close() throws IOException {
            reader.close();
        }
    }
    /** The {@code SYSOUT} DD for {@code DISPLAY}, or the step's default display output. */
    private static OutputStream output(StepContext context) throws IOException {
        Optional<AllocatedDd> sysout = context.dd("SYSOUT");
        if (sysout.isEmpty()) {
            return context.display();
        }
        AllocatedDd dd = sysout.get();
        if (dd.dummy()) {
            return OutputStream.nullOutputStream();
        }
        return Files.newOutputStream(dd.path(), StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                dd.append() || dd.kind() == AllocatedDd.Kind.SYSOUT
                        ? StandardOpenOption.APPEND
                        : StandardOpenOption.TRUNCATE_EXISTING);
    }
}
