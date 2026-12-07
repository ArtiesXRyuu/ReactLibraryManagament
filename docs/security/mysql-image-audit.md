# MySQL image audit

The release candidate uses a hardened build of the official MySQL 8.4 LTS image. The image gate is unchanged. It fails on HIGH or CRITICAL matches for which the vulnerability source lists a fix.

## Image selection and findings

| Candidate | Provenance and platform | Matches / distinct advisories | HIGH or CRITICAL with a fix |
| --- | --- | ---: | ---: |
| Stage 05 `mysql:8.0.46` | Docker Official Image `sha256:7dcddc01f13bab2f15cde676d44d01f61fc9f99fe7785e86196dfc07d358ae2b`, Oracle Linux 9.7 | 373 / 270 | 148 |
| `mysql:8.0.46-debian` | Docker Official Image `sha256:9382e4f6f7f013231049ab854de9d0810594d028f4237b67102acc7ade8e3a99`, Debian 12.13 | 710 / 320 | 87 |
| `mysql:8.4.13.1` | Docker Official Image `sha256:8c233bad33d520a7aae1c1e619c3a9775f4a1ba2d463d692fada04ec7f40be00`, Oracle Linux 9.9 | 82 / 82 | 35 |
| Project-built 8.4.13 LTS | Same official 8.4.13.1 base and MySQL server RPM with the hardening below | 3 / 3 | 0 |

The registry's 8.0 channel still resolved to the Stage 05 digest when tested. Its 373 matches consisted of 291 Oracle Linux package matches, 20 bundled Python package matches and 62 Go standard library matches in `gosu`. The gate totals in those groups were 113, 9 and 26. Repeated advisories can affect multiple related RPMs. The raw scan did not report matches against the MySQL server RPM. That observation describes scanner coverage and does not substitute for vendor advisory review. [Official image build manifest](https://github.com/docker-library/official-images/blob/master/library/mysql)

| Example evidence | Installed or affected version | Severity | Published fix |
| --- | --- | --- | --- |
| Oracle Linux curl, CVE-2026-11856 | 7.76.1-35.el9_7.3 | HIGH | 7.76.1-44.el9_9.1 |
| MySQL Shell vendored certifi, GHSA-6q48-6c7w-9gw2 | 2026.2.25 | CRITICAL | 2026.10.18 |
| MySQL Shell vendored cryptography, CVE-2026-69247 | 46.0.5 | HIGH | 50.0.0 |
| `gosu` Go standard library, CVE-2026-111943 | Go 1.24.6 | HIGH | Go 1.26.10 or 1.27.3 |

The pinned registry digests and the upstream recipe establish the official source. The 8.4 server package reports version 8.4.13 and the image/server RPM carries patch revision 8.4.13.1. Connector/J 26.10.0 and Flyway 12.4.0 passed tests against that server. The 8.0 variants remained above the gate. The 8.4 LTS base removed the flagged Oracle Linux RPM versions while keeping the application on MySQL. [Official 8.4 image recipe](https://github.com/docker-library/mysql/blob/b5f66ae30918ed92c170f6c9ba5dd662fccbe66c/8.4/Dockerfile.oracle)

## Runtime changes and remaining advisories

The [database Dockerfile](../../mysql/Dockerfile) removes the unused MySQL Shell RPM and its leftover Python caches from the runtime filesystem. The application's server, upstream initialization entrypoint, classic client and `mysqldump` remain. It replaces the privilege-drop helper with gosu 1.19 built using Go 1.27.3, the exact upstream source revision and unchanged module checksums. Build inputs and the Go image are pinned. The image tests the helper as the `mysql` user before packaging. The scanner runs against the resulting image with its existing policy. [Upstream gosu source](https://github.com/tianon/gosu/tree/6456aaa0f3c854d199d0f037f068eb97515b7513)

Three matches remain visible in the report. The gate passes for this snapshot.

| Advisory | Component | Severity | Published fix |
| --- | --- | --- | --- |
| CVE-2026-61801 | `github.com/moby/sys/user` 0.1.0 | MEDIUM | 0.4.1 |
| CVE-2026-39824 | `golang.org/x/sys` 0.1.0 | UNKNOWN | 0.44.0 |
| CVE-2026-97054 | Go 1.27.3 standard library | MEDIUM | Go 1.26.11 or 1.27.4 |

Trivy 0.76.2 used the November 30, 2026 vulnerability database. The final report includes advisory IDs, severities, fixed versions and package paths. The local paths are `security-scan-output/mysql-80-baseline.json` and `security-scan-output/mysql-image-audit.json`. Scanner data includes Oracle Linux OVAL, GitHub advisories and the Go vulnerability database. [Verification commands and coverage](../testing/test-and-security-verification.md)

The previous TESTOPS-20 image failure was resolved for the tested snapshot. Subsequent hosted run 47732270020 reported nine HIGH/CRITICAL findings with fixes in the MySQL image. The package update is subject to a fresh scan; the gate remains unchanged. Historical credentials, licensing approval, and live Auth0 are separate release gates. [Release checklist](../deployment/release-candidate.md)
