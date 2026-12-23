import { Router } from '@angular/router';
import { TestBed } from '@angular/core/testing';

import { AccountBackend, envelope } from './testing/account-backend';
import { openPage, rows, settle, typeInto } from './testing/account-harness';
import { PaymentMethodSettingPage } from './payment-method-setting.page';
import { PaymentMethodSettingsPage } from './payment-method-settings.page';

describe('PaymentMethodSettingsPage', () => {
  let backend: AccountBackend;
  const URL = '/account/us/merchants/StubMerchantA/payment-method-settings';

  beforeEach(() => {
    backend = new AccountBackend();
  });

  it('shows every column filled for every row', async () => {
    const { root } = await openPage(backend, URL, PaymentMethodSettingsPage);

    expect(Array.from(root.querySelectorAll('th')).map((h) => h.textContent?.trim())).toEqual([
      'Type', 'Enabled', 'Allowed', 'Verification status', 'Currencies', 'Countries', 'Store IDs',
    ]);
    expect(rows(root).length).toBe(3);
    for (const row of rows(root)) {
      for (const cell of Array.from(row.querySelectorAll('td'))) {
        expect(cell.textContent?.trim(), row.textContent ?? '').not.toBe('');
      }
    }
    const visa = Array.from(rows(root)[0].querySelectorAll('td')).map((td) => td.textContent?.trim());
    expect(visa).toEqual(['visa', 'Yes', 'Yes', 'valid', 'EUR, USD', 'NL, DE', 'ST0001, ST0002']);
    const paypal = Array.from(rows(root)[2].querySelectorAll('td')).map((td) => td.textContent?.trim());
    expect(paypal[1]).toBe('No');
  });

  it('asks for the store of the address without filters at first', async () => {
    await openPage(backend, URL, PaymentMethodSettingsPage);

    const request = backend.to(/payment-method-settings$/)[0];
    expect(request.params.get('store')).toBe('us');
    expect(request.params.has('storeId')).toBe(false);
    expect(request.params.has('businessLineId')).toBe(false);
  });

  it('passes the Adyen store filter and shows only its settings', async () => {
    const opened = await openPage(backend, URL, PaymentMethodSettingsPage);

    await typeInto(opened, 'Adyen store ID', 'ST0003');

    const request = backend.to(/payment-method-settings$/).at(-1)!;
    expect(request.params.get('storeId')).toBe('ST0003');
    expect(request.params.get('pageNumber')).toBe('1');
    expect(rows(opened.root).map((r) => r.querySelector('td')?.textContent?.trim())).toEqual(['paypal']);
  });

  it('passes the business line filter', async () => {
    const opened = await openPage(backend, URL, PaymentMethodSettingsPage);

    await typeInto(opened, 'Business line ID', 'BL01');

    const request = backend.to(/payment-method-settings$/).at(-1)!;
    expect(request.params.get('businessLineId')).toBe('BL01');
    expect(rows(opened.root).length).toBe(2);
  });

  it('starts again with empty filters when the address names another merchant', async () => {
    const opened = await openPage(backend, URL, PaymentMethodSettingsPage);
    await typeInto(opened, 'Adyen store ID', 'ST0003');

    await opened.harness.navigateByUrl('/account/us/merchants/StubMerchantB/payment-method-settings', PaymentMethodSettingsPage);
    await settle(opened.harness);

    const request = backend.to(/payment-method-settings$/).at(-1)!;
    expect(request.url).toBe('api/account/merchants/StubMerchantB/payment-method-settings');
    expect(request.params.has('storeId')).toBe(false);
    expect(rows(opened.root).length).toBe(3);
    expect((opened.root.querySelector('input') as HTMLInputElement).value).toBe('');
  });

  it('does not repeat the filter in force when the same text is typed again', async () => {
    const opened = await openPage(backend, URL, PaymentMethodSettingsPage);
    await typeInto(opened, 'Adyen store ID', 'ST0001');
    const before = backend.to(/payment-method-settings$/).length;

    await typeInto(opened, 'Adyen store ID', 'ST0001');

    expect(backend.to(/payment-method-settings$/).length).toBe(before);
  });

  it('opens the details of the clicked setting', async () => {
    const { root, harness } = await openPage(backend, URL, PaymentMethodSettingsPage);

    rows(root)[1].click();
    await settle(harness);

    expect(TestBed.inject(Router).url).toBe('/account/us/merchants/StubMerchantA/payment-method-settings/PM02');
  });

  it('shows the message and the correlation id when Adyen refuses', async () => {
    backend.failure = { status: 502, body: envelope('PROVIDER_FORBIDDEN', 'The key may not read the settings.', 'corr-4') };
    const { root } = await openPage(backend, URL, PaymentMethodSettingsPage);

    expect(root.querySelector('adyen-account-error')?.textContent).toContain('The key may not read the settings.');
    expect(root.querySelector('adyen-account-error')?.textContent).toContain('corr-4');
  });

  it('shows an empty state when nothing matches the merchant', async () => {
    backend.settings = [];
    const { root } = await openPage(backend, URL, PaymentMethodSettingsPage);

    expect(root.textContent).toContain('No payment method settings');
  });
});

describe('PaymentMethodSettingPage', () => {
  let backend: AccountBackend;
  const URL = '/account/us/merchants/StubMerchantA/payment-method-settings/PM01';

  beforeEach(() => {
    backend = new AccountBackend();
  });

  it('shows the schema fields, with storeIds as a list', async () => {
    const { root } = await openPage(backend, URL, PaymentMethodSettingPage);

    const labels = Array.from(root.querySelectorAll('dt')).map((dt) => dt.textContent?.trim());
    expect(labels).toEqual([
      'ID', 'Type', 'Enabled', 'Allowed', 'Verification status', 'Currencies', 'Countries', 'Store IDs', 'Business line ID',
    ]);
    expect(root.textContent).toContain('ST0001, ST0002');
    expect(backend.to(/payment-method-settings\/PM01$/)[0].params.get('store')).toBe('us');
  });

  it('shows the raw JSON of the answer in the viewer', async () => {
    const { root } = await openPage(backend, URL, PaymentMethodSettingPage);

    const viewer = root.querySelector('b-json-viewer');
    expect(viewer).not.toBeNull();
    expect(viewer?.textContent).toContain('verificationStatus');
    expect(viewer?.textContent).toContain('transactionDescription');
  });

  it('shows no empty settings card when none of the schema fields came back', async () => {
    backend.settingDetails = { raw: { visa: { transactionDescription: { type: 'dynamic' } } } };
    const { root } = await openPage(backend, URL, PaymentMethodSettingPage);

    expect(root.querySelector('b-structured-list')).toBeNull();
    expect(root.textContent).not.toContain('Settings');
    expect(root.querySelector('b-json-viewer')).not.toBeNull();
  });

  it('shows the message and the correlation id when Adyen does not know the setting', async () => {
    backend.failure = { status: 502, body: envelope('PROVIDER_NOT_FOUND', 'Adyen does not know this payment method setting.', 'corr-8') };
    const { root } = await openPage(backend, URL, PaymentMethodSettingPage);

    expect(root.querySelector('adyen-account-error')?.textContent).toContain('does not know this payment method setting');
    expect(root.querySelector('adyen-account-error')?.textContent).toContain('corr-8');
    expect(root.querySelector('b-json-viewer')).toBeNull();
  });
});
