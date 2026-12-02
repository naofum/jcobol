# EXEC CICS JSON Profile Guide

JCOBOL implements a small, HTTP-native `EXEC CICS` profile. It is **not** a CICS transaction manager or a terminal emulator: one HTTP request is treated as one transaction, and COBOL programs exchange data through JSON-backed containers.

The profile is useful for:

- exposing existing COBOL business logic as JSON APIs
- prototyping CICS-style program flows on the JVM
- running batch-style COBOL with a request/response wrapper

## Quick start

A complete browser demo is available in [`examples/cics`](../examples/cics/README.md):

```bash
./gradlew -p examples/cics run
```

Open <http://localhost:8080/>. The demo calls a COBOL program with a JSON request and displays the response, trace headers, and a session-scoped TS queue counter.

## Architecture

```text
Browser / HTTP client
  └─ POST /cics/demo  {"name":"Alice"}
       └─ CicsServlet (Jakarta Servlet)
            └─ CicsApplication
                 ├─ transaction selection (X-CICS-Transid / session / default)
                 ├─ session store
                 └─ COBOL program (CICSDEMO)
                      ├─ GET/PUT CONTAINER
                      ├─ READQ/WRITEQ/DELETEQ TS
                      └─ RETURN / LINK / XCTL
```

Relevant modules:

| Module | Role |
|---|---|
| `jcobol-compiler` | Parses `EXEC CICS`, generates Java calls to `CicsRuntime` |
| `jcobol-runtime` | `CicsApplication`, `CicsTransaction`, `CicsRuntime`, sessions, JSON |
| `jcobol-cics-servlet` | `CicsServlet` Jakarta Servlet adapter |

## Servlet setup

```java
CicsApplication application = CicsApplication.builder()
        .program("HELLO", () -> CobolRuntime.load("CICSHELLO"))
        .defaultTransaction("HELLO")
        .build();

CicsServlet servlet = new CicsServlet(application);
```

With a servlet container, the application can also be stored in the context:

```java
context.setAttribute(CicsServlet.APPLICATION_ATTRIBUTE, application);
```

The generated COBOL classes must be visible to the application class loader. See the demo server for a complete embedded Jetty setup.

## HTTP contract

### Transaction selection

- `X-CICS-Transid: HELLO` selects the transaction.
- If the header is absent, the session's next transaction is used.
- Otherwise the configured default transaction is used.

### Request JSON to containers

Top-level JSON members become CICS containers:

```json
{"name":"Alice","amount":1200}
```

```cobol
EXEC CICS GET CONTAINER('name') INTO(WS-NAME) END-EXEC.
EXEC CICS GET CONTAINER('amount') INTO(WS-AMOUNT) END-EXEC.
```

A missing container raises `NOTFND`; a value that cannot be stored in the target item (for
example an emoji in a CP932 field) raises `CODEPAGEERR`. See
[Japanese text and encoding](japanese-encoding.md#character-conversion-errors).

Nested objects and arrays can be addressed with dot/bracket paths:

```json
{
  "customer": {"id": "C001"},
  "items": [{"sku": "A1"}, {"sku": "B2"}]
}
```

```cobol
EXEC CICS GET CONTAINER('customer.id') INTO(WS-ID) END-EXEC.
EXEC CICS GET CONTAINER('items[0].sku') INTO(WS-SKU) END-EXEC.
```

The top-level `customer` / `items` containers are also available as JSON text for compatibility.

### Containers to response JSON

`PUT CONTAINER` values become JSON response members. Numeric COBOL fields become JSON numbers; alphanumeric fields become JSON strings.

```cobol
EXEC CICS PUT CONTAINER('message') FROM(WS-MESSAGE) END-EXEC.
EXEC CICS PUT CONTAINER('count') FROM(WS-COUNT) END-EXEC.
```

Nested response paths are supported:

```cobol
EXEC CICS PUT CONTAINER('result.id') FROM(WS-ID) END-EXEC.
EXEC CICS PUT CONTAINER('tags.0') FROM(WS-TAG) END-EXEC.
```

This produces:

```json
{"result":{"id":"C001"},"tags":["first"]}
```

The reserved container name `COMMAREA` is handled specially: it updates the transaction commarea instead of the response body.

### Errors

Unhandled conditions and ABENDs produce:

```json
{"error":"INVREQ","resp":16,"resp2":0,"message":"..."}
```

The default HTTP status is 500; `WEB SEND ... STATUSCODE(...)` can override it.

### Raw body and headers

Use `WEB RECEIVE` / `WEB SEND` when you do not want the container mapping:

```cobol
01 WS-JSON PIC X(4096).
01 WS-TRACE PIC X(100).

EXEC CICS WEB RECEIVE INTO(WS-JSON) END-EXEC.

EXEC CICS
    WEB READ HTTPHEADER('X-Trace-Id') INTO(WS-TRACE)
END-EXEC.

EXEC CICS
    WEB WRITE HTTPHEADER('X-Echo') FROM(WS-TRACE)
END-EXEC.

EXEC CICS
    WEB SEND FROM(WS-JSON) STATUSCODE(200)
END-EXEC.

EXEC CICS RETURN END-EXEC.
```

Once `WEB SEND` writes a raw body, the automatic container-to-JSON conversion is
not applied.

## Supported commands

| Command | Status |
|---|---|
| `WEB RECEIVE INTO(area)` | Supported |
| `WEB SEND FROM(area) [STATUSCODE/STATUSTEXT]` | Supported |
| `WEB READ HTTPHEADER(name) INTO(area)` | Supported |
| `WEB WRITE HTTPHEADER(name) FROM(area)` | Supported |
| `GET CONTAINER(name) INTO(area)` | Supported |
| `PUT CONTAINER(name) FROM(area)` | Supported |
| `DELETE CONTAINER(name)` | Supported |
| `ASSIGN USERID/TRANSID/TASKID/APPLID/SYSID/ABCODE` | Supported |
| `RETURN [TRANSID(name)] [COMMAREA(area)]` | Supported |
| `HANDLE CONDITION` | Supported |
| `HANDLE ABEND PROGRAM(name)` / `HANDLE ABEND CANCEL` | Supported |
| `ABEND ABCODE(name)` | Supported |
| `LINK PROGRAM(name) [COMMAREA(area)]` | Supported |
| `XCTL PROGRAM(name) [COMMAREA(area)]` | Supported |
| `READQ/WRITEQ/DELETEQ TS` | Supported |
| `SYNCPOINT` / `SYNCPOINT ROLLBACK` | Supported |
| `SEND MAP` / `RECEIVE MAP` | Not supported (BMS/3270) |
| CICS CM / terminal functions | Not supported |

Common options:

- `RESP(area)` — store the condition code
- `RESP2(area)` — store the secondary code
- `NOHANDLE` — do not invoke a condition handler

`DFHRESP(condition)` is available as a numeric condition literal.

## Program examples

### Hello

```cobol
IDENTIFICATION DIVISION.
PROGRAM-ID. CICSHELLO.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-NAME PIC X(20) VALUE SPACES.
01 WS-MESSAGE PIC X(40) VALUE SPACES.
01 WS-RESP PIC S9(4) COMP VALUE 0.
PROCEDURE DIVISION.
MAIN.
    EXEC CICS
        GET CONTAINER('name') INTO(WS-NAME) RESP(WS-RESP)
    END-EXEC.
    IF WS-RESP = DFHRESP(NOTFND)
        MOVE "guest" TO WS-NAME
    END-IF.
    STRING "Hello, " DELIMITED BY SIZE
           WS-NAME DELIMITED BY SPACE
        INTO WS-MESSAGE
    END-STRING.
    EXEC CICS
        PUT CONTAINER('message') FROM(WS-MESSAGE)
    END-EXEC.
    EXEC CICS RETURN END-EXEC.
```

### TS queue counter

TS queues are scoped to the CICS session:

```cobol
01 WS-COUNT PIC 9(5) VALUE 0.
01 WS-RESP PIC S9(4) COMP VALUE 0.

EXEC CICS
    READQ TS QUEUE('DEMOCOUNT') INTO(WS-COUNT)
    ITEM(1) RESP(WS-RESP)
END-EXEC.

IF WS-RESP = DFHRESP(QIDERR)
    MOVE 0 TO WS-COUNT
END-IF.

ADD 1 TO WS-COUNT.

IF WS-RESP = DFHRESP(QIDERR)
    EXEC CICS WRITEQ TS QUEUE('DEMOCOUNT') FROM(WS-COUNT) END-EXEC
ELSE
    EXEC CICS
        WRITEQ TS QUEUE('DEMOCOUNT') FROM(WS-COUNT) ITEM(1) REWRITE
    END-EXEC
END-IF.

EXEC CICS PUT CONTAINER('count') FROM(WS-COUNT) END-EXEC.
```

TS commands support `ITEM(n)`, `NEXT`, `REWRITE`, `NUMITEMS`, and the conditions `QIDERR`, `ITEMERR`, and `LENGERR`.

### LINK and XCTL

Programs are registered by name:

```java
CicsApplication application = CicsApplication.builder()
        .program("MAIN", () -> CobolRuntime.load(classes, "MAIN"))
        .program("SUBPROG", () -> CobolRuntime.load(classes, "SUBPROG"))
        .defaultTransaction("MAIN")
        .build();
```

```cobol
EXEC CICS
    LINK PROGRAM('SUBPROG') COMMAREA(WS-COMM) RESP(WS-RESP)
END-EXEC.

EXEC CICS
    XCTL PROGRAM('NEXTPROG') COMMAREA(WS-COMM)
END-EXEC.
```

- `LINK` invokes the target and returns to the caller.
- `XCTL` terminates the caller and transfers control to the target.
- `COMMAREA` is exposed as the reserved `COMMAREA` container.
- An unknown program returns `PGMIDERR` (RESP 27).
- `LINK` target `RETURN TRANSID(...)` is ignored; `XCTL` target returns end the transaction.

### ABEND handling and SYNCPOINT

```cobol
EXEC CICS
    HANDLE ABEND PROGRAM('ABHAND')
END-EXEC.

EXEC CICS
    ABEND ABCODE('TEST')
END-EXEC.
```

The handler can read the code with `ASSIGN ABCODE(WS-CODE)`. The shared SQL connection is rolled back before the handler runs. `SYNCPOINT` and `SYNCPOINT ROLLBACK` commit or roll back the current request transaction.

## Sessions

The session ID comes from the servlet `HttpSession`. It stores:

- next transaction ID
- `COMMAREA`
- TS queues

Two stores are available:

```java
// Development / single JVM
.sessionStore(new InMemoryCicsSessionStore())

// JDBC-backed
.sessionStore(new JdbcCicsSessionStore(dataSource))
```

`JdbcCicsSessionStore` uses a `JCOBOL_SESSION` table by default and serializes the session state. See the class Javadoc for database-specific DDL notes.

## Concurrency and operations

- Each request receives request-scoped SQL, CALL state, and standard streams.
- SQL connections are pooled after request completion.
- Requests for the same session are serialized; different sessions can run concurrently.
- Response headers include `X-CICS-Taskid` and `X-CICS-Duration-Ms`.
- `CicsApplication.metrics()` returns request, success, ABEND, failure, active, and duration counters.
- `CicsApplication.builder().commitOnSuccess(false)` requires an explicit `SYNCPOINT` to commit; otherwise uncommitted changes are rolled back at request end.

## Limitations

- This is a JSON profile, not a CICS transaction manager.
- BMS/3270/Screen Section and CICS CM are not supported.
- `COMMAREA` is container-based; true `DFHCOMMAREA`/`LINKAGE` binding is not implemented.
- TS queues are session-scoped, not a full CICS TS queue manager.
- CICS resource recovery, XA/distributed transactions, and multi-region support are out of scope.
- Not every CICS command, option, or condition is implemented.
