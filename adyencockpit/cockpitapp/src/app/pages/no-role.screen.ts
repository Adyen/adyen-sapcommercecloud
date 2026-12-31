import { ChangeDetectionStrategy, Component, inject } from '@angular/core';

import { BAlert, BCard, BPageHeader } from '../bento';
import { Permissions } from '../core/permissions';

export const NO_ROLE_TITLE = 'You have no cockpit role';
export const NO_ROLE_ASK = 'Ask an administrator to grant you one of the cockpit roles: viewer, operator, configurator or administrator.';
export const CONNECTED_MESSAGE = 'Adyen is connected.';
export const NOT_CONNECTED_MESSAGE = 'Adyen is not connected yet.';

/**
 * What a Backoffice user without any cockpit permission sees in place of the pages. It shows nothing but the
 * aggregate connection status, which /bootstrap reports to everyone, and makes no request of its own.
 */
@Component({
  selector: 'adyen-no-role-screen',
  imports: [BAlert, BCard, BPageHeader],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'b-page', style: 'display: block;' },
  template: `
    <b-page-header [title]="title" description="The Adyen cockpit is open to your Backoffice account, but its pages need a cockpit role." />
    @if (status(); as text) {
      <b-card title="Connection status">
        <p class="b-typography b-typography--body" role="status">{{ text }}</p>
      </b-card>
    }
    <b-alert variant="highlight" title="What to do" style="margin-top: var(--b-spacer-070);">{{ ask }}</b-alert>
  `,
})
export class NoRoleScreen {
  private readonly permissions = inject(Permissions);

  protected readonly title = NO_ROLE_TITLE;
  protected readonly ask = NO_ROLE_ASK;

  /** An older server does not report the flag: then nothing is said about the connection. */
  protected status(): string | null {
    const connected = this.permissions.connected();
    return connected === null ? null : connected ? CONNECTED_MESSAGE : NOT_CONNECTED_MESSAGE;
  }
}
