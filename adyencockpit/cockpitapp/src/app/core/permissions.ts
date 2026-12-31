import { Injectable, computed, inject, signal } from '@angular/core';
import { Subscription } from 'rxjs';

import { Bootstrap, CockpitApiService } from './cockpit-api.service';

/** The cockpit permissions the server may list in /bootstrap; the one place their names are written in the SPA. */
export const PERMISSION = {
  read: 'adyencockpit.read',
  webhookTest: 'adyencockpit.webhook.test',
  settingsCheckout: 'adyencockpit.settings.checkout',
  settingsTokenization: 'adyencockpit.settings.tokenization',
  environment: 'adyencockpit.environment',
  credentials: 'adyencockpit.credentials',
  notifications: 'adyencockpit.notifications',
  billing: 'adyencockpit.billing',
  subscriptionsProducts: 'adyencockpit.subscriptions.products',
  operations: 'adyencockpit.operations',
  payments: 'adyencockpit.payments',
  audit: 'adyencockpit.audit',
  system: 'adyencockpit.system',
} as const;

const ADMIN = 'You need the cockpit administrator role';
const CONFIGURATOR = 'You need the cockpit configurator or administrator role';
const OPERATOR = 'You need the cockpit operator or administrator role';

/** Per permission, the role that holds it in the permission matrix; shown where the action is unavailable. */
export const PERMISSION_REASONS: Readonly<Record<string, string>> = {
  [PERMISSION.read]: 'You need a cockpit role to view this.',
  [PERMISSION.webhookTest]: 'You need the cockpit operator, configurator or administrator role to test webhooks.',
  [PERMISSION.settingsCheckout]: `${CONFIGURATOR} to change checkout settings.`,
  [PERMISSION.settingsTokenization]: `${CONFIGURATOR} to change tokenization settings.`,
  [PERMISSION.environment]: `${ADMIN} to change the environment.`,
  [PERMISSION.credentials]: `${ADMIN} to change credentials.`,
  [PERMISSION.notifications]: `${ADMIN} to change notification settings.`,
  [PERMISSION.billing]: `${ADMIN} to change billing settings.`,
  [PERMISSION.subscriptionsProducts]: `${CONFIGURATOR} to change subscription products.`,
  [PERMISSION.operations]: `${OPERATOR} to run operations.`,
  [PERMISSION.payments]: `${OPERATOR} to act on payments.`,
  [PERMISSION.audit]: 'You need a cockpit role to view the audit log.',
  [PERMISSION.system]: `${ADMIN} to change system settings.`,
};
const FALLBACK_REASON = 'Your cockpit role does not allow this action.';

export const CREDENTIALS_REQUIRED_MESSAGE = PERMISSION_REASONS[PERMISSION.credentials];
export const ORIGIN_ALLOWLIST_MESSAGE =
  'Changes are blocked until the property adyencockpit.security.allowedOrigins is set on the server.';

/** For a configurator, whose stores are those an administrator assigned: an empty list is not "no stores exist". */
export const STORE_NOT_ASSIGNED_TITLE = 'No store is assigned to you';
export const STORE_NOT_ASSIGNED_DETAILS = 'An administrator can assign a base store to you in Backoffice.';

export const LOADING_MESSAGE = 'Checking what you are allowed to do.';
export const FAILED_MESSAGE = 'The cockpit could not check what you are allowed to do. Try again.';

/** Where the answer of /bootstrap stands: not here yet, here, or not coming. */
export type BootstrapStatus = 'loading' | 'ready' | 'failed';

/**
 * What the signed-in user may do, as the server reported it. Until it has answered, and after it failed to,
 * the user may do nothing; the two are told apart by {@link status} so that a failed load is not presented as
 * a missing role.
 */
@Injectable({ providedIn: 'root' })
export class Permissions {
  private readonly api = inject(CockpitApiService);
  private readonly bootstrap = signal<Bootstrap | null>(null);
  private readonly failure = signal(false);
  private subscription: Subscription | null = null;

  constructor() {
    this.listen();
  }

  readonly status = computed<BootstrapStatus>(() => (this.bootstrap() ? 'ready' : this.failure() ? 'failed' : 'loading'));

  /** The signed-in user, or null until the bootstrap has answered. */
  readonly user = computed(() => this.bootstrap()?.user ?? null);

  /** Limited to assigned stores: an empty list of stores then means none is assigned, not that none exist. */
  readonly storeLimited = computed(() => this.bootstrap()?.storeLimited === true);

  /** Whether Adyen is connected on at least one store; null while unknown (not answered yet, or an older server). */
  readonly connected = computed<boolean | null>(() => this.bootstrap()?.connected ?? null);

  /**
   * The server answered and the user holds no cockpit permission at all. An administrator holds every permission
   * and a server that sends no list says nothing, so neither counts.
   */
  readonly noCockpitRole = computed(() => {
    const state = this.bootstrap();
    return !!state && state.admin !== true && Array.isArray(state.permissions) && state.permissions.length === 0;
  });

  /** Asks the server again, for the retry of a failed load; permissions are none until the answer arrives. */
  reload(): void {
    this.api.reload();
    this.listen();
  }

  private listen(): void {
    this.subscription?.unsubscribe();
    this.bootstrap.set(null);
    this.failure.set(false);
    this.subscription = this.api.bootstrap$.subscribe({
      next: (state) => {
        this.failure.set(false);
        this.bootstrap.set(state);
      },
      error: () => {
        this.bootstrap.set(null);
        this.failure.set(true);
      },
    });
  }

  /** An administrator holds every permission, which the server also grants; a missing list holds none. */
  can(permission: string): boolean {
    const state = this.bootstrap();
    if (!state) {
      return false;
    }
    return state.admin === true || (state.permissions ?? []).includes(permission);
  }

  /** The server refuses every write while its origin allowlist is empty. Silence from the server is not a warning. */
  readonly originAllowlistMissing = computed(() => this.bootstrap()?.security?.originAllowlistConfigured === false);

  /** Why a write that needs `permission` is unavailable, or null when it is allowed. */
  writeBlockedReason(permission: string): string | null {
    const status = this.status();
    if (status === 'loading') {
      return LOADING_MESSAGE;
    }
    if (status === 'failed') {
      return FAILED_MESSAGE;
    }
    if (!this.can(permission)) {
      return PERMISSION_REASONS[permission] ?? FALLBACK_REASON;
    }
    return this.originAllowlistMissing() ? ORIGIN_ALLOWLIST_MESSAGE : null;
  }
}
