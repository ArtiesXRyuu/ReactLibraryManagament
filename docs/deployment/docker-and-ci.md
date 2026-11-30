# Docker and CI

## Local Compose installation

Use Docker with BuildKit and Compose v2. Copy the Compose settings from the root `.env.example` into a private environment file. Provide distinct randomly generated values for `LIBRARY_DB_PASSWORD` and `LIBRARY_DB_ROOT_PASSWORD`.

```sh
docker compose --env-file .env.local config --quiet
docker compose --env-file .env.local up --build --wait
docker compose --env-file .env.local ps
docker compose --env-file .env.local down
```

The frontend is available at `http://127.0.0.1:4173` by default. The frontend proxies same-origin `/api/` requests to the backend. The backend and MySQL are reachable only on the Compose networks, and MySQL has a separate internal network. The database uses the `library-db-v84` named volume. Keep an existing 8.0 volume separate and use the [logical transfer procedure](../database/migration-guide.md#moving-a-populated-v5-database-from-mysql-80-to-84). The application connects as `library_app` with `sslMode=REQUIRED`. Replacing credentials in the environment file does not update an existing MySQL user's password. Keep the private configuration and named volume together during normal restarts.

### Images and runtime settings

| Component | Build | Runtime |
| --- | --- | --- |
| Backend | Eclipse Temurin Java 21 and the Maven 3.9.5 Wrapper | Eclipse Temurin Java 21.0.13.1 JRE on Alpine, UID 10001 |
| Frontend | Node.js 24 on Alpine, lockfile-based install, Vite | Official Nginx 1.30.8 on Alpine slim, UID 101 |
| Database | Pinned official MySQL image and a pinned Go builder for gosu | Hardened MySQL 8.4.13 LTS with a persistent local volume |

The Dockerfiles pin upstream images by digest. In the local release candidate build Docker reported 278,610,033 bytes for the backend, 19,511,649 for the frontend and 820,144,053 for MySQL. The backend and frontend built and ran with the declared non-root identities. Their runtime images contain the packaged executable or static assets and omit the source tree, dependency caches, and private configuration. The backend and frontend use read-only root filesystems, writable temporary filesystems, dropped capabilities, and no-new-privileges. The JVM uses container memory limits when present. Local Compose leaves resource ceilings to the host. Configure explicit limits and monitor capacity for shared deployments.

Flyway applies V1–V5 at backend startup. JDBC connectivity is part of backend readiness. Liveness reflects the application process and stays independent of MySQL. Both probes return status only. Nginx serves `/healthz` and blocks Actuator requests at the frontend. SPA routes fall back to `index.html`, hashed assets have immutable caching, and API and HTML responses use `no-store`. Content Security Policy uses the application origin and configured HTTPS origins. API requests have a 1.5 MiB gateway limit. Nginx access logging is disabled to avoid collecting request query data. The backend receives SIGTERM and drains requests before closing its datasource.

### HTTPS and authentication

The local HTTP endpoint supports anonymous browsing. For authenticated operation, terminate TLS at a trusted reverse proxy or ingress and forward requests to the frontend. Preserve the external Host and set `X-Forwarded-Proto` from the trusted edge connection, replacing any client-supplied value. Restrict direct access to the frontend listener to the edge. Enforce redirects and HSTS at that edge. Keep the backend and database on private networks, preserve JWT issuer verification, and use verified database TLS for any connection that leaves the local Compose network.

The frontend's public `VITE_OIDC_ISSUER`, `VITE_OIDC_CLIENT_ID`, `VITE_OIDC_AUDIENCE`, and optional `VITE_API_BASE_URL` are build arguments. Rebuild the frontend image to change them. Set the matching backend `OKTA_OAUTH2_*` values at runtime and register the exact HTTPS web, callback, and logout URLs with Auth0. A separate HTTPS API origin also requires the exact frontend origin in `LIBRARY_SECURITY_ALLOWED_ORIGINS`. Keep database credentials and TLS keys in protected runtime configuration.

A build behind a managed HTTPS proxy may require the operator's CA in the builder. Use BuildKit secret mounts plus npm's `NODE_EXTRA_CA_CERTS` and Maven's trust store and proxy settings for the relevant build steps. Preserve TLS verification and keep proxy configuration, CA overrides, and test keys outside the final images. This is distinct from the temporary CA used by the E2E test.

## Automation

```mermaid
flowchart LR
    Ref[GitHub CI event] --> Back[Backend tests and coverage]
    Ref --> Front[Frontend tests and Docker Compose E2E]
    Ref --> Scan[Source and Git-history scans]
    Back --> Evidence[Verified artifacts and reports]
    Front --> Evidence
    Scan --> Evidence
    Dispatch[Approved manual release preparation] --> Version[Check version and build images]
    Version --> Gate[Scan runtime images]
    Gate --> Package[Manifest, SBOMs and checksums]
```


The CI workflow has independent backend, frontend and container, and source security jobs. It runs the real MySQL verifier, JaCoCo and Vitest thresholds, Vite build, Playwright on Compose, npm and Maven dependency scans, image and license scans, and Gitleaks. It uploads test, coverage, build and redacted scan artifacts. Jobs use read-only repository permissions and disable checkout credential persistence. Action revisions are pinned to commit SHAs verified against their upstream tags. [GitHub Actions source repositories](https://github.com/actions)

The release workflow accepts a checked version string through a manual trigger. It builds tagged local images, scans them, and packages a Docker archive, image SBOMs, source revision, and SHA-256 checksums. Uploading these build artifacts is separate from registry permissions, GitHub Releases, and production deployment. Hosted Actions and release runs are pending execution.

The scanner reports all runtime image findings. Its gate fails on high or critical advisories with a published fix. The hardened MySQL 8.4 candidate passed this gate in the recorded scan. Read the [MySQL audit](../security/mysql-image-audit.md) and [operator release gates](release-candidate.md).

## Troubleshooting

- If MySQL initialization stalls, inspect its health and logs. To preserve a local installation, leave its volume attached. The E2E harness removes its own temporary volumes.
- If health checks fail only behind an HTTP proxy, verify loopback probes bypass that proxy. Check readiness and liveness independently.
- If sign-in returns an audience or issuer error, compare the approved Auth0 settings with the runtime backend and build-time frontend values. Keep JWT validation active.
- Run the isolated verifier for disposable test authentication and persistence checks. See [test and security verification](../testing/test-and-security-verification.md).
