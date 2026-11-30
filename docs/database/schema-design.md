# MySQL schema design

## Original schema and relationships

The historical files under `mysql/` are retained unchanged. The schema file declares `librarydatabase`, replaces five tables, and contains seed statements. Scripts 2–5 add books. The verification imported only the five original CREATE statements into disposable MySQL 8.0.46, and confirmed InnoDB, `latin1_swedish_ci`, and one primary index per table using SHOW CREATE TABLE and INFORMATION_SCHEMA. There were no foreign keys, checks, secondary indexes or business keys.

All IDs are generated `BIGINT AUTO_INCREMENT` primary keys, mapped as Java Long. Original non-ID columns were nullable. The only non-NULL default was `messages.closed = 0`.

| Table | Original fields other than ID | Current physical and application contract |
| --- | --- | --- |
| `book` | `title`, `author` VARCHAR(45), `category` VARCHAR(11), `description` TEXT, `copies`, `copies_available` INT, `img` MEDIUMBLOB | Title and counts required, stock CHECK, category index. Remaining fields optional. The image stays binary in MySQL and a String in the existing Java/JSON contract. |
| `checkout` | `user_email`, `checkout_date`, `return_date` VARCHAR(45), `book_id` BIGINT | Owner and book required. Both dates become DATE. `return_date` is the scheduled due date. Unique owner/book and restrict FK. |
| `history` | `user_email`, `checkout_date`, `returned_date`, `title`, `author` VARCHAR(45), `description` TEXT, `img` MEDIUMBLOB | Owner, checkout date, actual return date and snapshot title required. Both dates become DATE. Optional snapshot data and binary images are retained. Independent snapshot without a live-book reference. |
| `messages` | `user_email`, `admin_email`, `title` VARCHAR(45), `question`, `response` TEXT, `closed` TINYINT(1) | Owner, title, question and closed flag required. Staff owner and response remain optional. Closed flag defaults to 0 with a CHECK for 0/1. |
| `review` | `user_email` VARCHAR(45), `date` DATETIME(6), `rating` DECIMAL(3,2), `book_id` BIGINT, `review_description` TEXT | Owner, book, time and rating required. Restrict FK and unique owner/book. Rating CHECK accepts 0–5, matching the existing submission UI and preserving existing decimals such as 4.25. |

## Entity relationships after V5

```mermaid
erDiagram
    BOOK ||--o{ CHECKOUT : "active loans"
    BOOK ||--o{ REVIEW : "ratings"
    BOOK {
        bigint id PK
        varchar title
        int copies
        int copies_available
    }
    CHECKOUT {
        bigint id PK
        bigint book_id FK
        varchar user_email
        date checkout_date
        date return_date
    }
    REVIEW {
        bigint id PK
        bigint book_id FK
        varchar user_email
        decimal rating
        datetime date
    }
    HISTORY {
        bigint id PK
        varchar user_email
        varchar title
        date returned_date
    }
    MESSAGES {
        bigint id PK
        varchar user_email
        varchar admin_email
        boolean closed
    }
    LOAN_SUBJECT_LOCK {
        varchar subject PK
    }
```

Owners are signed external subjects while history, messages, and subject locks are separate entities without account-table foreign keys.

## Unicode, identity and time

The database and domain tables default to `utf8mb4_0900_ai_ci`. MySQL widens legacy TEXT to MEDIUMTEXT where required to preserve its character capacity. The migration never transcodes MEDIUMBLOB data. Legacy text is interpreted using the declared Latin-1 encoding. Preflight checks reversible transcoding, and cannot infer whether an earlier client stored mojibake. Legacy Turkish characters representable in Latin-1 are preserved. The new schema supports the full Turkish alphabet, emoji and CJK text.

Identity columns are `VARCHAR(45) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin`. MySQL reports this collation as NO PAD. Case, trailing spaces and canonical Unicode representations remain distinct at the unique key. Repository SQL keeps an explicit byte-exact predicate and adds indexed equality as a prefilter. The application still uses the exact JWT subject from the single trusted issuer and enforces the existing 45-character limit before writing. Wider or non-ASCII legacy values are not mapped to people or normalized. The database supports distinct Unicode values, while the existing application JWT contract accepts only ASCII subjects.

Checkout and history use calendar dates with no time zone. Preflight accepts only an exact ISO date in MySQL's supported date range. JPA converts the existing ISO String fields to LocalDate at the persistence boundary, so JSON and loan calculations retain their original contract. Review DATETIME(6) stays a wall-clock timestamp with no offset. The upgrade preserves its microseconds and does not reinterpret historical timestamps or change connection time-zone policy.

## Indexes and delete behavior

- `ix_book_category` supports category equality. The existing contains-title search is a leading-wildcard LIKE and receives no ordinary title index.
- `uq_checkout_subject_book` also supports owner-first lookups. `ix_checkout_book` supports the FK and checks for active loans before admin deletion.
- `uq_review_subject_book` enforces the service's one-review-per-subject rule. `ix_review_book` supports public book review reads and the FK.
- `ix_history_subject` and `ix_messages_subject` support owner filtering with the primary key appended by InnoDB. `ix_messages_closed` supports the admin queue sorted by ID.
- Both book FKs restrict update/delete. The admin service returns HTTP 409 while active loans exist. When no active loan exists it explicitly removes reviews before deleting the book, preserving its prior successful-delete behavior. History survives because it contains independent snapshots. Stage 04.3 serializes the application borrow and delete paths using the same book-row lock. The FK remains an independent guard for writers outside that protocol. See [Loan transaction management](../architecture/transaction-management.md).

See [Data integrity](data-integrity.md) for constraint tests and optimizer evidence.
