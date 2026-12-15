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
package io.github.naofum.jcobol.jcl;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * One step of an expanded job.
 *
 * @param name the job step name, or {@code null} for an unnamed EXEC statement
 * @param procStepName the procedure step name when the step comes from a procedure
 * @param procName the procedure name when the step comes from a procedure
 * @param parameters the EXEC parameters after overrides
 * @param dds the DD statements after overrides and additions
 */
public record JclStep(
        String name,
        String procStepName,
        String procName,
        JclOperands parameters,
        List<JclDd> dds) {

    /** Validates the components and copies {@code dds}. */
    public JclStep {
        Objects.requireNonNull(parameters, "parameters");
        dds = List.copyOf(dds);
    }

    /**
     * The program name from {@code PGM=}.
     *
     * @return the program name, or {@code null} when the step has no {@code PGM=}
     */
    public String program() {
        return parameters.value("PGM").orElse(null);
    }

    /**
     * {@code step.procstep} for a procedure step, otherwise the step name.
     *
     * @return the name shown in messages, empty for an unnamed step
     */
    public String displayName() {
        String step = name == null ? "" : name;
        return procStepName == null ? step : step + "." + procStepName;
    }

    /**
     * The DD statement with a ddname.
     *
     * @param ddname the ddname
     * @return the DD statement, or empty when the step has none with that name
     */
    public Optional<JclDd> dd(String ddname) {
        for (JclDd dd : dds) {
            if (dd.name().equals(ddname)) {
                return Optional.of(dd);
            }
        }
        return Optional.empty();
    }
}
