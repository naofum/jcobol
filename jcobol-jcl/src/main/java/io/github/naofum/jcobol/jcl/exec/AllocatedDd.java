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

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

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
 */
public record AllocatedDd(
        String name,
        Kind kind,
        Path path,
        String recordFormat,
        int recordLength,
        List<String> lines,
        boolean append,
        String datasetName) {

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
}
