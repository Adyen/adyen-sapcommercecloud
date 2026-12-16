import { ChangeDetectionStrategy, Component, signal } from '@angular/core';
import { FormControl, ReactiveFormsModule } from '@angular/forms';

import { BButton, BConfirmAction, BSelect, BSelectOption } from '../../bento';
import { ActionConfirmation, ApiError } from '../../core/api-error';

type Variant = 'test' | 'live' | 'error';
type Answer = 'ok' | 'REASON_REQUIRED' | 'STORE_NAME_MISMATCH' | 'PROVIDER_UNREACHABLE';

const ANSWERS: Record<Exclude<Answer, 'ok'>, Omit<ApiError, 'correlationId'>> = {
  REASON_REQUIRED: { code: 'REASON_REQUIRED', message: 'Give a reason for this action.', field: 'confirmation.reason' },
  STORE_NAME_MISMATCH: { code: 'STORE_NAME_MISMATCH', message: 'The name does not match this store.', field: 'confirmation.storeName' },
  PROVIDER_UNREACHABLE: { code: 'PROVIDER_UNREACHABLE', message: 'Adyen could not be reached. Try again in a moment.' },
};

/** Stub data only: confirming never calls anything, it shows what the modal would put in the request. */
@Component({
  selector: 'adyen-confirm-action-section',
  imports: [ReactiveFormsModule, BButton, BConfirmAction, BSelect],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'b-section' },
  template: `
    <h2 class="b-typography b-typography--title-m">Dangerous-action confirmation</h2>
    <p class="b-typography b-typography--caption muted">Pending UX review</p>
    <div class="row">
      <button bButton type="button" variant="secondary-critical" (click)="show('test')">Test store</button>
      <button bButton type="button" variant="secondary-critical" (click)="show('live')">Live store</button>
      <button bButton type="button" variant="secondary-critical" (click)="show('error')">Live store, server error</button>
      <button bButton type="button" variant="secondary" [disabled]="true">Disabled</button>
    </div>
    <b-select class="answer" label="Server answer for the error variant" [options]="answers" [formControl]="answer" />
    @if (sent()) {
      <p class="b-typography b-typography--body">Would send: <code>{{ sent() }}</code></p>
    }

    <b-confirm-action [(open)]="open" [title]="'Disconnect ' + storeName()" [live]="variant() !== 'test'" [retypeText]="storeName()"
                      [consequences]="consequences" confirmLabel="Disconnect" [pending]="pending()" [error]="error()"
                      (confirmed)="confirmed($event)" />
  `,
  styles: [`
    .row { display: flex; flex-wrap: wrap; align-items: center; gap: var(--b-spacer-060); }
    .answer { display: block; max-width: 420px; margin-top: var(--b-spacer-060); }
    .muted { margin: 0; color: var(--b-color-label-secondary); }
  `],
})
export class ConfirmActionSection {
  protected readonly answers: BSelectOption[] = [
    { value: 'ok', label: 'OK' },
    { value: 'REASON_REQUIRED', label: 'REASON_REQUIRED (on the reason field)' },
    { value: 'STORE_NAME_MISMATCH', label: 'STORE_NAME_MISMATCH (on the name field)' },
    { value: 'PROVIDER_UNREACHABLE', label: 'PROVIDER_UNREACHABLE (alert with a reference)' },
  ];
  protected readonly consequences = [
    'Payments for this store stop being sent to Adyen.',
    'Open orders keep their current state.',
    'You can connect the store again from the setup page.',
  ];

  protected readonly answer = new FormControl<Answer>('PROVIDER_UNREACHABLE', { nonNullable: true });
  protected readonly open = signal(false);
  protected readonly variant = signal<Variant>('test');
  protected readonly pending = signal(false);
  protected readonly error = signal<ApiError | null>(null);
  protected readonly sent = signal('');

  protected storeName(): string {
    return this.variant() === 'test' ? 'Electronics Store (test)' : 'Apparel Store DE';
  }

  protected show(variant: Variant): void {
    this.variant.set(variant);
    this.error.set(null);
    this.open.set(true);
  }

  protected confirmed(confirmation: ActionConfirmation): void {
    const answer = this.answer.value;
    if (this.variant() === 'error' && answer !== 'ok') {
      this.pending.set(true);
      setTimeout(() => {
        this.pending.set(false);
        this.error.set({ ...ANSWERS[answer], correlationId: 'stub-7f3a91' });
      }, 400);
      return;
    }
    this.sent.set(JSON.stringify({ confirmation }));
    this.open.set(false);
  }
}
