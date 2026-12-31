import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { AccountError } from './account-error.component';
import { AccountBackend, envelope } from './testing/account-backend';

describe('AccountError', () => {
  async function render(code: string, admin = false): Promise<HTMLElement> {
    const backend = new AccountBackend();
    backend.admin = admin;
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(withInterceptors([backend.interceptor]))],
    });
    const fixture = TestBed.createComponent(AccountError);
    fixture.componentRef.setInput('error', envelope(code, 'Message.', 'c1'));
    await fixture.whenStable();
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('offers no retry for an error a repeat cannot change', async () => {
    for (const code of [
      'STORE_NOT_CONNECTED',
      'STORE_NOT_ASSIGNED',
      'REQUEST_REJECTED',
      'UNKNOWN_STORE',
      'INVALID_REQUEST',
      'PERMISSION_DENIED',
      'SESSION_ENDED',
    ]) {
      expect((await render(code)).querySelector('button'), code).toBeNull();
    }
    expect((await render('PROVIDER_TIMEOUT')).querySelector('button')?.textContent?.trim()).toBe('Try again');
  });

  it('sends an administrator to connect the store when the store is not connected', async () => {
    const link = (await render('STORE_NOT_CONNECTED', true)).querySelector('a');

    expect(link?.getAttribute('href')).toBe('/setup');
    expect(link?.textContent?.trim()).toBe('Connect Adyen');
  });

  it('offers no such link to anyone else, or for another error', async () => {
    expect((await render('STORE_NOT_CONNECTED')).querySelector('a')).toBeNull();
    expect((await render('REQUEST_REJECTED', true)).querySelector('a')).toBeNull();
    expect((await render('PROVIDER_TIMEOUT', true)).querySelector('a')).toBeNull();
  });
});
