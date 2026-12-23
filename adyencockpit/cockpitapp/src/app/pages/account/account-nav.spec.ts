import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';

import { AppComponent } from '../../app.component';
import { accountRoutes } from './account.routes';
import { AccountBackend } from './testing/account-backend';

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
