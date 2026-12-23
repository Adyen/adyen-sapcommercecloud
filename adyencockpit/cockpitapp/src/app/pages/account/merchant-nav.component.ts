import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { RouterLink, RouterLinkActive } from '@angular/router';

import { BTag } from '../../bento';

@Component({
  selector: 'adyen-merchant-nav',
  imports: [RouterLink, RouterLinkActive, BTag],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: [`
    nav { display: flex; align-items: center; gap: var(--b-spacer-060); flex-wrap: wrap; margin-bottom: var(--b-spacer-070); }
    a { color: inherit; }
    a.current { font-weight: 600; }
  `],
  template: `
    <nav aria-label="Account navigation">
      <b-tag color="blue">Store: {{ store() }}</b-tag>
      <a [routerLink]="['/account']">Change store</a>
      <a [routerLink]="['/account', store(), 'merchants']">All merchants</a>
      @if (merchantId()) {
        <a [routerLink]="['/account', store(), 'merchants', merchantId()]" routerLinkActive="current"
           [routerLinkActiveOptions]="{ exact: true }" ariaCurrentWhenActive="page">Details</a>
        <a [routerLink]="['/account', store(), 'merchants', merchantId(), 'stores']" routerLinkActive="current"
           ariaCurrentWhenActive="page">Stores</a>
        <a [routerLink]="['/account', store(), 'merchants', merchantId(), 'payment-method-settings']" routerLinkActive="current"
           ariaCurrentWhenActive="page">Payment methods</a>
      }
    </nav>
  `,
})
export class MerchantNav {
  readonly store = input.required<string>();
  readonly merchantId = input<string | null>(null);
}
