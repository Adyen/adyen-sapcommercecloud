import { Injectable, computed, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { catchError, of } from 'rxjs';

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

/** What the signed-in user may do, as the server reported it. Until it has answered, the user may do nothing. */
@Injectable({ providedIn: 'root' })
export class Permissions {
  private readonly bootstrap = toSignal(
    inject(CockpitApiService).bootstrap$.pipe(catchError(() => of<Bootstrap | null>(null))),
    { initialValue: null as Bootstrap | null },
  );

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
    if (!this.can(permission)) {
      return PERMISSION_REASONS[permission] ?? FALLBACK_REASON;
    }
    return this.originAllowlistMissing() ? ORIGIN_ALLOWLIST_MESSAGE : null;
  }
}
