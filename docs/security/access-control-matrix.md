# Access control matrix

Before Stage 04.1, the four `/secure/**` patterns required authentication. Catalog and Data REST reads outside those patterns were denied. The legacy admin handlers parsed the token a second time and returned general errors for invalid roles. Repository export policy did not match the catalog and private-data surface. The new filter chain matches both HTTP method and exact route, with a numeric item matcher for book detail and a terminal deny rule.

| Method and path | Source and request → response | Previous access | Current access and expected status | Ownership or sensitivity |
| --- | --- | --- | --- | --- |
| GET `/api/books` | Book Data REST, page/size → HAL book page | Denied | Public 200 | Catalog fields |
| GET `/api/books/{numericId}` | Book Data REST, numeric ID → HAL book | Denied | Public 200 or 404 | Catalog fields |
| GET `/api/books/search/findByTitleContaining` | Book Data REST, title and pagination → HAL book page | Denied | Public 200 | Catalog fields |
| GET `/api/books/search/findByCategory` | Book Data REST, category and pagination → HAL book page | Denied | Public 200 | Catalog fields |
| GET `/api/books/search/findByTitleContainingAndCategory` | Book Data REST, title and category with pagination → HAL book page | Absent | Public 200 | Catalog fields |
| GET `/api/reviews/summary` | Review controller, bookId → count and average | Absent | Public 200 or 404 | Aggregate ratings only |
| GET `/api/reviews/search/findByBookId` | Review controller, bookId and pagination → embedded public review page | Data REST, denied | Public 200 or 404 | Rating, date, book ID, review ID only |
| GET `/api/books/secure/currentloans` | Book controller → loan array | JWT, raw subject parser | Authenticated 200 | Own active loans |
| GET `/api/books/secure/currentloans/count` | Book controller → integer | JWT, raw subject parser | Authenticated 200 | Own loan count |
| GET `/api/books/secure/loan-policy` | Book controller → signed category policy, own active count and remaining capacity | Absent | Authenticated 200 | Details for the current subject only |
| GET `/api/books/secure/ischeckedout/byuser` | Book controller, bookId → boolean | JWT, raw subject parser | Authenticated 200 | Own loan status |
| PUT `/api/books/secure/checkout` | Book controller, bookId → Book | JWT, raw subject parser | Authenticated 200 on success | Loan created for principal |
| PUT `/api/books/secure/return` | Book controller, bookId → empty body | JWT, raw subject parser | Authenticated 200 or 404 for no own active loan | Only own checkout can change |
| PUT `/api/books/secure/renew/loan` | Book controller, bookId → empty body | JWT, raw subject parser | Authenticated 200 or 404 for no own active loan | Only own checkout can change |
| GET `/api/histories/secure/mine` | History controller, page/size → embedded histories | New route, legacy Data REST identity selector denied | Authenticated 200 | Own snapshots |
| GET `/api/reviews/secure/user/book` | Review controller, bookId → boolean | JWT, raw subject parser | Authenticated 200 | Own review status |
| POST `/api/reviews/secure` | Review controller, ReviewRequest → empty body | JWT, raw subject parser | Authenticated 200 on success or 409 on repeat | Own review |
| GET `/api/messages/secure/mine` | Messages controller, page/size → embedded own messages | New route, legacy Data REST identity selector denied | Authenticated 200 | Own messages with staff subject omitted |
| POST `/api/messages/secure/add/message` | Messages controller, title/question → empty body | JWT, raw subject parser | Authenticated 200 on success | Principal assigns owner |
| GET `/api/messages/secure/admin/queue` | Messages controller, page/size → embedded open messages | New route, legacy Data REST closed-status selector denied | Admin 200 | Private queue with owner and administrator subjects omitted |
| PUT `/api/messages/secure/admin/message` | Messages controller, id/response → empty body | JWT and controller claim check | Admin 200 on success or 409 after closing | Authorized cross-user reply |
| POST `/api/admin/secure/add/book` | Admin controller, AddBookRequest → empty body | JWT and controller claim check | Admin 200 on success | Catalog write |
| DELETE `/api/admin/secure/delete/book` | Admin controller, bookId → empty body | JWT and controller claim check | Admin 200 on success or 409 with active loans | Catalog write via service |
| PUT `/api/admin/secure/increase/book/quantity` | Admin controller, bookId → empty body | JWT and controller claim check | Admin 200 on success | Inventory write |
| PUT `/api/admin/secure/decrease/book/quantity` | Admin controller, bookId → empty body | JWT and controller claim check | Admin 200 on success | Inventory write |
| Other routes and methods | Includes Data REST root, profiles, generic writes, search index, internal book IDs search, associations, and checkout/history/message/review repositories and their searches | Previously not deliberately exported according to access needs | Denied, 401 anonymous or 403 authenticated | Withdrawn from the HTTP surface |
| CORS preflight | Valid browser OPTIONS preflight for a configured origin | Split configuration | 200 for permitted methods and headers, denied for disallowed origins | Subsequent request is independently authorized |

A missing or invalid token receives 401 on a protected route. A valid non-admin token receives 403 on an admin route. Paths in protected calls use the exact spelling without a trailing slash. See the [application contracts](../architecture/application-modernization.md) for validation and operation conflicts.

Only the book repository is exported by Data REST and only explicit reads are exposed. HAL responses may contain standard relation links, but protected metadata, index, write and other non-allowlisted URLs cannot be dereferenced. The public review route uses a controller projection instead of repository export. Private list endpoints keep the frontend's embedded arrays and page metadata without Data REST search endpoints.
