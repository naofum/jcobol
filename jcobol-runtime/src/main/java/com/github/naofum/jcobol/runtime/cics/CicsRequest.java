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
package com.github.naofum.jcobol.runtime.cics;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Framework-neutral request passed to a CICS transaction. */
public record CicsRequest(
        String method,
        String path,
        Map<String, List<String>> headers,
        byte[] body,
        String principal,
        String sessionId,
        Map<String, Object> attributes) {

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

    @Override
    public byte[] body() {
        return body.clone();
    }

    public String bodyText() {
        return new String(body, java.nio.charset.StandardCharsets.UTF_8);
    }

    /** Returns the first header value, or null when absent. */
    public String header(String name) {
        for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
            if (entry.getKey().equalsIgnoreCase(name)) {
                return entry.getValue().isEmpty()
                        ? null : entry.getValue().get(0);
            }
        }
        return null;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private String method = "POST";
        private String path = "/";
        private final Map<String, List<String>> headers = new LinkedHashMap<>();
        private byte[] body = new byte[0];
        private String principal = "";
        private String sessionId = "";
        private final Map<String, Object> attributes = new LinkedHashMap<>();

        public Builder method(String method) {
            this.method = method;
            return this;
        }

        public Builder path(String path) {
            this.path = path;
            return this;
        }

        public Builder header(String name, String value) {
            headers.computeIfAbsent(name, key -> new ArrayList<>()).add(value);
            return this;
        }

        public Builder body(byte[] body) {
            this.body = body == null ? new byte[0] : body.clone();
            return this;
        }

        public Builder body(String body) {
            return body(body == null ? new byte[0]
                    : body.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }

        public Builder principal(String principal) {
            this.principal = principal;
            return this;
        }

        public Builder sessionId(String sessionId) {
            this.sessionId = sessionId;
            return this;
        }

        public Builder attribute(String name, Object value) {
            attributes.put(name, value);
            return this;
        }

        public CicsRequest build() {
            return new CicsRequest(
                    method, path, headers, body, principal, sessionId,
                    attributes);
        }
    }
}
