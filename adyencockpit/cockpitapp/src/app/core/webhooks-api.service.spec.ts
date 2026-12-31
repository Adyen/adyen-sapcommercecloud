import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { WebhooksApiService } from './webhooks-api.service';

describe('WebhooksApiService', () => {
  let api: WebhooksApiService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    api = TestBed.inject(WebhooksApiService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('lists the webhooks of a store', () => {
    api.list('electronics').subscribe();
    const req = http.expectOne('api/stores/electronics/webhooks');
    expect(req.request.method).toBe('GET');
    req.flush({});
  });

  it('creates a standard webhook with the chosen event codes', () => {
    api.create('electronics', { eventCodes: ['AUTHORISATION'] }).subscribe();
    const req = http.expectOne('api/stores/electronics/webhooks');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ eventCodes: ['AUTHORISATION'] });
    req.flush({});
  });

  it('creates an advanced webhook with the acknowledgement', () => {
    const advanced = { type: 'report-notification', url: 'https://shop.example.com/r', communicationFormat: 'json', acknowledgeUnverified: true };
    api.create('electronics', { advanced, eventCodes: [] }).subscribe();
    const req = http.expectOne('api/stores/electronics/webhooks');
    expect(req.request.body).toEqual({ advanced, eventCodes: [] });
    req.flush({});
  });

  it('patches event codes and the active flag', () => {
    api.update('electronics', 'WBHK1', { eventCodes: ['CAPTURE'], active: true }).subscribe();
    const req = http.expectOne('api/stores/electronics/webhooks/WBHK1');
    expect(req.request.method).toBe('PATCH');
    expect(req.request.body).toEqual({ eventCodes: ['CAPTURE'], active: true });
    req.flush({});
  });

  it('sends the confirmation with disable', () => {
    api.disable('electronics', 'WBHK1', { reason: 'Retired' }).subscribe();
    const req = http.expectOne('api/stores/electronics/webhooks/WBHK1/disable');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ confirmation: { reason: 'Retired' } });
    req.flush({});
  });

  it('sends the confirmation, with the store uid, as the body of delete', () => {
    api.delete('electronics', 'WBHK1', { reason: 'Replaced', storeName: 'electronics' }).subscribe();
    const req = http.expectOne('api/stores/electronics/webhooks/WBHK1');
    expect(req.request.method).toBe('DELETE');
    expect(req.request.body).toEqual({ confirmation: { reason: 'Replaced', storeName: 'electronics' } });
    req.flush(null, { status: 204, statusText: 'No Content' });
  });

  it('encodes path segments', () => {
    api.list('a b').subscribe();
    http.expectOne('api/stores/a%20b/webhooks').flush({});
  });
});
