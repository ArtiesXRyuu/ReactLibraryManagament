# Authentication and authorization

## Architecture

The API is a stateless OAuth 2.0 Resource Server. The React application keeps its existing Okta SDK and passes the OAuth access token in `Authorization: Bearer` for private requests. The issuer configured in the repository is Auth0. The SDK name does not identify the issuer.

The previous server-side Okta adapter installed a login flow and overrode the authentication converter through a Spring Security configurer. The backend now uses the BOM-managed Spring Security Resource Server and JOSE modules directly, on the same Spring Security version. Browser OAuth state is handled by the frontend. The API does not create login sessions or accept bearer tokens via cookies, form parameters, or query parameters. CSRF checks are disabled for this bearer-only API. Revisit that decision before adding cookie-based authentication.

## Token validation

Spring Security's Nimbus decoder discovers the signing keys from a single configured issuer. Discovery and key requests require HTTPS and retain JVM certificate and hostname verification. The API permits RS256 only and accepts the generic `JWT` type used by the default Auth0 access-token profile and the `at+jwt` type. It checks the signature, exact issuer, expiration, optional not-before time, and expected API audience. Spring's timestamp validator permits its default 60-second clock skew. The API requires an expiration and an ASCII, nonblank subject that fits the current identity columns.

| Backend setting | Meaning |
| --- | --- |
| `OKTA_OAUTH2_ISSUER` | Exact HTTPS discovery issuer. Preserve any trailing slash advertised by the issuer. |
| `OKTA_OAUTH2_AUDIENCE` | Identifier of this API at the issuer. The inherited starter default `api://default` is only a compatibility default and is not evidence of an Auth0 tenant setting. |
| `OKTA_OAUTH2_CLIENT_ID` | Public SPA client identifier, distinct from the API audience. |
| `LIBRARY_SECURITY_ALLOWED_ORIGINS` | Comma-separated exact frontend origins with scheme and optional port, no path or wildcard. Default is empty. For local CRA HTTPS development, explicitly set `https://localhost:3000`. |

A token must contain the API audience and must not contain the configured SPA client as an audience. Auth0 can include its UserInfo audience alongside the custom API audience. OIDC ID tokens audience the relying-party client, so an ID token for this SPA is rejected even if its signature is valid. Register a distinct API identifier and do not configure the issuer to use that identifier as a client ID. Neither a token header nor a request field can override the trusted key source or select the role.

`userType` maps to `ROLE_ADMIN` only when the signed value is exactly the string `admin`. Missing, unknown, differently cased, numeric or array values grant no admin authority. The provider must emit this claim in the access token from a trusted authorization rule independent of user-editable profile metadata. The server uses the validated subject for user operations and enforces the role in the filter chain.

Allowed CORS origins receive support for GET, POST, PUT and DELETE plus bearer/content-type preflight. CORS credentials are disabled. CORS opt-in does not grant endpoint authorization. The server returns a generic Bearer challenge for missing or invalid tokens and returns 403 for insufficient privileges.

## Frontend and live provider limits

The React admin link and page share the same exact claim check for UI behavior. The server remains the authorization boundary. History, messages and the admin queue send an access token and no owner identity in the URL. The history and message screens distinguish 401 from 403. Build-time `REACT_APP_OIDC_ISSUER`, `REACT_APP_OIDC_CLIENT_ID`, and `REACT_APP_OIDC_REDIRECT_URI` are public. Keep credentials and client secrets out of the bundle. API base URLs remain the existing development values.

The legacy embedded Okta widget and Okta Auth JS 6.9.0 have Okta-specific defaults. In the installed SDK, the default endpoints use `/oauth2/v1/*`, the issuer is normalized by removing a trailing slash, and the widget's legacy token option whitelist does not carry an Auth0 custom API audience. The existing widget flow therefore needs separate compatibility verification with the configured Auth0 issuer and API. The test issuer emits synthetic tokens and does not establish that the real tenant issues a matching audience or the expected role claim. No actual external sign-in, redirect, consent, logout or refresh was exercised. Do not loosen token validation to compensate for a provider or SDK mismatch.

See [Access control matrix](access-control-matrix.md) and [Identity and resource ownership](identity-and-ownership.md).

## Stage 04.1 verification

The isolated backend helper completed the full offline Maven `clean verify` on JDK 21 with MySQL 8.0.46. All 36 tests passed with zero failures or skips. The suite covers 27 web-context security cases, the six Stage 03.1 configuration tests, and the three Stage 03.2 persistence tests. The web tests use real HTTP, temporary RSA signing keys, discovery over TLS, and an actual MySQL database. No mock JWT security context is used for the signature claims in this report.

Test cases cover valid and invalid signatures, unsigned and unsupported algorithms, audience and issuer mismatch, expiration and not-before, unsuitable ID token audiences, subject constraints, admin role shape, repository writes, and origin/preflight restrictions. Two users whose subjects differ only in case are kept separate. The tests also check database state after unauthorized inventory, reply, and loan operations.

The packaged JAR returned 200 to the anonymous catalog, 401 to anonymous history, 200 to signed own history, 403 to the user queue request, and 200 to the signed admin queue request. The JAR also rejected missing datasource settings without initializing a pool. Temporary test resources were removed. TypeScript checking, two frontend security helper tests, and the React production build passed. Existing CRA warnings remain. Actual browser login with the external issuer was not run. Historical Git credential exposure remains open.
