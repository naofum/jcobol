# EXEC SQL Guide

JCOBOL supports embedded SQL in COBOL through JDBC. The compiler parses `EXEC SQL ... END-EXEC` blocks and generates calls to `com.github.naofum.jcobol.runtime.SqlRuntime`.

This guide covers the supported SQL profile and the runtime configuration. The implementation is a practical subset, not a complete DB2 or Oracle SQL precompiler.

## Requirements

- JDK 21
- A JDBC driver for the target database
- The CLI distribution includes the H2 driver for local demos; other databases need their driver on the runtime classpath

## Configuration

### CLI

The `run` command accepts JDBC options:

| Option | Description |
|---|---|
| `--sql-url` | JDBC URL |
| `--sql-user` | JDBC user |
| `--sql-password` | JDBC password |
| `--sql-driver` | JDBC driver class |
| `--sql-autocommit` | Enable JDBC auto-commit (default: true) |
| `--sql-dialect` | SQLCODE mapping: `auto`, `generic`, `db2`, `oracle`, `h2` |

Example with H2:

```bash
./gradlew :jcobol-cli:run --args="run \
    --sql-url jdbc:h2:mem:demo;DB_CLOSE_DELAY=-1 \
    --sql-driver org.h2.Driver \
    examples/sql/SQLA.cob"
```

PowerShell:

```powershell
.\gradlew.bat :jcobol-cli:run --args="run --sql-url jdbc:h2:mem:demo --sql-driver org.h2.Driver examples/sql/SQLA.cob"
```

When options are omitted, the runtime also reads:

- System properties: `cobol.sql.url`, `cobol.sql.user`, `cobol.sql.password`, `cobol.sql.driver`
- Environment variables: `COB_SQL_URL`, `COB_SQL_USER`, `COB_SQL_PASSWORD`, `COB_SQL_DRIVER`

### Programmatic configuration

```java
SqlRuntime.configure(
        "jdbc:h2:mem:demo;DB_CLOSE_DELAY=-1",
        "sa", "", "org.h2.Driver", false);
SqlRuntime.configureDialect("db2");
```

`configure(..., autoCommit)` controls the JDBC auto-commit flag. `configureDialect` accepts `auto`, `generic`, `db2`, `oracle`, or `h2`.

### CICS request scope

Inside a CICS request, `SqlRuntime` uses a request-scoped JDBC connection. The connection is committed on a successful request end and rolled back on ABEND or an unexpected exception. The pool is configured with:

```java
SqlRuntime.configurePool(5); // maximum idle connections
```

`EXEC CICS SYNCPOINT` and `SYNCPOINT ROLLBACK` call `commit` / `rollback` on the current request connection. See the [CICS guide](cics.md).

## Basic example

```cobol
IDENTIFICATION DIVISION.
PROGRAM-ID. SQLDEMO.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-ID PIC 9(3) VALUE 1.
01 WS-NAME PIC X(20) VALUE SPACES.
EXEC SQL INCLUDE SQLCA END-EXEC.
PROCEDURE DIVISION.
MAIN.
    EXEC SQL
        CREATE TABLE DEMO_USER (
            ID INT PRIMARY KEY,
            NAME VARCHAR(20)
        )
    END-EXEC.
    EXEC SQL
        INSERT INTO DEMO_USER (ID, NAME)
        VALUES (:WS-ID, 'Alice')
    END-EXEC.
    EXEC SQL
        SELECT NAME INTO :WS-NAME
        FROM DEMO_USER
        WHERE ID = :WS-ID
    END-EXEC.
    IF SQLCODE = 0
        DISPLAY "NAME=" WS-NAME
    END-IF.
    EXEC SQL COMMIT END-EXEC.
    STOP RUN.
```

## Host variables

- Prefix COBOL data items with `:`.
- Qualified names are accepted: `:WS-CUSTOMER.NAME`, `:WS-CUSTOMER.NAME OF WS-CUSTOMER`.
- Group items can be used as host variables.
- `OCCURS` table elements and subscript expressions are supported: `:WS-ROW(IDX)`.
- `NULL` indicators use a second host variable:

```cobol
01 WS-NAME PIC X(20).
01 WS-NAME-IND PIC S9(4) COMP.

EXEC SQL
    SELECT NAME INTO :WS-NAME:WS-NAME-IND
    FROM DEMO_USER
    WHERE ID = :WS-ID
END-EXEC.
```

A negative indicator means the database value is `NULL`.

## SQLCA and diagnostics

`EXEC SQL INCLUDE SQLCA END-EXEC.` provides a DB2-compatible 136-byte SQLCA layout.

Common fields:

| Field | Meaning |
|---|---|
| `SQLCODE` | 0 = success, 100 = no row, negative = error |
| `SQLSTATE` | Five-character SQLSTATE |
| `SQLERRMC` | Driver error message |
| `SQLERRD` | Diagnostic array; `SQLERRD(1)` can contain an INSERT generated key |
| `SQLWARN0` ... `SQLWARNA` | Warning flags |
| `SQLCABC` | SQLCA length |

`EXEC SQL WHENEVER` supports `SQLERROR`, `NOT FOUND`, and `SQLWARNING` with `CONTINUE`, `GO TO`, `STOP`, or `PERFORM`:

```cobol
EXEC SQL
    WHENEVER SQLERROR GO TO DB-ERROR
END-EXEC.
EXEC SQL
    WHENEVER NOT FOUND CONTINUE
END-EXEC.
```

## Cursors

Static cursors:

```cobol
EXEC SQL
    DECLARE C1 CURSOR FOR
        SELECT ID, NAME FROM DEMO_USER ORDER BY ID
END-EXEC.

EXEC SQL OPEN C1 END-EXEC.

PERFORM UNTIL SQLCODE = 100
    EXEC SQL
        FETCH C1 INTO :WS-ID, :WS-NAME
    END-EXEC
    IF SQLCODE = 0
        DISPLAY "ROW=" WS-ID ":" WS-NAME
    END-IF
END-PERFORM.

EXEC SQL CLOSE C1 END-EXEC.
```

## Dynamic SQL

```cobol
01 WS-SQL PIC X(200) VALUE SPACES.

MOVE "SELECT ID, NAME FROM DEMO_USER ORDER BY ID" TO WS-SQL.

EXEC SQL
    PREPARE S1 FROM :WS-SQL
END-EXEC.

EXEC SQL
    DECLARE C1 CURSOR FOR S1
END-EXEC.

EXEC SQL OPEN C1 END-EXEC.

PERFORM UNTIL SQLCODE = 100
    EXEC SQL
        FETCH C1 INTO :WS-ID, :WS-NAME
    END-EXEC
    IF SQLCODE = 0
        DISPLAY "ROW=" WS-ID ":" WS-NAME
    END-IF
END-PERFORM.

EXEC SQL CLOSE C1 END-EXEC.
```

Supported dynamic forms include:

- `PREPARE name FROM :host-variable`
- `EXECUTE name [USING ...] [INTO ...]`
- `EXECUTE IMMEDIATE :host-variable`
- Dynamic cursors declared with `DECLARE ... CURSOR FOR prepared-statement`

## Transactions

```cobol
EXEC SQL COMMIT END-EXEC.
EXEC SQL ROLLBACK END-EXEC.
```

With `--sql-autocommit` enabled (the default), each statement is committed by JDBC. With auto-commit disabled, use `COMMIT` / `ROLLBACK` explicitly. In CICS, prefer `EXEC CICS SYNCPOINT` / `SYNCPOINT ROLLBACK` so the CICS transaction policy is applied.

## Special registers and SET

`EXEC SQL SET :HOST = expression END-EXEC.` supports special registers such as:

```cobol
EXEC SQL SET :WS-DATE = CURRENT DATE END-EXEC.
EXEC SQL SET :WS-USER = USER END-EXEC.
```

## SQLCODE dialects

`--sql-dialect` (or `SqlRuntime.configureDialect`) selects SQLCODE mapping:

| Dialect | Mapping |
|---|---|
| `generic` | Uses the JDBC driver error code |
| `db2` | Common DB2 codes such as duplicate key `-803`, missing object `-204` |
| `oracle` | Common Oracle codes such as duplicate key `-1`, missing table `-942` |
| `h2` | H2 / generic mapping (driver error code fallback) |
| `auto` | Infer from the JDBC URL |

### Host variable conversion errors

If a fetched character value cannot be stored in its host variable (for example an emoji
fetched into a CP932 `PIC X`), that host variable is left unchanged (host variables earlier in
the `INTO` list may already be set) and the statement reports
SQLCODE `-330` (Oracle dialect: `-12704`) with SQLSTATE `22021`. `WHENEVER SQLERROR` applies.
See [Japanese text and encoding](japanese-encoding.md#character-conversion-errors).

## Feature summary

- `SELECT ... INTO` (including `FROM`-less selects)
- `INSERT`, `UPDATE`, `DELETE`
- `COMMIT`, `ROLLBACK`
- `DECLARE` / `OPEN` / `FETCH` / `CLOSE`
- `PREPARE`, `EXECUTE`, `EXECUTE IMMEDIATE`
- `EXECUTE ... INTO`
- Dynamic cursors
- `WHENEVER`
- `INCLUDE SQLCA`, DCLGEN copybooks
- `BEGIN` / `END DECLARE SECTION`
- Qualified, group, and `OCCURS` host variables
- NULL indicators
- `SQLCODE`, `SQLSTATE`, `SQLERRMC`, `SQLERRD`, `SQLWARN`

## Examples

- [`examples/sql/SQLA.cob`](../examples/sql/SQLA.cob) — SELECT INTO, NULL indicator, SQLCA
- [`examples/sql/SQLD.cob`](../examples/sql/SQLD.cob) — dynamic cursor

## Limitations

- Multi-row fetch and rowset operations are not implemented.
- Vendor-specific SQL syntax is only supported where the driver accepts it; JCOBOL does not emulate DB2/Oracle SQL grammars.
- Stored procedures, LOB streaming, and every vendor diagnostics field are not modeled exhaustively.
- Outside a CICS request, `SqlRuntime` uses a process-wide connection; use the CLI or a single-threaded batch process.
- CICS SQL connections are per request and pooled, but distributed/XA transactions are not supported.
