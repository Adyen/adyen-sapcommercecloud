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
//  - Status codes follow the servlet: unknown store 404 only on GET merchant-accounts, 400 on the writes;
//    unmet preconditions and bad input 422 REQUEST_REJECTED; 413 over 64 KiB.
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
const webhookFixture = fixture('webhooks');
/** Webhooks per store, in memory; only the connected demo store starts with any. */
const webhooksByStore = new Map([['demo-store-connected', clone(webhookFixture.webhooks)]]);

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

/** Only GET /setup/merchant-accounts answers 404 UNKNOWN_STORE. */
function requireStore(uid) {
  const store = typeof uid === 'string' ? findStore(uid) : undefined;
  if (!store) {
    throw new ApiException(404, 'UNKNOWN_STORE', 'Unknown base store.', 'store');
  }
  return store;
}

function storeWebhooks(uid) {
  const store = requireStore(uid);
  if (!webhooksByStore.has(store.uid)) {
    webhooksByStore.set(store.uid, []);
  }
  return { store, webhooks: webhooksByStore.get(store.uid) };
}

function findWebhook(webhooks, id) {
  const webhook = webhooks.find((w) => w.id === id);
  if (!webhook) {
    throw new ApiException(404, 'UNKNOWN_WEBHOOK', 'Unknown webhook.');
  }
  return webhook;
}

/** The dangerous routes' own check in the servlet: an object `confirmation` with a non-blank `reason`. */
function requireConfirmation(body) {
  const confirmation = body?.confirmation;
  if (typeof confirmation !== 'object' || confirmation === null || Array.isArray(confirmation)) {
    throw new ApiException(400, 'CONFIRMATION_REQUIRED', 'Confirm this action to continue.', 'confirmation');
  }
  if (typeof confirmation.reason !== 'string' || confirmation.reason.trim() === '') {
    throw new ApiException(400, 'REASON_REQUIRED', 'Give a reason for this action.', 'confirmation.reason');
  }
  return confirmation;
}

const webhookPath = (uid) => `/adyen/v6/notification/${uid}/json`;
const isLive = (store) => store.testMode !== true;

function syncBootstrap(store) {
  const entry = bootstrap.stores.find((s) => s.uid === store.uid);
  if (entry) {
    entry.configured = store.hasManagementKey;
  }
}

/** [method, path, handler]; the handler gets { query, body } and returns [status, body]. */
const routes = [
  ['GET', '/bootstrap', () => [200, bootstrap]],
  ['GET', '/setup/stores', () => [200, setup]],
  ['GET', '/setup/merchant-accounts', ({ query }) => {
    const store = requireStore(query.get('store'));
    return [200, store.hasManagementKey ? merchantAccounts : { accounts: [], failure: 'no-key' }];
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

  // Webhooks (AD-991). Paths carry the store uid and webhook id, so these are matched by pattern below.
  ['GET', /^\/stores\/([^/]+)\/webhooks$/, ({ params }) => {
    const { store, webhooks } = storeWebhooks(params[0]);
    return [200, {
      storeUid: store.uid,
      merchantAccount: store.merchantAccount ?? webhookFixture.merchantAccount,
      storeWebhookPath: webhookPath(store.uid),
      defaultEventCodes: webhookFixture.defaultEventCodes,
      // The flag in the data says the URL is on the store's path; the real backend also needs the store to be live.
      webhooks: webhooks.map((w) => ({ ...w, deleteRequiresStoreUid: w.deleteRequiresStoreUid && isLive(store) })),
    }];
  }],
  ['POST', /^\/stores\/([^/]+)\/webhooks$/, ({ params, body }) => {
    const { store, webhooks } = storeWebhooks(params[0]);
    const eventCodes = Array.isArray(body?.eventCodes) ? body.eventCodes : webhookFixture.defaultEventCodes;
    const id = `WBHK${String(Date.now()).padStart(20, '0')}`;
    const common = { id, active: true, hasError: false, hasPassword: false, username: null, hmacCheck: null, billingPlatform: null, deleteRequiresStoreUid: false, sslVersion: 'TLSv1.3' };
    if (body?.advanced) {
      if (body.advanced.acknowledgeUnverified !== true) {
        throw new ApiException(400, 'INVALID_REQUEST', 'Acknowledge that SAP cannot verify this webhook.', 'advanced.acknowledgeUnverified');
      }
      const created = {
        ...common, type: body.advanced.type, url: body.advanced.url, description: 'Created in the cockpit',
        communicationFormat: body.advanced.communicationFormat ?? 'json', eventCodes, linkedToStore: false,
      };
      webhooks.push(created);
      return [201, created];
    }
    if (typeof body?.notificationBaseUrl !== 'string' || !ORIGIN.test(body.notificationBaseUrl.trim())) {
      throw new ApiException(400, 'INVALID_REQUEST', 'Give the https address Adyen calls, with no path.', 'notificationBaseUrl');
    }
    const existing = webhooks.find((w) => w.linkedToStore);
    if (existing) {
      const error = new ApiException(409, 'CONCURRENT_MODIFICATION', `This store already has webhook ${existing.id}.`);
      error.details = { webhookId: existing.id };
      throw error;
    }
    const created = {
      ...common, type: 'standard', url: `${body.notificationBaseUrl.trim()}${webhookPath(store.uid)}`, description: `SAP Commerce - ${store.uid}`,
      communicationFormat: 'json', username: `sapcc-${store.uid}`, hasPassword: true, eventCodes, linkedToStore: true, deleteRequiresStoreUid: true, hmacCheck: 'CANNOT_BE_CHECKED',
    };
    webhooks.push(created);
    return [201, created];
  }],
  ['PATCH', /^\/stores\/([^/]+)\/webhooks\/([^/]+)$/, ({ params, body }) => {
    const { webhooks } = storeWebhooks(params[0]);
    const webhook = findWebhook(webhooks, params[1]);
    if (body?.active === false) {
      throw new ApiException(400, 'INVALID_REQUEST', 'Use disable.', 'active');
    }
    if (Array.isArray(body?.eventCodes)) {
      webhook.eventCodes = body.eventCodes;
    }
    if (body?.active === true) {
      webhook.active = true;
    }
    return [200, webhook];
  }],
  ['POST', /^\/stores\/([^/]+)\/webhooks\/([^/]+)\/disable$/, ({ params, body }) => {
    const { webhooks } = storeWebhooks(params[0]);
    const webhook = findWebhook(webhooks, params[1]);
    requireConfirmation(body);
    webhook.active = false;
    return [200, webhook];
  }],
  ['DELETE', /^\/stores\/([^/]+)\/webhooks\/([^/]+)$/, ({ params, body }) => {
    const { store, webhooks } = storeWebhooks(params[0]);
    const webhook = findWebhook(webhooks, params[1]);
    const confirmation = requireConfirmation(body);
    if (webhook.deleteRequiresStoreUid && isLive(store) && confirmation.storeName !== store.uid) {
      throw new ApiException(400, 'STORE_NAME_MISMATCH', 'The name does not match this store.', 'confirmation.storeName');
    }
    webhooks.splice(webhooks.indexOf(webhook), 1);
    return [200, { deleted: webhook.id }];
  }],
];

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
    let params = [];
    const route = routes.find(([method, p]) => {
      if (method !== request.method) {
        return false;
      }
      const match = p instanceof RegExp ? p.exec(path) : p === path ? [] : null;
      params = match ? match.slice(1).map(decodeURIComponent) : [];
      return match !== null;
    });
    if (!route) {
      throw new ApiException(404, 'UNKNOWN_ENDPOINT', 'Unknown endpoint.');
    }
    let body = null;
    if (request.method !== 'GET') {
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
      if (e.details) {
        envelope.details = e.details;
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
  console.log(`Cockpit mock API on http://127.0.0.1:${PORT}${PREFIX}/ (routes: ${routes.map(([m, p]) => `${m} ${p instanceof RegExp ? p.source : p}`).join(', ')})`);
});

for (const signal of ['SIGINT', 'SIGTERM']) {
  process.on(signal, () => server.close(() => process.exit(0)));
}
