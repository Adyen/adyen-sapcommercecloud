import { ChangeDetectionStrategy, Component, computed, input, linkedSignal, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';

import { BAlert, BButton, BCard, BCheckbox, BInputField, BSelect, BSelectOption, BToggle } from '../../bento';
import { ApiError } from '../../core/api-error';
import { COMMUNICATION_FORMATS, CreateWebhookRequest, WEBHOOK_TYPES } from '../../core/webhooks.types';
import { EventCodes } from './event-codes.component';

const ORIGIN = /^https:\/\/[A-Za-z0-9.-]+(:\d{1,5})?$/;

export const UNVERIFIED_WARNING =
  'SAP Commerce cannot verify notifications sent to this webhook. It may not be signed with the store HMAC key, and the store will not process what it receives.';

/** The create form: the standard store webhook by default, an advanced webhook of another kind on request. */
@Component({
  selector: 'adyen-create-webhook',
  imports: [FormsModule, BAlert, BButton, BCard, BCheckbox, BInputField, BSelect, BToggle, EventCodes],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: [`
    .stack { display: flex; flex-direction: column; gap: var(--b-spacer-070); align-items: flex-start; }
    .stack b-input-field, .stack b-select { min-width: 360px; }
    .stack adyen-event-codes { display: block; align-self: stretch; }
    .actions { display: flex; gap: var(--b-spacer-060); }
  `],
  template: `
    <b-card title="Create a webhook" [subtitle]="advanced() ? 'Advanced: a webhook of your own design.' : 'The standard webhook SAP Commerce uses for this store.'">
      <div class="stack">
        @if (error(); as failure) {
          @if (!baseUrlError() && !siteError()) {
          <b-alert variant="critical" title="The webhook was not created">
            {{ failure.message }}
            @if (existingId(); as id) {
              @if (!failure.message.includes(id)) { <div>The store already has webhook <code>{{ id }}</code>.</div> }
            }
            @if (failure.correlationId) { <div>Reference: <code class="b-reference-id">{{ failure.correlationId }}</code></div> }
          </b-alert>
          }
        }

        <b-toggle [ngModel]="advanced()" (ngModelChange)="advanced.set($event)">Advanced</b-toggle>

        @if (!advanced()) {
          <b-input-field label="Notification base URL" requirement="required" placeholder="https://shop.example.com"
                         description="The https address Adyen calls to reach this store, with no path."
                         [error]="baseUrlError()" [ngModel]="baseUrl()" (ngModelChange)="baseUrl.set($event)" />
          <b-input-field label="Site" requirement="optional" description="Only when the store has more than one site."
                         [error]="siteError()" [ngModel]="site()" (ngModelChange)="site.set($event)" />
        }

        @if (advanced()) {
          <b-alert variant="warning" title="SAP cannot verify this webhook" data-unverified-warning>{{ warning }}</b-alert>
          <b-select label="Type" [options]="typeOptions" [ngModel]="type()" (ngModelChange)="type.set($event)" />
          <b-input-field label="URL" requirement="required" type="url" placeholder="https://shop.example.com/notifications"
                         [ngModel]="url()" (ngModelChange)="url.set($event)" />
          <b-select label="Format" [options]="formatOptions" [ngModel]="format()" (ngModelChange)="format.set($event)" />
        }

        <adyen-event-codes [known]="defaultCodes()" [(codes)]="codes" />
        @if (codes().length === 0) {
          <span class="b-typography b-typography--caption" data-codes-hint>Select at least one event code</span>
        }

        @if (advanced()) {
          <b-checkbox data-acknowledge [ngModel]="acknowledged()" (ngModelChange)="acknowledged.set($event)">
            I understand SAP Commerce cannot verify notifications of this webhook
          </b-checkbox>
        }

        <div class="actions">
          <button bButton type="button" data-submit [disabled]="!canSubmit()" [loading]="pending()" (click)="submit()">Create webhook</button>
          <button bButton type="button" variant="secondary" [disabled]="pending()" (click)="cancelled.emit()">Cancel</button>
        </div>
      </div>
    </b-card>
  `,
})
export class CreateWebhook {
  readonly defaultCodes = input<string[]>([]);
  readonly pending = input(false);
  readonly error = input<ApiError | null>(null);
  readonly submitted = output<CreateWebhookRequest>();
  readonly cancelled = output<void>();

  protected readonly warning = UNVERIFIED_WARNING;
  protected readonly typeOptions: BSelectOption[] = WEBHOOK_TYPES.map((value) => ({ value, label: value }));
  protected readonly formatOptions: BSelectOption[] = COMMUNICATION_FORMATS.map((value) => ({ value, label: value }));

  protected readonly advanced = signal(false);
  protected readonly type = signal<string>(WEBHOOK_TYPES[0]);
  protected readonly url = signal('');
  protected readonly format = signal<string>(COMMUNICATION_FORMATS[0]);
  protected readonly acknowledged = signal(false);
  /** Preselected with the defaults; follows them if they arrive later, until the user edits the list. */
  protected readonly codes = linkedSignal<string[]>(() => [...this.defaultCodes()]);

  protected readonly baseUrl = signal('');
  protected readonly site = signal('');
  private readonly normalisedBase = computed(() => {
    const trimmed = this.baseUrl().trim().replace(/\/+$/, '');
    return ORIGIN.test(trimmed) ? trimmed : null;
  });
  protected readonly baseUrlError = computed(() => {
    if (this.baseUrl().trim() && !this.normalisedBase()) {
      return 'Use https:// followed by a host, with no path.';
    }
    return this.serverMessage('notificationBaseUrl', this.baseUrl());
  });
  protected readonly siteError = computed(() => this.serverMessage('site', this.site()));

  /** A server message for a field holds until the user edits that field, as in the confirmation dialog. */
  private readonly sentValues = signal<Record<string, string>>({});
  private serverMessage(field: string, current: string): string | null {
    const error = this.error();
    return error?.field === field && this.sentValues()[field] === current ? error.message : null;
  }

  protected readonly existingId = computed(() => {
    const error = this.error();
    const id = error?.code === 'CONCURRENT_MODIFICATION' ? error.details?.['webhookId'] : null;
    return typeof id === 'string' ? id : null;
  });

  protected readonly canSubmit = computed(
    () =>
      !this.pending() &&
      (this.advanced() ? this.acknowledged() && this.url().trim() !== '' : this.normalisedBase() !== null) &&
      this.codes().length > 0,
  );

  protected submit(): void {
    if (!this.canSubmit()) {
      return;
    }
    const eventCodes = this.codes();
    this.sentValues.set({ notificationBaseUrl: this.baseUrl(), site: this.site() });
    this.submitted.emit(
      this.advanced()
        ? {
            eventCodes,
            advanced: {
              type: this.type(),
              url: this.url().trim(),
              communicationFormat: this.format(),
              acknowledgeUnverified: this.acknowledged(),
            },
          }
        : {
            eventCodes,
            notificationBaseUrl: this.normalisedBase()!,
            ...(this.site().trim() ? { site: this.site().trim() } : {}),
          },
    );
  }
}
