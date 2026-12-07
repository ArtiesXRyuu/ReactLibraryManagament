# Test and security verification

## Commands and measured coverage

```sh
bash LibraryEnd/springboot_library/scripts/verify-backend.sh
(cd frontend_1 && npm ci && npm run typecheck && npm run test:coverage && npm run build)
(cd frontend_1 && npx playwright install --with-deps chromium)
bash scripts/verify-compose.sh
bash scripts/scan-source.sh
bash scripts/scan-supply-chain.sh dependencies
bash scripts/scan-supply-chain.sh images e2e
```

The backend and Compose verifiers require Java 21, Docker, Bash, OpenSSL, curl, and Python 3.11 or newer. Point `JAVA_HOME` to the JDK 21 installation. Maven's CycloneDX goal runs in online mode. The Compose verifier also needs `certutil` from the NSS tools and a Playwright Chromium installation. Set `TEST_CHROMIUM_EXECUTABLE` to use a compatible installed Chromium. The frontend uses Node.js 22.13 or 24 and npm 10 or later. The coverage outputs are under `target/site/jacoco` and `frontend_1/coverage`.

| Report | Stage 04 | Stage 05 | Release candidate | Minimums |
| --- | --- | --- | --- | --- |
| Backend JaCoCo 0.8.16 | 89.21% / 67.29% / 94.04% | 89.25% / 67.29% / 94.04% | 88.83% / 67.66% / 93.51% | 85% / 63% / 90% |
| Frontend Vitest V8 4.1.12 | 64.48% / 58.88% / 52.97% | 69.01% / 65.08% / 60.71% | 69.01% / 65.08% / 60.71% | 62% / 55% / 51% |

The percentages are line, branch, and method or function coverage. The frontend statement gate is 60% against a measured 66.30%. The API client measured 90.90% lines, 86.84% branches, and 88% functions. At the candidate revision, the config, controller, and service packages measured 96.88%, 90.80%, and 93.60% line coverage. Their respective branch measurements were 64.86%, 55.56%, and 78.31%. The package floors require 88% line and 50% branch coverage. The Auth0 session module measured 15.90% lines in Vitest. The browser suite exercises its login, routing, and logout paths with a synthetic issuer. Coverage includes application source and omits test code and framework-generated coverage boilerplate.

Stage 05 retained the existing 96 backend and 22 frontend tests. Its 98 backend and 24 frontend tests passed with zero failures or skips. Its additions check disclosure through health endpoints, checkout rollback on a detected deadlock, literal rendering of catalog text, and shelf refresh and history after return.

## Fullstack isolation

The Compose verifier allocates a temporary project, passwords, database volume, loopback ports, TLS CA, and RSA signing key. Its override adds a test-only issuer with an explicit client and redirect URL, single-use Authorization Code flow, nonce, state, and a checked S256 PKCE verifier. The existing Auth0 browser client follows that flow. Spring uses normal issuer discovery, HTTPS, signature validation, role mapping, and MySQL persistence. The test CA is installed only in the temporary browser NSS database and backend trust store. Production builds contain neither the test provider nor its keys.

The Playwright suite exercises anonymous catalog search and details, the sign-in boundary, privileged inventory changes, five active loans, renewal, return, history, rating and duplicate rejection, messaging and a staff reply, same-browser subject isolation, server-side admin denial, and desktop/mobile keyboard and layout checks. The shell verifier checks database-dependent readiness, Flyway versions, restart persistence, graceful shutdown, and temporary resource cleanup.

The production Auth0 tenant, claim issuance, and live borrower durations remain unverified. The Stage 04 note on provisional student and academic durations still applies.

## Security and real MySQL failure handling

The existing signed-token fixtures cover accepted token types, invalid signatures, unsigned tokens, invalid issuer and audience, clock claims, protected paths, administrative role shape, and exact ownership. Stage 05 retained the stateless bearer-only request model and explicit CORS policy. HTTP tests verify role and resource decisions, input validation, state after failed writes, and safe errors. Repository queries bind inputs, size limits cap pages, and the React views render human-entered content as text. A regression confirms the display of literal markup and omission of unsupported image URI formats. Health-only Actuator exposure and frontend headers add runtime controls. Audit logs and reports omit token contents.

The direct deadlock test used an actual checkout and a separate, more heavily modified MySQL transaction on disposable rows. MySQL reported error 1213 in its performance-schema error counter and rolled the checkout back. The API returned a sanitized 409, stock and history remained intact, and a subsequent checkout succeeded. The production locking order stayed intact. The separate lock-timeout test also returned a sanitized 409 and preserved data.

## Supply chain and secrets

The Maven plugin generated a CycloneDX 1.6 SBOM with 116 backend components. npm generated a CycloneDX 1.5 SBOM with 17 frontend production components. Both lists included license metadata for every component. Trivy also produces CycloneDX reports and license and vulnerability metadata for each runtime image. License metadata is inventory evidence. Review applicable notices before redistribution. The scanner outputs belong in the ignored `security-scan-output` directory or CI artifacts.

The source scan checks the current commit and all accessible history with 100% redaction. The targeted rule detects literal database passwords in Spring's properties. The historical credential in the original commit and the unrelated public OAuth client ID are recorded in separate findings. The credential's activity or reuse has not been verified. Use the credential provider to revoke or rotate it if active, update affected bindings, and confirm the old credential is unusable. See [secret management](../security/secret-management.md).

## Stage 05 baseline results

| Verification | Result |
| --- | --- |
| Backend verifier and JaCoCo | Exit 0. 98 tests passed. No failures or skips. Coverage gates passed. The executable JAR passed startup, legacy restore and baseline, V1–V5 validation, and signed HTTP smoke tests. Missing datasource settings produced the expected exit 1. |
| Frontend install, TypeScript, coverage, and build | Exit 0. Vitest passed 24 tests with zero failures or skips. |
| Compose and Playwright 1.65.1 | Exit 0. Four fullstack scenarios passed with zero failures or skips. Restart retained six books, one borrowing history row, and one staff reply. Stopping MySQL affected readiness while liveness remained up. Graceful shutdown and isolated resource cleanup completed. |
| Maven and npm dependency audit | Exit 0. No database matches for the Maven SBOM or npm dependencies in the datasets used. |
| Container audit | Exit 1. The backend returned 4 matches, the frontend returned 1, and neither had a high or critical match with a disclosed fix. MySQL returned 373 matches, including 148 high or critical matches with a disclosed fix. The gate remains failed. |
| Actionlint 1.7.12 and Git whitespace | Exit 0 for both workflow files and the change set. Hosted CI and release execution remain pending. |

Trivy 0.76.2 used the database v2 snapshot updated on November 30, 2026 at 01:09 UTC and Java database v1 updated at 00:59 UTC. Image results included Alpine SecDB, Oracle OVAL, GitHub advisories, and Go vulnerability data. The archived report records the source of each match. The Maven scanner matched package identifiers from the CycloneDX report and warned about unsupported hash variants in that report. A separate check of 150 resolved Maven coordinates, including test scope, found no matches in the snapshot of 36,756 active GitHub-reviewed advisories. npm queried the npm registry audit service. These results reflect the data available during verification. [Trivy advisory data sources](https://trivy.dev/docs/latest/guide/scanner/vulnerability/)

The previously tested unprivileged Nginx base returned 97 matches including 26 high or critical matches with fixes. The official Alpine slim Nginx 1.30.8 image reduced it to 1 match. The MySQL 8.0 tag still pointed to the pinned 8.0.46 digest. A trial scan of the official 8.0.46 Debian variant returned 710 matches, including 87 high or critical matches with fixes.

## Release candidate results

| Verification | Result |
| --- | --- |
| Maven clean verify and executable JAR | 100 tests passed. Coverage gates passed. Flyway V1–V5, Hibernate validation, signed HTTP, and an unavailable issuer were verified. Public browsing remained available and a bearer token that could not be verified returned 401. |
| Frontend install, TypeScript, Vitest, and production build | 24 tests passed. Vitest measured 69.01% lines, 65.08% branches, and 60.71% functions. |
| Playwright and Compose | Four scenarios passed with synthetic users. Readiness, graceful shutdown, database persistence, and disposable project cleanup passed. |
| MySQL logical transfer | A fresh MySQL 8.0.46 source was restored into a separate MySQL 8.4.13 V5 schema. All 13 logical rows matched byte-for-byte in the dump, including Flyway history. Exact subject collation and Hibernate validation passed. |
| Container audit | The backend had four matches, the frontend one, and MySQL three. All three images sustained the gate of zero HIGH or CRITICAL matches with a published fix. |
| Maven and npm dependency audit | Neither audit returned a match in the datasets used. |
| Gitleaks | Current source passed. Full history returned exit 17 and three redacted findings. They identify the historical credential, a public OAuth client identifier, and a former synthetic bearer fixture. |
| Workflow lint and version check | Local verification passed. Hosted GitHub Actions had not run at this local checkpoint; live Auth0 remains NOT RUN. |

The release candidate adds two focused tests for issuer configuration and discovery failure. The existing behavioral checks and thresholds are preserved. The [image audit](../security/mysql-image-audit.md) records the final MySQL provenance and advisories, and the [release checklist](../deployment/release-candidate.md) records pending external verification.

## Subsequent hosted verification

[Run 46950683791](https://github.com/ArtiesXRyuu/ReactLibraryManagament/actions/runs/46950683791) at commit `c33bb04f45d9c63397624b494fe1ddc4fc8b60fb` completed on 2026-12-02. Source security passed. The backend dependency scan reported zero advisories but its cleanup failed with permission errors on the Trivy cache. Runtime image scanning failed the existing policy: backend 9, frontend 7, and MySQL 9 HIGH/CRITICAL matches with a published fix were reported. These results are specific to that hosted scan dataset and revision; they do not replace the earlier local results or certify a later revision.
