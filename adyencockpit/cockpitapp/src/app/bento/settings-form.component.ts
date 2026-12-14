import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  afterNextRender,
  effect,
  inject,
  input,
  untracked,
} from '@angular/core';

import { formatTimestamp } from '../core/format';
import { SettingsFormController } from '../core/settings-form';
import { BAlert } from './alert.component';
import { BButton } from './button.component';

/**
 * The frame around a settings form: the alerts for what went wrong and the Save and Cancel bar. The
 * page owns the `<form [formGroup]>` and puts this inside it, with the fields as content; this is
 * what lets `formControlName` in the content find the page's form.
 */
@Component({
  selector: 'b-settings-form',
  imports: [BAlert, BButton],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'b-settings-form', '[attr.aria-busy]': 'controller().pending() || controller().loading() || null' },
  template: `
    @if (controller().conflict(); as conflict) {
      <b-alert variant="warning" [title]="conflictTitle()">
        <span class="b-settings-form__conflict">
          These settings were changed by {{ conflict.details.modifiedBy }} on {{ when(conflict.details.modifiedAt) }}.
          Reload to see their version and discard your edits, or keep editing and save again.
        </span>
        <div bAlertActions>
          <button bButton type="button" variant="secondary" [condensed]="true" (click)="controller().reload()">{{ reloadLabel() }}</button>
          <button bButton type="button" variant="tertiary" [condensed]="true" (click)="controller().keepEditing()">{{ keepEditingLabel() }}</button>
        </div>
      </b-alert>
    }
    @if (controller().loadError(); as error) {
      <b-alert variant="critical" [title]="loadErrorTitle()">
        {{ error.message }}
        @if (error.correlationId) {
          <div class="b-settings-form__reference">Reference: <code class="b-reference-id">{{ error.correlationId }}</code></div>
        }
        <div bAlertActions>
          <button bButton type="button" variant="secondary" [condensed]="true" (click)="controller().load()">{{ retryLabel() }}</button>
        </div>
      </b-alert>
    }
    @if (controller().formError(); as error) {
      <b-alert variant="critical" [title]="errorTitle()">
        {{ error.message }}
        @if (error.correlationId) {
          <div class="b-settings-form__reference">Reference: <code class="b-reference-id">{{ error.correlationId }}</code></div>
        }
      </b-alert>
    }

    <div class="b-settings-form__fields"><ng-content /></div>

    <div class="b-settings-form__bar">
      <button bButton type="button" variant="secondary" [disabled]="!controller().dirty() || controller().pending()"
              (click)="controller().cancel()">{{ cancelLabel() }}</button>
      <button bButton type="button" [disabled]="!controller().canSave()" [loading]="controller().pending()"
              (click)="controller().save()">{{ saveLabel() }}</button>
    </div>
  `,
})
export class BSettingsForm {
  // Any value type: the frame only reads state, never the settings themselves.
  readonly controller = input.required<SettingsFormController<unknown, Record<string, unknown>>>();
  readonly saveLabel = input('Save');
  readonly cancelLabel = input('Cancel');
  readonly reloadLabel = input('Reload');
  readonly keepEditingLabel = input('Keep editing');
  readonly conflictTitle = input('Settings changed elsewhere');
  readonly loadErrorTitle = input('The settings could not be loaded');
  readonly retryLabel = input('Try again');
  readonly errorTitle = input('The settings could not be saved');

  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  constructor() {
    const warnBeforeUnload = (event: BeforeUnloadEvent): void => {
      if (this.controller().hasUnsavedChanges()) {
        event.preventDefault();
        // Older browsers show the prompt only when a return value is set.
        event.returnValue = '';
      }
    };
    window.addEventListener('beforeunload', warnBeforeUnload);
    inject(DestroyRef).onDestroy(() => window.removeEventListener('beforeunload', warnBeforeUnload));

    effect(() => {
      if (this.controller().focusRequest() > 0) {
        untracked(() => afterNextRender(() => this.focusFirstInvalid(), { injector: this.injector }));
      }
    });
  }

  protected when(iso: string): string {
    return formatTimestamp(iso);
  }

  /** The field that now shows the server's message; the invalid flag is what the field renders. */
  protected focusFirstInvalid(): void {
    this.host.nativeElement.querySelector<HTMLElement>('[aria-invalid="true"]')?.focus();
  }
}
