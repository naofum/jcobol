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

import io.github.naofum.jcobol.runtime.cics.CicsApplication;
import io.github.naofum.jcobol.runtime.cics.CicsJson;
import io.github.naofum.jcobol.runtime.cics.CicsRequest;
import io.github.naofum.jcobol.runtime.cics.CicsResponse;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/** Jakarta Servlet adapter for generated EXEC CICS programs. */
public final class CicsServlet extends HttpServlet {

    /** Servlet context attribute name from which {@link #init()} reads the {@link CicsApplication}. */
    public static final String APPLICATION_ATTRIBUTE =
            "io.github.naofum.jcobol.cics.application";

    /** The application that handles requests. */
    private CicsApplication application;
    /** The maximum accepted request body size in bytes. */
    private int maxBodyBytes = 1_048_576;

    /**
     * Creates a servlet whose application is set later with {@link #setApplication} or read from
     * the {@link #APPLICATION_ATTRIBUTE} servlet context attribute.
     */
    public CicsServlet() {
    }

    /**
     * Creates a servlet for the given application.
     *
     * @param application the application that handles requests
     */
    public CicsServlet(CicsApplication application) {
        this.application = application;
    }

    /**
     * Sets the application that handles requests.
     *
     * @param application the application
     */
    public void setApplication(CicsApplication application) {
        this.application = application;
    }

    /**
     * Sets the maximum request body size. Larger requests are rejected with HTTP 413 and the error
     * code {@code LENGERR}. The default is 1 MiB (1,048,576 bytes).
     *
     * @param maxBodyBytes the maximum body size in bytes
     */
    public void setMaxBodyBytes(int maxBodyBytes) {
        this.maxBodyBytes = maxBodyBytes;
    }

    @Override
    public void init() throws ServletException {
        if (application == null) {
            Object attribute = getServletContext()
                    .getAttribute(APPLICATION_ATTRIBUTE);
            if (attribute instanceof CicsApplication configured) {
                application = configured;
            }
        }
        if (application == null) {
            throw new ServletException(
                    "CicsApplication is not configured");
        }
    }

    @Override
    protected void service(
            HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        try {
            CicsRequest cicsRequest =
                    CicsRequests.from(request, maxBodyBytes);
            CicsResponse cicsResponse = application.handle(cicsRequest);
            CicsResponses.write(cicsResponse, response);
        } catch (CicsRequests.RequestBodyTooLargeException e) {
            writeError(response, 413, "LENGERR", e.getMessage());
        } catch (RuntimeException e) {
            writeError(response, 500, "ERROR", e.getMessage());
        }
    }

    private static void writeError(
            HttpServletResponse response,
            int status,
            String code,
            String message) throws IOException {
        CicsResponse error = new CicsResponse();
        error.setStatus(status);
        error.setHeader("Content-Type", "application/json; charset=UTF-8");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", code);
        body.put("message", message == null ? "" : message);
        error.setBody(CicsJson.writeObject(body));
        CicsResponses.write(error, response);
    }
}
