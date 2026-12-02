# Identity and resource ownership

This deployment trusts one issuer and keys user rows by the exact validated OIDC `sub`. OIDC subject is opaque, issuer-scoped and case-sensitive. Email, username and `userType` are separate concepts. Before Stage 04.1 the controllers extracted `sub` from the raw Authorization header for writes and checkout queries. The history and message reads allowed the browser to supply a subject as the `userEmail` selector.

The database already uses a scalar `user_email` column in checkout, history, reviews, and messages. New writes continue to store the subject in that column. Only the validated principal determines it. The queries retain a byte-for-byte predicate. Stage 04.2 adds an indexed equality prefilter and uses a NO PAD binary UTF-8 collation for identity columns, so case, trailing spaces and Unicode normalization remain distinct. See [MySQL schema design](../database/schema-design.md). The current 45-character schema limit is applied before a subject is used to avoid truncation to another identity. Email-shaped legacy rows are visible only when their stored value exactly matches the current validated subject. The application does not infer an association or modify old rows. Subject values may change if a tenant or client changes the subject namespace.

- Active checkout list, count, status, return and renewal use the principal. Return and renewal without a matching active loan respond with a non-disclosing 404, whether the loan is absent or belongs to somebody else.
- History and messages are exposed through `/secure/mine` routes. They use the principal plus pagination. Owner parameters are ignored. Read responses do not include unrelated owners' rows. Own-message responses omit the staff subject.
- Review existence and creation use the principal. The public review response contains rating, date, review ID and book ID. Reviewer identity and unmoderated free text stay private because older content can contain personal data.
- The queue and reply endpoints deliberately use a separate admin authorization decision for cross-user message handling. A reply records the authenticated admin subject.

The [access matrix](access-control-matrix.md) lists the disabled legacy routes. Tests use distinct synthetic subjects differing only by case, verify that results do not mix, and check database state after unauthorized requests.

The Stage 04.4 borrower category claim is separate from the subject and administrator role. It does not change record ownership. See [Borrower categories](../architecture/borrower-categories.md).

## Deferred identity decisions

Stage 04.2 must verify the real issuer and audience contract, decide how to handle longer subjects and future issuer changes, and assess existing rows of uncertain provenance before any migration. Plan an explicit mapping with auditability and user isolation if an identity transition is required. Do not infer it from email similarity. Student and academic borrowing rules and inventory concurrency remain separate stages.
