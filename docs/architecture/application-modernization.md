# Stage 04 application modernization

This work builds on the authentication, Flyway, transaction, and borrowing-policy commits through `14988d0`. The API remains stateless. MySQL and the validated JWT subject remain the sources of truth for inventory, ownership, and borrowing.

## Catalog and reader operations

| Operation | Contract |
| --- | --- |
| Catalog | Anonymous `GET /api/books`, `GET /api/books/{id}`, and the existing `/api/books/search/findByTitleContaining` and `findByCategory` HAL routes. `findByTitleContainingAndCategory` accepts `title` and `category` together. Collections use zero-based `page`, capped `size` of 50, total counts, and stable ascending book-ID order. The MySQL Unicode collation backs searches. Title fragments treat SQL wildcard characters literally. |
| Ratings | `GET /api/reviews/summary?bookId=…` returns `{count, average}` across all ratings, with `average: null` when the count is zero. The existing public page returns rating, date, review ID, and book ID. Writes require a positive book ID, a 0–5 rating with up to two decimal places, and optional private notes up to 4,000 characters. A repeat returns 409. A missing book returns 404. |
| Loans and history | The existing checkout, return, renewal, history, and policy routes retain their contracts. The frontend uses the returned capacity and persisted due date for presentation. |
| Messages | `POST /api/messages/secure/add/message` accepts a nonblank title up to 45 characters and a nonblank question up to 5,000. Only the validated subject can read its messages through `GET /api/messages/secure/mine`. The embedded page exposes the message state and reply. |

Reviews acquire the same book row lock as inventory changes and deletion. The existing database uniqueness constraint protects the exact subject and book pair. Existing book deletion semantics remove associated ratings in the same transaction and keep borrowing history snapshots. No new migration was required. Flyway V1–V5 and the original SQL sources remain byte-for-byte intact.

## Administration and errors

The existing administrative editor adjusts the total and available copy counts together by one under the book lock. Creation explicitly accepts title and total copies and derives initial availability on the server. Where supplied, author, category, and description are bounded to 45, 11, and 10,000 characters. A cover can be a decoded PNG, JPEG, or GIF of up to 1 MiB and 2048 pixels per side. Declarative validation rejects missing required fields, invalid sizes, out-of-range ratings, and fractional integer input. The add-book UI also requires author, category, and description.

Deletion with active loans returns 409. Inventory changes enforce the existing locked active-loan invariant. The administrator queue exposes open messages, omitting subject fields. `PUT /api/messages/secure/admin/message` accepts a positive ID and a nonblank reply of up to 5,000 characters. A row lock serializes replies and only the first response closes the message. A missing message returns 404 and a further reply returns 409.

The filter chain allows individual routes and denies other access. The request DTOs omit client-supplied owners, roles, response state, and server-managed inventory. The API emits safe problem details for invalid JSON, validation, operation conflicts, and persistence errors. See the [access control matrix](../security/access-control-matrix.md).

## Frontend

The shared API client uses URL query parameters for Unicode encoding, normalizes HAL pages, maps errors to safe messages, and applies a 12-second deadline covering token acquisition and requests. It cancels stale reads, omits cookies, refuses redirects, and sends bearer tokens only over HTTPS to the configured API origin. Mutations require explicit submission and refresh the relevant data. Private route state is keyed by subject and held in memory.

The Auth0 React SDK uses Universal Login with Authorization Code and PKCE and requests the configured custom API audience. The UI derives admin visibility from the access token's exact `userType` claim. Spring Security validates that token and authorizes every administrative request. The [frontend setup](../../frontend_1/README.md) and [authentication documentation](../security/authentication-and-authorization.md) describe configuration.

The shared design covers home, catalog, book details and ratings, loans and history, messaging, administration, sign-in, and missing pages. It reuses an existing shelf photo and displays actual catalog results. Responsive grids, labeled fields, keyboard-visible focus, skip navigation, status announcements, pending submission states, and focus management for book deletion follow WCAG 2.2 AA principles.

## Dependency and build decisions

| Component | Initial | Stage 04 modernization |
| --- | --- | --- |
| Java and Maven | 21 and 3.9.5 | 21 and 3.9.5 |
| Spring Boot | 3.2.0 with a Data REST starter pinned to 3.1.2 | 4.1.3 with managed starters and test modules |
| Spring Security / Hibernate ORM | 6.2.0 / 6.3.1.Final | 7.1.3 / 7.4.15.Final |
| Flyway / Connector/J | 9.22.3 / 8.1.0 | 12.4.0 / 26.10.0 |
| React / Router | 18.2 / 5.3 | 18.3.1 / 7.18.7 |
| TypeScript | 4.9.5 | 5.9.3 |
| Auth | Okta React 6 and embedded widget 6 | Auth0 React 2.30.0 |
| Build and tests | CRA/react-scripts 5.0.1, Webpack, Jest | Vite 8.4.0, Vitest 4.1.12 |
| Styling | Bootstrap CDN | Bootstrap 5.3.9 from the lockfile |

Spring Boot 3.5.16 was evaluated on Java 21 and MySQL 8.0.46. Its OSS support ended on June 30, 2026. The dependency audit found matches in the managed Tomcat, Spring MVC, and Jackson versions. The move to the maintained 4.1 line addresses the support and dependency issues, using the newer managed Spring, servlet, and Jackson modules. The frontend keeps React 18 and moves to the maintained Vite and Router lines because CRA is deprecated and the route boundary changed for the Auth0 integration. The lockfile was regenerated without peer-dependency bypasses. [Spring Boot lifecycle](https://endoflife.date/spring-boot) · [CRA deprecation](https://react.dev/blog/2025/02/14/sunsetting-create-react-app)

## External dependencies and limits

Live Auth0 login, callback, logout, token refresh, and issuance of the production role and borrower-category claims require the actual tenant. The isolated HTTPS fixture signs and validates synthetic API tokens. Student and academic durations remain provisional pending policy and claim confirmation. The concurrency tests observe lock waits on independent MySQL connections. Direct deadlock induction remains outside the verified scenarios. The legacy Git credential finding remains open.

## Verification results

- On Java 21.0.9 and Maven 3.9.5, the isolated verifier completed `mvn clean verify` with exit 0 and 96 tests passed. Zero tests failed, errored, or were skipped. It verified fresh MySQL 8.0.46, legacy schema and backup restore, Flyway V1–V5 checksums, Hibernate validation, and real concurrency on separate connections.
- The executable JAR started with isolated MySQL and the HTTPS OIDC fixture. Anonymous, signed reader, and signed admin smoke tests verified catalog and private access, borrowing and return, rating privacy, duplicate ratings, and single-response messaging. The missing-datasource launch exited 1 as expected. The helper completed graceful shutdown and removed the test services.
- With Node.js 24.22.3 and npm 11.19.1, `npm ci`, `npm run typecheck`, `npm test`, and `npm run build` succeeded. Vitest passed 22 tests with zero failures or skips.
- Chromium rendered the production frontend against the isolated JAR at widths 320, 390, 768, and 1440 px. Checks covered keyboard skip-link focus, home navigation, search and category filters, book details, public ratings, a protected route, missing-page handling, and horizontal overflow. Selected text and focus contrast ratios ranged from 6.11:1 to 12.60:1. Form borders measured 4.05:1 against their background.
- `npm audit` and `npm audit --omit=dev` each returned zero advisories. The resolved Maven dependency tree was matched using Maven version ordering against 36,756 active GitHub-reviewed advisories from the downloaded snapshot. The final 140 Maven coordinates yielded zero matches. The 3.5.16 evaluation yielded 21 matching coordinate and advisory pairs. Results describe the datasets used during verification. [GitHub Advisory Database](https://github.com/github/advisory-database)
- Git scope and whitespace checks passed. Gitleaks 8.30.0 found zero matches in the current source. The history scan flagged one public OAuth client identifier. A separate redacted configuration check confirmed the legacy literal datasource username and password in `83f4a7a`.
