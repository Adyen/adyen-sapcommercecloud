import { ChangeDetectionStrategy, Component, computed, effect, input, model, output, signal, untracked } from '@angular/core';

import { ActionConfirmation, ApiError } from '../core/api-error';
import { BAlert } from './alert.component';
import { BButton } from './button.component';
import { uniqueId } from './form-control';
import { BIcon } from './icon.component';
import { BModal } from './modal.component';
import { BTag } from './tag.component';

/**
 * The confirmation a dangerous action needs (ADR 0002): consequences in plain words, a reason, and on
 * a live store the store's name typed back. The caller says whether the store is live and which name
 * to retype; this component never derives either. It emits what the request body carries as
 * `confirmation`, and closing is the caller's decision once the server has accepted it.
 */
@Component({
  selector: 'b-confirm-action',
  imports: [BAlert, BButton, BIcon, BModal, BTag],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <b-modal [title]="title()" size="medium" [(open)]="open" [dismissible]="!pending()">
      @if (live()) {
        <b-tag bModalBadge color="red" class="b-confirm-action__live-tag">LIVE</b-tag>
      }
      <div class="b-confirm-action__body">
        @if (consequences().length > 0) {
          <ul class="b-confirm-action__consequences">
            @for (item of consequences(); track $index) {
              <li>{{ item }}</li>
            }
          </ul>
        }

        @if (otherError(); as failure) {
          <b-alert variant="critical">
            {{ failure.message }}
            @if (failure.correlationId) {
              <div>Reference: <code class="b-reference-id">{{ failure.correlationId }}</code></div>
            }
          </b-alert>
        }

        <div class="b-input-field b-input-field--multiline" [class.b-input-field--error]="!!reasonError()">
          <label class="b-field-label b-typography--body-stronger" [attr.for]="reasonId">
            {{ reasonLabel() }}<span class="b-field-label__requirement">Required</span>
          </label>
          <div class="b-input-field__input-box">
            <textarea class="b-input-field__input" rows="3" [id]="reasonId"
                      [value]="reason()"
                      [attr.aria-required]="true"
                      [attr.aria-invalid]="!!reasonError() || null"
                      [attr.aria-describedby]="reasonError() ? reasonErrorId : null"
                      (input)="reason.set($any($event.target).value); reasonEdited.set(true)"></textarea>
          </div>
          @if (reasonError(); as message) {
            <div class="b-error-message b-typography--caption" [id]="reasonErrorId"><b-icon name="critical" [size]="14" />{{ message }}</div>
          }
        </div>

        @if (live()) {
          <div class="b-input-field" [class.b-input-field--error]="!!retypeError()">
            <label class="b-field-label b-typography--body-stronger" [attr.for]="retypeId">
              Type <span class="b-confirm-action__retype-name">{{ retypeText() }}</span> to confirm
            </label>
            <div class="b-input-field__input-box">
              <input class="b-input-field__input" type="text" [id]="retypeId"
                     [value]="retyped()"
                     autocomplete="off" autocapitalize="off" spellcheck="false"
                     [attr.aria-invalid]="!!retypeError() || null"
                     [attr.aria-describedby]="retypeError() ? retypeErrorId : null"
                     (input)="retyped.set($any($event.target).value); retypeEdited.set(true)" />
            </div>
            @if (retypeError(); as message) {
              <div class="b-error-message b-typography--caption" [id]="retypeErrorId"><b-icon name="critical" [size]="14" />{{ message }}</div>
            }
          </div>
        }
      </div>
      <div bModalActions>
        <button bButton type="button" variant="secondary" [disabled]="pending()" (click)="open.set(false)">{{ cancelLabel() }}</button>
        <button bButton type="button" variant="primary-critical" [disabled]="!canConfirm()" [loading]="pending()"
                (click)="confirm()">{{ confirmLabel() }}</button>
      </div>
    </b-modal>
  `,
})
export class BConfirmAction {
  readonly open = model(false);
  readonly title = input.required<string>();
  readonly consequences = input<string[]>([]);
  /** The store is live (`adyenTestMode` is not true): its name must be retyped. */
  readonly live = input(false);
  /** The store name to retype. Passed in, never derived here. */
  readonly retypeText = input('');
  readonly confirmLabel = input('Confirm');
  readonly cancelLabel = input('Cancel');
  readonly reasonLabel = input('Reason');
  readonly pending = input(false);
  readonly error = input<ApiError | null>(null);
  readonly confirmed = output<ActionConfirmation>();

  protected readonly reason = signal('');
  protected readonly retyped = signal('');

  protected readonly reasonId = uniqueId('b-confirm-reason');
  protected readonly reasonErrorId = `${this.reasonId}-error`;
  protected readonly retypeId = uniqueId('b-confirm-retype');
  protected readonly retypeErrorId = `${this.retypeId}-error`;

  /**
   * Exact and case-sensitive. The expected text is trimmed once, because a name pasted with stray
   * spaces is what a person would copy; the typed text is compared as it is. The follow-up card that
   * checks the name on the server decides whether the server is as strict.
   */
  protected readonly retypeMatches = computed(() => {
    const expected = this.retypeText().trim();
    return expected !== '' && this.retyped() === expected;
  });

  protected readonly canConfirm = computed(
    () => !this.pending() && this.reason().trim() !== '' && (!this.live() || this.retypeMatches()),
  );

  private readonly isReasonError = computed(() => {
    const error = this.error();
    return !!error && (error.code === 'REASON_REQUIRED' || error.field === 'confirmation.reason');
  });
  private readonly isRetypeError = computed(() => {
    const error = this.error();
    return !!error && (error.code === 'STORE_NAME_MISMATCH' || error.field === 'confirmation.storeName');
  });

  /** A field's message describes what was sent; once the user edits that field it is stale and goes. */
  protected readonly reasonEdited = signal(false);
  protected readonly retypeEdited = signal(false);

  protected readonly reasonError = computed(() =>
    this.isReasonError() && !this.reasonEdited() ? this.error()!.message : null,
  );
  protected readonly retypeError = computed(() =>
    this.isRetypeError() && !this.retypeEdited() ? this.error()!.message : null,
  );
  protected readonly otherError = computed(() => {
    const error = this.error();
    // A store-name refusal has no field to sit under when the dialog asks no retyping, so it is shown here.
    return error && !this.isReasonError() && (!this.isRetypeError() || !this.live()) ? error : null;
  });

  constructor() {
    // Every opening starts empty, so a reason typed for one action is never sent with the next.
    effect(() => {
      this.error();
      untracked(() => {
        this.reasonEdited.set(false);
        this.retypeEdited.set(false);
      });
    });
    effect(() => {
      if (this.open()) {
        untracked(() => {
          this.reason.set('');
          this.retyped.set('');
        });
      }
    });
  }

  protected confirm(): void {
    if (!this.canConfirm()) {
      return;
    }
    const reason = this.reason().trim();
    this.confirmed.emit(this.live() ? { reason, storeName: this.retyped() } : { reason });
  }
}
