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

import io.github.naofum.jcobol.runtime.cics.CicsRequest;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

import java.io.IOException;
import java.security.Principal;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Converts a Jakarta Servlet request to a framework-neutral CICS request. */
public final class CicsRequests {

    private CicsRequests() {
    }

    /**
     * Converts a servlet request using the default body limit of 1 MiB (1,048,576 bytes).
     *
     * @param request the servlet request
     * @return the CICS request
     * @throws IOException if the body cannot be read
     * @throws RequestBodyTooLargeException if the body exceeds the default limit
     */
    public static CicsRequest from(HttpServletRequest request) throws IOException {
        return from(request, 1_048_576);
    }

    /**
     * Converts a servlet request, copying its method, URI, headers, body, user principal name, and
     * session ID. An HTTP session is created if the request has none.
     *
     * @param request the servlet request
     * @param maxBodyBytes the maximum number of request body bytes to accept
     * @return the CICS request
     * @throws IOException if the body cannot be read
     * @throws RequestBodyTooLargeException if the body exceeds {@code maxBodyBytes}
     */
    public static CicsRequest from(
            HttpServletRequest request, int maxBodyBytes) throws IOException {
        Map<String, List<String>> headers = new LinkedHashMap<>();
        Enumeration<String> names = request.getHeaderNames();
        if (names != null) {
            while (names.hasMoreElements()) {
                String name = names.nextElement();
                Enumeration<String> values = request.getHeaders(name);
                List<String> collected = new ArrayList<>();
                if (values != null) {
                    while (values.hasMoreElements()) {
                        collected.add(values.nextElement());
                    }
                }
                headers.put(name, collected);
            }
        }
        byte[] body = request.getInputStream().readNBytes(maxBodyBytes + 1);
        if (body.length > maxBodyBytes) {
            throw new RequestBodyTooLargeException(maxBodyBytes);
        }
        Principal principal = request.getUserPrincipal();
        HttpSession session = request.getSession(false);
        if (session == null) {
            session = request.getSession(true);
        }
        String sessionId = session == null ? "" : session.getId();
        return new CicsRequest(
                request.getMethod(),
                request.getRequestURI(),
                headers,
                body,
                principal == null ? "" : principal.getName(),
                sessionId,
                Map.of());
    }

    /** Raised when a request body exceeds the configured limit. */
    public static final class RequestBodyTooLargeException extends IOException {
        /** The configured body limit in bytes. */
        private final int maxBodyBytes;

        /**
         * Creates an exception for the given body limit.
         *
         * @param maxBodyBytes the configured body limit in bytes
         */
        public RequestBodyTooLargeException(int maxBodyBytes) {
            super("Request body exceeds " + maxBodyBytes + " bytes");
            this.maxBodyBytes = maxBodyBytes;
        }

        /**
         * Returns the configured body limit.
         *
         * @return the body limit in bytes
         */
        public int maxBodyBytes() {
            return maxBodyBytes;
        }
    }
}
