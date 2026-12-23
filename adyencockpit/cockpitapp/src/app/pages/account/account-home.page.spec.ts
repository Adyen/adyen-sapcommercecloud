import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';

import { accountRoutes } from './account.routes';
import { AccountHomePage } from './account-home.page';
import { AccountBackend } from './testing/account-backend';
import { openPage } from './testing/account-harness';

describe('AccountHomePage', () => {
  it('links each configured base store to its merchants and flags one without a key', async () => {
    const { root } = await openPage(new AccountBackend(), '/account', AccountHomePage);

    expect(root.querySelector('a[href="/account/us/merchants"]')).not.toBeNull();
    expect(root.querySelector('a[href="/account/bare/merchants"]')).toBeNull();
    expect(root.textContent).toContain('No Management API key');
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
