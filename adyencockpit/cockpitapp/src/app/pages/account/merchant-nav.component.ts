import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { RouterLink } from '@angular/router';

import { BTag } from '../../bento';

/** The base store the page reads and the way between a merchant's three views. */
@Component({
  selector: 'adyen-merchant-nav',
  imports: [RouterLink, BTag],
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
        <a [routerLink]="['/account', store(), 'merchants', merchantId()]" [class.current]="current() === 'details'">Details</a>
        <a [routerLink]="['/account', store(), 'merchants', merchantId(), 'stores']" [class.current]="current() === 'stores'">Stores</a>
        <a [routerLink]="['/account', store(), 'merchants', merchantId(), 'payment-method-settings']"
           [class.current]="current() === 'payment-methods'">Payment methods</a>
      }
    </nav>
  `,
})
export class MerchantNav {
  readonly store = input.required<string>();
  readonly merchantId = input<string | null>(null);
  readonly current = input<'details' | 'stores' | 'payment-methods' | null>(null);
}
