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
package com.github.naofum.jcobol.jcl.exec;

import com.github.naofum.jcobol.jcl.JclException;
import com.github.naofum.jcobol.jcl.JclOperands;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The {@code COND} parameter of {@code JOB} and {@code EXEC} statements.
 *
 * <p>A test {@code (code,operator)} is true when {@code code operator RC} holds; a true test
 * bypasses the step or ends the job.
 *
 * @param tests return code tests, at most eight
 * @param even run the step even after an abnormal end
 * @param only run the step only after an abnormal end
 */
public record Condition(List<Condition.Test> tests, boolean even, boolean only) {

    private static final Set<String> OPERATORS = Set.of("GT", "GE", "EQ", "LT", "LE", "NE");
    private static final int MAX_TESTS = 8;
    private static final int MAX_CODE = 4095;

    /** No tests. */
    public static final Condition NONE = new Condition(List.of(), false, false);

    /**
     * One return code test.
     *
     * @param code the code to compare, 0-4095
     * @param operator {@code GT}, {@code GE}, {@code EQ}, {@code LT}, {@code LE}, or {@code NE}
     * @param step {@code stepname} or {@code stepname.procstep}, or {@code null} for all steps
     */
    public record Test(int code, String operator, String step) {

        /** True when {@code code operator returnCode} holds. */
        public boolean holds(int returnCode) {
            return switch (operator) {
                case "GT" -> code > returnCode;
                case "GE" -> code >= returnCode;
                case "EQ" -> code == returnCode;
                case "LT" -> code < returnCode;
                case "LE" -> code <= returnCode;
                case "NE" -> code != returnCode;
                default -> throw new IllegalStateException(operator);
            };
        }
    }

    public Condition {
        tests = List.copyOf(tests);
    }

    /** Parses {@code COND} of an {@code EXEC} statement. */
    public static Condition parseStep(String value) {
        return parse(value, true);
    }

    /** Parses {@code COND} of a {@code JOB} statement: no step names, no {@code EVEN}/{@code ONLY}. */
    public static Condition parseJob(String value) {
        return parse(value, false);
    }

    private static Condition parse(String value, boolean step) {
        if (value == null || value.isEmpty()) {
            return NONE;
        }
        List<String> items = JclOperands.subparameters(value);
        List<Test> tests = new ArrayList<>();
        boolean even = false;
        boolean only = false;
        if (!items.isEmpty() && isNumber(items.get(0))) {
            tests.add(test(items, value, step));
        } else {
            for (String item : items) {
                if (item.equals("EVEN") || item.equals("ONLY")) {
                    if (!step) {
                        throw new JclException(item + " is not allowed in JOB COND: " + value);
                    }
                    if (even || only) {
                        throw new JclException("COND allows only one of EVEN and ONLY: " + value);
                    }
                    even = item.equals("EVEN");
                    only = item.equals("ONLY");
                } else {
                    tests.add(test(JclOperands.subparameters(item), value, step));
                }
            }
        }
        if (tests.size() + (even || only ? 1 : 0) > MAX_TESTS) {
            throw new JclException("COND allows at most eight tests: " + value);
        }
        return new Condition(tests, even, only);
    }

    private static Test test(List<String> parts, String value, boolean step) {
        if (parts.size() < 2 || parts.size() > (step ? 3 : 2)) {
            throw new JclException("Invalid COND test: " + value);
        }
        if (!isNumber(parts.get(0))) {
            throw new JclException("Invalid COND code: " + value);
        }
        int code = Integer.parseInt(parts.get(0));
        if (code > MAX_CODE) {
            throw new JclException("COND code must be 0-4095: " + value);
        }
        String operator = parts.get(1);
        if (!OPERATORS.contains(operator)) {
            throw new JclException("Invalid COND operator " + operator + ": " + value);
        }
        String stepName = parts.size() == 3 ? parts.get(2) : null;
        if (stepName != null && !stepName.matches("[A-Z@#$][A-Z0-9@#$]{0,7}(\\.[A-Z@#$][A-Z0-9@#$]{0,7})?")) {
            throw new JclException("Invalid COND step name " + stepName + ": " + value);
        }
        return new Test(code, operator, stepName);
    }

    private static boolean isNumber(String text) {
        return !text.isEmpty() && text.length() <= 4 && text.chars().allMatch(Character::isDigit);
    }
}
