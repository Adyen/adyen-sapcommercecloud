import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Observable } from 'rxjs';

import {
  BAlert,
  BButton,
  BCell,
  BConfirmAction,
  BDataGrid,
  BDataGridColumn,
  BModal,
  BPageHeader,
  BSelect,
  BSelectOption,
  BTag,
} from '../../bento';
import { ActionConfirmation, ApiError } from '../../core/api-error';
import { toApiError } from '../../core/api-error-handling';
import { PERMISSION, Permissions } from '../../core/permissions';
import { SetupApiService } from '../../core/setup-api.service';
import { StoreSetupView } from '../../core/setup.types';
import { WebhooksApiService } from '../../core/webhooks-api.service';
import { CreateWebhookRequest, HmacCheck, WebhookList, WebhookView } from '../../core/webhooks.types';
import { AllowlistWarning } from '../write-blocked.component';
import { CreateWebhook } from './create-webhook.component';
import { EventCodes } from './event-codes.component';

export const HMAC_LABELS: Readonly<Record<HmacCheck, { text: string; color: 'green' | 'red' | 'grey' }>> = {
  MATCHES: { text: 'Matches', color: 'green' },
  DOES_NOT_MATCH: { text: 'Does not match', color: 'red' },
  CANNOT_BE_CHECKED: { text: 'Cannot be checked', color: 'grey' },
};

interface Action {
  kind: 'edit' | 'disable' | 'delete';
  webhook: WebhookView;
}

/** The webhooks of the merchant account behind one base store, with the store's own webhook marked. */
@Component({
  selector: 'adyen-webhooks-page',
  imports: [FormsModule, AllowlistWarning, BAlert, BButton, BCell, BConfirmAction, BDataGrid, BModal, BPageHeader, BSelect, BTag, CreateWebhook, EventCodes],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'b-page', style: 'display: block;' },
  styles: [`
    .toolbar { display: flex; align-items: flex-end; gap: var(--b-spacer-060); margin-bottom: var(--b-spacer-070); }
    .toolbar b-select { min-width: 320px; }
    .tags { display: flex; flex-wrap: wrap; gap: var(--b-spacer-030); }
    .codes { min-width: 14rem; max-width: 360px; overflow-wrap: anywhere; }
    .url { display: block; min-width: 16rem; overflow-wrap: anywhere; }
    .delivery { display: flex; flex-direction: column; white-space: nowrap; }
    .row-actions { display: flex; gap: var(--b-spacer-030); }
    .linked { font-weight: 600; }
    .modal-body { display: flex; flex-direction: column; gap: var(--b-spacer-060); }
  `],
  template: `
    <b-page-header title="Webhooks"
                   description="The notifications Adyen sends for this store's merchant account, and the one SAP Commerce listens on." />

    <adyen-allowlist-warning />

    @if (!canWrite()) {
      <b-alert variant="highlight" title="You can look, not change" style="margin-bottom: var(--b-spacer-070);">{{ blockedReason() }}</b-alert>
    }

    @if (loadError(); as failure) {
      <b-alert variant="critical" title="The webhooks could not be loaded">
        {{ failure.message }}
        <div bAlertActions><button bButton type="button" variant="secondary" [condensed]="true" (click)="reload()">Try again</button></div>
      </b-alert>
    } @else if (store(); as current) {
      <div class="toolbar">
        @if (storeOptions().length > 1) {
          <b-select label="Base store" [options]="storeOptions()" [ngModel]="current.uid" (ngModelChange)="selectStore($event)" />
        }
        <b-tag [color]="current.testMode ? 'blue' : 'orange'">{{ current.testMode ? 'Test environment' : 'Live environment' }}</b-tag>
        @if (list(); as data) {
          <span class="b-typography b-typography--body">Merchant account <code>{{ data.merchantAccount }}</code></span>
        }
        @if (canWrite() && !creating()) {
          <button bButton type="button" data-create (click)="startCreate()">Create webhook</button>
        }
      </div>

      @if (list()?.truncated) {
        <b-alert variant="highlight" title="Only part of the list is shown" data-truncated style="margin-bottom: var(--b-spacer-070);">
          The merchant account has more webhooks than the cockpit reads. Creating the store's standard webhook is refused until some are removed in the Customer Area.
        </b-alert>
      }
      @if (notice(); as text) {
        <b-alert variant="success" style="margin-bottom: var(--b-spacer-070);">{{ text }}</b-alert>
      }
      @if (actionError(); as failure) {
        @if (!action() && !creating()) {
          <b-alert variant="critical" title="The change was not made" style="margin-bottom: var(--b-spacer-070);">
            {{ failure.message }}
            @if (failure.correlationId) { <div>Reference: <code class="b-reference-id">{{ failure.correlationId }}</code></div> }
          </b-alert>
        }
      }

      @if (creating()) {
        <adyen-create-webhook style="display: block; margin-bottom: var(--b-spacer-070);"
                              [defaultCodes]="list()?.defaultEventCodes ?? []" [pending]="pending()" [error]="actionError()"
                              (submitted)="create($event)" (cancelled)="creating.set(false)" />
      }

      <b-data-grid [columns]="columns" [rows]="rows()" [loading]="loading()" caption="Webhooks of the merchant account"
                   emptyTitle="No webhooks" emptyDetails="This merchant account has no webhooks yet.">
        <ng-template bCell="webhook" let-row>
          <div [class.linked]="row.linkedToStore" [attr.data-linked]="row.linkedToStore || null">
            {{ row.description || row.id }}
          </div>
          <code class="b-typography b-typography--caption">{{ row.id }}</code>
          <div class="tags">
            @if (row.linkedToStore) { <b-tag color="blue" data-tag="store">This store</b-tag> }
            @if (row.billingPlatform; as platform) { <b-tag color="orange" data-tag="billing">Billing platform: {{ platformName(platform) }}</b-tag> }
            @if (row.hmacCheck; as check) {
              <b-tag [color]="hmac(check).color" data-tag="hmac">HMAC {{ hmac(check).text.toLowerCase() }}</b-tag>
            }
          </div>
        </ng-template>
        <ng-template bCell="url" let-row><span class="url">{{ row.url }}</span></ng-template>
        <ng-template bCell="delivery" let-row>
          <span class="delivery"><span>{{ row.type }}</span><span>{{ row.communicationFormat }}</span><span>{{ row.sslVersion }}</span></span>
        </ng-template>
        <ng-template bCell="active" let-row><b-tag [color]="row.active ? 'green' : 'grey'">{{ row.active ? 'Active' : 'Disabled' }}</b-tag></ng-template>
        <ng-template bCell="hasError" let-row>
          <b-tag [color]="row.hasError ? 'red' : 'green'" data-has-error>{{ row.hasError ? 'Error' : 'OK' }}</b-tag>
        </ng-template>
        <ng-template bCell="eventCodes" let-row>
          <div class="codes">{{ row.eventCodes.length ? row.eventCodes.join(', ') : 'Adyen defaults' }}</div>
        </ng-template>
        <ng-template bCell="actions" let-row>
          @if (canWrite()) {
            <div class="row-actions">
              <button bButton type="button" variant="secondary" [condensed]="true" [disabled]="writeBlocked()" data-action="edit" (click)="begin('edit', row)">Edit</button>
              @if (row.active) {
                <button bButton type="button" variant="secondary-critical" [condensed]="true" [disabled]="writeBlocked()" data-action="disable" (click)="begin('disable', row)">Disable</button>
              } @else {
                <button bButton type="button" variant="secondary" [condensed]="true" [disabled]="writeBlocked()" data-action="enable" (click)="enable(row)">Re-enable</button>
              }
              <button bButton type="button" variant="secondary-critical" [condensed]="true" [disabled]="writeBlocked()" data-action="delete" (click)="begin('delete', row)">Delete</button>
            </div>
          }
        </ng-template>
      </b-data-grid>
    } @else if (loaded()) {
      <b-alert variant="highlight" title="No base stores">Create a base store in Backoffice to manage its webhooks.</b-alert>
    } @else {
      <p class="b-typography b-typography--body b-typography--secondary" role="status">Loading…</p>
    }

    <b-modal title="Edit event codes" [open]="action()?.kind === 'edit'" (openChange)="!$event && closeAction()" [dismissible]="!pending()">
      <div class="modal-body">
        @if (action()?.kind === 'edit' && actionError(); as failure) {
          <b-alert variant="critical">{{ failure.message }}</b-alert>
        }
        <adyen-event-codes [known]="list()?.defaultEventCodes ?? []" [(codes)]="editCodes" />
      </div>
      <div bModalActions>
        <button bButton type="button" variant="secondary" [disabled]="pending()" (click)="closeAction()">Cancel</button>
        <button bButton type="button" data-save-codes [loading]="pending()" (click)="saveCodes()">Save</button>
      </div>
    </b-modal>

    <b-confirm-action title="Disable webhook" [open]="action()?.kind === 'disable'" (openChange)="!$event && closeAction()"
                      confirmLabel="Disable" [pending]="pending()" [error]="action()?.kind === 'disable' ? actionError() : null"
                      [consequences]="['Adyen stops sending notifications to this webhook.', 'You can re-enable it later.']"
                      (confirmed)="disable($event)" />

    <b-confirm-action title="Delete webhook" [open]="action()?.kind === 'delete'" (openChange)="!$event && closeAction()"
                      confirmLabel="Delete" [pending]="pending()" [error]="action()?.kind === 'delete' ? actionError() : null"
                      [live]="deleteNeedsStoreUid()" [retypeText]="store()?.uid ?? ''"
                      [consequences]="deleteConsequences()" (confirmed)="remove($event)" />
  `,
})
export class WebhooksPage {
  private readonly setupApi = inject(SetupApiService);
  private readonly api = inject(WebhooksApiService);
  private readonly permissions = inject(Permissions);

  protected readonly columns: BDataGridColumn[] = [
    { key: 'webhook', label: 'Webhook' },
    { key: 'url', label: 'URL' },
    { key: 'delivery', label: 'Type, format, TLS', nowrap: true },
    { key: 'active', label: 'Active', nowrap: true },
    { key: 'hasError', label: 'Errors', nowrap: true },
    { key: 'eventCodes', label: 'Event codes' },
    { key: 'actions', label: '' },
  ];

  protected readonly stores = signal<StoreSetupView[]>([]);
  protected readonly loaded = signal(false);
  private readonly selectedUid = signal<string | null>(null);
  protected readonly list = signal<WebhookList | null>(null);
  protected readonly loading = signal(false);
  protected readonly loadError = signal<ApiError | null>(null);
  protected readonly actionError = signal<ApiError | null>(null);
  protected readonly notice = signal('');
  protected readonly pending = signal(false);
  protected readonly creating = signal(false);
  protected readonly action = signal<Action | null>(null);
  protected readonly editCodes = signal<string[]>([]);

  protected readonly store = computed<StoreSetupView | null>(
    () => this.stores().find((s) => s.uid === this.selectedUid()) ?? this.stores()[0] ?? null,
  );
  protected readonly storeOptions = computed<BSelectOption[]>(() =>
    this.stores().map((s) => ({ value: s.uid, label: `${s.name} (${s.uid})` })),
  );
  protected readonly rows = computed<WebhookView[]>(() => this.list()?.webhooks ?? []);
  protected readonly canWrite = computed(() => this.permissions.can(PERMISSION.notifications));
  protected readonly blockedReason = computed(() => this.permissions.writeBlockedReason(PERMISSION.notifications));
  /** The server refuses writes while its origin allowlist is empty, so the buttons wait too. */
  protected readonly writeBlocked = computed(() => this.permissions.originAllowlistMissing());

  /** The server says whether deleting this webhook needs the store uid typed back, and checks it again. */
  protected readonly deleteNeedsStoreUid = computed(() => {
    const action = this.action();
    return action?.kind === 'delete' && action.webhook.deleteRequiresStoreUid;
  });
  protected readonly deleteConsequences = computed(() => {
    const webhook = this.action()?.webhook;
    return [
      'Adyen stops sending notifications to this webhook, and it cannot be brought back.',
      ...(webhook?.linkedToStore ? ['This is the webhook of the store: it will not receive payment updates until a new one is created.'] : []),
    ];
  });

  constructor() {
    this.setupApi.stores().subscribe({
      next: (data) => {
        this.stores.set(data.stores);
        this.loaded.set(true);
        this.reload();
      },
      error: (err: unknown) => {
        this.loaded.set(true);
        this.loadError.set(toApiError(err));
      },
    });
  }

  protected platformName(platform: string): string {
    return platform.charAt(0) + platform.slice(1).toLowerCase();
  }

  protected hmac(check: HmacCheck): { text: string; color: 'green' | 'red' | 'grey' } {
    return HMAC_LABELS[check];
  }

  protected selectStore(uid: string): void {
    this.selectedUid.set(uid);
    this.creating.set(false);
    this.notice.set('');
    this.actionError.set(null);
    this.reload();
  }

  protected reload(): void {
    const store = this.store();
    if (!store) {
      return;
    }
    this.loading.set(true);
    this.loadError.set(null);
    this.api.list(store.uid).subscribe({
      next: (data) => {
        this.list.set(data);
        this.loading.set(false);
      },
      error: (err: unknown) => {
        this.list.set(null);
        this.loading.set(false);
        this.loadError.set(toApiError(err));
      },
    });
  }

  protected startCreate(): void {
    this.actionError.set(null);
    this.notice.set('');
    this.creating.set(true);
  }

  protected create(request: CreateWebhookRequest): void {
    this.run(this.api.create(this.store()!.uid, request), 'Webhook created.', () => this.creating.set(false), (error) => {
      // A refusal that names a webhook (created, but no HMAC key) leaves it on Adyen: show it.
      if (error.code !== 'CONCURRENT_MODIFICATION' && typeof error.details?.['webhookId'] === 'string') {
        this.reload();
      }
    });
  }

  protected begin(kind: Action['kind'], webhook: WebhookView): void {
    this.actionError.set(null);
    this.notice.set('');
    if (kind === 'edit') {
      this.editCodes.set([...webhook.eventCodes]);
    }
    this.action.set({ kind, webhook });
  }

  protected closeAction(): void {
    if (!this.pending()) {
      this.action.set(null);
      this.actionError.set(null);
    }
  }

  protected saveCodes(): void {
    const action = this.action();
    if (action) {
      this.run(this.api.update(this.store()!.uid, action.webhook.id, { eventCodes: this.editCodes() }), 'Event codes saved.', () => this.action.set(null));
    }
  }

  protected enable(webhook: WebhookView): void {
    this.notice.set('');
    this.actionError.set(null);
    this.run(this.api.update(this.store()!.uid, webhook.id, { active: true }), 'Webhook enabled.');
  }

  protected disable(confirmation: ActionConfirmation): void {
    const action = this.action();
    if (action) {
      this.run(this.api.disable(this.store()!.uid, action.webhook.id, confirmation), 'Webhook disabled.', () => this.action.set(null));
    }
  }

  protected remove(confirmation: ActionConfirmation): void {
    const action = this.action();
    if (action) {
      this.run(this.api.delete(this.store()!.uid, action.webhook.id, confirmation), 'Webhook deleted.', () => this.action.set(null));
    }
  }

  /** Runs a write; on success closes the dialog and re-reads the list, on failure keeps the dialog open with the error. */
  private run(call: Observable<unknown>, success: string, done: () => void = () => undefined, failed: (error: ApiError) => void = () => undefined): void {
    this.pending.set(true);
    this.actionError.set(null);
    call.subscribe({
      next: () => {
        this.pending.set(false);
        done();
        this.notice.set(success);
        this.reload();
      },
      error: (err: unknown) => {
        this.pending.set(false);
        const error = toApiError(err);
        this.actionError.set(error);
        failed(error);
      },
    });
  }
}
