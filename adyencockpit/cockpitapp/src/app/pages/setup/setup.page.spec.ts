import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { BehaviorSubject, Observable, of, throwError } from 'rxjs';

import { Bootstrap, CockpitApiService } from '../../core/cockpit-api.service';
import {
  CREDENTIALS_REQUIRED_MESSAGE,
  FAILED_MESSAGE,
  LOADING_MESSAGE,
  ORIGIN_ALLOWLIST_MESSAGE,
  PERMISSION,
  STORE_NOT_ASSIGNED_TITLE,
} from '../../core/permissions';
import { SetupApiService } from '../../core/setup-api.service';
import { SetupStores } from '../../core/setup.types';
import { OverviewPage } from '../overview.page';
import { SetupPage } from './setup.page';

const STORES: SetupStores = {
  notificationPath: '/adyen/v6/notification/{site}/json',
  stores: [
    {
      uid: 'electronics',
      name: 'Electronics',
      testMode: true,
      merchantAccount: 'TestMerchant',
      hasManagementKey: true,
      hasCheckoutKey: false,
      hasClientKey: false,
      hasWebhookCredentials: false,
      hasHmacKey: false,
      sites: [{ uid: 'electronics', name: 'Electronics' }],
    },
  ],
};

function bootstrap(overrides: Partial<Bootstrap>): Bootstrap {
  return { user: 'jane', admin: false, stores: [], permissions: [], security: { originAllowlistConfigured: true }, ...overrides };
}

function configure(state: Bootstrap, stores: SetupStores = STORES): BehaviorSubject<Bootstrap> {
  const state$ = new BehaviorSubject(state);
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      { provide: CockpitApiService, useValue: { bootstrap$: state$ } },
      {
        provide: SetupApiService,
        useValue: {
          stores: () => of(stores),
          merchantAccounts: () => of({ accounts: [{ id: 'TestMerchant', name: 'TestMerchant', status: null }], failure: null }),
        },
      },
    ],
  });
  return state$;
}

const STEPS = ['key', 'account', 'storefront'] as const;

/** Renders the page and hands each step's buttons over after opening it; only one step is open at a time. */
async function renderSetup(): Promise<{ root: HTMLElement; settle: () => Promise<void>; buttonsOf: (step: (typeof STEPS)[number]) => Promise<HTMLButtonElement[]> }> {
  const fixture = TestBed.createComponent(SetupPage);
  fixture.detectChanges();
  await fixture.whenStable();
  fixture.detectChanges();
  const root = fixture.nativeElement as HTMLElement;
  const buttonsOf = async (step: (typeof STEPS)[number]) => {
    const header = root.querySelector<HTMLElement>(`[data-step="${step}"] .b-card__header--expandable`)!;
    if (!header.closest('[data-step]')!.querySelector('.b-card__body, [class*="b-card__content"]')) {
      header.click();
    }
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    return Array.from(root.querySelectorAll<HTMLButtonElement>(`[data-step="${step}"] adyen-${step === 'key' ? 'management-key' : step === 'account' ? 'merchant-account' : 'storefront'}-step button`));
  };
  const settle = async () => {
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  };
  return { root, settle, buttonsOf };
}

async function allWriteButtons(page: Awaited<ReturnType<typeof renderSetup>>): Promise<HTMLButtonElement[]> {
  const found: HTMLButtonElement[] = [];
  for (const step of STEPS) {
    found.push(...(await page.buttonsOf(step)));
  }
  return found;
}

describe('SetupPage permissions', () => {
  it('disables every write button of a viewer with its own reason, and enables it once credentials are granted', async () => {
    const viewer = bootstrap({ permissions: [PERMISSION.read] });
    const state$ = configure(viewer);
    const page = await renderSetup();
    for (const step of STEPS) {
      state$.next(viewer);
      const [button] = await page.buttonsOf(step);
      if (step === 'storefront') {
        // A valid origin, so that only the missing permission keeps the button disabled.
        const origin = page.root.querySelector<HTMLInputElement>('adyen-storefront-step b-input-field input')!;
        origin.value = 'https://shop.example.com';
        origin.dispatchEvent(new Event('input'));
        await page.settle();
      }
      const container = page.root.querySelector(`[data-step="${step}"]`)!;
      expect(button.disabled, `${step} disabled for a viewer`).toBe(true);
      expect(container.querySelectorAll('[data-blocked-reason]').length).toBe(1);
      expect(container.querySelector('[data-blocked-reason]')?.textContent).toContain(CREDENTIALS_REQUIRED_MESSAGE);

      state$.next(bootstrap({ permissions: [PERMISSION.read, PERMISSION.credentials] }));
      await page.settle();
      expect(button.disabled, `${step} enabled with credentials`).toBe(false);
      expect(container.querySelector('[data-blocked-reason]')).toBeNull();
    }
  });

  it('enables the write buttons for a user holding the credentials permission', async () => {
    configure(bootstrap({ permissions: [PERMISSION.read, PERMISSION.credentials] }));
    const page = await renderSetup();
    const root = page.root;
    const buttons = await allWriteButtons(page);
    expect(buttons.length).toBe(3);
    // The storefront button also waits for an origin to be typed, so it is not judged here.
    expect(buttons.slice(0, 2).every((button) => !button.disabled)).toBe(true);
    expect(root.querySelector('[data-blocked-reason]')).toBeNull();
    expect(root.textContent).not.toContain(CREDENTIALS_REQUIRED_MESSAGE);
  });

  it('treats an administrator as holding every permission', async () => {
    configure(bootstrap({ admin: true, permissions: undefined }));
    const page = await renderSetup();
    const buttons = await allWriteButtons(page);
    expect(buttons.slice(0, 2).every((button) => !button.disabled)).toBe(true);
  });

  it('shows the allowlist warning and disables writes even for an administrator', async () => {
    configure(bootstrap({ admin: true, permissions: [PERMISSION.credentials], security: { originAllowlistConfigured: false } }));
    const page = await renderSetup();
    const root = page.root;
    const warning = root.querySelector('adyen-allowlist-warning b-alert');
    expect(warning?.textContent).toContain('adyencockpit.security.allowedOrigins');
    expect(warning?.querySelector('.b-alert__close-button')).toBeNull();
    expect((await allWriteButtons(page)).every((button) => button.disabled)).toBe(true);
    expect(root.textContent).toContain(ORIGIN_ALLOWLIST_MESSAGE);
  });

  it('shows no allowlist warning when the allowlist is configured', async () => {
    configure(bootstrap({ permissions: [PERMISSION.credentials] }));
    const { root } = await renderSetup();
    expect(root.querySelector('adyen-allowlist-warning b-alert')).toBeNull();
  });
});

describe('OverviewPage allowlist warning', () => {
  async function renderOverview(state: Bootstrap): Promise<HTMLElement> {
    configure(state);
    const fixture = TestBed.createComponent(OverviewPage);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('warns persistently when the allowlist is missing', async () => {
    const root = await renderOverview(bootstrap({ security: { originAllowlistConfigured: false } }));
    expect(root.querySelector('adyen-allowlist-warning b-alert')?.textContent).toContain('adyencockpit.security.allowedOrigins');
  });

  it('does not warn when it is configured', async () => {
    const root = await renderOverview(bootstrap({}));
    expect(root.querySelector('adyen-allowlist-warning b-alert')).toBeNull();
  });
});

describe('SetupPage without stores', () => {
  const NONE: SetupStores = { notificationPath: STORES.notificationPath, stores: [] };

  it('tells a store-limited user that no store is assigned to them, not that none exist', async () => {
    configure(bootstrap({ storeLimited: true, permissions: [PERMISSION.read] }), NONE);
    const { root } = await renderSetup();
    expect(root.textContent).toContain(STORE_NOT_ASSIGNED_TITLE);
    expect(root.textContent).toContain('An administrator can assign');
    expect(root.textContent).not.toContain('Create a base store');
  });

  it('still asks an administrator to create a base store when none exists', async () => {
    configure(bootstrap({ admin: true }), NONE);
    const { root } = await renderSetup();
    expect(root.textContent).toContain('Create a base store in Backoffice');
    expect(root.textContent).not.toContain(STORE_NOT_ASSIGNED_TITLE);
  });
});

describe('SetupPage while the permissions are unknown', () => {
  /** A bootstrap that fails once and succeeds after reload(), as the server does when it comes back. */
  function configureFlaky(): { reload: ReturnType<typeof vi.fn>; api: { bootstrap$: Observable<Bootstrap> } } {
    const api = { bootstrap$: throwError(() => new Error('down')) as Observable<Bootstrap> };
    const reload = vi.fn(() => {
      api.bootstrap$ = of(bootstrap({ permissions: [PERMISSION.read, PERMISSION.credentials] }));
    });
    TestBed.configureTestingModule({
      providers: [
        { provide: CockpitApiService, useValue: { get bootstrap$() { return api.bootstrap$; }, reload } },
        { provide: SetupApiService, useValue: { stores: () => of(STORES), merchantAccounts: () => of({ accounts: [], failure: null }) } },
      ],
    });
    return { reload, api };
  }

  it('does not tell an administrator to get a role after a failed bootstrap, and Try again reloads it', async () => {
    const { reload } = configureFlaky();
    const { root, settle } = await renderSetup();
    expect(root.textContent).not.toContain(CREDENTIALS_REQUIRED_MESSAGE);
    expect(root.textContent).not.toContain('You need the cockpit');
    expect(root.textContent).toContain(FAILED_MESSAGE);

    const retry = Array.from(root.querySelectorAll<HTMLButtonElement>('button')).find((b) => b.textContent?.trim() === 'Try again')!;
    retry.click();
    await settle();

    expect(reload).toHaveBeenCalledTimes(1);
    expect(root.textContent).not.toContain(FAILED_MESSAGE);
    expect(root.textContent).not.toContain(CREDENTIALS_REQUIRED_MESSAGE);
  });

  it('requests neither the stores nor a second bootstrap while the first bootstrap is still loading', async () => {
    const reload = vi.fn();
    const stores = vi.fn(() => throwError(() => new Error('down')));
    TestBed.configureTestingModule({
      providers: [
        { provide: CockpitApiService, useValue: { bootstrap$: new Observable<Bootstrap>(() => undefined), reload } },
        { provide: SetupApiService, useValue: { stores } },
      ],
    });
    const { root } = await renderSetup();
    expect(stores).not.toHaveBeenCalled();
    expect(Array.from(root.querySelectorAll('button')).some((b) => b.textContent?.trim() === 'Try again')).toBe(false);
    expect(reload).not.toHaveBeenCalled();
  });

  it('shows a neutral notice while the bootstrap is still loading', async () => {
    TestBed.configureTestingModule({
      providers: [
        { provide: CockpitApiService, useValue: { bootstrap$: new Observable<Bootstrap>(() => undefined) } },
        { provide: SetupApiService, useValue: { stores: () => of(STORES), merchantAccounts: () => of({ accounts: [], failure: null }) } },
      ],
    });
    const { root } = await renderSetup();
    expect(root.textContent).toContain(LOADING_MESSAGE);
    expect(root.textContent).not.toContain(CREDENTIALS_REQUIRED_MESSAGE);
  });
});

describe('OverviewPage store limit and permissions', () => {
  async function render(state: Bootstrap): Promise<HTMLElement> {
    configure(state);
    const fixture = TestBed.createComponent(OverviewPage);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  const UNCONFIGURED = [{ uid: 'electronics', configured: false }];
  const connectButton = (root: HTMLElement) =>
    Array.from(root.querySelectorAll('a')).find((a) => a.textContent?.trim() === 'Connect Adyen');

  it('says that no store is assigned to a store-limited user', async () => {
    const root = await render(bootstrap({ storeLimited: true, permissions: [PERMISSION.read] }));
    expect(root.textContent).toContain(STORE_NOT_ASSIGNED_TITLE);
    expect(root.textContent).not.toContain('Create a base store');
  });

  it('keeps the create-a-store hint for a user who is not store-limited', async () => {
    const root = await render(bootstrap({ admin: true }));
    expect(root.textContent).toContain('Create a base store in Backoffice');
  });

  it('hides Connect Adyen from a user without the credentials permission', async () => {
    const root = await render(bootstrap({ permissions: [PERMISSION.read, PERMISSION.settingsCheckout], stores: UNCONFIGURED }));
    expect(root.textContent).toContain('have no Management API key yet');
    expect(connectButton(root)).toBeUndefined();
  });

  it('shows Connect Adyen to a user with the credentials permission', async () => {
    const root = await render(bootstrap({ permissions: [PERMISSION.read, PERMISSION.credentials], stores: UNCONFIGURED }));
    expect(connectButton(root)).toBeDefined();
  });

  it('hides the base-store card from a user without the read permission', async () => {
    const root = await render(bootstrap({ permissions: [PERMISSION.webhookTest] }));
    expect(root.textContent).not.toContain('No base stores');
    expect(root.textContent).not.toContain('Base stores');
  });
});
