# Loan policy and calendar

## Source audit

The original baseline is `83f4a7aeed28d53fe7eeae0f62145a7c3bf2f711`. Java paths below are relative to `LibraryEnd/springboot_library/src/main/java/com/example/LibraryEnd/`.

| Evidence at baseline | Behavior in the original source and at Stage 04.3 | Stage 04.4 decision |
| --- | --- | --- |
| `service/BookService.java:57–64` | Checkout stored today plus seven days for every borrower. | Keep seven days for standard borrowers. |
| `service/BookService.java:104–127` | The shelf tried to add 20 and 30 to the displayed remaining days for `S` and `A`. It compared String references with `==`. Neither the checkout nor renewal date incorporated these values. | Interpret the amounts as provisional additions to seven days. Persist 27 or 37 days for a verified student or academic category. These are portfolio defaults. |
| `service/BookService.java:135–146` | Saturday added two days and Sunday one, in the shelf calculation. | Apply the adjustment once when computing a new due date. The shelf uses the stored result. |
| `personel/Student.java:12–13`, `personel/Academician.java:12–13` | Legacy subclasses passed `S` or `A` to the email slot. Stage 04.3 retained the display comparisons. | Restore the email argument in the unused domain constructors and keep category separate from identity. |
| `frontend_1/src/layouts/BookCheckoutPage/CheckoutAndReviewBox.tsx:11,49` | The UI enforced and displayed five. The server had no user-wide limit. | Enforce five in the transaction for every authenticated borrower and display the server policy. |
| `service/BookService.java:191–197` | Renewal stored today plus seven for an unexpired loan. Expired renewal did nothing and returned 200. It could also shorten a longer due date. | Allow renewal on or before due date, preserve the later of the existing date and new candidate, and reject overdue renewal with 409. |

At the Stage 04.3 commit `e79589ba705cd344e83c6eb35142baa82473a5cc`, `service/BookService.java:53–55`, `:75–95`, and `:114–116` still show the seven-day write, display-only additions and silent overdue path. The checkout component still has the hardcoded limit at lines 11 and 49. `config/SecurityConfiguration.java:36–37` maps only the signed `userType=admin` RBAC claim.

## Policy matrix

| Borrower category | Loan period before weekend adjustment | Maximum active loans |
| --- | ---: | ---: |
| STANDARD | 7 calendar days | 5 |
| STUDENT | 27 calendar days, provisional | 5 |
| ACADEMIC | 37 calendar days, provisional | 5 |
| Admin with no matching borrower claim | Standard plan | 5 |

The code provides no evidence of different count limits or official university durations. Extending the previously UI-only limit to the server is a product decision based on the five-book UI. There is no maximum renewal count.

`LoanPolicy` gets today's date from an injected `Clock` with a business time zone. `LIBRARY_LOANS_ZONE` accepts an IANA zone ID and defaults to UTC. Add the applicable days. Move a Saturday candidate forward two days, or a Sunday candidate one day. Persist that calendar date. The DATE columns and ISO JSON values are unchanged. Historical checkout, due and actual return dates retain their meanings. Overdue books can still be returned. A category change does not rewrite a stored due date. It is used only for the next checkout or a requested renewal.

```mermaid
stateDiagram-v2
    [*] --> Available
    Available --> Active: Borrow under limit, store adjusted due date
    Active --> Active: Renew on or before due date, keep later date
    Active --> Overdue: Business date is after due date
    Overdue --> Overdue: Renewal rejected with HTTP 409
    Active --> Returned: Atomic return and snapshot
    Overdue --> Returned: Atomic overdue return and snapshot
```

The authenticated `GET /api/books/secure/loan-policy` returns `category`, `loanDays`, `maxActiveLoans`, `activeLoans` and `remainingCapacity`. The existing shelf adds `dueDate` to its `book` and `daysLeft` fields. React displays those values and reports backend limit and overdue conflicts. It does not recompute a date. The existing count and mutation endpoints keep their paths and successful response contracts.
