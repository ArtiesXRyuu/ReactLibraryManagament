# v1.0.0-rc.1 release candidate

The application originated as a university project and was recovered and modernized for portfolio and engineering review. This candidate has reproducible Linux builds, new-database and legacy Flyway checks, a verified MySQL 8.4 logical restore path, non-root application containers, and automated local coverage and browser evidence. [Changelog](../../CHANGELOG.md)

## Release checklist

| Gate | Status |
| --- | --- |
| Local runtime, regression, and image policy | Verified with the final local tools and observed scan dataset. |
| Historical datasource credential | A redacted scan confirmed a literal password in the original history. Determine whether it is active or reused. Rotate or revoke it, update affected systems, and verify the old credential is unusable if applicable. Keep the actual value out of reports. |
| Redistribution and asset provenance | Pending owner approval. The repository contains no repository-wide license. |
| Live Auth0 | NOT RUN. Complete the tenant checklist with authorized accounts before using the system with real identities. |
| Hosted CI, publishing and deployment | NOT RUN. Review the intended revision in hosted CI and complete the credential and distribution checks before approval. |

## Licensing and provenance

Git preserves the original academic source and SQL. The legacy SQL is provenance material and may contain historical identifiers and cover bytes with unverified rights. It is excluded from image build contexts, automatic seeding, and upload packages. The former frontend images had no verified licensing record. They were removed from the current checkout and the home view uses an original CSS illustration. Git still records the earlier assets and SQL.

New screenshots come from the isolated application with fictional titles and accounts. The root repository and application code have no owner-selected license. License strings and notices in the component SBOMs describe those components and do not grant a license for the whole repository. Review dependency and image notices, including MySQL and its separately licensed runtime components, and obtain authorization before redistributing any files. The image carries notices for the rebuilt gosu components.

## Artifact preparation

Static asset builds, the executable `library-backend.jar`, application and image CycloneDX files, and SHA-256 verification metadata are local evidence. The preview application uses synthetic test issuers only within the temporary E2E infrastructure. Keep local verification evidence private until distribution rights are established. A distributable source archive would need a separate provenance review.

After building the candidate images and collecting the artifacts in a dedicated local directory, record the source commit, image metadata and checksums. Run this from the same committed revision used for the builds.

```bash
python3 scripts/release-manifest.py 1.0.0-rc.1 --artifacts "$artifact_dir"
(cd "$artifact_dir" && sha256sum --check SHA256SUMS)
```

The manual workflow verifies the version in the Maven POM and npm package, builds the three runtime images, runs the unchanged image policy, and prepares a checksummed archive and manifest. The operator must confirm credential mitigation and redistribution rights before packaging. The workflow creates a GitHub Actions artifact and has repository read permissions. It has no registry push or release creation step. [Release workflow](../../.github/workflows/release-artifacts.yml)
