# Borrowing policy verification

Run `bash scripts/verify-backend.sh --offline` from `LibraryEnd/springboot_library` with the existing JDK and Maven cache settings. The fixture generates TLS and RSA keys for a disposable loopback issuer, enables synthetic borrower claim values, and creates isolated MySQL schemas. The original legacy and Stage 04.3 concurrency tests still run. The verifier checks that each required suite executes without skips and exercises the executable JAR using three independently signed borrower-category tokens.

## Policy coverage

| Scenario | Assertion |
| --- | --- |
| POL-01 | Default policy is seven calendar days and persists an ISO due date. |
| POL-02 | A signed, configured student claim receives 27 days. |
| POL-03 | A signed, configured academic claim receives 37 days. A Saturday candidate is persisted as Monday. |
| POL-04 | Admin RBAC alone still gives the standard category and five slots. |
| POL-05 | Missing, unknown, malformed and incorrectly typed claims get the standard category. Empty mappings safely disable privileges. |
| POL-06 | Forged query subject and categories do not change the stored owner or loan period. |
| POL-07 | A borrower below the cap can take another book. |
| POL-08 | At or above five, checkout returns 409 and the requested book stock is unchanged. |
| POL-09 | Returning a loan restores capacity once the active count falls below five. |
| POL-10 | Saturday candidate moves two days to Monday. |
| POL-11 | Sunday candidate moves one day to Monday. |
| POL-12 | An ordinary weekday is preserved. |
| POL-13 | Fixed dates cover month end, year end and leap day. |
| POL-14 | Renewal uses the current category and preserves the later existing date without changing stock. |
| POL-15 | Overdue renewal returns 409, with due date and inventory unchanged. |
| POL-16 | Renewal is permitted on the due date. |
| POL-17 | An overdue return still commits stock and history. |
| POL-18 | A new category does not alter an existing date merely by appearing in the principal. |
| POL-19 | A fixed instant yields different business dates in UTC and Europe/Istanbul. |
| POL-20 | React renders server-provided cap, capacity and loan days, displays the stored date as received and distinguishes safe conflict messages. |

The isolated MySQL HTTP suite uses a fixed business clock. Authentication tokens use actual wall-clock expiration for the existing JWT validator. The standalone JAR uses the application UTC clock.

## MySQL limit concurrency

The concurrency harness holds a subject or book row on an independent connection, observes waiting transaction IDs in Performance Schema, then releases the lock. Requests use separate HTTP threads, transactions and JDBC connections. Results are checked after commit with independent database queries.

| Scenario | Assertion |
| --- | --- |
| LIMIT-01 | Two different books compete for a single remaining slot. One gets 200 and one 409, with one decrement and an active count of five. |
| LIMIT-02 | Four different books compete for two remaining slots. Two succeed and the other two leave inventory unchanged. |
| LIMIT-03 | An at-limit borrower returns one book while requesting another. The committed count and stock reflect the lock winner without leaking a slot. |
| LIMIT-04 | Different users waiting on the same book row preserve the single last-copy winner in the Stage 04.3 regression. |
| LIMIT-05 | An exclusively held subject lock does not block another subject differing in case, trailing space, or Unicode normalization. The first subject is already at five. The Unicode test uses the internal service and SQL because the existing public JWT contract rejects Unicode subjects. |
| LIMIT-06 | A concurrent no-stock rejection does not consume future capacity. A separate existing controlled rollback test also verifies a post-insert failure leaves no checkout, inventory change, or consumed slot. |

V5 is tested on a fresh database, after the legacy baseline, and as a forward-only V4 upgrade. The V4 test compares prior checksums, domain DDL, active due dates, and history before and after V5. The new table has no backfilled rows. No external tenant, real database or user data is involved.

## Execution results

The final Linux run used Temurin JDK 21.0.9, Maven 3.9.5 and MySQL 8.0.46. Complete offline clean verify ran 88 backend tests with zero failed, errored or skipped. This includes the prior 64 behavioral cases, nine additional HTTP/limit cases, fourteen calendar and policy cases, and one additional V4 upgrade case. The executable JAR verified standard, student, and academic signed checkout, stored due date and return. TypeScript, five Jest tests, and the production build passed. Existing CRA/Jest warnings remain. Real external login and deadlock injection were not run.
