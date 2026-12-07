# Demo Library

A full-stack library management application based on a university software project, with transactional lending and inventory, access control, database migrations, and reproducible Linux verification.

**Release candidate `v1.0.0-rc.1`.** The local application and automated checks are verified. Public distribution and production activation require the credential, licensing, and live identity checks in the [release checklist](docs/deployment/release-candidate.md).

## What the application does

- Browse books anonymously with Unicode title search, category filters, pagination, and availability.
- Borrow, renew, and return books. View active loans and independent borrowing history.
- Rate a book once per reader and see aggregated ratings. Private review notes stay private.
- Send private messages and see staff replies. Administrators manage book stock and answer messages once.

## Stack and architecture

| Layer | Technology |
| --- | --- |
| Browser | React 18.3.1, TypeScript 5.9.3, React Router 7.18.7, Vite 8.4.0, Bootstrap 5.3.9 |
| API | Java 21, Maven 3.9.5 Wrapper, Spring Boot 4.1.3, Spring Security 7.1.3, Hibernate 7.4.15.Final |
| Database | MySQL Community Server 8.4.13 LTS, Connector/J 26.10.0, Flyway 12.4.0 |
| Identity | Auth0 React 2.30.0, Authorization Code with PKCE, stateless OAuth resource server |
| Verification | JUnit, JaCoCo 0.8.16, Vitest 4.1.12, Playwright 1.65.1, Trivy and Gitleaks |
| Runtime | Docker Compose, Nginx 1.30.8, non-root frontend and backend images |

The SPA reaches the API through the same-origin Nginx gateway in Compose. Spring validates issuer, signature, audience, timestamps and the subject of RS256 access tokens. Only a signed `userType=admin` grants administrative authority. Exact subject equality scopes private records. CORS is explicitly allowlisted, and the API accepts bearer tokens without authentication cookies. [System and Compose diagrams](docs/architecture/system-overview.md) · [Authentication flow](docs/security/authentication-and-authorization.md)

Flyway V1–V5 establish book, checkout, review, history, message, and subject-lock tables. Book foreign keys protect live loans and ratings. History stores independent snapshots. Borrow and return acquire the subject lock before the book lock under READ COMMITTED. The five-active-loan limit, stock update, and checkout change commit atomically. Renewal and inventory operations share the book lock. The standard term is seven days. The optional 27-day student and 37-day academic staff terms are provisional portfolio policies. [Database ER diagram](docs/database/schema-design.md) · [Loan sequence](docs/architecture/loan-lifecycle.md) · [Lock order](docs/architecture/transaction-management.md)

## Quick start on Linux

Install Docker Engine with BuildKit, Docker Compose v2, and OpenSSL. From the repository root, generate a private Compose environment file. The command fails if that file already exists.

```bash
(umask 077; set -o noclobber; printf 'LIBRARY_DB_ROOT_PASSWORD=%s\nLIBRARY_DB_PASSWORD=%s\n' \
  "$(openssl rand -hex 24)" "$(openssl rand -hex 24)" > .env.local)
docker compose --env-file .env.local config --quiet
docker compose --env-file .env.local up --build --wait
```

Open **http://127.0.0.1:4173** for the anonymous catalog. Flyway initializes the empty database. For a disposable demo, add the two fictional titles after the app is ready.

```bash
docker compose --env-file .env.local exec -T mysql sh -c \
  'MYSQL_PWD="$MYSQL_PASSWORD" mysql --default-character-set=utf8mb4 -u"$MYSQL_USER" "$MYSQL_DATABASE"' \
  < LibraryEnd/springboot_library/scripts/synthetic-demo-data.sql
docker compose --env-file .env.local down
```

The stop command retains data. **`docker compose down -v` deletes the project's volumes and their data.** For an existing MySQL 8.0 installation, keep the old volume and use the [logical backup and restore procedure](docs/database/migration-guide.md). Windows and WSL procedures remain unverified.

### Configuration

| Setting | Where it applies |
| --- | --- |
| `LIBRARY_DB_PASSWORD`, `LIBRARY_DB_ROOT_PASSWORD`, `LIBRARY_HTTP_PORT`, `LIBRARY_IMAGE_TAG` | Private Compose settings. The application receives the dedicated `library_app` credentials. |
| `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD` | Backend runtime settings outside Compose. Keep credentials in protected environment variables or mounted configuration. |
| `OKTA_OAUTH2_ISSUER`, `OKTA_OAUTH2_AUDIENCE`, `OKTA_OAUTH2_CLIENT_ID` | Backend configuration for the existing Auth0 issuer, API audience, and SPA client. |
| `VITE_OIDC_ISSUER`, `VITE_OIDC_CLIENT_ID`, `VITE_OIDC_AUDIENCE`, `VITE_API_BASE_URL` | Public frontend build arguments. Rebuild after a change. Leave the API origin unset for same-origin routing. |
| `LIBRARY_SECURITY_ALLOWED_ORIGINS` | Exact React origin when browser and API use separate origins. |
| `LIBRARY_LOANS_ZONE`, `LIBRARY_LOANS_STUDENT_CLAIM_VALUE`, `LIBRARY_LOANS_ACADEMIC_CLAIM_VALUE` | Business clock and optional exact mappings for the signed `borrowerCategory` claim. |

For authenticated use, terminate HTTPS at a trusted edge and register the exact frontend origin and `/login/callback` with Auth0. The loopback HTTP demo is for anonymous browsing. Use the [environment template](.env.example) and [Compose configuration and troubleshooting](docs/deployment/docker-and-ci.md).

## Repository map

| Path | Contents |
| --- | --- |
| `LibraryEnd/springboot_library/` | Spring API, immutable Flyway migrations, verified JAR and MySQL test harness |
| `frontend_1/` | React SPA, Vitest tests, Playwright suite and temporary OIDC fixture |
| `mysql/` | Pinned hardened MySQL image recipe and legacy schema required by migration tests |
| `scripts/` and `.github/workflows/` | Isolated Compose verification, security checks, CI and release preparation |
| `docs/` | Architecture, migration, security, deployment and verification guides |

## Tests, CI and security

The Linux verification requires JDK 21 with `JAVA_HOME` set, the Maven Wrapper, Node.js 22.13+ on the 22.x line or Node.js 24.x, npm 10+, Docker, Bash, curl, Python 3.11+, OpenSSL, Chromium, and NSS `certutil` for browser HTTPS testing.

```bash
bash LibraryEnd/springboot_library/scripts/verify-backend.sh
(cd frontend_1 && npm ci && npm run typecheck && npm run test:coverage && npm run build)
(cd frontend_1 && npx playwright install --with-deps chromium)
bash scripts/verify-compose.sh
bash scripts/scan-supply-chain.sh dependencies
bash scripts/scan-supply-chain.sh images e2e
bash scripts/scan-source.sh
```

Local results were **100 backend, 24 frontend, and 4 fullstack browser tests**. Backend line coverage was **88.83%**, and frontend line coverage was **69.01%**. The verified database transfer restored V5 data from a fresh MySQL 8.0.46 source into a separate 8.4 schema. CI enforces coverage floors and scans artifacts. The manual release workflow checks version consistency and creates a manifest and checksums. Hosted CI subsequently ran at `c33bb04f45d9c63397624b494fe1ddc4fc8b60fb`; its source-security job passed, while backend dependency-scan cleanup and runtime image security checks failed. See [hosted run 46950683791](https://github.com/ArtiesXRyuu/ReactLibraryManagament/actions/runs/46950683791). The local results above describe the earlier verification environment. [Coverage and commands](docs/testing/test-and-security-verification.md) · [CI diagram](docs/deployment/docker-and-ci.md#automation)

The earlier local hardened database image passed the gate; subsequent [hosted run 47732270020](https://github.com/ArtiesXRyuu/ReactLibraryManagament/actions/runs/47732270020) failed the image security gate. Package updates require fresh verification. Advisory matches and the scan method are recorded in the [MySQL image audit](docs/security/mysql-image-audit.md). The current source secret scan is clean. Redacted Git-history findings include a historical database password and a separate public OAuth client identifier.

## Screenshots

These views use fictional catalog data in the isolated application.

| Home | Catalog |
| --- | --- |
| ![Demo Library home](docs/screenshots/home.jpg) | ![Catalog grid](docs/screenshots/catalog.jpg) |

| Book details | Bookshelf |
| --- | --- |
| ![Book availability and ratings](docs/screenshots/book-details.jpg) | ![Reader's active loans](docs/screenshots/bookshelf.jpg) |

| Administration | Mobile |
| --- | --- |
| ![Staff inventory view](docs/screenshots/administration.jpg) | ![Mobile book details](docs/screenshots/mobile.jpg) |

## Known limitations and release status

Live Auth0 login and tenant claim issuance have not been run. Historical credential status and redistribution rights need operator confirmation. The owner has selected MIT for independently authored materials only; historical and third-party rights remain unresolved. Unused legacy book seed scripts are removed from the current tree; the legacy schema is retained for migration verification. The original SQL and assets in Git history require separate rights review. The project is a local portfolio candidate with no production or university deployment claim. [Release checklist and provenance](docs/deployment/release-candidate.md) · [Portfolio and CV summaries](docs/project-summary.md)

## License

[MIT License](LICENSE). Independently authored application code and original documentation only. Excluded: historical academic source with unresolved rights, legacy SQL/data (including historical scripts under mysql/ and the original schema migration), historical assets, unverified media and third-party components. Prior Git history is not retroactively relicensed. Historical credential and redistribution issues must be resolved before public redistribution. See [license scope](LICENSE-SCOPE.md). All third-party terms remain applicable.
