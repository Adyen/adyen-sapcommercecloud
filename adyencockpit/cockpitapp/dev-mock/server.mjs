// A stand-in for the cockpit API (AdyenCockpitApiServlet) so the Angular app runs without SAP Commerce.
// Plain Node, no dependencies: `npm run mock`. Never packaged: the production build copies only dist/.
//
// Answers the same paths, the same JSON shapes and the same error envelope as the servlet. State (stores,
// keys) lives in memory and resets when the process restarts. Fixtures are in ./fixtures; to add an
// endpoint, add a route to `routes` below (see the README).
//
// Behaviour worth knowing when trying the app:
//  - POST /setup/management-key: a key that starts with "bad" is refused with 422 and an unusable check;
//    any other non-blank key is accepted.
//  - POST /setup/provision: with a `storefrontOrigin` that contains "fail" the run is partial (422).
//  - Status codes follow the servlet: unknown store 404 on the GETs (merchant-accounts and the account routes), 400 on the writes;
//    unmet preconditions and bad input 422 REQUEST_REJECTED; 413 over 64 KiB.
//  - The account browser (GET /account/...): 45 merchants (three pages of 20), 25 Adyen stores, 4 payment method
//    settings. `q=limit` / `q=slow` answer the whole list marked truncated (LIMIT / TIME). StubMerchant01 is
//    the store's own merchant: its details carry both hints. The merchant ids StubMerchantForbidden and
//    StubMerchantMissing answer 502 PROVIDER_FORBIDDEN / PROVIDER_NOT_FOUND. A store without a key answers 422.
//  - Writes need Content-Type: application/json, as on the real servlet (415 otherwise).

import { createServer } from 'node:http';
import { randomUUID } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const PORT = Number(process.env.MOCK_PORT ?? 4300);
const PREFIX = '/backoffice/adyencockpit/api';
const MAX_BODY = 64 * 1024; // CockpitRequest.MAX_BODY_BYTES
const ORIGIN = /^https:\/\/[A-Za-z0-9.-]+(:[0-9]{1,5})?$/; // DefaultCockpitSetupService.ORIGIN

const fixture = (name) => JSON.parse(readFileSync(fileURLToPath(new URL(`./fixtures/${name}.json`, import.meta.url)), 'utf8'));
const clone = (value) => structuredClone(value);

const bootstrap = fixture('bootstrap');
const setup = fixture('stores');
const merchantAccounts = fixture('merchant-accounts');
const checkOk = fixture('credential-check-ok');
const checkRejected = fixture('credential-check-rejected');
const provisionReport = fixture('provision-report');
const accountMerchants = fixture('account-merchants');
const accountMerchantDetails = fixture('account-merchant-details');
const accountStores = fixture('account-stores');
const accountSettings = fixture('account-payment-method-settings');

class ApiException extends Error {
  constructor(status, code, message, field) {
    super(message);
    this.status = status;
    this.code = code;
    this.field = field;
  }
}

const findStore = (uid) => setup.stores.find((s) => s.uid === uid);

/** The servlet's `store(uid)`: null for a blank or unknown uid; the write routes answer 400 for it. */
function optionalStore(uid) {
  return typeof uid === 'string' && uid.trim() !== '' ? findStore(uid) : undefined;
}

/** The GET routes (setup merchant-accounts and the account browser) answer 404 UNKNOWN_STORE; the writes answer 400. */
function requireStore(uid) {
  const store = typeof uid === 'string' ? findStore(uid) : undefined;
  if (!store) {
    throw new ApiException(404, 'UNKNOWN_STORE', 'Unknown base store.', 'store');
  }
  return store;
}

function syncBootstrap(store) {
  const entry = bootstrap.stores.find((s) => s.uid === store.uid);
  if (entry) {
    entry.configured = store.hasManagementKey;
  }
}

/** The store a read-only account route names: unknown 404, without a Management API key 422 (as the service does). */
function accountStore(query) {
  const store = requireStore(query.get('store'));
  if (!store.hasManagementKey) {
    throw new ApiException(422, 'REQUEST_REJECTED', 'This store has no Adyen Management API key. Connect the store first.', 'store');
  }
  return store;
}

/** Adyen refusals the details routes can be made to answer, by merchant id. */
function accountRefusal(merchantId) {
  if (merchantId === 'StubMerchantForbidden') {
    throw new ApiException(502, 'PROVIDER_FORBIDDEN', 'This store\'s Management API key may not read this merchant account. Give the key the matching role in Adyen.');
  }
  if (merchantId === 'StubMerchantMissing') {
    throw new ApiException(502, 'PROVIDER_NOT_FOUND', 'Adyen does not know this merchant account, or the key cannot see it.');
  }
}

/** A Page<T> like the backend's: pageNumber is 1-based, pageSize at most 100, `next` while there is a further page. */
function paged(all, query) {
  const number = Number(query.get('pageNumber') ?? 1);
  const size = Number(query.get('pageSize') ?? 20);
  if (!Number.isInteger(number) || number < 1 || !Number.isInteger(size) || size < 1 || size > 100) {
    throw new ApiException(400, 'INVALID_REQUEST', 'The paging parameters are not valid.', 'pageSize');
  }
  const items = all.slice((number - 1) * size, number * size);
  return { items, pageNumber: number, pageSize: size, totalItems: all.length, ...(number * size < all.length ? { next: String(number + 1) } : {}) };
}

const includes = (value, needle) => typeof value === 'string' && value.toLowerCase().includes(needle);

/** [method, path, handler]; the handler gets { query, body } and returns [status, body]. */
const routes = [
  ['GET', '/bootstrap', () => [200, bootstrap]],
  ['GET', '/setup/stores', () => [200, setup]],
  ['GET', '/setup/merchant-accounts', ({ query }) => {
    const store = requireStore(query.get('store'));
    return [200, store.hasManagementKey ? merchantAccounts : { accounts: [], failure: 'no-key' }];
  }],
  ['GET', '/account/merchants', ({ query }) => {
    accountStore(query);
    const q = (query.get('q') ?? '').trim().toLowerCase();
    const status = (query.get('status') ?? '').trim().toLowerCase();
    const truncatedBy = q === 'limit' ? 'LIMIT' : q === 'slow' ? 'TIME' : null;
    const found = accountMerchants.filter((m) =>
      (!status || m.status.toLowerCase() === status) &&
      (truncatedBy || !q || [m.id, m.name, m.merchantCity].some((v) => includes(v, q))));
    return [200, { page: paged(found, query), truncated: truncatedBy !== null, ...(truncatedBy ? { truncatedReason: truncatedBy } : {}), scanLimit: 1000 }];
  }],
  ['GET', '/account/merchants/:merchantId', ({ query, params }) => {
    accountStore(query);
    accountRefusal(params.merchantId);
    if (params.merchantId === accountMerchantDetails.merchant.id) {
      return [200, accountMerchantDetails];
    }
    const merchant = accountMerchants.find((m) => m.id === params.merchantId);
    if (!merchant) {
      throw new ApiException(502, 'PROVIDER_NOT_FOUND', 'Adyen does not know this merchant account, or the key cannot see it.');
    }
    return [200, { merchant: { ...merchant, captureDelay: 'manual', companyId: 'StubCompany' }, hints: [] }];
  }],
  ['GET', '/account/merchants/:merchantId/stores', ({ query, params }) => {
    accountStore(query);
    accountRefusal(params.merchantId);
    return [200, paged(accountStores, query)];
  }],
  ['GET', '/account/merchants/:merchantId/payment-method-settings', ({ query, params }) => {
    accountStore(query);
    accountRefusal(params.merchantId);
    const storeId = query.get('storeId');
    const businessLineId = query.get('businessLineId');
    return [200, paged(accountSettings.filter((s) =>
      (!storeId || s.storeIds.includes(storeId)) && (!businessLineId || s.businessLineId === businessLineId)), query)];
  }],
  ['GET', '/account/merchants/:merchantId/payment-method-settings/:paymentMethodId', ({ query, params }) => {
    accountStore(query);
    accountRefusal(params.merchantId);
    const setting = accountSettings.find((s) => s.id === params.paymentMethodId);
    if (!setting) {
      throw new ApiException(502, 'PROVIDER_NOT_FOUND', 'Adyen does not know this payment method setting, or the key cannot see it.');
    }
    return [200, { ...setting, raw: { ...setting, visa: { transactionDescription: { type: 'dynamic' } } } }];
  }],
  ['POST', '/setup/management-key', ({ body }) => {
    const store = optionalStore(body?.store);
    if (!store || typeof body.apiKey !== 'string' || body.apiKey.trim() === '') {
      throw new ApiException(400, 'INVALID_REQUEST', 'Name a base store and paste a key.');
    }
    if (body.apiKey.trim().startsWith('bad')) {
      return [422, checkRejected];
    }
    store.hasManagementKey = true;
    syncBootstrap(store);
    return [200, checkOk];
  }],
  ['POST', '/setup/merchant-account', ({ body }) => {
    const store = optionalStore(body?.store);
    if (!store) {
      throw new ApiException(400, 'INVALID_REQUEST', 'Name a base store and a merchant account.');
    }
    const known = store.hasManagementKey && merchantAccounts.accounts.some((a) => a.id === body.merchantAccount);
    if (!known) {
      throw new ApiException(422, 'REQUEST_REJECTED', 'That merchant account is not one this store\'s key can see.');
    }
    store.merchantAccount = body.merchantAccount;
    return [200, store];
  }],
  ['POST', '/setup/provision', ({ body }) => {
    const store = optionalStore(body?.store);
    if (!store) {
      throw new ApiException(400, 'INVALID_REQUEST', 'Name a base store.');
    }
    const refuse = (message) => {
      throw new ApiException(422, 'REQUEST_REJECTED', message);
    };
    if (!store.hasManagementKey) {
      refuse('Add a Management API key for this store first.');
    }
    if (!store.merchantAccount) {
      refuse('Choose a merchant account for this store first.');
    }
    const originProblem = 'must be https:// followed by a host, with no path.';
    if (!ORIGIN.test(String(body.storefrontOrigin ?? '').trim())) {
      refuse(`The storefront origin ${originProblem}`);
    }
    if (typeof body.notificationBaseUrl === 'string' && body.notificationBaseUrl.trim() !== '' && !ORIGIN.test(body.notificationBaseUrl.trim())) {
      refuse(`The notification address ${originProblem}`);
    }
    if (!store.sites.some((x) => x.uid === body.site)) {
      refuse('Choose one of this store\'s sites to receive notifications.');
    }
    if (body.storefrontOrigin.includes('fail')) {
      const report = clone(provisionReport);
      report.complete = false;
      report.steps[2] = { name: 'webhook', done: false, detail: 'Adyen could not be reached (mock).' };
      report.steps[3] = { name: 'hmac', done: false, detail: 'Skipped: the webhook was not created.' };
      Object.assign(store, { hasCheckoutKey: true, hasClientKey: true });
      return [422, { report, store }];
    }
    Object.assign(store, { hasCheckoutKey: true, hasClientKey: true, hasWebhookCredentials: true, hasHmacKey: true });
    return [200, { report: provisionReport, store }];
  }],
];

/** The `:name` segments of a route path as decoded values, or null when the method or the path does not fit. */
function matchPath([method, pattern], requestMethod, path) {
  if (method !== requestMethod) {
    return null;
  }
  const wanted = pattern.split('/');
  const given = path.split('/');
  if (wanted.length !== given.length) {
    return null;
  }
  const params = {};
  for (let i = 0; i < wanted.length; i++) {
    if (wanted[i].startsWith(':')) {
      try {
        params[wanted[i].slice(1)] = decodeURIComponent(given[i]);
      } catch {
        return null;
      }
    } else if (wanted[i] !== given[i]) {
      return null;
    }
  }
  return params;
}

function readBody(request) {
  return new Promise((resolve, reject) => {
    const chunks = [];
    let size = 0;
    let done = false;
    request.on('data', (chunk) => {
      if (done) {
        return;
      }
      size += chunk.length;
      if (size > MAX_BODY) {
        done = true;
        chunks.length = 0;
        request.resume(); // drain and discard the rest so the 413 can be delivered
        reject(new ApiException(413, 'PAYLOAD_TOO_LARGE', 'The request is too large.', 'body'));
        return;
      }
      chunks.push(chunk);
    });
    request.on('end', () => !done && resolve(Buffer.concat(chunks).toString('utf8')));
    request.on('error', reject);
  });
}

function send(response, status, body, correlationId) {
  const bytes = Buffer.from(JSON.stringify(body));
  response.writeHead(status, {
    'Content-Type': 'application/json; charset=UTF-8',
    'Cache-Control': 'no-store',
    ...(status === 413 ? { Connection: 'close' } : {}),
    'X-Correlation-Id': correlationId,
  });
  response.end(bytes);
}

const server = createServer(async (request, response) => {
  const correlationId = randomUUID();
  try {
    const url = new URL(request.url ?? '/', 'http://mock');
    // Accept the API both mounted under Backoffice (what the proxy forwards) and bare.
    const path = url.pathname.startsWith(PREFIX) ? url.pathname.slice(PREFIX.length) : url.pathname;
    const matched = routes.map((r) => [r, matchPath(r, request.method, path)]).find(([, params]) => params !== null);
    if (!matched) {
      throw new ApiException(404, 'UNKNOWN_ENDPOINT', 'Unknown endpoint.');
    }
    const [route, params] = matched;
    let body = null;
    if (request.method === 'POST') {
      if (!(request.headers['content-type'] ?? '').toLowerCase().startsWith('application/json')) {
        throw new ApiException(415, 'UNTRUSTED_WRITE', 'Send the request as JSON from the cockpit.');
      }
      const text = await readBody(request);
      try {
        body = text ? JSON.parse(text) : null;
      } catch {
        throw new ApiException(400, 'INVALID_REQUEST', 'The request body is not valid JSON.');
      }
    }
    const [status, result] = route[2]({ query: url.searchParams, body, params });
    send(response, status, result, correlationId);
  } catch (e) {
    if (e instanceof ApiException) {
      const envelope = { code: e.code, message: e.message, correlationId };
      if (e.field) {
        envelope.field = e.field;
      }
      send(response, e.status, envelope, correlationId);
    } else {
      console.error(e);
      send(response, 500, { code: 'INTERNAL_ERROR', message: 'The request could not be completed.', correlationId }, correlationId);
    }
  }
});

server.on('error', (e) => {
  console.error(e.code === 'EADDRINUSE' ? `Port ${PORT} is in use; set MOCK_PORT to another one.` : e);
  process.exit(1);
});

server.listen(PORT, '127.0.0.1', () => {
  console.log(`Cockpit mock API on http://127.0.0.1:${PORT}${PREFIX}/ (routes: ${routes.map(([m, p]) => `${m} ${p}`).join(', ')})`);
});

for (const signal of ['SIGINT', 'SIGTERM']) {
  process.on(signal, () => server.close(() => process.exit(0)));
}
