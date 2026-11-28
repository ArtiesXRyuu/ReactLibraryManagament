# Backend verification

## Requirements

Use a full JDK 21 and Maven 3.9.5. The Maven Wrapper selects that distribution and can be invoked with Bash on Linux. Maven Surefire, managed by Spring Boot 3.2.0, executes all three JUnit 5 test classes in the Maven `test` phase. There is no Failsafe split. Spring Boot's repackage goal runs during `package` and `verify` includes both phases.

The verification helper also requires Bash, a running Docker engine usable without elevation, Python 3.11 or newer, OpenSSL, and curl. Run the helper on Linux from the backend directory.

```bash
cd LibraryEnd/springboot_library
bash scripts/verify-backend.sh
```

For a warm verified cache, add `--offline`. If the wrapper distribution is unavailable locally, point `BACKEND_MAVEN_EXECUTABLE` to an installed Maven 3.9.5 binary. Point `BACKEND_MAVEN_REPOSITORY` to an existing Maven cache if it is outside the default repository. The wrapper and Maven dependency cache are separate. Maven's offline switch does not fetch the wrapper distribution or the pinned Docker image, so pre-provision both when Internet access is unavailable. The helper isolates application settings and JVM options from the caller's environment. Network-restricted hosts may need their platform-specific Maven setup to populate the cache before running offline.

```bash
JAVA_HOME=/path/to/jdk-21 \
BACKEND_MAVEN_EXECUTABLE=/path/to/apache-maven-3.9.5/bin/mvn \
BACKEND_MAVEN_REPOSITORY=/path/to/verified-maven-cache \
bash scripts/verify-backend.sh --offline
```

The helper runs `mvn clean verify` with the disposable service settings and forked JVM trust configuration. It requires fresh Surefire reports for all three classes and fails if any required suite is missing, failed, or skipped. Keep one invocation at a time per checkout because Maven uses its shared `target` path. Repeated invocations each get a fresh database and temporary ports.

## Isolated services and environment

MySQL uses a pinned official MySQL 8.0.46 image with an ephemeral volume and a random published port on `127.0.0.1`. The helper generates synthetic credentials, waits for a successful readiness query over TCP, and loads only the five original `CREATE TABLE` statements. Development seed rows are omitted. JDBC uses `sslMode=REQUIRED` for this local disposable database. The checks use Hibernate schema validation, so the original table definitions must match the active mappings. Use the settings below only for a disposable verification run.

| Test variable | Source |
| --- | --- |
| `LIBRARY_JPA_TEST_URL` | Loopback JDBC URL, database `library_jpa_test`, with `sslMode=REQUIRED` |
| `LIBRARY_JPA_TEST_USERNAME`, `LIBRARY_JPA_TEST_PASSWORD` | Temporary test account |
| `LIBRARY_TEST_OIDC_ISSUER` | Random loopback HTTPS port of the test discovery server |

The discovery server publishes synthetic metadata and an empty JWKS. It has no login or token issuance. The helper generates a temporary TLS key and certificate with a loopback IP SAN. Only the test and JAR JVMs trust that certificate. Issuer and hostname validation remain active. No fixture configuration is packaged with the application. The standalone JAR uses the normal `SPRING_DATASOURCE_*` and `OKTA_OAUTH2_ISSUER` variables. Its JDBC connection and external configuration validation follow the production path with test-only values.

## Coverage and executable JAR

- `RequiredDataSourceConfigurationTests` runs six checks for environment and mounted settings, missing settings, and blank values. It does not initialize a datasource.
- `MySqlPersistenceTests` runs three rollback-scoped tests for schema initialization, history snapshots and subject separation, the return flow, image and rating mappings, and deletion queries. It requires the disposable MySQL settings.
- `DemoApplicationTests` explicitly selects `LibraryEndApplication`, fixing the package discovery failure. The test loads the real web context with the disposable services and checks the existing anonymous HTTP 401 response.

The helper verifies `target/demo-0.0.1-SNAPSHOT.jar` has the expected Boot launcher and start class, packaged application classes, the datasource initializer registration, and nested libraries. It prints the actual size and SHA-256 of that build. An initial launch with the mandatory datasource settings absent must exit before opening a connection pool. The helper then supplies the same disposable services to `java -jar`, waits for the JDBC connection, five JPA repositories, Hibernate initialization, and a random-port HTTP startup, then confirms that anonymous `GET /api/books` returns HTTP 401. It requests shutdown and checks that the datasource pool closes. An HTTP 401 confirms the application responds through its existing security chain. Authenticated API behavior, signed JWT acceptance, and external login are outside this check.

## Cleanup, platform support, and troubleshooting

The helper stops its own JVM and OIDC processes, removes its own container and anonymous volume, and removes temporary credentials and TLS files on success, failure, or normal interruption. The built JAR and Surefire reports remain under the ignored `target` directory. If a machine-level interruption prevents cleanup, identify resources from the specific verification run before removing them.

Linux was used for validation. Native Windows supports `mvnw.cmd` for Maven, but the verification helper needs Bash and Unix process handling. On Windows, run the helper in WSL with Docker integration and a Linux JDK, or provision the equivalent local fixtures and run `mvnw.cmd clean verify` from PowerShell. Neither Windows path was tested here.

- If Docker is unavailable or the pinned image is absent offline, restore Docker access or pre-load the pinned image. An embedded database does not replace MySQL verification.
- If discovery or TLS readiness fails, check that the fixture is reachable on loopback and that the test JVM uses the generated trust store. An HTTP issuer is rejected by the existing application configuration.
- If the context test reports missing test variables, use the helper to provision the fixtures. Running Maven directly without them does not constitute complete verification.
- If Maven reports missing offline dependencies, populate the trusted local repository from the configured registry. A skipped required suite or an absent JAR fails the helper even if Maven exits successfully.

## Stage 03.3 results

On Linux with Temurin 21.0.9, Maven 3.9.5, and MySQL 8.0.46, the helper ran the complete offline `clean verify` and exited 0. All ten tests passed: six configuration tests, three real-MySQL persistence tests, and one full web-context test. There were no test failures, errors, or skips. The executable JAR rejected missing datasource settings with exit 1 before initializing a pool. With isolated settings it initialized all five repositories, served HTTP 401 for the anonymous catalog request, and shut down its datasource pool. The disposable resources were removed. The build used an installed Maven distribution and a warm trusted cache.
