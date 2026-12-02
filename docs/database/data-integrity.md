# Data integrity and verification

## Checks and boundaries

The read-only V2 check reports counts for missing mandatory values, orphaned or missing book references, duplicate byte-exact owner/book keys, invalid stock, invalid ratings, malformed or out-of-range dates, empty or oversized identities, and non-reversible transcoding. The operator check calls the same preflight before allowing a baseline. V2 repeats it after a baseline to catch data changed since the check. It does not modify any domain row or run DDL.

| Integrity rule | Enforcement |
| --- | --- |
| Existing book for active loans and reviews | `fk_checkout_book`, `fk_review_book`, both RESTRICT |
| At most one checkout and review per exact subject/book | `uq_checkout_subject_book`, `uq_review_subject_book` |
| Inventory boundaries | `ck_book_inventory` and NOT NULL counts require `0 <= available <= total` |
| Rating boundaries | `ck_review_rating` and NOT NULL enforce 0–5 at existing decimal precision |
| Mandatory owner/relationship and calendar dates | Required identities, books and dates use NOT NULL and subject/date CHECK constraints |
| Message identity and status | Nonblank owner, optional nonblank staff identity, binary comparisons and `closed` constrained to 0/1 |
| History retention | An independent snapshot, with no book FK or cascading delete |

The checks operate on individual rows. They do not enforce that available inventory plus active checkouts equals the total, and they do not implement concurrency control. Stage 04.3 coordinates application writes through one book-row lock and checks the cross-table invariant before stock changes. See [Loan transaction management](../architecture/transaction-management.md). The database preserves its existing subject width and accepts Unicode for legacy compatibility. Authorization remains an application concern.

## Evidence from isolated MySQL

The suite verifies fresh sequential migration, checksum mismatch rejection, no repeat work, and an explicit baseline upgrade using the original CREATE statements. It compares row values and counts for all five tables, including exact subject bytes, date tokens, review microseconds and image bytes, and compares the final domain SHOW CREATE TABLE outputs between fresh and upgraded databases. Invalid synthetic legacy sources and schema drift are rejected without editing records. A separate test introduces a late invalid record after an explicitly verified baseline to verify that V2 still stops.

Actual constraint tests cover orphan writes, restricted book deletion, duplicate review/loan keys, distinct case/trailing-space/Unicode normalization keys, oversized and NULL identifiers, negative/excess stock, invalid/NULL ratings, and impossible dates. The UTF-8 check includes Turkish, CJK and supplementary-plane text. The existing signed-JWT HTTP tests verify case-sensitive owner isolation on the migrated schema. A new HTTP regression exercises refusal to delete an actively borrowed book, then successful deletion after return with history preserved.

## EXPLAIN evidence

MySQL 8.0.46 used these plans on a fixture with 120 generated rows per access path. Index selection on a different data distribution can differ.

| Query and relevant predicate | Selected index | Access type |
| --- | --- | --- |
| Book category equality | `ix_book_category` | ref |
| Checkout exact subject with indexed prefilter | `uq_checkout_subject_book` | ref |
| History exact subject, descending ID, limit | `ix_history_subject` | ref |
| Own messages exact subject, descending ID, limit | `ix_messages_subject` | ref |
| Open admin queue, descending ID, limit | `ix_messages_closed` | ref |
| Reviews by book, descending ID, limit | `ix_review_book` | range |
| Book title LIKE with a leading wildcard | No index selected | ALL |

## Stage 04.2 run

The offline backend verifier passed 49 tests with zero failures, errors or skips on MySQL 8.0.46 and Flyway 9.22.3. This includes the existing 36 cases, one additional HTTP book deletion case and 12 migration/integrity cases. The legacy comparison preserved one book, three checkout rows, one history snapshot, one message and one review. It checked leap-day dates, the review's six fractional digits, Latin-1 text and exact image bytes. The upgraded database defaults and domain tables matched a fresh V4 database.

The packaged operator check and baseline command ran against a restored synthetic backup in a separate disposable schema. The restore preserved the sample title and binary image bytes. The read-only entry point left no history table. The approved entry point wrote only the version 1 baseline entry. The application's own test schema reached V4 through a fresh start and the packaged server reported no pending migration on restart.
