import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';

import { AppComponent } from '../../app.component';
import { accountRoutes } from './account.routes';
import { AccountBackend } from './testing/account-backend';
import { settle } from './testing/account-harness';

describe('the Account entry of the navigation', () => {
  async function selectedAfterVisiting(url: string): Promise<string[]> {
    TestBed.configureTestingModule({
      providers: [provideRouter(accountRoutes), provideHttpClient(withInterceptors([new AccountBackend().interceptor]))],
    });
    const fixture = TestBed.createComponent(AppComponent);
    await TestBed.inject(Router).navigateByUrl(url);
    await fixture.whenStable();
    fixture.detectChanges();
    return Array.from(fixture.nativeElement.querySelectorAll('li.b-navigation-menu-item--selected')).map(
      (li) => (li as HTMLElement).textContent?.trim() ?? '',
    );
  }

  it('is selected on the store picker and on every page below it', async () => {
    for (const url of ['/account', '/account/us/merchants', '/account/us/merchants/StubMerchantA/stores']) {
      TestBed.resetTestingModule();
      expect(await selectedAfterVisiting(url), url).toEqual(['Merchants']);
    }
  });
});

describe('the store picker inside the shell', () => {
  it('recovers the permissions when only the first bootstrap failed', async () => {
    const backend = new AccountBackend();
    backend.admin = true;
    backend.failure = { status: 502, body: {} };
    TestBed.configureTestingModule({
      providers: [provideRouter(accountRoutes), provideHttpClient(withInterceptors([backend.interceptor]))],
    });
    const fixture = TestBed.createComponent(AppComponent);
    await fixture.whenStable();
    backend.failure = null;

    await TestBed.inject(Router).navigateByUrl('/account');
    for (let i = 0; i < 4; i++) {
      fixture.detectChanges();
      await fixture.whenStable();
    }

    const text = (fixture.nativeElement as HTMLElement).querySelector('main')?.textContent;
    expect(text).toContain('Connect Adyen');
    expect(text).not.toContain('Ask an administrator');
    expect(backend.to(/bootstrap$/).length).toBeLessThan(6);
  });
});

describe('the navigation inside a merchant account', () => {
  const base = '/account/us/merchants/StubMerchantA';

  async function currentLinks(url: string): Promise<string[]> {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [provideRouter(accountRoutes), provideHttpClient(withInterceptors([new AccountBackend().interceptor]))],
    });
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl(url);
    await settle(harness);
    return Array.from(harness.routeNativeElement!.querySelectorAll('adyen-merchant-nav a[aria-current="page"]')).map(
      (a) => a.textContent?.trim() ?? '',
    );
  }

  it('marks the page on screen with aria-current', async () => {
    expect(await currentLinks(base)).toEqual(['Details']);
    expect(await currentLinks(`${base}/stores`)).toEqual(['Stores']);
    expect(await currentLinks(`${base}/payment-method-settings`)).toEqual(['Payment methods']);
    expect(await currentLinks(`${base}/payment-method-settings/PM01`)).toEqual(['Payment methods']);
  });
});
