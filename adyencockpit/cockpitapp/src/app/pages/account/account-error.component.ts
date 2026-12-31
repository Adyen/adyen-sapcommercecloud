import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';

import { BAlert, BButton } from '../../bento';
import { ApiError } from '../../core/api-error';
import { SESSION_ENDED_CODE } from '../../core/api-error-handling';
import { PERMISSION, Permissions } from '../../core/permissions';

/** Asking again gives the same answer. */
const NOT_RETRYABLE = [
  'STORE_NOT_CONNECTED',
  'STORE_NOT_ASSIGNED',
  'REQUEST_REJECTED',
  'UNKNOWN_STORE',
  'INVALID_REQUEST',
  'PERMISSION_DENIED',
  SESSION_ENDED_CODE,
];

@Component({
  selector: 'adyen-account-error',
  imports: [RouterLink, BAlert, BButton],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <b-alert variant="critical" [title]="title()">
      {{ error().message }}
      @if (error().correlationId) {
        <div class="reference">Reference: <code>{{ error().correlationId }}</code></div>
      }
      @if (canRetry() || canConnect()) {
        <div bAlertActions>
          @if (canRetry()) {
            <button bButton type="button" variant="secondary" [condensed]="true" (click)="retry.emit()">Try again</button>
          }
          @if (canConnect()) {
            <a bButton variant="secondary" [condensed]="true" routerLink="/setup">Connect Adyen</a>
          }
        </div>
      }
    </b-alert>
  `,
  styles: [':host .reference { margin-top: var(--b-spacer-030); }'],
})
export class AccountError {
  readonly error = input.required<ApiError>();
  readonly title = input('The Adyen account could not be read');
  readonly retryable = input(true);
  readonly retry = output<void>();

  protected readonly canRetry = computed(() => this.retryable() && !NOT_RETRYABLE.includes(this.error().code));

  private readonly permissions = inject(Permissions);
  /** The link leads to the setup page, which only this permission may use. */
  protected readonly canConnect = computed(
    () => this.error().code === 'STORE_NOT_CONNECTED' && this.permissions.can(PERMISSION.credentials),
  );
}
