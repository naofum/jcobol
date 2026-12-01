# Security Policy

JCOBOL is experimental and not production-ready. Security reports are taken
seriously, but no formal support or response SLA is offered.

## Supported versions

Security fixes are applied to the `main` branch. No released version is
currently supported; this section will be updated when releases are published.

| Version | Supported |
|---|---|
| `main` (0.1.x) | Best effort |

## Reporting a vulnerability

Do not open a public issue with exploit details.

1. Open the repository's **Security** tab.
2. If **Report a vulnerability** is available, use private vulnerability
   reporting.
3. If it is not available, contact the maintainer
   [@naofum](https://github.com/naofum) on GitHub and ask for a private channel.

Include:

- the affected commit or version and the JDK version,
- the operating system,
- a minimal reproduction (COBOL source, SQL/CICS configuration, and command
  line),
- the impact and any known workaround,
- whether you intend to publish the issue.

## Scope

In scope:

- the compiler, runtime, CLI, and Gradle plugin,
- the CICS servlet adapter and demo,
- the `EXEC SQL` JDBC integration.

Out of scope:

- vulnerabilities in third-party dependencies (report them upstream; we will
  update versions),
- the NIST suite or GnuCOBOL,
- misconfiguration of a deployment, such as exposing the demo without
  authentication.

## Security notes

- The CICS demo has no authentication or TLS and binds to `127.0.0.1` by
  default. Do not expose it to an untrusted network.
- The CICS JSON endpoint executes registered COBOL programs. Put
  authentication, authorization, TLS, and request limits in front of it in any
  shared environment.
- `EXEC SQL` uses JDBC. Protect connection strings and credentials and use
  least-privilege database accounts.
- Error responses may include SQL or runtime details. Do not return them to
  untrusted clients in production.
- JCOBOL compiles and runs generated Java in-process. Do not compile untrusted
  COBOL in a privileged process.

## Disclosure

Please allow time for a fix before public disclosure. We will credit reporters
who want credit. We will not take legal action against good-faith research that
follows this policy.
