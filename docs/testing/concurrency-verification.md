# MySQL concurrency verification

Run the full backend verifier from `LibraryEnd/springboot_library`:

```bash
bash scripts/verify-backend.sh --offline
```

The verifier starts a new MySQL 8.0.46 container, migrates it to V4, and provisions the existing loopback HTTPS issuer with disposable RSA signing keys. It verifies the Surefire test reports, executable JAR, and live HTTP loan lifecycle. The MySQL account receives test-only SELECT access to the two Performance Schema lock tables. Binary logging is disabled only in the disposable server so rollback fixtures can create triggers without elevated application privileges. The normal verifier removes the container, data volume, TLS keys and processes at exit.

The new tests use real HTTP requests and signed JWTs. Spring handles each request on independent threads and transactions. The test threads synchronize with a latch. A separate JDBC connection locks the book row while the test observes distinct waiting transactions in MySQL using `data_lock_waits` joined to `data_locks`. The test releases the row only after all expected requests are observed waiting. It then checks each response and the committed data with separate JDBC queries. The tests are not wrapped in a shared transaction. Client, rendezvous, database wait and harness startup timeouts are bounded.

| Scenario | Direct assertions |
| --- | --- |
| CON-01 | One of two borrowers gets 200 and the other 409. Stock reaches zero and one checkout exists. |
| CON-02 | Two requests by the same owner produce one checkout and one decrement. The second response is 409 even though one copy remains. |
| CON-03 | Four independent borrowers wait on the same row and get four copies, leaving four checkouts and zero available. |
| CON-04 | Two returns produce 200 and 404. A repeat also returns 404. Stock and one complete History snapshot include the original dates and image bytes. |
| CON-05 | Return and renewal compete. Renewal either completes before return or sees 404. The checkout stays removed, with one history row and restored stock. |
| CON-06 | Last-copy borrowing and admin decrement complete in a safe serial order. Exactly one wins and its stock state matches its checkout count. |
| CON-07 | Return and admin increase both succeed. Both increments are reflected, with one History row. |
| CON-08 | Borrow and delete cannot leave an orphan. A rejected delete keeps reviews. A successful delete removes reviews and retains existing history. |
| CON-09 | A second exact subject differing only by case cannot return or renew the first owner's loan. Due date and stock are unchanged. |
| CON-10 | Temporary triggers cause SQL failures only after seeing a staged checkout, a staged return snapshot and restored stock, or completed review cleanup. The HTTP errors omit SQL details. After rollback, the previous inventory and rows are restored. |
| CON-11 | Insufficient stock returns 409 without creating a checkout. |
| CON-12 | Renewal changes only the due date. The checkout ID and the stock counters are unchanged. |
| CON-13 | An external transaction holds the book lock past MySQL's seven-second test timeout. The application returns a safe 409, with no database changes. An explicit request after release succeeds. The deadlock error code is also mapped, but this case does not induce a deadlock. |
| CON-14 | Four observed borrow/return race cycles leave no duplicates, no negative stock and one additional history per completed cycle. |

An additional test uses inconsistent legacy inventory and verifies that both borrowing and admin increase report the conflict without recalculating counts. It also verifies a nonpositive book ID is invalid. The packaged JAR smoke test uses separate signed HTTP requests to create a one-copy book, borrow it, reject a duplicate, renew, return, reject a second return and check restored stock and one History snapshot.


## Execution results

The final Linux run used Temurin JDK 21.0.9, Maven 3.9.5 and MySQL 8.0.46. The complete offline clean verify and JAR smoke exited 0 with 64 passed, 0 failed and 0 skipped. All 15 new cases passed. TypeScript, Jest (2 tests) and the production frontend build exited 0 with existing build warnings. The verifier removed the temporary processes and database resources. Live external OIDC login was not exercised.
