# Provider stubs

Checked-in stubs for the four provider APIs the cockpit calls, so tests (and later CI) never reach a real
Adyen, Recurly or Chargebee endpoint. They are plain WireMock-format JSON mappings, served by a small stub
server built on the JDK `com.sun.net.httpserver.HttpServer`. There is no WireMock dependency; the files stay
loadable by a real WireMock should one be added later.

```
testsrc/stubs/
  management/mappings/   Adyen Management API v3   (/v3/me, /v3/merchants, credentials, webhooks, account browser)
  checkout/mappings/     Adyen Checkout API v71    (POST /v71/paymentMethods)
  recurly/mappings/      Recurly v3                (GET /accounts/{id}, GET /subscriptions/{id})
  chargebee/mappings/    Chargebee v2              (GET /api/v2/customers/{id}, /api/v2/subscriptions/{id})
```

## How the stub server works

`com.adyen.cockpit.stubs.StubServer` (testsrc):

- `StubServer.start("management")` loads every `*.json` under `testsrc/stubs/management/mappings`, binds
  `127.0.0.1` on an ephemeral port and returns; `baseUrl()` is `http://127.0.0.1:<port>`; `close()` stops it.
- The platform build compiles `testsrc` into `<ext>/classes` and does not copy other files, so the mappings
  are read from the source tree: the extension folder is found from the location of the compiled test
  classes (`<ext>/classes` -> `<ext>/testsrc/stubs`). `-Dadyencockpit.stubs.dir=<path>` overrides it.
- `requests()` returns what the stub received (method, path, query, lower-cased headers, body), so a test
  can assert that a call was made once, not at all, or with the right `X-API-Key`.
- A request no mapping matches gets `404 {"stub":"no mapping", ...}`.

## Mapping format

One mapping per file (or `{"mappings":[...]}`), as in WireMock:

```json
{
  "priority": 1,
  "request": {
    "method": "ANY",
    "urlPathPattern": "/v3/.*",
    "headers": { "X-Stub-Profile": { "equalTo": "429" } }
  },
  "response": {
    "status": 429,
    "headers": { "Content-Type": "application/json", "Retry-After": "2" },
    "jsonBody": { "title": "Too Many Requests" },
    "fixedDelayMilliseconds": 0
  }
}
```

Supported: `priority` (lower wins, default 5), `request.method` (or `ANY`), `request.urlPath` or
`request.urlPathPattern` (a regex that must match the whole path; the query string is not matched),
`request.headers.<name>.equalTo`, `response.status`, `response.headers`, `response.jsonBody` or
`response.body`, `response.fixedDelayMilliseconds`. Nothing else is interpreted.

## Profiles

Each provider answers the same profiles:

| Profile   | Answer                                                                                |
|-----------|---------------------------------------------------------------------------------------|
| `success` | The provider's normal answer (default).                                                |
| `401`     | Unauthorized, in the provider's own error body.                                        |
| `403`     | Forbidden.                                                                             |
| `404`     | Not found (management stub only: an unknown merchant or object).                       |
| `422`     | Validation failure.                                                                    |
| `429`     | Too many requests with `Retry-After: 2`.                                               |
| `500`     | Server error (used to prove GET retries and that writes are not retried).              |
| `599`     | A status Spring does not know (management stub only): the code must be kept and, on a GET, retried like a 5xx. |
| `empty`   | No stores (management stub only).                                                      |
| `all-columns` | Payment method settings with every column filled (management stub only).           |
| `timeout` | A normal 200 held back by `fixedDelayMilliseconds: 1500`; the test sets a shorter read timeout (300 ms; other calls use 1 s). |

The profile in force is the request's own `X-Stub-Profile` header when it sends one, otherwise the server's
current profile set with `stub.profile("429")`. A profile mapping is an ordinary mapping that requires that
header value and has `priority: 1`, so it wins over the success mapping (`priority: 5`). The server's profile
is applied by matching it as a virtual request header, which is also how a real WireMock would see a client
that sends `X-Stub-Profile`.

## What the Management API contract tests pin

`ManagementApiStubContractTest` builds the client with the production constructor (so the production
request factory and its connect and read timeouts are in use) and wraps only the factory in the loopback
guard. Retry rules of a GET, as the tests pin them:

- Retried (at most 3 attempts): connect and read timeouts, connection refused or reset, any 5xx including a
  status Spring does not know (599), and 429.
- Not retried: unknown host, SSL/TLS failure, a URI or scheme problem, the loopback guard's refusal, 401,
  403, 404, 422.
- Not retried when `Retry-After` is longer than the cap (`maxRetryAfterMs`, 5 s by default): the 429 or 503
  is returned at once and keeps the advised value.
- Overall deadline of 40 s (`setOverallDeadlineMs`): no further attempt or sleep is started when the wait
  plus a minimal attempt (1 s) would pass it. The reason is the Backoffice request thread and a typical 60 s
  proxy timeout. It bounds the start of attempts; a running attempt can last up to the read timeout. A
  caller's own shorter deadline (the merchant search) also cuts a running attempt.
- POST, PATCH and DELETE are sent exactly once.

Log claim: no line the client passes to its `logLine` hook contains the key (captured through that hook),
and a source-level test fails if `ManagementApiClient` logs anywhere but inside `logLine`. System.out/err
are not captured: log4j2's console appender keeps its original stream, so that capture would prove nothing.

## Recording a new stub from a real sandbox call

1. Use a sandbox or test account only, never live. Export the key in your shell and do not paste it anywhere:
   `export ADYEN_MGMT_KEY=...` (it is not written into any file below).
2. Make the call and keep the headers and body:
   `curl -sS -D headers.txt -o body.json -H "X-API-Key: $ADYEN_MGMT_KEY" https://management-test.adyen.com/v3/me`
   For Recurly and Chargebee use their test site and test key the same way.
3. Redact before anything is saved: delete the `X-API-Key`/`Authorization` request header (it is not part of
   the mapping anyway), and replace every secret and real identifier in the body: `apiKey`, `clientKey`,
   `hmacKey`, `password`, `username`, e-mail addresses, merchant account, company and customer ids, webhook
   ids and URLs. Use obvious placeholders such as `stub-api-key-placeholder` and `StubMerchantA`.
4. Run `grep -rniE 'AQE|test_[A-Z0-9]{20}|live_|apikey.{0,5}:.{0,5}[A-Za-z0-9]{20}' testsrc/stubs` and
   check nothing real is left. Delete `headers.txt`, `body.json` and unset the variable.
5. Create `testsrc/stubs/<provider>/mappings/<name>.json` with the redacted status, headers worth keeping
   (`Content-Type`, `Retry-After`) and the body as `jsonBody`. For an endpoint with ids in the path use
   `urlPathPattern`. Give an error that should only appear under a profile `priority: 1` and an
   `X-Stub-Profile` header condition.
6. Add or extend a contract test (`ManagementApiStubContractTest`, `ProviderStubContractTest`) so the new
   mapping is exercised; run `ant build` and `tools/run-unit-tests.sh adyencockpit`.

## Recorded and synthetic mappings of the account browser

Recorded from a live test account on 2026-12-28, with identifiers, names and free text replaced:

- `merchant-details.json`, `payment-method-settings.json` (the first page of 20 out of 22) and
  `payment-method-setting-details.json`.
- `stores-empty.json` (profile `empty`): the account has no stores.

**Synthetic**, written by hand from the Management API v3 schema; the recorded account has no stores and none of
the columns named below:

- `stores.json`: 12 stores.
- `merchants.json`: two merchants with every column of the list.
- `payment-method-settings-all-columns.json` (profile `all-columns`): the recording has no `allowed`,
  `verificationStatus` or `businessLineId`, and its `storeIds` are empty.

The recording shows that Adyen sends the payment method settings without `_links`, so the next page follows from
`pagesTotal`. `AccountStubContractTest` asserts the values of these files, so a new recording needs the expected
values updated with it. The stub does not match the query string, so every page number gets the same rows; the
multi-page cases (paging, whole-set search, the 11th store across pages) run on a fake `ManagementApiClient` in
`DefaultAccountServiceTest`.

## Loopback only

The test suites that use these stubs never leave the loopback interface. Their HTTP clients are built
through `com.adyen.cockpit.stubs.LoopbackGuard`, which refuses (and records) any host that is not
`127.0.0.1`/`localhost`/`::1` before a socket is opened; every test asserts the record is empty afterwards,
and one test shows the guard blocking the client's real `management-test.adyen.com` endpoint. The guard
covers the clients of these suites; it is not a JVM-wide sandbox.

## Library models vs raw REST

`adyen-java-api-library` 42.0.1 (in `adyenv6core/lib`) contains Management v3 services and models
(`com.adyen.service.management.*`, `com.adyen.model.management.*`). Nothing in the workspace uses them yet:
`adyenv6core` calls only the Checkout, Payments and Modifications APIs through the library.

The cockpit calls Management v3 through its own `ManagementApiClient` with raw REST and `Map`s for these
groups:

| Management API group (path)                         | Library offers                                              | Cockpit uses | Why |
|-----------------------------------------------------|-------------------------------------------------------------|--------------|-----|
| My API credential (`GET /me`)                       | `MyApiCredentialApi`, `MeApiCredential`                     | raw REST     | See below. The cockpit needs four fields (`active`, `roles`, `username`, `companyName`) and must tolerate role names Adyen renders inconsistently. |
| Merchant accounts (`GET /merchants`)                | `AccountMerchantLevelApi`, `ListMerchantResponse`           | raw REST     | The setup wizard reads `id`, `name` and `status`; the account browser also city, settlement currency and website. |
| Account browser: merchant details, stores, payment method settings (`GET /merchants/{id}`, `.../stores`, `.../paymentMethodSettings`) | `AccountMerchantLevelApi`, `AccountStoreLevelApi`, `PaymentMethodsMerchantLevelApi` | raw REST | Read-only, mapped to the cockpit's own records in `com.adyen.cockpit.account.dto`; the library is part of `adyenv6core`, which the cockpit stays independent of. |
| API credentials (`POST /merchants/{id}/apiCredentials`) | `ApiCredentialsMerchantLevelApi`, `CreateApiCredentialResponse` | raw REST | The response holds the API key, returned once; a raw map keeps it out of generated `toString()`/logging. |
| Webhooks (`POST .../webhooks`, `.../generateHmac`, PATCH, DELETE) | `WebhooksMerchantLevelApi`, `Webhook`, `GenerateHmacKeyResponse` | raw REST | The request carries a password; the cockpit builds it as a record whose `toString()` masks it. |
| Allowed origins (sent inside the credential request)| `AllowedOriginsMerchantLevelApi`, `CreateAllowedOriginRequest` | raw REST | Registered in the same request as the credential, so there is no separate call. |

Why raw REST for all of them:

1. **Per-call key and environment.** The library's services are built around one `Client` with one key and
   one environment. The cockpit uses a different key and environment for every store and, in the setup
   wizard, for a key that is not stored yet; it would build a `Client` and service per call.
2. **One error model and policy.** The client turns every refusal into the cockpit's `ProviderError` (401 vs
   403 vs 422 vs 429 with `Retry-After`) and applies one timeout and GET-only retry policy that the stub
   contract tests pin. The library raises its own exception type per service, which would have to be
   translated back into the same distinctions.
3. **Key hygiene.** No generated model sits between the HTTP layer and the logs; only the path and the
   outcome are logged.
4. **Narrow use.** The cockpit reads a handful of fields; typed models for the full Management payloads add
   a coupling to the library's model versions without removing any code.

Revisit this per group when a feature needs a large part of a model (for example terminal
settings, or changing payment method settings): there the library's models are the better fit, called with a `Client` built for the store.
