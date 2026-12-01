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
package com.github.naofum.jcobol.runtime;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * One COBOL {@code CALL} invocation: the target program name and its arguments.
 */
public final class CobolCall {

    public enum Mode {
        REFERENCE,
        CONTENT,
        VALUE
    }

    /**
     * A byte-oriented CALL argument. The bytes are copied when the argument is created. BY
     * REFERENCE arguments are written back to their source field after a successful call.
     */
    public static final class Argument {

        private byte[] bytes;
        private final Mode mode;
        private final Consumer<byte[]> writeBack;

        public Argument(byte[] bytes, Mode mode) {
            this(bytes, mode, null);
        }

        public Argument(byte[] bytes, Mode mode, Consumer<byte[]> writeBack) {
            this.bytes = copy(bytes);
            this.mode = Objects.requireNonNull(mode, "mode");
            this.writeBack = writeBack;
        }

        public byte[] bytes() {
            return bytes;
        }

        public void setBytes(byte[] value) {
            this.bytes = copy(value);
        }

        public Mode mode() {
            return mode;
        }

        public void writeBack() {
            if (mode == Mode.REFERENCE && writeBack != null) {
                writeBack.accept(bytes);
            }
        }

        private static byte[] copy(byte[] value) {
            Objects.requireNonNull(value, "value");
            return Arrays.copyOf(value, value.length);
        }
    }

    private final String program;
    private final List<Argument> arguments;
    private int returnCode;
    private byte[] returnValue;

    public CobolCall(String program, Argument... arguments) {
        this.program = Objects.requireNonNull(program, "program");
        this.arguments = List.copyOf(List.of(arguments));
    }

    public String program() {
        return program;
    }

    public int argumentCount() {
        return arguments.size();
    }

    public Argument argument(int index) {
        return arguments.get(index);
    }

    public List<Argument> arguments() {
        return arguments;
    }

    public int returnCode() {
        return returnCode;
    }

    public void setReturnCode(int returnCode) {
        this.returnCode = returnCode;
    }

    public byte[] returnValue() {
        return returnValue == null ? null : Arrays.copyOf(returnValue, returnValue.length);
    }

    public void setReturnValue(byte[] returnValue) {
        this.returnValue = returnValue == null
                ? null
                : Arrays.copyOf(returnValue, returnValue.length);
    }

    public void writeBack() {
        for (Argument argument : arguments) {
            argument.writeBack();
        }
    }

    @Override
    public String toString() {
        return "CobolCall[" + program + ", args=" + arguments.size() + "]";
    }
}
