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

import java.util.List;
import java.util.Set;

/**
 * The {@code DISP} parameter: {@code (status,normal,abnormal)}. Omitted subparameters are
 * {@code null}.
 */
public record Disposition(String status, String normal, String abnormal) {

    private static final Set<String> STATUS = Set.of("NEW", "OLD", "SHR", "MOD");
    private static final Set<String> NORMAL = Set.of("DELETE", "KEEP", "PASS", "CATLG", "UNCATLG");
    private static final Set<String> ABNORMAL = Set.of("DELETE", "KEEP", "CATLG", "UNCATLG");

    public static Disposition parse(String value) {
        if (value == null || value.isEmpty()) {
            return new Disposition("NEW", null, null);
        }
        List<String> parts = JclOperands.subparameters(value);
        if (parts.size() > 3) {
            throw new JclException("Invalid DISP: " + value);
        }
        String status = parts.get(0).isEmpty() ? "NEW" : parts.get(0);
        String normal = parts.size() > 1 && !parts.get(1).isEmpty() ? parts.get(1) : null;
        String abnormal = parts.size() > 2 && !parts.get(2).isEmpty() ? parts.get(2) : null;
        if (!STATUS.contains(status)) {
            throw new JclException("Invalid DISP status " + status + ": " + value);
        }
        if (normal != null && !NORMAL.contains(normal)) {
            throw new JclException("Invalid DISP normal disposition " + normal + ": " + value);
        }
        if (abnormal != null && !ABNORMAL.contains(abnormal)) {
            throw new JclException("Invalid DISP abnormal disposition " + abnormal + ": " + value);
        }
        return new Disposition(status, normal, abnormal);
    }

    /** The disposition to apply at step end. */
    public String effective(boolean abend, boolean created) {
        String result = abend && abnormal != null ? abnormal : normal;
        if (result == null) {
            result = created ? "DELETE" : "KEEP";
        }
        return result;
    }
}
