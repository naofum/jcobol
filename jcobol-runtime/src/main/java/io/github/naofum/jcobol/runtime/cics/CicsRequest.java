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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Framework-neutral request passed to a CICS transaction.
 *
 * @param method HTTP method; {@code null} becomes {@code "POST"}
 * @param path request path; {@code null} becomes {@code "/"}
 * @param headers request headers keyed by name; copied into an immutable map
 * @param body request body; {@code null} becomes an empty array, and the array is copied
 * @param principal authenticated user name; {@code null} becomes an empty string
 * @param sessionId session identifier for pseudo-conversational state; {@code null} becomes an empty string
 * @param attributes additional request attributes; copied into an immutable map
 */
public record CicsRequest(
        String method,
        String path,
        Map<String, List<String>> headers,
        byte[] body,
        String principal,
        String sessionId,
        Map<String, Object> attributes) {

    /** Creates a request, normalizing {@code null} components and copying mutable values. */
    public CicsRequest {
        method = method == null ? "POST" : method;
        path = path == null ? "/" : path;
        Map<String, List<String>> copied = new LinkedHashMap<>();
        if (headers != null) {
            headers.forEach((name, values) ->
                    copied.put(name, List.copyOf(values)));
        }
        headers = Map.copyOf(copied);
        body = body == null ? new byte[0] : body.clone();
        principal = principal == null ? "" : principal;
        sessionId = sessionId == null ? "" : sessionId;
        attributes = attributes == null ? Map.of() : Map.copyOf(attributes);
    }

    /**
     * Returns a copy of the request body.
     *
     * @return the body bytes
     */
    @Override
    public byte[] body() {
        return body.clone();
    }

    /**
     * Returns the request body decoded as UTF-8.
     *
     * @return the body text
     */
    public String bodyText() {
        return new String(body, java.nio.charset.StandardCharsets.UTF_8);
    }

    /**
     * Returns the first header value, or null when absent.
     *
     * @param name header name, matched case-insensitively
     * @return the first value of the header, or {@code null} when absent
     */
    public String header(String name) {
        for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
            if (entry.getKey().equalsIgnoreCase(name)) {
                return entry.getValue().isEmpty()
                        ? null : entry.getValue().get(0);
            }
        }
        return null;
    }

    /**
     * Returns a new request builder.
     *
     * @return a builder with method {@code POST} and path {@code /}
     */
    public static Builder builder() {
        return new Builder();
    }

    /** Builder for {@link CicsRequest}. */
    public static final class Builder {
        private String method = "POST";
        private String path = "/";
        private final Map<String, List<String>> headers = new LinkedHashMap<>();
        private byte[] body = new byte[0];
        private String principal = "";
        private String sessionId = "";
        private final Map<String, Object> attributes = new LinkedHashMap<>();

        /** Creates a builder with method {@code POST} and path {@code /}. */
        public Builder() {
        }

        /**
         * Sets the HTTP method.
         *
         * @param method HTTP method
         * @return this builder
         */
        public Builder method(String method) {
            this.method = method;
            return this;
        }

        /**
         * Sets the request path.
         *
         * @param path request path
         * @return this builder
         */
        public Builder path(String path) {
            this.path = path;
            return this;
        }

        /**
         * Adds a header value, keeping any existing values for the name.
         *
         * @param name header name
         * @param value header value
         * @return this builder
         */
        public Builder header(String name, String value) {
            headers.computeIfAbsent(name, key -> new ArrayList<>()).add(value);
            return this;
        }

        /**
         * Sets the request body. The array is copied.
         *
         * @param body body bytes; {@code null} sets an empty body
         * @return this builder
         */
        public Builder body(byte[] body) {
            this.body = body == null ? new byte[0] : body.clone();
            return this;
        }

        /**
         * Sets the request body to UTF-8 encoded text.
         *
         * @param body body text; {@code null} sets an empty body
         * @return this builder
         */
        public Builder body(String body) {
            return body(body == null ? new byte[0]
                    : body.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }

        /**
         * Sets the authenticated user name.
         *
         * @param principal user name
         * @return this builder
         */
        public Builder principal(String principal) {
            this.principal = principal;
            return this;
        }

        /**
         * Sets the session identifier.
         *
         * @param sessionId session identifier
         * @return this builder
         */
        public Builder sessionId(String sessionId) {
            this.sessionId = sessionId;
            return this;
        }

        /**
         * Sets a request attribute.
         *
         * @param name attribute name
         * @param value attribute value
         * @return this builder
         */
        public Builder attribute(String name, Object value) {
            attributes.put(name, value);
            return this;
        }

        /**
         * Builds the request.
         *
         * @return a new request with the configured values
         */
        public CicsRequest build() {
            return new CicsRequest(
                    method, path, headers, body, principal, sessionId,
                    attributes);
        }
    }
}
