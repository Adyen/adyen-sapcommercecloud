import { ChangeDetectionStrategy, Component, ElementRef, Injector, afterNextRender, computed, forwardRef, inject, input, signal } from '@angular/core';
import { NG_VALUE_ACCESSOR } from '@angular/forms';

import { formatTimestamp } from '../core/format';
import { SecretChange, UNTOUCHED } from '../core/secret-change';
import { BButton } from './button.component';
import { BFormControl, uniqueId } from './form-control';
import { BIcon } from './icon.component';
import { BModal } from './modal.component';

export type { SecretChange } from '../core/secret-change';

/**
 * A write-only field for a credential. It shows whether a secret is configured, never the secret and
 * never a mask standing for it, and its value says what the user did: nothing, set a new value, or
 * remove it. The typed text lives only in that value, so resetting the control removes it from the
 * page; nothing else holds a copy.
 */
@Component({
  selector: 'b-secret-field',
  imports: [BButton, BIcon, BModal],
  changeDetection: ChangeDetectionStrategy.OnPush,
  providers: [{ provide: NG_VALUE_ACCESSOR, useExisting: forwardRef(() => BSecretField), multi: true }],
  host: {
    class: 'b-typography b-secret-field b-typography--body',
    '[class.b-secret-field--disabled]': 'isDisabled()',
  },
  template: `
    <span class="b-field-label b-typography--body-stronger" [id]="labelId">
      {{ label() }}
      @if (technicalName()) {
        <span class="b-secret-field__name b-typography--caption">{{ technicalName() }}</span>
      }
    </span>

    @if (value().kind === 'remove') {
      <div class="b-secret-field__status b-secret-field__status--removal">
        <span>Will be removed on save</span>
        <span aria-hidden="true">·</span>
        <button bButton type="button" variant="tertiary" [condensed]="true" class="b-secret-field__undo"
                [disabled]="isDisabled()" (click)="undoRemove()">Undo</button>
      </div>
    } @else {
      <div class="b-secret-field__status">{{ statusText() }}</div>
    }

    @if (editing()) {
      <div class="b-secret-field__editor">
        <div class="b-input-field" [class.b-input-field--error]="!!error()" [class.b-input-field--mono]="true">
          <div class="b-input-field__input-box">
            <input class="b-input-field__input"
                   [id]="inputId"
                   [type]="revealed() && !isDisabled() ? 'text' : 'password'"
                   [value]="typed()"
                   autocomplete="off"
                   data-1p-ignore
                   data-lpignore="true"
                   data-form-type="other"
                   autocapitalize="off"
                   spellcheck="false"
                   [attr.aria-labelledby]="labelId"
                   [attr.aria-invalid]="!!error() || null"
                   [attr.aria-describedby]="error() ? errorId : null"
                   [disabled]="isDisabled()"
                   (input)="type($any($event.target).value)"
                   (blur)="touch()" />
          </div>
        </div>
        <div class="b-secret-field__actions">
          <button bButton type="button" variant="tertiary" [condensed]="true"
                  [attr.aria-pressed]="revealed()" [disabled]="isDisabled()" (click)="revealed.set(!revealed())">{{ revealed() ? 'Hide' : 'Show' }}</button>
          <button bButton type="button" variant="secondary" [condensed]="true" [disabled]="isDisabled()" (click)="cancelEdit()">Cancel</button>
        </div>
      </div>
    } @else if (value().kind !== 'remove') {
      <div class="b-secret-field__actions">
        <button bButton type="button" variant="secondary" [condensed]="true" class="b-secret-field__replace"
                [disabled]="isDisabled()" (click)="startEdit()">{{ configured() ? 'Replace' : 'Set' }}</button>
        @if (configured()) {
          <button bButton type="button" variant="tertiary-critical" [condensed]="true" [disabled]="isDisabled()"
                  (click)="confirmRemoveOpen.set(true)">Remove</button>
        }
      </div>
    }

    @if (error()) {
      <div class="b-error-message b-typography--caption" [id]="errorId">
        <b-icon name="critical" [size]="14" />{{ error() }}
      </div>
    }

    <b-modal [title]="'Remove ' + label() + '?'" size="small" [(open)]="confirmRemoveOpen">
      <p class="b-typography b-typography--body">
        The stored value is deleted when you save these settings. Anything that relies on it stops working until a new value is set.
      </p>
      <div bModalActions>
        <button bButton type="button" variant="secondary" (click)="confirmRemoveOpen.set(false)">Keep it</button>
        <button bButton type="button" variant="primary-critical" (click)="remove()">Remove</button>
      </div>
    </b-modal>
  `,
})
export class BSecretField extends BFormControl<SecretChange> {
  readonly label = input.required<string>();
  readonly technicalName = input<string | null>(null);
  readonly configured = input(false);
  readonly changedAt = input<string | null>(null);
  readonly changedBy = input<string | null>(null);
  readonly error = input<string | null>(null);
  readonly disabled = input(false);

  protected readonly editing = signal(false);
  protected readonly revealed = signal(false);
  protected readonly confirmRemoveOpen = signal(false);

  protected readonly labelId = uniqueId('b-secret-label');
  protected readonly inputId = uniqueId('b-secret-input');
  protected readonly errorId = `${this.inputId}-error`;

  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef).nativeElement;
  private readonly injector = inject(Injector);

  protected readonly isDisabled = computed(() => this.disabled() || this.formDisabled());

  /** What the user has typed in this session: derived from the value, so there is no second copy. */
  protected readonly typed = computed(() => {
    const value = this.value();
    return value.kind === 'set' ? value.value : '';
  });

  protected readonly statusText = computed(() => {
    if (!this.configured()) {
      return 'Not configured';
    }
    const parts = ['Configured'];
    const at = this.changedAt();
    const by = this.changedBy();
    if (at) {
      parts.push(`changed ${formatTimestamp(at)}${by ? ` by ${by}` : ''}`);
    } else if (by) {
      parts.push(`changed by ${by}`);
    }
    return parts.join(' · ');
  });

  /** A locked form must not leave a revealed secret in plaintext on the page. */
  override setDisabledState(disabled: boolean): void {
    super.setDisabledState(disabled);
    if (disabled) {
      this.revealed.set(false);
    }
  }

  protected emptyValue(): SecretChange {
    return UNTOUCHED;
  }

  /** A reset or reload from the form puts the field back to its resting state, typed text included. */
  override writeValue(value: SecretChange | null | undefined): void {
    super.writeValue(value);
    this.revealed.set(false);
    this.confirmRemoveOpen.set(false);
    this.editing.set(this.value().kind === 'set');
  }

  /** Once the view has changed, focus what the user would reach for next: the control that took the clicked one's place. */
  private focusAfterRender(selector: string): void {
    afterNextRender(() => this.host.querySelector<HTMLElement>(selector)?.focus(), { injector: this.injector });
  }

  protected startEdit(): void {
    this.editing.set(true);
    this.touch();
    this.focusAfterRender('.b-secret-field__editor input');
  }

  protected type(text: string): void {
    // A blank input is no change: an empty or whitespace-only string is never sent as a new secret.
    // A real value is sent exactly as typed, spaces included.
    this.update(text.trim() === '' ? UNTOUCHED : { kind: 'set', value: text });
  }

  protected cancelEdit(): void {
    this.editing.set(false);
    this.revealed.set(false);
    this.update(UNTOUCHED);
    this.focusAfterRender('.b-secret-field__replace');
  }

  protected remove(): void {
    this.confirmRemoveOpen.set(false);
    this.editing.set(false);
    this.revealed.set(false);
    this.update({ kind: 'remove' });
    this.touch();
    this.focusAfterRender('.b-secret-field__undo');
  }

  protected undoRemove(): void {
    this.update(UNTOUCHED);
    this.focusAfterRender('.b-secret-field__replace');
  }
}
