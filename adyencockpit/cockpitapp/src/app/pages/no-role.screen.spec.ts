import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Router } from '@angular/router';
import { Subject, of } from 'rxjs';

import { routes } from '../app.routes';

import { AppComponent } from '../app.component';
import { Bootstrap, CockpitApiService } from '../core/cockpit-api.service';
import { SetupApiService } from '../core/setup-api.service';
import { NO_ROLE_ASK, NO_ROLE_TITLE, CONNECTED_MESSAGE, NOT_CONNECTED_MESSAGE } from './no-role.screen';

function mount(state: Partial<Bootstrap>) {
  const setup = { stores: vi.fn(), merchantAccounts: vi.fn() };
  const api = { bootstrap$: of({ user: 'jane', admin: false, stores: [], permissions: [], ...state } as Bootstrap), reload: vi.fn() };
  TestBed.configureTestingModule({
    providers: [provideRouter([]), { provide: CockpitApiService, useValue: api }, { provide: SetupApiService, useValue: setup }],
  });
  const fixture = TestBed.createComponent(AppComponent);
  fixture.detectChanges();
  return { fixture, setup, text: (fixture.nativeElement as HTMLElement).textContent ?? '' };
}

describe('no cockpit role screen', () => {
  it('says Adyen is connected and how to get a role', () => {
    const { text, setup } = mount({ connected: true });
    expect(text).toContain(NO_ROLE_TITLE);
    expect(text).toContain(CONNECTED_MESSAGE);
    expect(text).not.toContain(NOT_CONNECTED_MESSAGE);
    expect(text).toContain(NO_ROLE_ASK);
    expect(setup.stores).not.toHaveBeenCalled();
    expect(setup.merchantAccounts).not.toHaveBeenCalled();
  });

  it('says Adyen is not connected yet', () => {
    const { text } = mount({ connected: false });
    expect(text).toContain(NOT_CONNECTED_MESSAGE);
    expect(text).not.toContain('Adyen is connected.');
  });

  it('says nothing about the connection when the server does not report it', () => {
    const { text } = mount({});
    expect(text).toContain(NO_ROLE_TITLE);
    expect(text).not.toContain(CONNECTED_MESSAGE);
    expect(text).not.toContain(NOT_CONNECTED_MESSAGE);
  });

  it('shows the heading once', () => {
    const { text } = mount({ connected: true });
    expect(text.split(NO_ROLE_TITLE).length - 1).toBe(1);
  });

  it('shows no pages and no navigation, and renders no router outlet', () => {
    const { fixture } = mount({ connected: true });
    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector('router-outlet')).toBeNull();
    expect(root.querySelector('nav.b-navigation-menu')).toBeNull();
    expect(root.textContent).not.toContain('Base stores');
  });

  it('keeps the normal frame for a user who holds a permission', () => {
    const { fixture, text } = mount({ permissions: ['adyencockpit.read'], connected: true });
    expect((fixture.nativeElement as HTMLElement).querySelector('router-outlet')).not.toBeNull();
    expect(text).not.toContain(NO_ROLE_TITLE);
  });

  it('keeps the normal frame for an administrator with an empty list', () => {
    const { fixture } = mount({ admin: true, permissions: [] });
    expect((fixture.nativeElement as HTMLElement).querySelector('router-outlet')).not.toBeNull();
  });

  it('does not show the screen while the bootstrap is loading', () => {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), { provide: CockpitApiService, useValue: { bootstrap$: new Subject<Bootstrap>(), reload: vi.fn() } }],
    });
    const fixture = TestBed.createComponent(AppComponent);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).not.toContain(NO_ROLE_TITLE);
  });

  describe('with the real routes and a bootstrap that is still pending', () => {
    function start(setup: { stores: ReturnType<typeof vi.fn>; merchantAccounts: ReturnType<typeof vi.fn> }) {
      const bootstrap$ = new Subject<Bootstrap>();
      TestBed.configureTestingModule({
        providers: [
          provideRouter(routes),
          { provide: CockpitApiService, useValue: { bootstrap$, reload: vi.fn() } },
          { provide: SetupApiService, useValue: setup },
        ],
      });
      return bootstrap$;
    }

    it('never asks for the stores of a user who turns out to have no role', async () => {
      const setup = { stores: vi.fn(() => of({ notificationPath: '', stores: [] })), merchantAccounts: vi.fn() };
      const bootstrap$ = start(setup);
      const fixture = TestBed.createComponent(AppComponent);
      await TestBed.inject(Router).navigateByUrl('/setup');
      fixture.detectChanges();
      expect(setup.stores).not.toHaveBeenCalled();
      bootstrap$.next({ user: 'jane', admin: false, stores: [], permissions: [], connected: true });
      await fixture.whenStable();
      fixture.detectChanges();
      expect(fixture.nativeElement.textContent).toContain(NO_ROLE_TITLE);
      expect(setup.stores).not.toHaveBeenCalled();
    });

    it('loads the stores for a user with the read permission once the bootstrap resolves', async () => {
      const setup = { stores: vi.fn(() => of({ notificationPath: '', stores: [] })), merchantAccounts: vi.fn() };
      const bootstrap$ = start(setup);
      const fixture = TestBed.createComponent(AppComponent);
      await TestBed.inject(Router).navigateByUrl('/setup');
      fixture.detectChanges();
      expect(setup.stores).not.toHaveBeenCalled();
      bootstrap$.next({ user: 'jane', admin: false, stores: [], permissions: ['adyencockpit.read'] });
      await fixture.whenStable();
      fixture.detectChanges();
      expect(setup.stores).toHaveBeenCalledTimes(1);
    });
  });
});
