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

import java.io.PrintStream;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

/**
 * Minimal DISPLAY/ACCEPT support for the PoC.
 *
 * <p>Internal: used by generated programs and other JCOBOL modules, not part of the API (see
 * {@link io.github.naofum.jcobol.runtime.Internal}).
 */
@Internal
public final class CobolTerminal {

    public enum AcceptSource {
        LINE,
        DATE,
        TIME,
        DAY,
        DAY_OF_WEEK,
        DATE_YYYYMMDD,
        DAY_YYYYDDD,
        ENVIRONMENT,
        COMMAND_LINE
    }

    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern("yyMMdd");
    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("HHmmss");
    private static final DateTimeFormatter DAY_FORMAT =
            DateTimeFormatter.ofPattern("yyDDD");
    private static final DateTimeFormatter DATE_YYYYMMDD_FORMAT =
            DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final DateTimeFormatter DAY_YYYYDDD_FORMAT =
            DateTimeFormatter.ofPattern("yyyyDDD");

    private CobolTerminal() {
    }

    public static void display(Object... operands) {
        display(CobolRuntime.out(), false, operands);
    }

    public static void displayNoAdvancing(Object... operands) {
        display(CobolRuntime.out(), true, operands);
    }

    public static void displayError(Object... operands) {
        display(CobolRuntime.err(), false, operands);
    }

    public static void displayErrorNoAdvancing(Object... operands) {
        display(CobolRuntime.err(), true, operands);
    }

    private static void display(PrintStream stream, boolean noAdvancing, Object... operands) {
        StringBuilder line = new StringBuilder();
        for (Object operand : operands) {
            if (operand instanceof CobolField field) {
                line.append(field.displayString());
            } else if (operand == null) {
                line.append(' ');
            } else {
                line.append(operand);
            }
        }
        if (noAdvancing) {
            stream.print(line);
        } else {
            stream.println(line);
        }
    }

    public static void accept(CobolField field) {
        accept(field, AcceptSource.LINE);
    }

    public static void accept(CobolField field, AcceptSource source) {
        String value = switch (source) {
            case LINE -> readForField(field);
            case DATE -> LocalDate.now().format(DATE_FORMAT);
            case TIME -> LocalTime.now().format(TIME_FORMAT);
            case DAY -> LocalDate.now().format(DAY_FORMAT);
            case DAY_OF_WEEK ->
                    Integer.toString(LocalDate.now().getDayOfWeek().getValue());
            case DATE_YYYYMMDD -> LocalDate.now().format(DATE_YYYYMMDD_FORMAT);
            case DAY_YYYYDDD -> LocalDate.now().format(DAY_YYYYDDD_FORMAT);
            case ENVIRONMENT -> "";
            case COMMAND_LINE -> CobolRuntime.commandLine();
        };
        if (field.picture().kind() == Picture.Kind.NUMERIC
                && field.usage() == Usage.DISPLAY) {
            field.setStringRaw(value);
        } else {
            field.setString(value);
        }
    }

    /**
     * Reads input for ACCEPT. Lines are joined until the item is full, counting bytes for
     * alphanumeric items and UTF-16 code units for national items. A character is taken only
     * when it fits completely; the rest of the last line read is discarded.
     */
    private static String readForField(CobolField field) {
        boolean national = field.picture().kind() == Picture.Kind.NATIONAL;
        int capacity = national ? field.picture().characterLength() : field.length();
        StringBuilder value = new StringBuilder();
        int used = 0;
        while (used < capacity) {
            String line = CobolRuntime.readLine();
            if (line == null) {
                break;
            }
            for (int index = 0; index < line.length(); ) {
                int codePoint = line.codePointAt(index);
                int size = national
                        ? Character.charCount(codePoint)
                        : field.encodeCodePoint(codePoint).length;
                if (used + size > capacity) {
                    return value.toString();
                }
                value.appendCodePoint(codePoint);
                used += size;
                index += Character.charCount(codePoint);
            }
        }
        return value.toString();
    }

    public static void acceptEnvironment(CobolField field, String name) {
        String value = System.getenv(name.trim());
        field.setString(value == null ? "" : value);
    }
}
