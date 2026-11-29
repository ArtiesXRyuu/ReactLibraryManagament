# Persistence model

The mapping decisions below describe the Stage 03.2 base. See [MySQL schema design](../database/schema-design.md) for the current physical schema and [Migration guide](../database/migration-guide.md) for startup and legacy upgrades.

## Design decision

The application uses external OIDC identities. The original MySQL DDL defines five tables and no user, student, academician, or role tables. The book controller passes the OIDC subject through the existing String identity flow. A subject is an opaque identifier and can differ from an email address. The legacy Java and SQL names `userEmail` and `user_email` are retained for compatibility. Existing stored values are neither converted nor reconciled.

The chosen design combines a scalar history identity with non-persistent personnel models. `History.userEmail` directly reads and writes the existing `history.user_email` column. `User`, `Student`, and `Academician` remain plain Java classes. Their three unused JPA repositories were removed after checking the callers. They previously targeted unmanaged classes and could not provide working endpoints. Local identity tables and inheritance mapping would introduce schema and identity-management requirements outside this stage.

## Previous failures

- `History.user` referenced a class with no JPA identity or backing table. The scalar shadow mapping was read-only even though `BookService.returnBook` populated that field in the history constructor. The entity also lacked the JPA no-argument constructor.
- The history table is named `history` in the original DDL. The mapping now uses that physical spelling explicitly.
- The book and history image fields are Strings at the application boundary. Their physical columns are `MEDIUMBLOB`. The converter persists the existing data-URL text as UTF-8 bytes and reads it back as a String. The original book seeds store textual image data URLs. The mapping does not introduce image decoding, re-encoding of base64 content, or data migration.
- Review ratings are Java doubles, but MySQL stores them as `DECIMAL(3,2)`. The decimal JDBC mapping preserves the existing numeric API type.
- Checkout and review bulk deletes used physical column names in JPQL. They now use the mapped `bookId` attribute and a scalar equality predicate. Repository callers and named parameters are retained.

## Current tables and repositories

All five entities use Jakarta Persistence field access and a generated `Long` identity backed by a MySQL `BIGINT AUTO_INCREMENT` primary key.

| Entity and table | Fields and construction | Repository and usage |
| --- | --- | --- |
| `Book` → `book` | Title, author, description, total and available copies, category, image. Lombok supplies the no-argument constructor. | `JpaRepository<Book, Long>`; paged title/category filters and lookup by IDs. Used by catalog, loan and inventory flows. |
| `Checkout` → `checkout` | Scalar identity and book ID, checkout date and scheduled due date as strings. Explicit no-argument and value constructors. | `JpaRepository<Checkout, Long>`; active loans by identity, by identity and book, and bulk delete by book. |
| `History` → `history` | Scalar identity, checkout and actual return dates as strings, title, author, description and image snapshot. Protected no-argument constructor for Hibernate and public snapshot constructor for the return flow. | `JpaRepository<History, Long>`; paginated `findBooksByUserEmail` with the existing `userEmail` REST parameter. |
| `Review` → `review` | Scalar identity and book ID, date, decimal-backed numeric rating and description. Lombok supplies the no-argument constructor. | `JpaRepository<Review, Long>`; reads by book or identity and book, and deletes by book. |
| `Message` → `messages` | Scalar user and admin identities, title, question, response, and closed flag. No-argument and value constructors. | `JpaRepository<Message, Long>`; paged identity and status filters. |

The application uses Spring Boot scanning under `com.example.LibraryEnd`. The five remaining repository interfaces and shared Data REST configuration retain their collection exposure and paths. History keeps its scalar `userEmail` and snapshot fields. The invalid `user` relation is gone and the existing frontend does not consume it. The application security rules still govern access to those resources. Repository-level separation of identities is not an authorization check.

Book return still increments available inventory, removes the active checkout, and saves a history snapshot. The due date stays on the active checkout while the history records the actual date of return. No JPA relationship or SQL foreign key connects the snapshot to a live book or user row.

## Deferred rules and integrity

`Student` and `Academician` retain the candidate `maxBook` and personnel number fields. Their legacy constructors pass `S` or `A` in place of the email argument. The application does not call those constructors as part of loan processing. The existing service stores a seven-day due date, adjusts weekend display dates, and has candidate 20/30-day adjustments based on comparisons with `S` and `A`. The UI has a five-loan threshold. Stage 04.4 must determine how these candidates should work before enforcing them.

The Stage 03.2 schema allowed nullable fields and had no foreign keys or active-loan uniqueness constraint. Stage 04.2 adds the constraints documented in the current schema design. Case/length behavior follows the existing database. Concurrency, OIDC subject and email reconciliation, typed dates, role rules and any local user profile model are future work. Stage 03.2 did not change the DDL. The current application runs versioned migrations before Hibernate validates the schema.

## Validation procedure

The complete startup and verification workflow is documented in [Backend verification](../testing/backend-verification.md). That workflow replaces the manual Stage 03.2 fixture setup for a full build.

The MySQL test class is opt-in for a disposable loopback database named `library_jpa_test`. Set `LIBRARY_JPA_TEST_URL`, `LIBRARY_JPA_TEST_USERNAME`, and `LIBRARY_JPA_TEST_PASSWORD` through the shell using synthetic credentials. Load only the original `CREATE TABLE` statements into the empty database. The development seed rows are unnecessary and can contain email-shaped values. The test slice uses Hibernate's `validate` mode and rolls back its synthetic writes. Run these commands from `LibraryEnd/springboot_library`.

```bash
bash mvnw -Dtest=MySqlPersistenceTests,RequiredDataSourceConfigurationTests test
bash mvnw verify
```

The tests use a loopback issuer setting and do not contact an external identity provider. For an application startup check, use the standard datasource environment variables from Stage 03.1 with the disposable database, set `SPRING_JPA_HIBERNATE_DDLAUTO=validate`, and bind the HTTP listener to loopback. The schema validator must pass before checking application readiness.

## Stage 03.2 validation results

Validation used Temurin JDK 21.0.9, Maven 3.9.5 in offline mode, Hibernate 6.3.1.Final, and a disposable MySQL 8.0.46 container. Only the original five table definitions were loaded. No Hibernate schema creation or update was used.

| Check | Result |
| --- | --- |
| Maven compilation | PASS, exit 0. |
| Targeted Maven tests against MySQL | PASS, exit 0. Three persistence tests and the six Stage 03.1 configuration tests passed with zero skips. |
| Persistence checks | Hibernate schema validation and initialization of five repositories passed. The tests verified image and rating round trips, exact history snapshot retrieval, repository-level separation of two synthetic OIDC subjects, and the existing return and delete flows. |
| Full Maven verify | FAIL, exit 1. Nine tests passed. The existing `com.example.demo.DemoApplicationTests` reported one error before test execution because it could not find `@SpringBootConfiguration`. Packaging was not reached. Its repair is reserved for Stage 03.3. |
| Actual Spring Boot startup | PASS with the disposable database and a temporary loopback HTTPS OIDC discovery fixture trusted by the test JVM. The first attempts with an unavailable issuer and then an HTTP issuer stopped during OIDC initialization after JPA initialized. No security configuration was changed. |
| HTTP observation | The started application responded to anonymous `GET /api/books` with HTTP 401. Authenticated catalog behavior and external OIDC login were not tested. |
