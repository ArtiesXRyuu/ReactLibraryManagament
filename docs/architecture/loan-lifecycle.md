# Loan lifecycle

Loan and inventory writes share the book-row lock described in [Loan transaction management](transaction-management.md). A user can operate on their own checkout only. The owner key comes from the validated principal and retains exact subject equality. Routes, successful response bodies and the ISO date format are unchanged.

```mermaid
sequenceDiagram
    participant Client
    participant Service
    participant MySQL
    Client->>Service: Authorized borrow or return(bookId)
    Service->>MySQL: Begin transaction, select book for update
    Service->>MySQL: Read owned checkout and count active loans
    alt Borrow and no active duplicate, copy available
        Service->>MySQL: Decrement availability, insert checkout
        Service->>MySQL: Commit together
        Service-->>Client: 200, updated Book
    else Return and owned checkout exists
        Service->>MySQL: Increment availability, insert History, delete checkout
        Service->>MySQL: Commit together
        Service-->>Client: 200
    else Rejection or write failure
        Service->>MySQL: Roll back
        Service-->>Client: Safe status and reason
    end
```

```mermaid
stateDiagram-v2
    [*] --> NoActiveLoan
    NoActiveLoan --> Active: borrow 200, stock -1
    Active --> Active: renew eligible loan 200
    Active --> Active: duplicate borrow 409
    Active --> Returned: return 200, stock +1 and one snapshot
    Returned --> Returned: repeated return or renewal 404
    Returned --> Active: new eligible borrow 200
```

| Operation | Conflict and retry behavior |
| --- | --- |
| Borrow | 404 for a missing book. 409 for an existing owned checkout, no available copy, or legacy inventory mismatch. On success the checkout and decrement are committed together. A retry while the checkout is active is a conflict. A later borrow after return is a new operation. |
| Return | 404 for a missing book, a previous return, or a checkout owned by someone else. The single successful return restores inventory and captures checkout date, actual return date, and the book snapshot. |
| Renew | 404 for missing or inaccessible active checkout. A return that wins the lock first leaves no row to renew. If renewal wins, return can still remove the updated checkout. The inventory and checkout ID are unchanged by renewal. |
| Inventory changes | Admin increases adjust both counters. Decreases can remove an available copy only. Active loans are preserved. |
| Delete | 409 while a loan is active. If deletion wins before a borrow, the borrow sees 404. A rejected or failed deletion preserves reviews and the book. Successful deletion removes reviews and preserves past snapshots. |

The existing due-date rule remains today plus seven days. Renewal still applies only when the stored due date has not passed. An overdue renewal continues to return 200 with no change, a legacy behavior to resolve in Stage 04.4. Weekend handling remains a display adjustment. The legacy student/staff comparisons, their proposed adjustments, and frontend limits were left in place. New policies and a change to the overdue HTTP contract require a separate decision.
