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
package io.github.naofum.jcobol.cics.servlet;

import io.github.naofum.jcobol.runtime.cics.CicsResponse;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/** Writes a CICS response to a Jakarta Servlet response. */
public final class CicsResponses {

    private CicsResponses() {
    }

    /**
     * Copies the status, headers, and body of a CICS response to a servlet response.
     * {@code Content-Length} headers are not copied.
     *
     * @param source the CICS response
     * @param target the servlet response
     * @throws IOException if the body cannot be written
     */
    public static void write(
            CicsResponse source, HttpServletResponse target) throws IOException {
        target.setStatus(source.status());
        for (Map.Entry<String, List<String>> header
                : source.headers().entrySet()) {
            if (header.getKey().equalsIgnoreCase("Content-Length")) {
                continue;
            }
            for (String value : header.getValue()) {
                target.addHeader(header.getKey(), value);
            }
        }
        byte[] body = source.body();
        if (body.length > 0) {
            target.getOutputStream().write(body);
        }
    }
}
