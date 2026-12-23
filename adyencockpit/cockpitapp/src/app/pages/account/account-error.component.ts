import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { BAlert, BButton } from '../../bento';
import { ApiError } from '../../core/api-error';

/** A failed load: what the server said, the reference to quote, and a way to try again. */
@Component({
  selector: 'adyen-account-error',
  imports: [BAlert, BButton],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <b-alert variant="critical" [title]="title()">
      {{ error().message }}
      @if (error().correlationId) {
        <div class="reference">Reference: <code>{{ error().correlationId }}</code></div>
      }
      @if (retryable()) {
        <div bAlertActions>
          <button bButton type="button" variant="secondary" [condensed]="true" (click)="retry.emit()">Try again</button>
        </div>
      }
    </b-alert>
  `,
  styles: [':host .reference { margin-top: var(--b-spacer-030); }'],
})
export class AccountError {
  readonly error = input.required<ApiError>();
  readonly title = input('The Adyen account could not be read');
  /** False where there is nothing to repeat from here, so no button is offered. */
  readonly retryable = input(true);
  readonly retry = output<void>();
}
