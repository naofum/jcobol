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

/**
 * A job after procedure expansion.
 *
 * @param name the job name
 * @param parameters the JOB statement parameters
 * @param jobLib the {@code JOBLIB} DD, or {@code null}
 * @param steps the steps in execution order
 * @param listing the expanded JCL listing, one line per element
 * @param messages statement messages such as {@code IEF653I}, with statement numbers
 */
public record JclJob(
        String name,
        JclOperands parameters,
        JclDd jobLib,
        List<JclStep> steps,
        List<String> listing,
        List<String> messages) {

    /** Validates the components and copies the lists. */
    public JclJob {
        Objects.requireNonNull(parameters, "parameters");
        steps = List.copyOf(steps);
        listing = List.copyOf(listing);
        messages = List.copyOf(messages);
    }
}
