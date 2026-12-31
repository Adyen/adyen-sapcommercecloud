# adyencockpit

Adyen cockpit for SAP Commerce Backoffice: an Angular single-page application served from the
Backoffice webapp, with a thin API behind it.

## Using the cockpit

Merchants and administrators open the cockpit only in Backoffice: sign in at `https://<backoffice host>/backoffice`
and choose the Adyen perspective. The application is packaged into the Backoffice webapp by `ant build`; nothing
else is installed or started, and Node, the dev server and the mock API described under "Local development" are
not needed to use it.

### Allowed origins

The allowlist `adyencockpit.security.allowedOrigins` is a comma separated list of the public origins
(scheme, host and port) Backoffice is served from, for example `https://backoffice.example.com`. A write whose
`Origin` is not on the list is refused with `403`; `Origin` is never compared with `Host`, so a reverse proxy does
not matter. An empty list refuses every write (fail closed) and `/bootstrap` reports it, so the SPA shows a
warning. Locally that is `https://localhost:9002`; on a deployed system it is the public Backoffice address. The dev-server
origin `http://localhost:4200` (see "Local development") belongs only in `local.properties` of a developer's
machine, never on a shared or production system.

Backoffice has no CSRF token. The servlet only accepts a write that is JSON and, when the browser sends
`Sec-Fetch-Site`, same-origin.

### Roles and permissions

Four Backoffice roles, created by the essential data of the extension, decide what a user may do; `admingroup`
holds everything. Membership is assigned by hand in Backoffice:

| Role | May |
|---|---|
| `adyencockpitviewergroup` | read the cockpit and the audit log |
| `adyencockpitoperatorgroup` | the viewer's rights, plus webhook tests, operations and payment actions |
| `adyencockpitconfiggroup` | the viewer's rights, plus webhook tests and checkout, tokenization and subscription-product settings (not operations or payments), on the stores assigned to the user only; tokenization on test stores only |
| `adyencockpitadmingroup` | everything in the cockpit, on every store, including credentials and dangerous actions on live stores |

The Adyen perspective is visible to every Backoffice user; it carries no access restriction, and the API checks the
cockpit permissions on every call. A user who holds none of the roles (and is not in `admingroup`) sees a screen
that says they have no cockpit role and whether Adyen is connected (`/bootstrap` reports `connected` to everyone:
true when at least one base store has a Management API key, with no store names). The authorities of the four roles
are still added to `backofficeadministratorrole`; with no `access` attribute they gate nothing, and a merchant who
wants to restrict the perspective again lists them in the `access` attribute of the widget, so administrators are not locked out. After deploying this change, reset the Backoffice configuration
(F4, "Reset Everything"; a restart alone keeps the old configuration) so the perspective loses its old restriction.

The stores of a configurator are assigned on the user, the group or the base store in Backoffice, by a Backoffice
administrator (the cockpit administrator role has no access to those editors). Which authorities hold which
permission, who is store-limited and which permissions are limited to test stores are Spring beans, see
`resources/adyencockpit-spring.xml`.

## Building the application

`ant build` runs `npm ci` and `npm run build` in `cockpitapp/` with the Node that ships with the
platform (`npmancillary`, currently 20.19.4 with npm 10.8.2). `cockpitapp/.nvmrc` and the `engines`
field of `cockpitapp/package.json` pin exactly that version; change all three together when the platform
bundles another one. A CI build should fail when `.nvmrc` and the bundled Node differ.

### Lint and unit tests

From `cockpitapp/`, with the platform's Node on `PATH`:

```bash
npm run lint   # ng lint: ESLint with angular-eslint (flat config in eslint.config.js)
npm test       # ng test --watch=false: Vitest through Angular's @angular/build:unit-test builder
```

Both exit non-zero on a failure. CI should run them (in this order, on the platform's bundled Node)
right after `npm ci`, so a lint error or a failing test stops the build before the long `ant` build
starts. The strict type check (`strict`, `strictTemplates`) and the bundle
budget in `angular.json` are enforced by the production `ng build` that the `ant` build runs.

### Strict mode (`adyencockpit.spa.build.strict`)

By default the build falls back to the placeholder page in `resources/webapp` when `cockpitapp/package.json`
is missing, when `adyencockpit.spa.build.skip=true`, or when the npm build produced no Angular output. The
Angular output is packaged only if the npm build ran in the same `ant` run; a `cockpitapp/dist/` left over from
an earlier build (it survives `ant clean all`) is ignored, and never deleted. That is convenient locally and
dangerous in CI, because a package with the placeholder looks like a good one.

Set `adyencockpit.spa.build.strict=true` (default `false`, see `project.properties`) to make the build fail
in all three cases instead (a skipped build also fails, even if an old `dist/` exists). CI builds should pass
`-Dadyencockpit.spa.build.strict=true`. A failing `npm` command fails the build in either mode.

## Local development

For plugin developers working on the application itself; a merchant never needs this section.

Run these from `cockpitapp/`, with the platform's Node on `PATH` (see "Building the application"). Both modes
serve the app with hot reload at **http://localhost:4200/backoffice/adyencockpit/**: the same path it has in
Backoffice, so the relative `api/...` calls and the Backoffice session cookie (`Path=/backoffice`) line up.

### Against the local Backoffice

```bash
npm start      # ng serve with proxy.conf.mjs
```

Prerequisites: SAP Commerce is running with `adyencockpit` on https://localhost:9002 (override with
`BACKOFFICE_URL`). The dev server proxies the API (`/backoffice/adyencockpit/api`) and the rest of
`/backoffice` to it, so the browser only ever talks to `localhost:4200`:

1. Open http://localhost:4200/backoffice/ (with the trailing slash) and sign in to Backoffice. The session cookie is set on the dev
   origin (the proxy drops its `Secure` flag and rewrites redirects to the dev origin).
2. Open http://localhost:4200/backoffice/adyencockpit/ (with the trailing slash). Without a session the API answers `401` with the
   JSON error envelope (code `UNAUTHENTICATED`), not a redirect to the login page, and the app reports that the
   session has ended; sign in as in step 1 and reload.
3. Allow the dev origin for writes. Under `npm start` the browser sends `Origin: http://localhost:4200`, which is
   not the address Backoffice is served from, so every write answers `403` (`ORIGIN_NOT_ALLOWED`) until that
   origin is on the allowlist. Add it next to the Backoffice origin in `local.properties`, so writes keep working
   in Backoffice too, and restart the server:

   ```properties
   adyencockpit.security.allowedOrigins=https://localhost:9002,http://localhost:4200
   ```

Backoffice response headers such as the Content-Security-Policy do not apply to the app under `ng serve`
(the dev server answers for it), so a CSP problem only shows on a real deployment.

Going through the dev server satisfies the JSON and same-origin checks of the servlet (see "Allowed origins").
Cockpit changes under `src/` show up without a rebuild; changes to the Java side still need `ant build` and a
server restart.

### Without SAP Commerce (mock API)

```bash
npm run start:mock   # the mock API and `ng serve --configuration mock`, stopped together with Ctrl+C
```

`dev-mock/server.mjs` is a plain Node server (no dependencies) on port 4300 (`MOCK_PORT` changes it; the
proxy follows) that answers every endpoint of the cockpit API with fixtures from `dev-mock/fixtures/`. It
keeps state in memory, so saving a key or provisioning a store changes what the next call returns, and a
restart resets it. Run it alone with `npm run mock`; it listens on 127.0.0.1 only. Port 4200 (the dev server) and 4300 may be
taken by another dev server such as a Spartacus `ng serve`: pass `--port <n>` for the dev server (`npm start --
--port 4201`, `npm run start:mock -- --port 4201`; the launcher forwards it) and set `MOCK_PORT=<n>` for the mock. The fixtures use placeholder names only
(`DemoMerchantECOM`, no keys). A Management key starting with `bad` is refused (422) and a storefront origin
containing `fail` gives a partial provisioning run, so both error paths can be tried.

The mock answers the API as the servlet does: paths under `/backoffice/adyencockpit/api`, the error envelope
`{ code, message, field?, correlationId }`, `415` for a write that is not JSON, `404 UNKNOWN_ENDPOINT` for
anything else.

### Adding an endpoint to the mock

1. Add the route in the Angular service as usual (it is a relative `api/...` URL).
2. In `dev-mock/server.mjs`, add `[METHOD, '/path', ({ query, body }) => [status, responseBody]]` to
   `routes` (the path without `/backoffice/adyencockpit/api`). Throw `new ApiException(status, CODE, message,
   field)` for an error; the code names are those of `ErrorCode.java`.
3. Put a larger response in `dev-mock/fixtures/<name>.json` and load it with `fixture('<name>')`. Keep it
   realistic and free of real merchant names, keys and customer data.

### The mock is never packaged

`dev-mock/` and the proxy files are only read by the dev server. `buildcallbacks.xml` copies nothing but the
Angular output (`cockpitapp/dist/adyencockpit/browser`, or `resources/webapp` as the fallback) into the web
fragment, and `ng build` does not reference them, so neither reaches the jar or the deployed Backoffice.
ESLint ignores them too (`eslint.config.js`).
