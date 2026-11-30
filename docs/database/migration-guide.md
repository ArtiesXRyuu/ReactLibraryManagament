# Migration guide

## Configuration and versions

Spring Boot 4.1.3 manages Flyway core and its MySQL module at 12.4.0. The verified runtime is the hardened MySQL 8.4.13 LTS image. MySQL 8.0.46 is used as a disposable transfer source. The migrations use MySQL 8 CHECK enforcement and utf8mb4 0900 collations. Flyway is enabled by Spring Boot, checksum validation runs on migrate, clean is disabled, and baseline-on-migrate is false. Hibernate runs in `validate` mode after Flyway.

| Version | Migration and effect |
| --- | --- |
| 1 | `V1__Original_schema.sql` creates only the five original tables. It does not select or create a database, run DROP, or load legacy seed data. |
| 2 | `db.migration.V2__Validate_legacy_data` reads data and rejects unsafe legacy rows using rule names and counts. Its Java checksum is an explicit migration revision. Changes to its behavior require a new versioned migration. |
| 3 | `V3__Convert_text_and_loan_dates.sql` sets database and table defaults to utf8mb4, transcodes legacy text, and converts the four loan/snapshot fields to DATE. |
| 4 | `V4__Enforce_integrity_and_index_queries.sql` sets mandatory fields, exact identity collations, foreign keys, unique keys, checks and secondary indexes. |
| 5 | `V5__Create_loan_subject_lock.sql` adds an empty exact-subject lock table for cross-book coordination. |

On a new deployment, provision an empty database and supply the existing `SPRING_DATASOURCE_*` settings. Start the application with a migration account authorized to create and alter tables and manage Flyway history. A deployed application without DDL privileges needs a separately run migration using an appropriate account before startup. Applied migration scripts are immutable. Flyway records their checksums and reruns only pending migrations.

## Controlled original-schema upgrade

Use a restored isolated copy first. Quiesce all writers before preflight and keep them quiesced until the migration has been validated. Review the dedicated target database, schema inventory, strict SQL mode, and available disk space. The charset conversions and subsequent ALTERs can lock or rebuild tables.

1. Take a verified backup before the maintenance window. Include data, schema and database objects. For an InnoDB database an example is `mysqldump --login-path=library-maintenance --single-transaction --hex-blob --routines --triggers --events --databases librarydatabase > library-before-v4.sql`. Protect the file because it can contain private records. Record the source server/version, row counts and backup checksum. Restore and validate the backup on an isolated MySQL server before approving changes to the target.
2. Run the read-only original-schema and data check with the target settings from a protected environment. Use an account with permission to inspect tables and any triggers, views, events and routines. Independently confirm there are no extra objects if the account has limited metadata visibility.

   ```bash
   jar=target/library-backend.jar
   java -Dloader.main=com.example.LibraryEnd.migration.LegacyBaseline -cp "$jar" \
     org.springframework.boot.loader.launch.PropertiesLauncher --check
   ```

   The check requires exactly the five original InnoDB/Latin-1 table definitions and no existing Flyway history. It compares SHA-256 fingerprints of SHOW CREATE TABLE observed on MySQL 8.0.46, ignoring only the table's auto-increment counter. Differences, including a schema modified independently, fail closed. Do not baseline an alternate schema by substituting fingerprints. Review and plan it separately. The report contains rule names and counts without personal records.

3. After reviewing the backup and preflight, an authorized operator explicitly records baseline version 1. This command repeats schema and data checks immediately before writing history. It does not execute V2–V5.

   ```bash
   java -Dloader.main=com.example.LibraryEnd.migration.LegacyBaseline -cp "$jar" \
     org.springframework.boot.loader.launch.PropertiesLauncher --approve-baseline-after-backup
   ```

4. Start the application with the migration account and verified settings. Flyway runs V2–V5 and Hibernate validates the result. Compare domain row counts, important sample values, schema definitions and migration history with the rehearsal. A legacy baseline entry is a `BASELINE` marker rather than a V1 SQL checksum. Versions 2–5 and all versions on a fresh database are tracked and validated. Keep application writers stopped until comparison passes.

## Moving a populated V5 database from MySQL 8.0 to 8.4

The default Compose volume for 8.4 is `library-db-v84`. The older `library-db` volume remains separate. Keep the 8.0 volume untouched and retain a verified backup. Never point the new service at the old data directory.

1. Stop writes on the authorized 8.0 source. Rehearse with a disposable database first. Use the source version's classic client and take a protected logical dump. For example, run the following with an operator-managed login path for the source and a new output file.

   ```bash
   (umask 077; set -o noclobber; mysqldump --login-path=library-maintenance \
     --single-transaction --no-tablespaces --set-gtid-purged=OFF --hex-blob \
     --skip-add-drop-table --default-character-set=utf8mb4 library > library-v5-backup.sql)
   sha256sum library-v5-backup.sql
   ```

2. Start only the new MySQL service and wait for database health. Independently check that the destination contains no application tables. Restore into that empty schema before starting the backend.

   ```bash
   docker compose --env-file .env.local up --build --wait mysql
   docker compose --env-file .env.local exec -T mysql sh -c \
     'MYSQL_PWD="$MYSQL_PASSWORD" mysql --default-character-set=utf8mb4 -u"$MYSQL_USER" "$MYSQL_DATABASE"' \
     < library-v5-backup.sql
   docker compose --env-file .env.local up --build --wait
   ```

3. Compare row counts and representative dates, images, stock, subject collations and private records against the source. Check Flyway history and confirm Hibernate validation before restoring access. Keep the old installation recoverable until the comparison passes.

The automated rehearsal created V5 in a disposable 8.0.46 instance, inserted fictional records across all domain tables, and restored them to an empty 8.4 schema. The 13 data and Flyway rows matched exactly in logical dumps. The restored database retained the binary case-sensitive subject collation, and normal application startup validated Hibernate mappings and Flyway checksums. User databases and physical volumes were outside this rehearsal.

## Failure and recovery

A failed check before baseline leaves the legacy schema and data unchanged. Resolve each finding with an explicitly approved data decision, regenerate the backup if source data was altered, and repeat the check. Do not silently delete, merge, or repair records.

MySQL DDL implicitly commits. A V3 or V4 failure can leave earlier ALTERs applied and a failed migration row in the history. Stop application writers, capture the error and exact schema/history state, and compare with the verified backup and rehearsal. Prefer restoring the verified backup into a fresh database and validating it before any switch. Use Flyway repair only after the exact schema and data effects have been reconciled and separately approved. Repair fixes history bookkeeping and does not roll back DDL. Never run Flyway clean against user data. Restore procedures and destructive operations require separate target-specific approval.

## Seed data and local verification

No Flyway migration seeds data. Original SQL dumps may contain personal-looking data and book images without verified redistribution rights, so they are not loaded by application startup or the verification suite. For a throwaway migrated demo database, manually import [synthetic-demo-data.sql](../../LibraryEnd/springboot_library/scripts/synthetic-demo-data.sql) using the MySQL client's `--default-character-set=utf8mb4` option. Use a local demo account and run the script serially. The SQL adds two fictional titles without images or contact data. Automated tests use their own deterministic fixtures and temporary schemas.

See [Backend verification](../testing/backend-verification.md) for the repeatable isolated MySQL run.

## Stage 04.4 coordination migration

`V5__Create_loan_subject_lock.sql` creates an initially empty InnoDB table for exact-subject transaction locks. It adds no user-account data and does not rewrite any loan date, identity or snapshot. A schema already migrated to V4 runs V5 normally after verifying the prior checksums. The controlled V1 baseline workflow for an original schema remains the same. See [Borrower categories and per-subject coordination](../architecture/borrower-categories.md).
