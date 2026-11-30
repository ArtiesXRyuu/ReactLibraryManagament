# Changelog

## v1.0.0-rc.1 — 2026-11-30

- Recovered the original university project and preserved its development history and SQL sources.
- Externalized datasource credentials, corrected JPA mappings and introduced Flyway V1–V5 with legacy validation.
- Replaced ad hoc authentication with a stateless resource server, signed Auth0 access tokens, RBAC and exact ownership.
- Made borrowing, return and inventory updates atomic. Added subject and book locks, a five-loan limit, due-date policy, and rollback verification.
- Modernized the catalog, reviews, private messaging and administration. Moved the React build to Vite and actual Auth0 SDK integration.
- Added Docker Compose, non-root application images, health checks, coverage thresholds, isolated fullstack tests, CI, and release artifact automation.
- Hardened the official MySQL 8.4 LTS image and verified logical migration from a MySQL 8.0.46 V5 schema. Kept a separate volume for the new database.
- Added project guides and synthetic screenshots. Replaced unverified visual assets in the runnable application with an original CSS illustration.
- Preserved release gates for historical credential review, redistribution rights, live Auth0 validation, and hosted CI execution.

See the [release notes and operator checklist](docs/deployment/release-candidate.md).
