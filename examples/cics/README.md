# JCOBOL CICS Demo

A small browser demo for the `EXEC CICS` JSON profile, running on embedded Jetty.
For the full profile, see the [EXEC CICS guide](../../docs/cics.md).

- Browser UI: `http://localhost:8080/`
- CICS endpoint: `POST /cics/demo`
- COBOL program: `CICSDEMO` (`src/main/cobol/CICSDEMO.cob`)
- Compiled with the `com.github.naofum.jcobol` Gradle plugin
- Embedded Jetty 12 (Jakarta EE 11 / Servlet 6.1)

## Run

From the repository root:

```powershell
.\gradlew.bat -p examples\cics run
```

macOS / Linux:

```bash
./gradlew -p examples/cics run
```

The first run downloads Jetty and other dependencies. Open <http://localhost:8080/> in your browser.

To use a different port:

```powershell
.\gradlew.bat -p examples\cics run -PdemoPort=8081
```

The demo binds to `127.0.0.1` by default. To expose it on another interface
(for example in a container), set `-PdemoHost=0.0.0.0`. The demo has no
authentication or TLS; do not expose it to an untrusted network.

Stop the server with `Ctrl+C`.

## What the demo shows

1. Enter a name and submit the form.
2. The COBOL program `CICSDEMO` handles the JSON request.
3. The page displays the greeting and the number of requests in this session.
4. The demo displays the `X-CICS-Taskid` and `X-CICS-Duration-Ms` trace headers.

The counter is stored in the session-scoped TS queue `DEMOCOUNT`; it increases
each time the same browser session submits the form.

## Calling the API directly

```powershell
$session = New-Object Microsoft.PowerShell.Commands.WebRequestSession
Invoke-WebRequest `
    -Uri http://localhost:8080/cics/demo `
    -Method Post `
    -ContentType application/json `
    -Body '{"name":"Alice"}' `
    -WebSession $session `
    -UseBasicParsing
```

Response:

```json
{"message":"Hello, Alice","count":1}
```

Second request in the same session:

```json
{"message":"Hello, Bob","count":2}
```

## Files

| File | Purpose |
|---|---|
| `build.gradle.kts` | Gradle plugin, Jetty, and application configuration |
| `settings.gradle.kts` | Includes the repository as a composite build |
| `src/main/cobol/CICSDEMO.cob` | CICS JSON program with a TS queue counter |
| `src/main/cobol/CICSHELLO.cob` | Simpler Hello World sample (not used by the demo server) |
| `src/main/java/.../DemoServer.java` | Starts Jetty, registers `CicsServlet`, serves the HTML page |
| `src/main/resources/web/index.html` | Browser UI |

`settings.gradle.kts` uses `includeBuild("../..")`, so the demo uses the
repository's plugin, runtime, and CICS servlet directly; no Maven publication is
required.

## How it works

```text
Browser
  └─ POST /cics/demo  {"name":"Alice"}
       └─ CicsServlet
            └─ CicsApplication (transaction: CICSDEMO)
                 └─ CICSDEMO (generated COBOL)
                      ├─ GET CONTAINER('name')
                      ├─ READQ/WRITEQ TS QUEUE('DEMOCOUNT')
                      └─ PUT CONTAINER('message' / 'count')
```

`CicsApplication` scopes SQL, CALL state, and standard streams to each request,
serializes requests for the same session, and runs different sessions in
parallel.
