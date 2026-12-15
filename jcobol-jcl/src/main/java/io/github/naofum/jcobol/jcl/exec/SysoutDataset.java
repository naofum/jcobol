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

import java.nio.charset.Charset;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;

/**
 * A SYSOUT dataset of a finished job, as given to a {@link SysoutWriter}.
 *
 * @param jobName the job name
 * @param jobId the job identifier, such as {@code JOB00001}
 * @param stepName the step name, {@code procstep.stepname} for a procedure step
 * @param ddName the DD name, or the spool name ({@code SYSOUT}, {@code STDOUT}, {@code STDERR})
 *     for output without a DD statement
 * @param sysoutClass the output class; {@code SYSOUT=*} and output without a DD statement have
 *     the {@code MSGCLASS} of the job (default {@code A})
 * @param path the spool file in the job directory
 * @param recordFormat the record format from the DD statement or reported by the program that
 *     wrote it, such as {@code FBA}, or {@code null} when unknown
 * @param recordLength the record length, or 0 when unknown
 * @param charset the charset of the records: the data charset of the job for records that
 *     programs write through a DD statement, UTF-8 for messages and {@code DISPLAY} output
 * @param parameters the parameters of the DD statement, such as {@code FCB}, {@code FORMS}, or
 *     {@code COPIES}; empty for output without a DD statement
 */
public record SysoutDataset(
        String jobName,
        String jobId,
        String stepName,
        String ddName,
        String sysoutClass,
        Path path,
        String recordFormat,
        int recordLength,
        Charset charset,
        JclOperands parameters) {

    /** Validates the components. */
    public SysoutDataset {
        Objects.requireNonNull(jobName, "jobName");
        Objects.requireNonNull(jobId, "jobId");
        Objects.requireNonNull(stepName, "stepName");
        Objects.requireNonNull(ddName, "ddName");
        Objects.requireNonNull(sysoutClass, "sysoutClass");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(charset, "charset");
        Objects.requireNonNull(parameters, "parameters");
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
     * The form name: {@code FORMS=}, else the third subparameter of {@code SYSOUT=(class,,form)}.
     *
     * @return the form name, or empty for the standard form
     */
    public Optional<String> forms() {
        Optional<String> forms = parameters.value("FORMS");
        if (forms.isPresent()) {
            return forms;
        }
        return parameters.value("SYSOUT").map(JclOperands::subparameters)
                .filter(values -> values.size() > 2 && !values.get(2).isEmpty())
                .map(values -> values.get(2));
    }

    /**
     * The number of copies from {@code COPIES=n} or {@code COPIES=(n,...)}.
     *
     * @return the copies, at least 1
     */
    public int copies() {
        return parameters.value("COPIES").map(value -> {
            try {
                return Math.max(1, Integer.parseInt(JclOperands.subparameters(value).get(0)));
            } catch (NumberFormatException e) {
                return 1;
            }
        }).orElse(1);
    }

    /**
     * A file next to the spool file, for the output of a writer.
     *
     * @param extension the file extension without the dot, such as {@code pdf}
     * @return {@code <spool file>.<extension>}
     */
    public Path outputPath(String extension) {
        return path.resolveSibling(path.getFileName() + "." + extension);
    }
}
