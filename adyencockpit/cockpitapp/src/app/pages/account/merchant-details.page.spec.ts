import { AccountBackend, envelope } from './testing/account-backend';
import { Subject } from 'rxjs';

import { button, openPage, settle } from './testing/account-harness';
import { CAPTURE_DELAY_MISMATCH, LIVE_PREFIX_MISMATCH } from '../../core/account.types';
import { MerchantDetailsPage } from './merchant-details.page';

describe('MerchantDetailsPage', () => {
  let backend: AccountBackend;
  const URL = '/account/us/merchants/StubMerchantA';

  beforeEach(() => {
    backend = new AccountBackend();
  });

  function labels(root: HTMLElement): string[] {
    return Array.from(root.querySelectorAll('dt')).map((dt) => dt.textContent?.trim() ?? '');
  }

  it('asks for the merchant of the store in the address', async () => {
    await openPage(backend, URL, MerchantDetailsPage);

    const request = backend.to(/account\/merchants\/StubMerchantA$/)[0];
    expect(request.params.get('store')).toBe('us');
  });

  it('shows the merchant fields and the data centers', async () => {
    const { root } = await openPage(backend, URL, MerchantDetailsPage);

    expect(labels(root)).toEqual([
      'ID', 'Name', 'Company ID', 'Capture delay', 'Default shopper interaction', 'Reference', 'Pricing plan', 'City',
      'Settlement currency', 'Website', 'default: live prefix',
    ]);
    const text = root.textContent ?? '';
    for (const value of ['StubCompany', 'immediate', 'Ecommerce', 'stub-reference-a', 'stubPlan', 'stub1a2b3c4d5e-StubCompany']) {
      expect(text).toContain(value);
    }
  });

  it('colours the status tag by Adyen\'s status', async () => {
    const lower = await openPage(backend, URL, MerchantDetailsPage);
    expect(lower.root.querySelector('b-page-header b-tag')?.className).toContain('b-tag--green');
    expect(lower.root.querySelector('b-page-header b-tag')?.textContent?.trim()).toBe('active');
  });

  it('colours an upper-case status like a lower-case one', async () => {
    backend.detailsStatus = 'ACTIVE';
    const upper = await openPage(backend, URL, MerchantDetailsPage);
    expect(upper.root.querySelector('b-page-header b-tag')?.className).toContain('b-tag--green');
    expect(upper.root.querySelector('b-page-header b-tag')?.textContent?.trim()).toBe('ACTIVE');
  });

  it('colours a closed merchant red', async () => {
    backend.detailsStatus = 'Closed';
    const { root } = await openPage(backend, URL, MerchantDetailsPage);
    expect(root.querySelector('b-page-header b-tag')?.className).toContain('b-tag--red');
  });

  it('shows nothing for a field the response leaves out, and no empty section', async () => {
    backend.omitFromDetails = ['captureDelay', 'pricingPlan', 'companyId', 'dataCenters', 'shopWebAddress'];
    const { root } = await openPage(backend, URL, MerchantDetailsPage);

    expect(labels(root)).not.toContain('Capture delay');
    expect(labels(root)).not.toContain('Pricing plan');
    expect(labels(root)).not.toContain('Company ID');
    expect(labels(root)).not.toContain('Website');
    expect(root.textContent).not.toContain('Data centers');
    expect(root.textContent).not.toContain('—');
    expect(labels(root)).toContain('Reference');
  });

  it('shows only the ID, and no status tag, for a merchant of which Adyen sent nothing else', async () => {
    backend.omitFromDetails = ['name', 'status', 'companyId', 'captureDelay', 'defaultShopperInteraction', 'dataCenters',
      'reference', 'pricingPlan', 'merchantCity', 'primarySettlementCurrency', 'shopWebAddress'];
    const { root } = await openPage(backend, URL, MerchantDetailsPage);

    expect(labels(root)).toEqual(['ID']);
    expect(root.querySelector('b-page-header b-tag')).toBeNull();
  });

  it('still shows the name of a data center that has no live prefix', async () => {
    backend.detailsDataCenters = [{ name: 'emea' }, { name: 'default', livePrefix: 'stub1a2b3c4d5e-StubCompany' }];
    const { root } = await openPage(backend, URL, MerchantDetailsPage);

    expect(labels(root)).toContain('Data center');
    expect(root.textContent).toContain('emea');
    expect(labels(root)).toContain('default: live prefix');
  });

  it('numbers data center labels that would repeat', async () => {
    backend.detailsDataCenters = [
      { name: 'default', livePrefix: 'stub-prefix-a' },
      { name: 'default', livePrefix: 'stub-prefix-b' },
      { name: 'emea' },
      { name: 'apac' },
      { livePrefix: 'stub-prefix-c' },
    ];
    const { root } = await openPage(backend, URL, MerchantDetailsPage);

    expect(labels(root).slice(-5)).toEqual([
      'default: live prefix 1', 'default: live prefix 2', 'Data center 1', 'Data center 2', 'Live prefix',
    ]);
    for (const value of ['stub-prefix-a', 'stub-prefix-b', 'emea', 'apac', 'stub-prefix-c']) {
      expect(root.textContent).toContain(value);
    }
  });

  it('drops the previous merchant at once when the address names another one, and shows the new one after', async () => {
    const opened = await openPage(backend, URL, MerchantDetailsPage);
    expect(opened.root.textContent).toContain('Stub merchant A');
    backend.gate = new Subject<void>();

    await opened.harness.navigateByUrl('/account/us/merchants/StubMerchantB', MerchantDetailsPage);
    for (let i = 0; i < 4; i++) {
      opened.harness.detectChanges();
      await new Promise((resolve) => setTimeout(resolve, 0));
    }

    expect(opened.root.querySelector('dl')).toBeNull();
    expect(opened.root.textContent).not.toContain('Stub merchant A');
    expect(opened.root.querySelector('b-skeleton')).not.toBeNull();

    backend.gate.next();
    await settle(opened.harness);
    expect(labels(opened.root)).toContain('ID');
    expect(opened.root.textContent).toContain('StubMerchantB');
  });

  it('shows each hint as a warning', async () => {
    backend.hints = [
      { code: CAPTURE_DELAY_MISMATCH, message: 'This store captures payments itself, but the capture delay is 3.' },
      { code: LIVE_PREFIX_MISMATCH, message: 'This store\'s live endpoint prefix does not match.' },
    ];
    const { root } = await openPage(backend, URL, MerchantDetailsPage);

    const alerts = Array.from(root.querySelectorAll('b-alert.b-alert--warning'));
    expect(alerts.length).toBe(2);
    expect(alerts[0].textContent).toContain('Capture delay does not match this store');
    expect(alerts[0].textContent).toContain('capture delay is 3');
    expect(alerts[1].textContent).toContain('Live endpoint prefix does not match this store');
  });

  it('shows no alert when there are no hints', async () => {
    const { root } = await openPage(backend, URL, MerchantDetailsPage);

    expect(root.querySelector('b-alert')).toBeNull();
  });

  it('links to the stores and the payment methods of the merchant', async () => {
    const { root } = await openPage(backend, URL, MerchantDetailsPage);

    const hrefs = Array.from(root.querySelectorAll('adyen-merchant-nav a')).map((a) => a.getAttribute('href'));
    expect(hrefs).toContain('/account/us/merchants/StubMerchantA/stores');
    expect(hrefs).toContain('/account/us/merchants/StubMerchantA/payment-method-settings');
    expect(hrefs).toContain('/account/us/merchants');
  });

  it('shows the message and the correlation id when Adyen refuses', async () => {
    backend.failure = { status: 502, body: envelope('PROVIDER_NOT_FOUND', 'Adyen does not know this merchant account.', 'corr-9') };
    const { root, harness } = await openPage(backend, URL, MerchantDetailsPage);

    expect(root.querySelector('adyen-account-error')?.textContent).toContain('Adyen does not know this merchant account.');
    expect(root.querySelector('adyen-account-error')?.textContent).toContain('corr-9');
    expect(root.querySelector('dl')).toBeNull();
    expect(button(root, 'Try again')).toBeTruthy();
    harness.detectChanges();
  });
});
