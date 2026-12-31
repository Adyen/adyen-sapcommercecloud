import { ChangeDetectionStrategy, Component, computed, input, model, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';

import { BButton, BCheckbox, BInputField } from '../../bento';

const CODE_PATTERN = /^[A-Z][A-Z0-9_]{1,63}$/;

/** A checkbox list of event codes: the known ones, whatever the webhook already has, and custom codes added here. */
@Component({
  selector: 'adyen-event-codes',
  imports: [FormsModule, BButton, BCheckbox, BInputField],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: [`
    .codes { margin: 0 0 var(--b-spacer-060); padding: 0; border: 0; min-width: 0; }
    .grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(240px, 1fr)); gap: var(--b-spacer-040) var(--b-spacer-060); }
    .add { display: flex; align-items: flex-end; gap: var(--b-spacer-060); }
    .add b-input-field { min-width: 280px; }
  `],
  template: `
    <fieldset class="codes" data-event-codes>
      <legend class="b-typography b-typography--body-stronger">Event codes</legend>
      <div class="grid">
        @for (code of options(); track code) {
          <b-checkbox [ngModel]="codes().includes(code)" (ngModelChange)="toggle(code, $event)">{{ code }}</b-checkbox>
        }
      </div>
    </fieldset>
    <div class="add">
      <b-input-field label="Add a custom code" placeholder="CUSTOM_EVENT" [mono]="true" [error]="customError()"
                     [ngModel]="custom()" (ngModelChange)="custom.set($event)" />
      <button bButton type="button" variant="secondary" data-add-code (click)="addCustom()">Add</button>
    </div>
  `,
})
export class EventCodes {
  readonly known = input<string[]>([]);
  readonly codes = model<string[]>([]);

  protected readonly custom = signal('');
  protected readonly customError = signal<string | null>(null);
  /** Known codes first, then any code the webhook has that is not one of them. */
  protected readonly options = computed(() => [...this.known(), ...this.codes().filter((c) => !this.known().includes(c))]);

  protected toggle(code: string, checked: boolean): void {
    const without = this.codes().filter((c) => c !== code);
    this.codes.set(checked ? [...without, code] : without);
  }

  protected addCustom(): void {
    const code = this.custom().trim().toUpperCase();
    if (!code) {
      return;
    }
    if (!CODE_PATTERN.test(code)) {
      this.customError.set('Use capital letters, digits and underscores only.');
      return;
    }
    this.customError.set(null);
    if (!this.codes().includes(code)) {
      this.codes.set([...this.codes(), code]);
    }
    this.custom.set('');
  }
}
