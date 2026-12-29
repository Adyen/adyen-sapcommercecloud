import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { vi } from 'vitest';

import { Bootstrap, CockpitApiService } from '../../core/cockpit-api.service';
import { PERMISSION } from '../../core/permissions';
import { SetupApiService } from '../../core/setup-api.service';
import { StoreSetupView } from '../../core/setup.types';
import { WebhooksApiService } from '../../core/webhooks-api.service';
import { WebhookList, WebhookView } from '../../core/webhooks.types';
import { WebhooksPage } from './webhooks.page';

const DEFAULTS = ['AUTHORISATION', 'CAPTURE', 'REFUND'];

function webhook(overrides: Partial<WebhookView>): WebhookView {
  return {
    id: 'WBHK1', type: 'standard', url: 'https://shop.example.com/adyen/v6/notification/electronics/json', description: 'SAP Commerce - electronics',
    active: true, hasError: false, communicationFormat: 'json', sslVersion: 'TLSv1.3', username: 'sapcc-electronics', hasPassword: true,
    eventCodes: ['AUTHORISATION', 'CAPTURE'], linkedToStore: true, deleteRequiresStoreUid: true, billingPlatform: null, hmacCheck: 'MATCHES', ...overrides,
  };
}

const LIST: WebhookList = {
  storeUid: 'electronics', merchantAccount: 'MerchantECOM', storeWebhookPath: '/adyen/v6/notification/electronics/json', defaultEventCodes: DEFAULTS,
  webhooks: [
    webhook({}),
    webhook({ id: 'WBHK2', description: 'Recurly', url: 'https://example.recurly.com/hook', linkedToStore: false, deleteRequiresStoreUid: false, billingPlatform: 'RECURLY', hmacCheck: null, active: false, hasError: true, eventCodes: [] }),
  ],
};

function store(testMode: boolean): StoreSetupView {
  return {
    uid: 'electronics', name: 'Electronics', testMode, merchantAccount: 'MerchantECOM', hasManagementKey: true, hasCheckoutKey: true,
    hasClientKey: true, hasWebhookCredentials: true, hasHmacKey: true, sites: [],
  };
}

function setup(options: { testMode?: boolean; permissions?: string[]; list?: WebhookList } = {}) {
  const api = {
    list: vi.fn(() => of(options.list ?? LIST)),
    create: vi.fn(() => of(webhook({}))),
    update: vi.fn(() => of(webhook({}))),
    disable: vi.fn(() => of(webhook({}))),
    delete: vi.fn(() => of(null)),
  };
  const state: Bootstrap = { user: 'jane', admin: false, stores: [], permissions: options.permissions ?? [PERMISSION.read, PERMISSION.notifications], security: { originAllowlistConfigured: true } };
  TestBed.configureTestingModule({
    providers: [
      { provide: CockpitApiService, useValue: { bootstrap$: of(state) } },
      { provide: SetupApiService, useValue: { stores: () => of({ notificationPath: '/x/{site}', stores: [store(options.testMode ?? true)] }) } },
      { provide: WebhooksApiService, useValue: api },
    ],
  });
  return api;
}

async function render() {
  const fixture = TestBed.createComponent(WebhooksPage);
  const settle = async () => {
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  };
  await settle();
  const root = fixture.nativeElement as HTMLElement;
  return { root, settle };
}

function type(input: HTMLInputElement | HTMLTextAreaElement, value: string): void {
  input.value = value;
  input.dispatchEvent(new Event('input'));
}

function button(root: ParentNode, text: string): HTMLButtonElement {
  const found = Array.from(root.querySelectorAll<HTMLButtonElement>('button')).find((b) => b.textContent?.trim() === text);
  if (!found) {
    throw new Error(`No button "${text}"`);
  }
  return found;
}

describe('WebhooksPage list', () => {
  it('shows the columns, the store marker, the billing platform tag and the HMAC check', async () => {
    setup();
    const { root } = await render();
    const rows = Array.from(root.querySelectorAll('tbody tr.b-data-grid__row'));
    expect(rows.length).toBe(2);
    const [own, billing] = rows;
    expect(own.querySelector('[data-linked]')).not.toBeNull();
    expect(own.querySelector('[data-tag="store"]')).not.toBeNull();
    expect(own.querySelector('[data-tag="hmac"]')?.textContent).toContain('matches');
    expect(own.textContent).toContain('TLSv1.3');
    expect(own.textContent).toContain('AUTHORISATION, CAPTURE');
    expect(billing.querySelector('[data-linked]')).toBeNull();
    expect(billing.querySelector('[data-tag="billing"]')?.textContent).toContain('Billing platform: Recurly');
    expect(billing.querySelector('[data-tag="hmac"]')).toBeNull();
    expect(billing.querySelector('[data-has-error]')?.textContent).toContain('Error');
    expect(billing.textContent).toContain('Disabled');
    expect(billing.textContent).toContain('Adyen defaults');
  });

  it('warns when the list is truncated, and only then', async () => {
    setup({ list: { ...LIST, truncated: true } });
    const { root } = await render();
    expect(root.querySelector('[data-truncated]')?.textContent).toContain('more webhooks than the cockpit reads');
    TestBed.resetTestingModule();
    setup();
    const again = await render();
    expect(again.root.querySelector('[data-truncated]')).toBeNull();
  });

  it('labels the three HMAC outcomes', async () => {
    for (const [check, text] of [['DOES_NOT_MATCH', 'does not match'], ['CANNOT_BE_CHECKED', 'cannot be checked']] as const) {
      TestBed.resetTestingModule();
      setup({ list: { ...LIST, webhooks: [webhook({ hmacCheck: check })] } });
      const { root } = await render();
      expect(root.querySelector('[data-tag="hmac"]')?.textContent).toContain(text);
    }
  });

  it('shows no write action to a user who only reads', async () => {
    setup({ permissions: [PERMISSION.read] });
    const { root } = await render();
    expect(root.querySelectorAll('tbody tr.b-data-grid__row').length).toBe(2);
    expect(root.querySelector('[data-action]')).toBeNull();
    expect(root.querySelector('[data-create]')).toBeNull();
  });
});

describe('WebhooksPage event codes', () => {
  it('sends the edited event codes in the PATCH', async () => {
    const api = setup();
    const { root, settle } = await render();
    root.querySelector<HTMLButtonElement>('tr [data-action="edit"]')!.click();
    await settle();
    const group = root.querySelector('b-modal [data-event-codes]')!;
    const boxes = Array.from(group.querySelectorAll<HTMLInputElement>('input[type="checkbox"]'));
    // Defaults: AUTHORISATION and CAPTURE are on, REFUND is off; turn REFUND on and CAPTURE off.
    const byLabel = (label: string) => boxes.find((b) => b.closest('label')?.textContent?.trim() === label)!;
    expect(byLabel('REFUND').checked).toBe(false);
    byLabel('REFUND').click();
    byLabel('CAPTURE').click();
    await settle();
    type(root.querySelector<HTMLInputElement>('b-modal b-input-field input')!, 'my_custom');
    await settle();
    root.querySelector<HTMLButtonElement>('b-modal [data-add-code]')!.click();
    await settle();
    root.querySelector<HTMLButtonElement>('[data-save-codes]')!.click();
    await settle();
    expect(api.update).toHaveBeenCalledTimes(1);
    const [uid, id, body] = api.update.mock.calls[0] as unknown as [string, string, { eventCodes: string[] }];
    expect(uid).toBe('electronics');
    expect(id).toBe('WBHK1');
    expect([...body.eventCodes].sort()).toEqual(['AUTHORISATION', 'MY_CUSTOM', 'REFUND']);
  });

  it('re-enables a disabled webhook with active=true', async () => {
    const api = setup();
    const { root, settle } = await render();
    root.querySelector<HTMLButtonElement>('[data-action="enable"]')!.click();
    await settle();
    expect(api.update).toHaveBeenCalledWith('electronics', 'WBHK2', { active: true });
  });
});

async function fillBaseUrl(root: HTMLElement, settle: () => Promise<void>, value: string): Promise<void> {
  type(root.querySelector<HTMLInputElement>('adyen-create-webhook b-input-field input')!, value);
  await settle();
}

describe('WebhooksPage create', () => {
  it('preselects the default event codes and creates the standard webhook with them', async () => {
    const api = setup();
    const { root, settle } = await render();
    root.querySelector<HTMLButtonElement>('[data-create]')!.click();
    await settle();
    const form = root.querySelector('adyen-create-webhook')!;
    await fillBaseUrl(root, settle, ' https://shop.example.com ');
    const checked = Array.from(form.querySelectorAll<HTMLInputElement>('[data-event-codes] input:checked'));
    expect(checked.length).toBe(DEFAULTS.length);
    form.querySelector<HTMLButtonElement>('[data-submit]')!.click();
    await settle();
    expect(api.create).toHaveBeenCalledWith('electronics', { eventCodes: DEFAULTS, notificationBaseUrl: 'https://shop.example.com' });
  });

  it('keeps the create button disabled while the base URL is missing or invalid, and sends the site when given', async () => {
    const api = setup();
    const { root, settle } = await render();
    root.querySelector<HTMLButtonElement>('[data-create]')!.click();
    await settle();
    const submit = root.querySelector<HTMLButtonElement>('[data-submit]')!;
    expect(submit.disabled).toBe(true);
    for (const bad of ['http://shop.example.com', 'https://shop.example.com/path', 'shop.example.com']) {
      await fillBaseUrl(root, settle, bad);
      expect(submit.disabled, bad).toBe(true);
    }
    expect(root.querySelector('adyen-create-webhook .b-error-message')?.textContent).toContain('https://');
    await fillBaseUrl(root, settle, 'https://shop.example.com');
    expect(submit.disabled).toBe(false);
    type(root.querySelectorAll<HTMLInputElement>('adyen-create-webhook b-input-field input')[1], 'electronics');
    await settle();
    submit.click();
    await settle();
    expect(api.create).toHaveBeenCalledWith('electronics', { eventCodes: DEFAULTS, notificationBaseUrl: 'https://shop.example.com', site: 'electronics' });
  });

  it('shows a 400 on the notification base URL field', async () => {
    const api = setup();
    api.create.mockReturnValue(
      throwError(() => new HttpErrorResponse({ status: 400, error: { code: 'INVALID_REQUEST', message: 'Base URL refused.', field: 'notificationBaseUrl', correlationId: 'c3' } })),
    );
    const { root, settle } = await render();
    root.querySelector<HTMLButtonElement>('[data-create]')!.click();
    await settle();
    await fillBaseUrl(root, settle, 'https://shop.example.com');
    root.querySelector<HTMLButtonElement>('[data-submit]')!.click();
    await settle();
    expect(root.querySelector('adyen-create-webhook .b-error-message')?.textContent).toContain('Base URL refused.');
  });

  it('keeps the advanced create disabled until the acknowledgement is ticked, and warns', async () => {
    const api = setup();
    const { root, settle } = await render();
    root.querySelector<HTMLButtonElement>('[data-create]')!.click();
    await settle();
    const form = root.querySelector('adyen-create-webhook')!;
    form.querySelector<HTMLInputElement>('b-toggle input')!.click();
    await settle();
    expect(form.querySelector('[data-unverified-warning]')?.textContent).toContain('cannot verify');
    type(form.querySelector<HTMLInputElement>('b-input-field[type="url"] input, b-input-field input[type="url"]')!, 'https://shop.example.com/n');
    await settle();
    const submit = form.querySelector<HTMLButtonElement>('[data-submit]')!;
    expect(submit.disabled).toBe(true);
    submit.click();
    expect(api.create).not.toHaveBeenCalled();
    form.querySelector<HTMLInputElement>('[data-acknowledge] input')!.click();
    await settle();
    expect(submit.disabled).toBe(false);
    submit.click();
    await settle();
    const body = (api.create.mock.calls[0] as unknown as [string, { advanced: { acknowledgeUnverified: boolean; url: string } }])[1];
    expect(body.advanced.acknowledgeUnverified).toBe(true);
    expect(body.advanced.url).toBe('https://shop.example.com/n');
  });

  it('shows the 409 for an existing store webhook with its id', async () => {
    const api = setup();
    api.create.mockReturnValue(
      throwError(() => new HttpErrorResponse({ status: 409, error: { code: 'CONCURRENT_MODIFICATION', message: 'The store already has a webhook.', details: { webhookId: 'WBHK1' }, correlationId: 'c1' } })),
    );
    const { root, settle } = await render();
    root.querySelector<HTMLButtonElement>('[data-create]')!.click();
    await settle();
    await fillBaseUrl(root, settle, 'https://shop.example.com');
    root.querySelector<HTMLButtonElement>('[data-submit]')!.click();
    await settle();
    const alert = root.querySelector('adyen-create-webhook b-alert')!;
    expect(alert.textContent).toContain('The store already has a webhook.');
    expect(alert.textContent).toContain('WBHK1');
  });

  it('names the existing webhook only for the 409, and reloads the list after a refusal that created one', async () => {
    const api = setup();
    api.create.mockReturnValue(
      throwError(() => new HttpErrorResponse({ status: 502, error: { code: 'PROVIDER_REJECTED', message: 'Created, but no HMAC key.', details: { webhookId: 'WBHK9' }, correlationId: 'c4' } })),
    );
    const { root, settle } = await render();
    root.querySelector<HTMLButtonElement>('[data-create]')!.click();
    await settle();
    await fillBaseUrl(root, settle, 'https://shop.example.com');
    expect(api.list).toHaveBeenCalledTimes(1);
    root.querySelector<HTMLButtonElement>('[data-submit]')!.click();
    await settle();
    const alert = root.querySelector('adyen-create-webhook b-alert')!;
    expect(alert.textContent).toContain('Created, but no HMAC key.');
    expect(alert.textContent).not.toContain('already has webhook');
    expect(api.list).toHaveBeenCalledTimes(2);
  });

  it('does not reload the list after the 409 for an existing store webhook', async () => {
    const api = setup();
    api.create.mockReturnValue(
      throwError(() => new HttpErrorResponse({ status: 409, error: { code: 'CONCURRENT_MODIFICATION', message: 'Exists.', details: { webhookId: 'WBHK1' }, correlationId: 'c6' } })),
    );
    const { root, settle } = await render();
    root.querySelector<HTMLButtonElement>('[data-create]')!.click();
    await settle();
    await fillBaseUrl(root, settle, 'https://shop.example.com');
    root.querySelector<HTMLButtonElement>('[data-submit]')!.click();
    await settle();
    expect(root.querySelector('adyen-create-webhook b-alert')!.textContent).toContain('The store already has webhook');
    expect(api.list).toHaveBeenCalledTimes(1);
  });

  it('disables the standard create and says why when no event code is selected', async () => {
    const api = setup();
    const { root, settle } = await render();
    root.querySelector<HTMLButtonElement>('[data-create]')!.click();
    await settle();
    await fillBaseUrl(root, settle, 'https://shop.example.com');
    const form = root.querySelector('adyen-create-webhook')!;
    const submit = form.querySelector<HTMLButtonElement>('[data-submit]')!;
    expect(submit.disabled).toBe(false);
    expect(form.querySelector('[data-codes-hint]')).toBeNull();
    for (const box of Array.from(form.querySelectorAll<HTMLInputElement>('[data-event-codes] input:checked'))) {
      box.click();
    }
    await settle();
    expect(submit.disabled).toBe(true);
    expect(form.querySelector('[data-codes-hint]')?.textContent).toContain('Select at least one event code');
    submit.click();
    expect(api.create).not.toHaveBeenCalled();
  });
});

describe('WebhooksPage delete and disable', () => {
  async function openDelete(testMode: boolean, row: number, rows?: WebhookView[]) {
    // The server sets the flag: a test store never asks for the uid.
    const webhooks = (rows ?? LIST.webhooks).map((w) => ({ ...w, deleteRequiresStoreUid: w.deleteRequiresStoreUid && !testMode }));
    const api = setup({ testMode, list: { ...LIST, webhooks } });
    const page = await render();
    page.root.querySelectorAll<HTMLButtonElement>('[data-action="delete"]')[row].click();
    await page.settle();
    const dialog = page.root.querySelectorAll('b-confirm-action')[1];
    return { api, ...page, dialog };
  }

  it('requires the typed store uid for the linked webhook of a live store', async () => {
    const { api, settle, dialog } = await openDelete(false, 0);
    const reason = dialog.querySelector<HTMLTextAreaElement>('textarea')!;
    type(reason, 'Replaced');
    await settle();
    const confirm = button(dialog, 'Delete');
    expect(confirm.disabled).toBe(true);
    const retype = dialog.querySelector<HTMLInputElement>('input[type="text"]')!;
    type(retype, 'electronic');
    await settle();
    expect(confirm.disabled).toBe(true);
    type(retype, 'electronics');
    await settle();
    expect(confirm.disabled).toBe(false);
    confirm.click();
    await settle();
    expect(api.delete).toHaveBeenCalledWith('electronics', 'WBHK1', { reason: 'Replaced', storeName: 'electronics' });
  });

  it('asks only for a reason on a test store, and for any webhook not linked to the store', async () => {
    for (const [testMode, row] of [[true, 0], [false, 1]] as const) {
      TestBed.resetTestingModule();
      const { api, settle, dialog } = await openDelete(testMode, row);
      expect(dialog.querySelector('input[type="text"]')).toBeNull();
      type(dialog.querySelector<HTMLTextAreaElement>('textarea')!, 'Not needed');
      await settle();
      button(dialog, 'Delete').click();
      await settle();
      expect(api.delete).toHaveBeenCalledWith('electronics', row === 0 ? 'WBHK1' : 'WBHK2', { reason: 'Not needed' });
    }
  });

  it('asks for the typed uid when the server says so, even for a webhook that is not linked to the store', async () => {
    const other = webhook({ id: 'WBHK3', username: 'someone-else', linkedToStore: false, deleteRequiresStoreUid: true, hmacCheck: null });
    const { api, settle, dialog } = await openDelete(false, 0, [other]);
    expect(dialog.querySelector('input[type="text"]')).not.toBeNull();
    type(dialog.querySelector<HTMLTextAreaElement>('textarea')!, 'Replaced');
    await settle();
    expect(button(dialog, 'Delete').disabled).toBe(true);
    type(dialog.querySelector<HTMLInputElement>('input[type="text"]')!, 'electronics');
    await settle();
    button(dialog, 'Delete').click();
    await settle();
    expect(api.delete).toHaveBeenCalledWith('electronics', 'WBHK3', { reason: 'Replaced', storeName: 'electronics' });
  });

  it('shows STORE_NAME_MISMATCH even when the dialog did not ask for the uid', async () => {
    const { api, settle, dialog } = await openDelete(true, 0);
    api.delete.mockReturnValue(
      throwError(() => new HttpErrorResponse({ status: 400, error: { code: 'STORE_NAME_MISMATCH', message: 'Type the store uid.', field: 'confirmation.storeName', correlationId: 'c5' } })),
    );
    expect(dialog.querySelector('input[type="text"]')).toBeNull();
    type(dialog.querySelector<HTMLTextAreaElement>('textarea')!, 'Replaced');
    await settle();
    button(dialog, 'Delete').click();
    await settle();
    expect(dialog.textContent).toContain('Type the store uid.');
  });

  it('shows STORE_NAME_MISMATCH from the server in the dialog', async () => {
    const { api, settle, dialog } = await openDelete(false, 0);
    api.delete.mockReturnValue(
      throwError(() => new HttpErrorResponse({ status: 400, error: { code: 'STORE_NAME_MISMATCH', message: 'The name does not match this store.', field: 'confirmation.storeName', correlationId: 'c2' } })),
    );
    type(dialog.querySelector<HTMLTextAreaElement>('textarea')!, 'Replaced');
    type(dialog.querySelector<HTMLInputElement>('input[type="text"]')!, 'electronics');
    await settle();
    button(dialog, 'Delete').click();
    await settle();
    expect(dialog.textContent).toContain('The name does not match this store.');
  });

  it('disables with a reason', async () => {
    const api = setup();
    const { root, settle } = await render();
    root.querySelector<HTMLButtonElement>('[data-action="disable"]')!.click();
    await settle();
    const dialog = root.querySelectorAll('b-confirm-action')[0];
    type(dialog.querySelector<HTMLTextAreaElement>('textarea')!, 'Retired');
    await settle();
    button(dialog, 'Disable').click();
    await settle();
    expect(api.disable).toHaveBeenCalledWith('electronics', 'WBHK1', { reason: 'Retired' });
  });
});
