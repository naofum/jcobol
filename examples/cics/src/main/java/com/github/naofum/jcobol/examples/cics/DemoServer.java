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
package com.github.naofum.jcobol.examples.cics;

import com.github.naofum.jcobol.cics.servlet.CicsServlet;
import com.github.naofum.jcobol.runtime.CobolRuntime;
import com.github.naofum.jcobol.runtime.cics.CicsApplication;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.eclipse.jetty.ee11.servlet.ServletContextHandler;
import org.eclipse.jetty.ee11.servlet.ServletHolder;
import org.eclipse.jetty.ee11.servlet.SessionHandler;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;

import java.io.IOException;
import java.io.InputStream;

/** Embedded Jetty demo for the EXEC CICS JSON profile. */
public final class DemoServer {

    private DemoServer() {
    }

    public static void main(String[] args) throws Exception {
        int port = Integer.parseInt(
                System.getProperty("demo.port", "8080"));
        String host = System.getProperty("demo.host", "127.0.0.1");
        CicsApplication application = CicsApplication.builder()
                .program("CICSDEMO", () -> CobolRuntime.load("CICSDEMO"))
                .defaultTransaction("CICSDEMO")
                .build();

        Server server = new Server();
        ServerConnector connector = new ServerConnector(server);
        connector.setHost(host);
        connector.setPort(port);
        server.addConnector(connector);
        ServletContextHandler context = new ServletContextHandler();
        context.setContextPath("/");
        context.setSessionHandler(new SessionHandler());
        context.addServlet(new ServletHolder(new PageServlet()), "/");
        context.addServlet(new ServletHolder(new PageServlet()), "/index.html");
        context.addServlet(
                new ServletHolder(new CicsServlet(application)), "/cics/*");
        server.setHandler(context);
        server.setStopAtShutdown(true);
        server.start();

        String displayHost = host.equals("0.0.0.0") || host.equals("::")
                ? "localhost" : host;
        System.out.println("JCOBOL CICS demo: http://" + displayHost + ":"
                + port + "/");
        System.out.println("API: POST http://" + displayHost + ":" + port
                + "/cics/demo");
        server.join();
    }

    private static final class PageServlet extends HttpServlet {

        private final byte[] page;

        private PageServlet() throws IOException {
            try (InputStream input = DemoServer.class
                    .getResourceAsStream("/web/index.html")) {
                if (input == null) {
                    throw new IOException("web/index.html not found");
                }
                page = input.readAllBytes();
            }
        }

        @Override
        protected void doGet(
                HttpServletRequest request,
                HttpServletResponse response) throws IOException {
            response.setStatus(HttpServletResponse.SC_OK);
            response.setContentType("text/html; charset=UTF-8");
            response.setContentLength(page.length);
            response.getOutputStream().write(page);
        }
    }
}
