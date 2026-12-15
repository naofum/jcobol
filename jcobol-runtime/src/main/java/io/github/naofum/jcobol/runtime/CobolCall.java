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
package io.github.naofum.jcobol.runtime;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * One COBOL {@code CALL} invocation: the target program name and its arguments.
 */
public final class CobolCall {

    /** How a CALL argument is passed. */
    public enum Mode {
        /** BY REFERENCE: changes made by the called program are written back to the caller. */
        REFERENCE,
        /** BY CONTENT: the called program receives a copy; changes are not written back. */
        CONTENT,
        /** BY VALUE: the argument value is passed; changes are not written back. */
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

        /**
         * Creates an argument without a write-back target.
         *
         * @param bytes argument bytes, copied
         * @param mode passing mode
         * @throws NullPointerException if {@code bytes} or {@code mode} is {@code null}
         */
        public Argument(byte[] bytes, Mode mode) {
            this(bytes, mode, null);
        }

        /**
         * Creates an argument.
         *
         * @param bytes argument bytes, copied
         * @param mode passing mode
         * @param writeBack receives the final bytes of a BY REFERENCE argument; may be {@code null}
         * @throws NullPointerException if {@code bytes} or {@code mode} is {@code null}
         */
        public Argument(byte[] bytes, Mode mode, Consumer<byte[]> writeBack) {
            this.bytes = copy(bytes);
            this.mode = Objects.requireNonNull(mode, "mode");
            this.writeBack = writeBack;
        }

        /**
         * Returns the current argument bytes.
         *
         * @return the argument's internal byte array (not a copy)
         */
        public byte[] bytes() {
            return bytes;
        }

        /**
         * Replaces the argument bytes.
         *
         * @param value new bytes, copied
         * @throws NullPointerException if {@code value} is {@code null}
         */
        public void setBytes(byte[] value) {
            this.bytes = copy(value);
        }

        /**
         * Returns the passing mode.
         *
         * @return the mode
         */
        public Mode mode() {
            return mode;
        }

        /** Writes the current bytes back to the source field if this is a BY REFERENCE argument. */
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

    /**
     * Creates a call.
     *
     * @param program name of the called program
     * @param arguments call arguments, in USING order
     * @throws NullPointerException if {@code program} or any argument is {@code null}
     */
    public CobolCall(String program, Argument... arguments) {
        this.program = Objects.requireNonNull(program, "program");
        this.arguments = List.copyOf(List.of(arguments));
    }

    /**
     * Returns the name of the called program.
     *
     * @return the program name
     */
    public String program() {
        return program;
    }

    /**
     * Returns the number of arguments.
     *
     * @return the argument count
     */
    public int argumentCount() {
        return arguments.size();
    }

    /**
     * Returns an argument by position.
     *
     * @param index zero-based argument index
     * @return the argument
     * @throws IndexOutOfBoundsException if the index is out of range
     */
    public Argument argument(int index) {
        return arguments.get(index);
    }

    /**
     * Returns all arguments.
     *
     * @return an unmodifiable list of the arguments
     */
    public List<Argument> arguments() {
        return arguments;
    }

    /**
     * Returns the RETURN-CODE set by the called program.
     *
     * @return the return code; 0 by default
     */
    public int returnCode() {
        return returnCode;
    }

    /**
     * Sets the RETURN-CODE of the call.
     *
     * @param returnCode the return code
     */
    public void setReturnCode(int returnCode) {
        this.returnCode = returnCode;
    }

    /**
     * Returns a copy of the RETURNING value.
     *
     * @return the RETURNING bytes, or {@code null} when not set
     */
    public byte[] returnValue() {
        return returnValue == null ? null : Arrays.copyOf(returnValue, returnValue.length);
    }

    /**
     * Sets the RETURNING value. The array is copied.
     *
     * @param returnValue the RETURNING bytes, or {@code null} to clear it
     */
    public void setReturnValue(byte[] returnValue) {
        this.returnValue = returnValue == null
                ? null
                : Arrays.copyOf(returnValue, returnValue.length);
    }

    /** Writes all BY REFERENCE arguments back to their source fields. */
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
