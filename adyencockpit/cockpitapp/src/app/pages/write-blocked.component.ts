import { ChangeDetectionStrategy, Component, inject } from '@angular/core';

import { BAlert } from '../bento';
import { Permissions } from '../core/permissions';

/** Shown for as long as the server's origin allowlist is empty; it cannot be dismissed, because writes stay refused. */
@Component({
  selector: 'adyen-allowlist-warning',
  imports: [BAlert],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { style: 'display: block;' },
  template: `
    @if (permissions.originAllowlistMissing()) {
      <b-alert variant="warning" title="Changes are blocked" style="margin-bottom: var(--b-spacer-070);">
        The server refuses every change until the property <code>adyencockpit.security.allowedOrigins</code> lists
        the addresses Backoffice is served from. Ask an administrator to set it.
      </b-alert>
    }
  `,
})
export class AllowlistWarning {
  protected readonly permissions = inject(Permissions);
}
