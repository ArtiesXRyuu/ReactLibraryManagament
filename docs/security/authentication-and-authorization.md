# Authentication and authorization

## Architecture

The API is a stateless OAuth 2.0 Resource Server. The React application uses the Auth0 React SDK with Authorization Code and PKCE. The API client sends the OAuth access token in `Authorization: Bearer` to the configured HTTPS API origin for private requests.

The previous server-side Okta adapter installed a login flow and overrode the authentication converter through a Spring Security configurer. The backend now uses the BOM-managed Spring Security Resource Server and JOSE modules directly, through the Spring Boot dependency management. Browser OAuth state is handled by the frontend. The API does not create login sessions or accept bearer tokens via cookies, form parameters, or query parameters. CSRF checks are disabled for this bearer-only API. Revisit that decision before adding cookie-based authentication.

```mermaid
sequenceDiagram
    participant B as Reader browser
    participant A as Auth0
    participant S as Spring Resource Server
    participant D as MySQL
    B->>A: Authorize using PKCE and API audience
    A-->>B: Code at HTTPS login callback
    B->>A: Redeem code with PKCE verifier
    A-->>B: Access token
    B->>S: Authorized API request with access token
    S->>A: Discover issuer and load signing keys over HTTPS
    S->>S: Validate token, role and exact subject
    S->>D: Query or mutate scoped data
    S-->>B: Return scoped response
```

## Token validation

Spring Security's Nimbus decoder discovers signing keys from a single configured issuer on the first bearer request. Public catalog startup can proceed while that provider is unavailable. Protected requests fail closed when access tokens cannot be verified. Discovery and key requests require HTTPS and retain JVM certificate and hostname verification. The API permits RS256 only and accepts the generic `JWT` type used by the default Auth0 access-token profile and the `at+jwt` type. It checks the signature, exact issuer, expiration, optional not-before time, and expected API audience. Spring's timestamp validator permits its default 60-second clock skew. The API requires an expiration and a JSON string subject that is nonblank, ASCII, and fits the current identity columns.

| Backend setting | Meaning |
| --- | --- |
| `OKTA_OAUTH2_ISSUER` | Exact HTTPS discovery issuer. Preserve any trailing slash advertised by the issuer. |
| `OKTA_OAUTH2_AUDIENCE` | Identifier of this API at the issuer. The inherited starter default `api://default` is only a compatibility default and is not evidence of an Auth0 tenant setting. |
| `OKTA_OAUTH2_CLIENT_ID` | Public SPA client identifier, distinct from the API audience. |
| `LIBRARY_SECURITY_ALLOWED_ORIGINS` | Comma-separated exact frontend origins with scheme and optional port, no path or wildcard. Default is empty. For local Vite HTTPS development, set `https://localhost:5173` if it is the exact frontend origin. |

A token must contain the API audience and must not contain the configured SPA client as an audience. Auth0 can include its UserInfo audience alongside the custom API audience. OIDC ID tokens audience the relying-party client, so an ID token for this SPA is rejected even if its signature is valid. Register a distinct API identifier and do not configure the issuer to use that identifier as a client ID. Neither a token header nor a request field can override the trusted key source or select the role.

`userType` maps to `ROLE_ADMIN` only when the signed value is exactly the string `admin`. Missing, unknown, differently cased, numeric or array values grant no admin authority. The provider must emit this claim in the access token from a trusted authorization rule independent of user-editable profile metadata. The server uses the validated subject for user operations and enforces the role in the filter chain.

Allowed CORS origins receive support for GET, POST, PUT and DELETE plus bearer/content-type preflight. CORS credentials are disabled. CORS opt-in does not grant endpoint authorization. The server returns a generic Bearer challenge for missing or invalid tokens and returns 403 for insufficient privileges.

## Frontend and live provider limits

Build-time `VITE_OIDC_ISSUER`, `VITE_OIDC_CLIENT_ID`, `VITE_OIDC_AUDIENCE`, and optional `VITE_API_BASE_URL` are public. The SDK uses in-memory token caching and the same-origin `/login/callback`. The app clears private UI state on a subject change and validates its local post-login route.

The test issuer publishes synthetic discovery metadata and keys for signature validation. Actual external sign-in, callback, logout, refresh, and issuance of the matching audience and role claims remain unverified. See [frontend setup](../../frontend_1/README.md) for tenant configuration requirements.

See [Access control matrix](access-control-matrix.md) and [Identity and resource ownership](identity-and-ownership.md).

## Live verification checklist

1. In the authorized Auth0 tenant, use a SPA client and a separate API audience. Set the exact discovered HTTPS issuer on the backend and its origin on the frontend. Set Allowed Callback URLs to the exact HTTPS `/login/callback` URL. Register the same app origin for allowed logout URLs and web origins.
2. Emit `userType` and `borrowerCategory` in the **access token** from trusted provider-side authorization data. Test a normal account and a staff account. Confirm that only the exact string `admin` grants server-side administration.
3. Confirm provider-controlled category values before enabling the two exact mappings. A missing or unexpected category uses the standard seven-day term. The 27-day student and 37-day academic durations are provisional portfolio policies. [Borrower category rules](../architecture/borrower-categories.md)
4. Exercise the callback, reload or token refresh, logout, and switching between test identities. Check that protected history, loans, and messages stay scoped to the current subject. Verify that ID tokens or the wrong audience fail closed. Keep tokens and tenant account data outside reports.

**Status** Live Auth0 and its claims are NOT RUN. Browser verification used the real React SDK against a disposable HTTPS OIDC fixture.

## Stage 04.1 verification

The isolated backend helper completed the full offline Maven `clean verify` on JDK 21 with MySQL 8.0.46. All 36 tests passed with zero failures or skips. The suite covers 27 web-context security cases, the six Stage 03.1 configuration tests, and the three Stage 03.2 persistence tests. The web tests use real HTTP, temporary RSA signing keys, discovery over TLS, and an actual MySQL database. No mock JWT security context is used for the signature claims in this report.

Test cases cover valid and invalid signatures, unsigned and unsupported algorithms, audience and issuer mismatch, expiration and not-before, unsuitable ID token audiences, subject constraints, admin role shape, repository writes, and origin/preflight restrictions. Two users whose subjects differ only in case are kept separate. The tests also check database state after unauthorized inventory, reply, and loan operations.

The packaged JAR returned 200 to the anonymous catalog, 401 to anonymous history, 200 to signed own history, 403 to the user queue request, and 200 to the signed admin queue request. The JAR also rejected missing datasource settings without initializing a pool. Temporary test resources were removed. TypeScript checking, two frontend security helper tests, and the React production build passed. Existing CRA warnings remain. Actual browser login with the external issuer was not run. Historical Git credential exposure remains open.
