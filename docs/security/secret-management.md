# Secret management

## Backend configuration

Spring Boot 3.2 reads database settings from its standard external configuration sources. The runtime must supply all three settings before the application can initialize its datasource.

| Environment variable | Spring property | Purpose |
| --- | --- | --- |
| `SPRING_DATASOURCE_URL` | `spring.datasource.url` | MySQL JDBC URL. Keep credentials out of the URL. |
| `SPRING_DATASOURCE_USERNAME` | `spring.datasource.username` | Dedicated MySQL account with only the permissions needed by the application. |
| `SPRING_DATASOURCE_PASSWORD` | `spring.datasource.password` | Password supplied by the deployment secret store or another protected source. |

Use runtime secret injection in shared environments. Spring Boot also supports protected external property sources, including mounted configuration trees. For example, set `SPRING_CONFIG_IMPORT=configtree:/run/secrets/library/` and mount files named for the Spring properties in the table. Restrict access to the mounted files. Missing, blank, or unresolved settings stop startup before datasource creation. The startup error names the settings and omits their values. This is a presence check. Connection access, authorization, and negotiated TLS require separate verification.

The existing OIDC defaults are kept. Where a deployment needs approved external values, Spring Boot accepts `OKTA_OAUTH2_ISSUER` and `OKTA_OAUTH2_AUDIENCE`. Use the issuer and audience assigned to that deployment and verify both against its token contract before any override. The library default still applies when no audience override is supplied. The frontend issuer and callback must also match the deployment.

## Local development

Spring Boot does not automatically read a dotenv file. For a local Bash session, copy the root `.env.example` into a private file, enter credentials for a disposable MySQL instance, and export the variables before launching Java. Source only a trusted shell file you created. Avoid passing credentials as command-line arguments or printing the environment.

```bash
# Run from the repository root. The noclobber option protects an existing file.
(umask 077; set -o noclobber; cat .env.example > .env.local)
```

Edit `.env.local` before running the following commands from the repository root.

```bash
(
  set -a
  source ./.env.local
  set +a
  cd LibraryEnd/springboot_library
  bash mvnw spring-boot:run
)
```

Use properly shell-quoted values. The template uses a reserved hostname and empty credentials. For shared systems, use Connector/J `sslMode=VERIFY_IDENTITY` and a trusted CA and matching server hostname. Verify that a connection actually negotiates TLS. For a disposable, loopback-only MySQL instance that deliberately lacks TLS, set `sslMode=DISABLED` explicitly in the local URL if needed. The legacy `useSSL=false` also disables TLS and should not be carried into shared environments. `allowPublicKeyRetrieval=true` permits retrieval of the server key during authentication. Avoid it over untrusted networks. If a disposable loopback-only instance requires it, opt in explicitly for that instance. The application supplies no default JDBC URL or JDBC security query parameters.

## Frontend configuration

Create React App reads supported dotenv files associated with its own project directory and substitutes `REACT_APP_*` values into browser-delivered assets. The root backend template is for the shell workflow above. Treat every `REACT_APP_*` value as public browser-visible configuration. Public OAuth client IDs, issuer URLs, redirect URLs, and API base URLs can appear in a bundle. Database passwords, OAuth client secrets, API tokens, and private keys must stay server-side. Stage 03.1 leaves the existing frontend configuration and routes in place.

## Historical exposure and rotation

The Git baseline contains database credentials. Removing them from the current tree and updating `.gitignore` does not untrack files already in Git or remove credentials from history. Check whether the credentials are active or reused in any environment. If they are, revoke or rotate them, update the affected secret bindings, verify access with the new values, and confirm the old values are unusable. For a public repository, consider temporarily restricting visibility while assessing exposure. Restricting visibility cannot recall existing clones, forks, cached content, or other copies.

Any history cleanup needs separate approval and coordination. Inventory branches, clones, forks, and caches first. Plan collaborator recovery and hosting-provider cleanup, and check that credentials were rotated before relying on any history cleanup. This stage did not rotate credentials, alter visibility, or rewrite history.

The SQL seed contains email-shaped data. Its provenance is unverified. Review and sanitize it separately before redistributing it if any examples are real personal data. The current JPA mapping issue is independent of configuration and can block startup after these checks pass.

## Safe verification

- Run `git diff --check` and `git check-ignore -v --no-index` with dummy paths such as `.env.local`, `secrets/db.secret`, `application-local.yml`, and `tls/server-key.pem`. Confirm that `.env.example` and a sample public certificate such as `tls/ca.crt` remain visible to Git.
- Scan changed files and accessible history with value redaction. Keep local scan output under `security-scan-output/` and private PEM files under `secrets/` or use a private-key naming pattern. Ignore rules cannot identify a private key with an arbitrary filename or prevent a forced add.
- From the backend directory, run `bash mvnw -Dtest=RequiredDataSourceConfigurationTests test`. These tests load the production property file and initializer using synthetic variables and loopback-only test addresses. They do not initialize a datasource.
- Use only an isolated MySQL instance with synthetic credentials for connection checks. Verify TLS separately without logging secrets. Run the full test suite separately and report existing failures with their actual status.
