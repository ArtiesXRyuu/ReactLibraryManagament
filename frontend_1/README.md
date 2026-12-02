# Demo Library frontend

Use Node.js 22.13 or later on the 22.x line, or Node.js 24.x, with npm 10 or later. Install from the committed lockfile.

```sh
npm ci
npm start
npm run typecheck
npm test
npm run build
```

Vite serves the application on localhost port 5173 by default. The production bundle is in `dist/`. Serve that directory over HTTPS, route browser page URLs to `index.html`, and route `/api/**` to the backend before applying the page fallback.

## Environment configuration

Copy `.env.example` to `.env.local` and set the applicable public values. Vite reads them at build time. Supply `VITE_API_BASE_URL` only when the API uses a separate HTTPS origin. Set the backend's `LIBRARY_SECURITY_ALLOWED_ORIGINS` to the exact frontend origin for a cross-origin deployment.

Set `VITE_OIDC_ISSUER`, `VITE_OIDC_CLIENT_ID`, and `VITE_OIDC_AUDIENCE` to the approved Auth0 issuer origin, SPA client ID, and custom API identifier. Register the exact `/login/callback` URL, the application origin for logout, and the exact web origin at Auth0. Keep the frontend issuer and audience aligned with the backend contract, including the issuer's advertised trailing slash in the backend setting. The browser bundle uses public values only.

For local authenticated development, set `LIBRARY_DEV_TLS_CERT` and `LIBRARY_DEV_TLS_KEY` to local files trusted by the browser and use an HTTPS API. An unconfigured localhost HTTP preview can browse a same-origin catalog. It offers no sign-in and sends no bearer credentials.

See the [application modernization notes](../docs/architecture/application-modernization.md) for API contracts, dependency decisions, and verification.
