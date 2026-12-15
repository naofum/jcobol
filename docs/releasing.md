# Releasing

JCOBOL is published to Maven Central (group `io.github.naofum`) and the Gradle Plugin Portal
(plugin `io.github.naofum.jcobol`). The CLI is attached to the GitHub release as a zip.

| Published | Where |
|---|---|
| `jcobol-encoding`, `jcobol-runtime`, `jcobol-compiler`, `jcobol-cics-servlet`, `jcobol-jcl`, `jcobol-gradle-plugin` | Maven Central |
| Plugin `io.github.naofum.jcobol` | Gradle Plugin Portal (and its marker on Maven Central) |
| `jcobol-cli` distribution | GitHub release |
| `jcobol-benchmarks` | Not published |

All modules share one version, the `version` property in `gradle.properties`. Programs must
run with the runtime of the version that compiled them (see
[Version check](compiler-tools.md#version-check)).

## One-time setup

1. Create a [Central Portal](https://central.sonatype.com/) account and verify the namespace
   `io.github.naofum` (sign in with GitHub, or create the verification repository it asks for).
2. Generate a user token on the Central Portal (**View Account > Generate User Token**).
3. Create a GPG key and publish the public key, for example to `keys.openpgp.org`:

   ```bash
   gpg --full-generate-key
   gpg --keyserver keys.openpgp.org --send-keys <key id>
   gpg --export-secret-keys --armor <key id>      # value of SIGNING_KEY
   ```

4. Create a [Gradle Plugin Portal](https://plugins.gradle.org/) account and an API key.
5. Add the repository secrets used by [`.github/workflows/release.yml`](../.github/workflows/release.yml):

   | Secret | Value |
   |---|---|
   | `MAVEN_CENTRAL_USERNAME`, `MAVEN_CENTRAL_PASSWORD` | The Central Portal user token |
   | `SIGNING_KEY`, `SIGNING_PASSWORD` | The ASCII-armored private key and its passphrase |
   | `GRADLE_PUBLISH_KEY`, `GRADLE_PUBLISH_SECRET` | The Plugin Portal API key |

## Release

1. Set `version=X.Y.Z` (without `-SNAPSHOT`) in `gradle.properties`, rename `[Unreleased]` in
   [`CHANGELOG.md`](../CHANGELOG.md) to `[X.Y.Z] - YYYY-MM-DD`, and
   commit.
2. Tag and push: `git tag vX.Y.Z && git push origin vX.Y.Z`. The release workflow checks that
   the tag matches the version, builds and tests, uploads to the Central Portal, publishes the
   plugin, and creates the GitHub release with the CLI zip.
3. Review the deployment on the
   [Central Portal](https://central.sonatype.com/publishing/deployments) and click **Publish**.
   It is available from Maven Central 10-30 minutes later.
4. Set the next `-SNAPSHOT` version in `gradle.properties`.

A released version cannot be changed or deleted on Maven Central.

## Checking locally

`gradlew publishToMavenLocal` publishes every module, unsigned, to `~/.m2/repository`. A
project can then use them with `mavenLocal()` in its repositories (and in
`pluginManagement` for the plugin). With a key in `~/.gradle/gradle.properties`
(`signingInMemoryKey`, or `signing.keyId`, `signing.password`, `signing.secretKeyRingFile`)
the publications are signed too.
