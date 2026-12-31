import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';

import { accountRoutes } from './account.routes';
import { AccountHomePage } from './account-home.page';
import { AccountBackend } from './testing/account-backend';
import { openPage, settle } from './testing/account-harness';
import { MerchantsPage } from './merchants.page';

describe('AccountHomePage', () => {
  it('links each configured base store to its merchants and flags one without a key', async () => {
    const { root } = await openPage(new AccountBackend(), '/account', AccountHomePage);

    expect(root.querySelector('a[href="/account/us/merchants"]')).not.toBeNull();
    expect(root.querySelector('a[href="/account/bare/merchants"]')).toBeNull();
    expect(root.textContent).toContain('No Management API key');
  });

  it('reads the base stores again on every visit', async () => {
    const backend = new AccountBackend();
    const { harness } = await openPage(backend, '/account', AccountHomePage);
    await harness.navigateByUrl('/account/us/merchants', MerchantsPage);
    await settle(harness);
    backend.baseStores = [{ uid: 'bare', configured: true }];
    const before = backend.to(/bootstrap$/).length;

    await harness.navigateByUrl('/account', AccountHomePage);
    await settle(harness);

    expect(backend.to(/bootstrap$/).length).toBe(before + 1);
    expect(harness.routeNativeElement?.querySelector('a[href="/account/bare/merchants"]')).not.toBeNull();
  });

  it('offers to connect a store to an administrator only', async () => {
    const backend = new AccountBackend();
    backend.admin = true;
    const { root } = await openPage(backend, '/account', AccountHomePage);

    expect(root.querySelector('a[href="/setup"]')?.textContent?.trim()).toBe('Connect Adyen');
    expect(root.textContent).not.toContain('Ask an administrator');
  });

  it('tells anyone else to ask an administrator', async () => {
    const { root } = await openPage(new AccountBackend(), '/account', AccountHomePage);

    expect(root.querySelector('a[href="/setup"]')).toBeNull();
    expect(root.textContent).toContain('Ask an administrator to connect this store.');
  });

  it('tells a user without an assigned store so, instead of asking for a new base store', async () => {
    const backend = new AccountBackend();
    backend.storeLimited = true;
    backend.baseStores = [];
    const { root } = await openPage(backend, '/account', AccountHomePage);

    expect(root.textContent).toContain('No store is assigned to you');
    expect(root.textContent).not.toContain('Create a base store');
  });

  it('carries the title of the menu entry', async () => {
    const { root } = await openPage(new AccountBackend(), '/account', AccountHomePage);

    expect(root.querySelector('b-page-header')?.textContent).toContain('Merchants');
    expect(accountRoutes[0].title).toBe('Merchants');
    expect(accountRoutes[0].data?.['breadcrumb']).toBe('Merchants');
  });

  it('says so when the base stores cannot be loaded', async () => {
    const backend = new AccountBackend();
    backend.failure = { status: 502, body: { code: 'INTERNAL_ERROR', message: 'The request could not be completed.', correlationId: 'c1' } };
    TestBed.configureTestingModule({
      providers: [provideRouter(accountRoutes), provideHttpClient(withInterceptors([backend.interceptor]))],
    });
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/account', AccountHomePage);
    await harness.fixture.whenStable();
    harness.detectChanges();

    const text = harness.routeNativeElement?.textContent ?? '';
    expect(text).toContain('The request could not be completed.');
    expect(text).toContain('c1');
    expect(harness.routeNativeElement?.querySelector('button')).toBeNull();
  });
});

describe('account routes', () => {
  it('give every page a title and a breadcrumb', () => {
    expect(accountRoutes.length).toBe(6);
    for (const route of accountRoutes) {
      expect(route.title, route.path).toBeTruthy();
      expect(route.data?.['breadcrumb'], route.path).toBeTruthy();
    }
    expect(accountRoutes.map((r) => r.path)).toContain('account/:store/merchants/:merchantId/payment-method-settings/:paymentMethodId');
  });
});
