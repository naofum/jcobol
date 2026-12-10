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
package com.github.naofum.jcobol.jcl;

import java.util.List;
import java.util.Objects;

/**
 * A DD statement of an expanded step, with its concatenated DD statements.
 *
 * @param name the ddname
 * @param parts the named DD statement followed by unnamed concatenated ones
 */
public record JclDd(String name, List<Part> parts) {

    /** One DD statement of a concatenation. */
    public record Part(JclOperands parameters, List<String> data) {

        public Part {
            Objects.requireNonNull(parameters, "parameters");
            data = List.copyOf(data);
        }
    }

    public JclDd {
        Objects.requireNonNull(name, "name");
        parts = List.copyOf(parts);
        if (parts.isEmpty()) {
            throw new IllegalArgumentException("A DD needs at least one statement");
        }
    }

    /** The parameters of the named (first) DD statement. */
    public JclOperands parameters() {
        return parts.get(0).parameters();
    }

    /** In-stream data of the named DD statement. */
    public List<String> data() {
        return parts.get(0).data();
    }
}
