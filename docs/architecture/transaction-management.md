# Loan transaction management

## Scope and prior behavior

The authenticated loan controller passes the validated JWT subject to BookService. AdminController routes are still protected by the Stage 04.1 admin policy. Before Stage 04.3 the services used ordinary reads followed by managed writes. An ordinary read could see the same stock or active loan in multiple transactions. The checkout unique key barred exact duplicates, but did not coordinate the last copy across different borrowers. Return and renewal could work on the same checkout concurrently. Admin quantity changes could overwrite a borrow or return stock update. Admin delete checked for active loans without sharing the checkout lock protocol.

| Workflow | Current storage and transaction behavior |
| --- | --- |
| Borrow | Exact subject lock, book primary-key write lock, owner/book checkout lookup, active-loan limit and inventory consistency checks, stock decrement and checkout insert in one transaction. |
| Return | Exact subject lock, book write lock, owner/book checkout lookup, consistency check, stock increment, snapshot insert and checkout removal in one transaction. |
| Renew | Book write lock, exact owned checkout lookup, due-date update on the managed checkout if eligible. |
| Current loans | Read-only transaction, one owner-scoped checkout query and one batch book query. Loan lookup uses ID value equality. |
| Loan count | Read-only transaction and one exact-subject SQL COUNT, with the existing binary comparison. |
| Admin increase/decrease | Same book lock, active-loan count, both stock counters updated in one transaction. |
| Admin delete | Same book lock, reject active loans or inconsistent stock, explicitly remove reviews and delete the book in one transaction. Existing history snapshots are independent. |
| Admin create | A new row starts with the same total and available stock, with no existing row to lock. |

The V1–V4 migrations and constraints remain in force. Stage 04.4 adds a V5 table for exact subject locks. The same lock applies across service instances sharing MySQL.

## Lock and isolation choices

The production write entry points use Spring-managed transactions at READ COMMITTED. Borrow and return first lock the exact subject row. The mutation paths then lock the target book row by primary key with JPA PESSIMISTIC_WRITE, which Hibernate translates to a MySQL locking read. The transaction acquires the book lock before reading its active checkout or quantity for a decision. The borrow path counts all active loans under the subject lock. Renewal and administrative operations lock only the book. See [Borrower categories](borrower-categories.md). Subsequent reads see the winning transaction's committed state after a wait. A writer holds the row lock until commit or rollback. Checkout/history writes and review cleanup occur only after that book lock. Each operation touches a single book. Multi-book operations would require an explicit global ordering before they can share this protocol.

The locking helper requires an existing transaction. The controllers call the proxied services, and their normal write entry paths acquire the applicable locks first and do not preload a managed Book. The methods use REQUIRED propagation and participate in a surrounding transaction if called that way. New callers must preserve the lock-first discipline and avoid passing a persistence context that already contains an older Book snapshot. Checkout and history inserts, removals and managed updates use the same persistence context. Dirty checking avoids copying stale counters from detached objects. No bulk inventory UPDATE is used and no separate commit occurs for the History write or review cleanup.

Optimistic locking would add a version column and require handling the checkout/history side effects of a losing transaction. Conditional atomic stock updates can solve the last-copy counter, but would still require transaction coordination with duplicate loans, return and renewal ownership, and delete. Managed pessimistic locking fits the existing schema and makes the whole per-book decision serial while keeping unrelated books independent. Contention costs one blocking row lock on a popular book.

```mermaid
flowchart TD
    BR[Borrow or return] --> SL[Acquire exact subject row lock]
    SL --> BL[Acquire book row write lock]
    Other[Renew, review, or inventory update] --> BL
    BL --> Rules[Read current state and apply operation rules]
    Rules --> End[Commit writes or roll back]
    End --> Release[MySQL releases locks]
```

## Rollback, errors, and legacy stock

The runtime invariant for eligible inventory mutations is `copies = copies_available + active_checkout_count`. The count runs under the book lock. Existing rows that violate it are reported as HTTP 409 and retain their current values. Renewal does not touch either quantity. A read-only diagnostic for an operator, from an approved read-only copy, is:

```sql
SELECT b.id, b.copies, b.copies_available, COUNT(c.id) AS active_loan_count
FROM book b LEFT JOIN checkout c ON c.book_id = b.id
GROUP BY b.id, b.copies, b.copies_available
HAVING b.copies - b.copies_available <> COUNT(c.id);
```

Runtime failures propagate across the transaction proxy and cause rollback. Business rejections are unchecked exceptions. Legacy checked exceptions in loan write paths were removed. HTTP error translation happens in a scoped controller advice after the transaction boundary. It returns 400 for invalid arguments, 404 for absent or inaccessible resources, 409 for conflicts, and a generic 500 for unexpected persistence failure. The existing REST security layer still returns 401 or 403. MySQL lock timeout 1205 and deadlock 1213 are mapped to generic 409 busy responses. There is no automatic retry. A client must read the current state before retrying an ambiguous response. Unexpected SQL details and subjects are omitted from responses.

This strategy coordinates the application paths that follow the protocol. External writers need the same ordering and invariant. The physical constraints remain an independent guard, but cannot guarantee the cross-table equation by themselves. On a busy system measure lock contention before changing isolation or timeout settings.
