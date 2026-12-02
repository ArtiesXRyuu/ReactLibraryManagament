# Borrower categories and per-subject coordination

The authenticated Spring Security JWT remains the authority for borrower identity. Controllers take the exact `sub` from the validated principal. Only its signed `borrowerCategory` claim can select a different loan period. Values submitted in the query string or request body have no effect. Existing `userType=admin` RBAC remains separate. An administrator with no qualifying borrower claim receives the standard loan policy.

Configure exact claim values with `LIBRARY_LOANS_STUDENT_CLAIM_VALUE` and `LIBRARY_LOANS_ACADEMIC_CLAIM_VALUE`. Both default to empty. An empty mapping disables that category. Missing, blank, unknown or incorrectly typed claims fall back to STANDARD. Reserved admin and duplicate mappings fail startup. The provider must populate the claim from trusted directory or membership data independently of editable user profiles. The synthetic `student-test` and `academic-test` settings used in test fixtures are not verified Auth0 configuration. There is no new local account or password system.

## User-wide limit across books

Book locking cannot serialize two different book requests by the same user. V5 creates `loan_subject_lock` with one VARCHAR(45) primary key using the same `utf8mb4_0900_bin` NO PAD identity comparison as checkout. Borrow and return acquire the exact subject row using an InnoDB upsert that holds its exclusive lock even when the row exists and its value does not change. They then acquire the existing book row lock. Borrow counts active loans under the subject lock and rejects a count of five or greater before changing stock.

Renewal and admin inventory/deletion do not change the subject-wide count by themselves. They take only the book row. No path takes a subject lock after a book lock. The lock, fresh count and writes share the existing READ COMMITTED transaction and are released at commit or rollback. The coordination rows carry no account attributes or balance. They persist after successful operations. Do not prune them while application writers are active. No migration backfills coordination rows or alters existing domain rows.

Case and trailing-space distinctions are checked with actual signed HTTP requests. Distinct Unicode normalizations also have separate locks and counts in MySQL, verified through the internal service. The existing public JWT subject validator still rejects non-ASCII subjects. Old data already over five remains intact. Owners can return books, but borrowing remains blocked until the count drops below five.
