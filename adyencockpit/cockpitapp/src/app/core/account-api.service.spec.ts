import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { AccountApiService } from './account-api.service';
import { toApiError } from './api-error-handling';

describe('AccountApiService', () => {
  let api: AccountApiService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    api = TestBed.inject(AccountApiService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('lists merchants for the named store with paging, search and status', () => {
    api.merchants('us', { pageNumber: 2, pageSize: 50 }, { q: 'needle', status: 'Active' }).subscribe();

    const request = http.expectOne((r) => r.url === 'api/account/merchants');
    expect(request.request.method).toBe('GET');
    expect(request.request.params.get('store')).toBe('us');
    expect(request.request.params.get('pageNumber')).toBe('2');
    expect(request.request.params.get('pageSize')).toBe('50');
    expect(request.request.params.get('q')).toBe('needle');
    expect(request.request.params.get('status')).toBe('Active');
    request.flush({ page: { items: [], pageNumber: 2, pageSize: 50 }, truncated: false, scanLimit: 1000 });
  });

  it('sends no search or status parameter when they are blank', () => {
    api.merchants('us', {}, { q: '  ', status: '' }).subscribe();

    const request = http.expectOne((r) => r.url === 'api/account/merchants');
    expect(request.request.params.keys().sort()).toEqual(['store']);
    request.flush({});
  });

  it('reads one merchant', () => {
    api.merchant('us', 'StubMerchantA').subscribe();

    const request = http.expectOne((r) => r.url === 'api/account/merchants/StubMerchantA');
    expect(request.request.params.get('store')).toBe('us');
    request.flush({});
  });

  it('lists the stores of a merchant with paging', () => {
    api.stores('us', 'StubMerchantA', { pageNumber: 2, pageSize: 10 }).subscribe();

    const request = http.expectOne((r) => r.url === 'api/account/merchants/StubMerchantA/stores');
    expect(request.request.params.get('store')).toBe('us');
    expect(request.request.params.get('pageNumber')).toBe('2');
    expect(request.request.params.get('pageSize')).toBe('10');
    request.flush({});
  });

  it('lists payment method settings with the store and business line filters', () => {
    api.paymentMethodSettings('us', 'StubMerchantA', { pageNumber: 1 }, { storeId: 'ST0001', businessLineId: 'BL01' }).subscribe();

    const request = http.expectOne((r) => r.url === 'api/account/merchants/StubMerchantA/payment-method-settings');
    expect(request.request.params.get('store')).toBe('us');
    expect(request.request.params.get('storeId')).toBe('ST0001');
    expect(request.request.params.get('businessLineId')).toBe('BL01');
    request.flush({});
  });

  it('leaves unset filters out of the settings request', () => {
    api.paymentMethodSettings('us', 'StubMerchantA').subscribe();

    const request = http.expectOne((r) => r.url === 'api/account/merchants/StubMerchantA/payment-method-settings');
    expect(request.request.params.keys().sort()).toEqual(['store']);
    request.flush({});
  });

  it('reads one payment method setting', () => {
    api.paymentMethodSetting('us', 'StubMerchantA', 'PM1').subscribe();

    const request = http.expectOne((r) => r.url === 'api/account/merchants/StubMerchantA/payment-method-settings/PM1');
    expect(request.request.params.get('store')).toBe('us');
    request.flush({});
  });

  it('encodes ids so they cannot change the path', () => {
    api.merchant('us', 'A/B?x=1#y').subscribe();
    api.paymentMethodSetting('us', '../me', 'PM 1').subscribe();

    http.expectOne((r) => r.url === 'api/account/merchants/A%2FB%3Fx%3D1%23y').flush({});
    http.expectOne((r) => r.url === 'api/account/merchants/..%2Fme/payment-method-settings/PM%201').flush({});
  });

  it('puts a store uid with special characters in the query, not the path', () => {
    api.merchants('a b&c').subscribe();

    const request = http.expectOne((r) => r.url === 'api/account/merchants');
    expect(request.request.params.get('store')).toBe('a b&c');
    expect(request.request.urlWithParams).toContain('store=a%20b%26c');
    request.flush({});
  });

  it('fails with the error envelope, so the message and the correlation id reach the page', () => {
    let failure: unknown;
    api.merchant('us', 'M1').subscribe({ error: (e: unknown) => (failure = e) });

    http.expectOne('api/account/merchants/M1?store=us').flush(
      { code: 'PROVIDER_FORBIDDEN', message: 'This store\'s key may not read this.', correlationId: 'corr-1' },
      { status: 502, statusText: 'Bad Gateway' },
    );

    expect(failure).toBeInstanceOf(HttpErrorResponse);
    expect(toApiError(failure)).toEqual({
      code: 'PROVIDER_FORBIDDEN',
      message: 'This store\'s key may not read this.',
      correlationId: 'corr-1',
    });
  });
});
