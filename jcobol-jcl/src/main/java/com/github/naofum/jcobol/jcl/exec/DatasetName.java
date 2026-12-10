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

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A parsed {@code DSN} value.
 *
 * @param name the dataset name without member or generation; for a temporary dataset, the name
 *     after {@code &&}; for a backward reference, the referenced {@code step[.procstep].ddname}
 * @param member the PDS member, or {@code null}
 * @param generation the relative GDG generation, or {@code null}
 * @param temporary true for {@code &&NAME} and {@code &NAME}
 * @param backwardReference true for {@code *.step.ddname}
 */
public record DatasetName(
        String name, String member, Integer generation, boolean temporary, boolean backwardReference) {

    private static final String QUALIFIER = "[A-Z@#$][A-Z0-9@#$-]{0,7}";
    private static final String SIMPLE = "[A-Z@#$][A-Z0-9@#$]{0,7}";
    private static final Pattern PERMANENT = Pattern.compile(
            "(" + QUALIFIER + "(?:\\." + QUALIFIER + ")*)(?:\\((?:(" + SIMPLE + ")|([+-]?[0-9]{1,3}))\\))?");
    private static final Pattern TEMPORARY = Pattern.compile(
            "&&?(" + SIMPLE + ")(?:\\((" + SIMPLE + ")\\))?");
    private static final Pattern REFERENCE = Pattern.compile(
            "\\*\\.(" + SIMPLE + "(?:\\." + SIMPLE + "){1,2})");
    private static final int MAX_LENGTH = 44;

    public static DatasetName parse(String value) {
        Matcher matcher = REFERENCE.matcher(value);
        if (matcher.matches()) {
            return new DatasetName(matcher.group(1), null, null, false, true);
        }
        matcher = TEMPORARY.matcher(value);
        if (matcher.matches()) {
            return new DatasetName(matcher.group(1), matcher.group(2), null, true, false);
        }
        matcher = PERMANENT.matcher(value);
        if (matcher.matches() && matcher.group(1).length() <= MAX_LENGTH) {
            Integer generation = matcher.group(3) == null ? null : Integer.valueOf(matcher.group(3));
            return new DatasetName(matcher.group(1), matcher.group(2), generation, false, false);
        }
        throw new JclException("Invalid dataset name: " + value);
    }
}
