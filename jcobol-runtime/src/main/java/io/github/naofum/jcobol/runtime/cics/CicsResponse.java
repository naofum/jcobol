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
package io.github.naofum.jcobol.runtime.cics;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** HTTP response produced by a CICS transaction. */
public final class CicsResponse {

    private int status = 200;
    private final Map<String, List<String>> headers = new LinkedHashMap<>();
    private final ByteArrayOutputStream body = new ByteArrayOutputStream();

    /** Creates an empty response with status 200. */
    public CicsResponse() {
    }

    /**
     * Returns the HTTP status code.
     *
     * @return the status code; 200 by default
     */
    public int status() {
        return status;
    }

    /**
     * Sets the HTTP status code.
     *
     * @param status the status code, from 100 to 599
     * @throws IllegalArgumentException if the status is outside 100 to 599
     */
    public void setStatus(int status) {
        if (status < 100 || status > 599) {
            throw new IllegalArgumentException("Invalid HTTP status: " + status);
        }
        this.status = status;
    }

    /**
     * Returns the response headers.
     *
     * @return the live, modifiable header map keyed by header name
     */
    public Map<String, List<String>> headers() {
        return headers;
    }

    /**
     * Adds a header value, keeping any existing values for the name.
     *
     * @param name header name
     * @param value header value
     */
    public void addHeader(String name, String value) {
        headers.computeIfAbsent(name, key -> new ArrayList<>()).add(value);
    }

    /**
     * Sets a header to a single value, replacing existing values for the same name.
     *
     * @param name header name (matched case-sensitively)
     * @param value header value
     */
    public void setHeader(String name, String value) {
        List<String> values = new ArrayList<>();
        values.add(value);
        headers.put(name, values);
    }

    /**
     * Returns the first value of a header, matching the name case-insensitively.
     *
     * @param name header name
     * @return the first non-empty header's first value, or {@code null} when absent
     */
    public String header(String name) {
        for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
            if (entry.getKey().equalsIgnoreCase(name)
                    && !entry.getValue().isEmpty()) {
                return entry.getValue().get(0);
            }
        }
        return null;
    }

    /**
     * Appends bytes to the body.
     *
     * @param bytes bytes to append; {@code null} is ignored
     */
    public void write(byte[] bytes) {
        if (bytes != null && bytes.length > 0) {
            body.writeBytes(bytes);
        }
    }

    /**
     * Appends UTF-8 encoded text to the body.
     *
     * @param text text to append; {@code null} is ignored
     */
    public void write(String text) {
        write(text == null ? new byte[0]
                : text.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Returns whether any body content has been written.
     *
     * @return {@code true} if the body is not empty
     */
    public boolean hasBody() {
        return body.size() > 0;
    }

    /**
     * Returns a copy of the body.
     *
     * @return the body bytes
     */
    public byte[] body() {
        return body.toByteArray();
    }

    /**
     * Returns the body decoded as UTF-8.
     *
     * @return the body text
     */
    public String bodyText() {
        return body.toString(StandardCharsets.UTF_8);
    }

    /**
     * Replaces the body with the given bytes.
     *
     * @param bytes new body bytes; {@code null} clears the body
     */
    public void setBody(byte[] bytes) {
        body.reset();
        write(bytes);
    }

    /**
     * Replaces the body with UTF-8 encoded text.
     *
     * @param text new body text; {@code null} clears the body
     */
    public void setBody(String text) {
        body.reset();
        write(text);
    }
}
