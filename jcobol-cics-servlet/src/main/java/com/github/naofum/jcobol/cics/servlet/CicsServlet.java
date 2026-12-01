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
package com.github.naofum.jcobol.cics.servlet;

import com.github.naofum.jcobol.runtime.cics.CicsApplication;
import com.github.naofum.jcobol.runtime.cics.CicsJson;
import com.github.naofum.jcobol.runtime.cics.CicsRequest;
import com.github.naofum.jcobol.runtime.cics.CicsResponse;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/** Jakarta Servlet adapter for generated EXEC CICS programs. */
public final class CicsServlet extends HttpServlet {

    public static final String APPLICATION_ATTRIBUTE =
            "com.github.naofum.jcobol.cics.application";

    private CicsApplication application;
    private int maxBodyBytes = 1_048_576;

    public CicsServlet() {
    }

    public CicsServlet(CicsApplication application) {
        this.application = application;
    }

    public void setApplication(CicsApplication application) {
        this.application = application;
    }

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
