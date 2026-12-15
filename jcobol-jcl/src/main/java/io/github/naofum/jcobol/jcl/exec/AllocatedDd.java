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

import io.github.naofum.jcobol.jcl.JclOperands;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A DD statement allocated for a running step.
 *
 * @param name the ddname
 * @param kind what the DD refers to
 * @param path the local file the program reads or writes; for a concatenation, a copy of all
 *     parts in order
 * @param recordFormat {@code RECFM} from the DD statement, or {@code null}
 * @param recordLength {@code LRECL} from the DD statement, or 0
 * @param lines in-stream data records when every part is in-stream data, otherwise {@code null}
 * @param append true when output is appended ({@code DISP=MOD} on an existing dataset)
 * @param datasetName the cataloged dataset name, or {@code null} for temporary datasets, in-stream
 *     data, DUMMY, SYSOUT, and concatenations
 * @param parameters the parameters of the DD statement after procedure overrides, as coded; for a
 *     concatenation, those of the first DD statement. Parameters that the runner does not use,
 *     such as {@code FCB}, {@code FORMS}, {@code COPIES}, or {@code DEST} on a SYSOUT DD, are kept
 *     here for programs and output writers.
 */
public record AllocatedDd(
        String name,
        Kind kind,
        Path path,
        String recordFormat,
        int recordLength,
        List<String> lines,
        boolean append,
        String datasetName,
        JclOperands parameters) {

    /** What a DD statement refers to. */
    public enum Kind {
        /** A cataloged, passed, or temporary dataset, or a concatenation of datasets. */
        DATASET,
        /** In-stream data ({@code DD *} or {@code DD DATA}). */
        IN_STREAM,
        /** {@code DD DUMMY} or {@code DSN=NULLFILE}: no records on input, output is discarded. */
        DUMMY,
        /** A SYSOUT spool file. */
        SYSOUT
    }

    /** Validates the components and copies {@code lines}. */
    public AllocatedDd {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(parameters, "parameters");
        lines = lines == null ? null : List.copyOf(lines);
    }

    /**
     * Whether the DD statement is {@code DUMMY}.
     *
     * @return true for {@link Kind#DUMMY}
     */
    public boolean dummy() {
        return kind == Kind.DUMMY;
    }

    /**
     * A keyword parameter of the DD statement, as coded.
     *
     * @param key the keyword, such as {@code FCB} or {@code FORMS}
     * @return its value, or empty when the DD statement does not code it
     */
    public Optional<String> parameter(String key) {
        return parameters.value(key);
    }

    /**
     * The output class of a SYSOUT DD statement: the first subparameter of {@code SYSOUT=}.
     *
     * @return the class, such as {@code A} or {@code *}, or empty for other DD statements
     */
    public Optional<String> sysoutClass() {
        return parameters.value("SYSOUT").map(value -> JclOperands.subparameters(value).get(0));
    }
}
