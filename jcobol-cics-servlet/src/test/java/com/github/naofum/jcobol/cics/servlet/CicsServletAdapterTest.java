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

import com.github.naofum.jcobol.runtime.cics.CicsRequest;
import com.github.naofum.jcobol.runtime.cics.CicsResponse;
import com.github.naofum.jcobol.runtime.cics.CicsApplication;
import com.github.naofum.jcobol.runtime.CobolProgram;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.WriteListener;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class CicsServletAdapterTest {

    @Test
    void servletWritesCicsResponse() throws Exception {
        CobolProgram program = new CobolProgram() {
            @Override
            public void run() {
            }

            @Override
            public void set(String fieldName, Object value) {
            }

            @Override
            public Object get(String fieldName) {
                return null;
            }

            @Override
            public byte[] getBytes(String fieldName) {
                return new byte[0];
            }

            @Override
            public void setBytes(String fieldName, byte[] value) {
            }

            @Override
            public <T> T call(String entryPoint, Object... args) {
                return null;
            }
        };
        CicsApplication application = CicsApplication.builder()
                .program("T1", () -> program)
                .defaultTransaction("T1")
                .build();
        CicsServlet servlet = new CicsServlet(application);

        CapturedResponse captured = new CapturedResponse();
        servlet.service(
                request("{}", "session-2", null), captured.proxy());

        assertThat(captured.status).isEqualTo(200);
    }

    @Test
    void convertsServletRequestAndResponse() throws Exception {
        HttpServletRequest request = request(
                "{\"name\":\"Alice\"}", "session-1", "ALICE");
        CicsRequest cicsRequest = CicsRequests.from(request);
        assertThat(cicsRequest.method()).isEqualTo("POST");
        assertThat(cicsRequest.path()).isEqualTo("/cics/test");
        assertThat(cicsRequest.header("Content-Type"))
                .isEqualTo("application/json");
        assertThat(cicsRequest.bodyText()).isEqualTo("{\"name\":\"Alice\"}");
        assertThat(cicsRequest.principal()).isEqualTo("ALICE");
        assertThat(cicsRequest.sessionId()).isEqualTo("session-1");

        CicsResponse source = new CicsResponse();
        source.setStatus(201);
        source.setHeader("Content-Type", "application/json");
        source.setBody("{\"ok\":true}");

        CapturedResponse captured = new CapturedResponse();
        CicsResponses.write(source, captured.proxy());
        assertThat(captured.status).isEqualTo(201);
        assertThat(captured.header("Content-Type"))
                .isEqualTo("application/json");
        assertThat(captured.body.toString(StandardCharsets.UTF_8))
                .isEqualTo("{\"ok\":true}");
    }

    private static HttpServletRequest request(
            String body, String sessionId, String principal) {
        Map<String, List<String>> headers = new LinkedHashMap<>();
        headers.put("Content-Type",
                List.of("application/json"));
        HttpSession session = (HttpSession) Proxy.newProxyInstance(
                CicsServletAdapterTest.class.getClassLoader(),
                new Class<?>[] {HttpSession.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getId" -> sessionId;
                    case "toString" -> "session";
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> null;
                });
        ByteArrayInputStream input = new ByteArrayInputStream(
                body.getBytes(StandardCharsets.UTF_8));
        return (HttpServletRequest) Proxy.newProxyInstance(
                CicsServletAdapterTest.class.getClassLoader(),
                new Class<?>[] {HttpServletRequest.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getMethod" -> "POST";
                    case "getRequestURI" -> "/cics/test";
                    case "getHeaderNames" -> Collections.enumeration(
                            headers.keySet());
                    case "getHeaders" -> Collections.enumeration(
                            headers.getOrDefault(args[0], List.of()));
                    case "getHeader" -> headers.getOrDefault(
                            args[0], List.of()).stream().findFirst().orElse(null);
                    case "getInputStream" -> new ServletInputStream() {
                        @Override
                        public int read() {
                            return input.read();
                        }

                        @Override
                        public boolean isFinished() {
                            return input.available() == 0;
                        }

                        @Override
                        public boolean isReady() {
                            return true;
                        }

                        @Override
                        public void setReadListener(ReadListener listener) {
                        }
                    };
                    case "getUserPrincipal" -> principal == null
                            ? null
                            : (java.security.Principal) () -> principal;
                    case "getSession" -> session;
                    case "toString" -> "request";
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> null;
                });
    }

    private static final class CapturedResponse {
        private int status;
        private final Map<String, List<String>> headers =
                new LinkedHashMap<>();
        private final ByteArrayOutputStream body = new ByteArrayOutputStream();

        private HttpServletResponse proxy() {
            return (HttpServletResponse) Proxy.newProxyInstance(
                    CicsServletAdapterTest.class.getClassLoader(),
                    new Class<?>[] {HttpServletResponse.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "setStatus" -> {
                            status = (int) args[0];
                            yield null;
                        }
                        case "addHeader" -> {
                            headers.computeIfAbsent(
                                    (String) args[0], key -> new ArrayList<>())
                                    .add((String) args[1]);
                            yield null;
                        }
                        case "getOutputStream" -> new ServletOutputStream() {
                            @Override
                            public void write(int value) {
                                body.write(value);
                            }

                            @Override
                            public boolean isReady() {
                                return true;
                            }

                            @Override
                            public void setWriteListener(WriteListener listener) {
                            }
                        };
                        case "toString" -> "response";
                        case "hashCode" -> System.identityHashCode(proxy);
                        case "equals" -> proxy == args[0];
                        default -> null;
                    });
        }

        private String header(String name) {
            List<String> values = headers.get(name);
            return values == null || values.isEmpty() ? null : values.get(0);
        }
    }
}
