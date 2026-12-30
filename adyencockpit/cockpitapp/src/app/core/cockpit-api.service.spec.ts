import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { Bootstrap, CockpitApiService } from './cockpit-api.service';

const ANSWER: Bootstrap = { user: 'jane', admin: false, stores: [] };

describe('CockpitApiService bootstrap', () => {
  let service: CockpitApiService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    service = TestBed.inject(CockpitApiService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('sends one request for two subscribers', () => {
    const seen: Bootstrap[] = [];
    service.bootstrap$.subscribe((b) => seen.push(b));
    service.bootstrap$.subscribe((b) => seen.push(b));

    http.expectOne('api/bootstrap').flush(ANSWER);

    expect(seen).toEqual([ANSWER, ANSWER]);
  });

  it('serves a cached answer to a later subscriber without asking again', () => {
    service.bootstrap$.subscribe();
    http.expectOne('api/bootstrap').flush(ANSWER);

    let later: Bootstrap | undefined;
    service.bootstrap$.subscribe((b) => (later = b));

    http.expectNone('api/bootstrap');
    expect(later).toEqual(ANSWER);
  });

  it('sends a new request after reload() even when the earlier answer was cached', () => {
    service.bootstrap$.subscribe();
    http.expectOne('api/bootstrap').flush(ANSWER);

    service.reload();
    let fresh: Bootstrap | undefined;
    service.bootstrap$.subscribe((b) => (fresh = b));

    http.expectOne('api/bootstrap').flush({ ...ANSWER, user: 'john' });
    expect(fresh?.user).toBe('john');
  });

  it('asks again after reload(), also after a failed answer', () => {
    service.bootstrap$.subscribe({ error: () => undefined });
    http.expectOne('api/bootstrap').flush('down', { status: 500, statusText: 'Server Error' });

    service.reload();
    let fresh: Bootstrap | undefined;
    service.bootstrap$.subscribe((b) => (fresh = b));

    http.expectOne('api/bootstrap').flush(ANSWER);
    expect(fresh).toEqual(ANSWER);
  });
});
