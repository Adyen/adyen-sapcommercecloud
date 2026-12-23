import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';

import { BCard, BJsonViewer, BPageHeader, BSkeleton, BStructuredList } from '../../bento';
import { AccountApiService } from '../../core/account-api.service';
import { AccountError } from './account-error.component';
import { listOf, present, yesNo } from './account-format';
import { loadOnChange } from './account-load';
import { MerchantNav } from './merchant-nav.component';

/** One payment method setting: the schema fields as a list, then the complete Adyen JSON. */
@Component({
  selector: 'adyen-payment-method-setting-page',
  imports: [RouterLink, AccountError, BCard, BJsonViewer, BPageHeader, BSkeleton, BStructuredList, MerchantNav],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'b-page', style: 'display: block;' },
  styles: [':host .stack { display: flex; flex-direction: column; gap: var(--b-spacer-070); }'],
  template: `
    <b-page-header [title]="title()" description="Payment method setting read from Adyen." />
    <adyen-merchant-nav [store]="store()" [merchantId]="merchantId()" current="payment-methods" />
    <p><a [routerLink]="['/account', store(), 'merchants', merchantId(), 'payment-method-settings']">Back to the payment method settings</a></p>

    @if (loaded().error; as error) {
      <adyen-account-error [error]="error" (retry)="reload()" />
    } @else if (loaded().data; as setting) {
      <div class="stack">
        @if (fields().length > 0) {
          <b-card title="Settings"><b-structured-list [items]="fields()" /></b-card>
        }
        @if (setting.raw) {
          <b-card title="Raw response from Adyen"><b-json-viewer [value]="setting.raw" /></b-card>
        }
      </div>
    } @else {
      <b-skeleton variant="text" [lines]="6" label="Loading the payment method setting" />
    }
  `,
})
export class PaymentMethodSettingPage {
  private readonly api = inject(AccountApiService);
  private readonly params = toSignal(inject(ActivatedRoute).paramMap);

  protected readonly store = computed(() => this.params()?.get('store') ?? '');
  protected readonly merchantId = computed(() => this.params()?.get('merchantId') ?? '');
  protected readonly paymentMethodId = computed(() => this.params()?.get('paymentMethodId') ?? '');
  private readonly reloads = signal(0);

  protected readonly loaded = loadOnChange(
    computed(() => ({ store: this.store(), id: this.merchantId(), pm: this.paymentMethodId(), reloads: this.reloads() })),
    ({ store, id, pm }) => this.api.paymentMethodSetting(store, id, pm),
    ({ store, id, pm }) => [store, id, pm],
  );

  protected readonly title = computed(() => this.loaded().data?.type || this.paymentMethodId() || 'Payment method');

  protected readonly fields = computed(() => {
    const s = this.loaded().data;
    return s
      ? present([
          { label: 'ID', value: s.id },
          { label: 'Type', value: s.type },
          { label: 'Enabled', value: yesNo(s.enabled) },
          { label: 'Allowed', value: yesNo(s.allowed) },
          { label: 'Verification status', value: s.verificationStatus },
          { label: 'Currencies', value: listOf(s.currencies) },
          { label: 'Countries', value: listOf(s.countries) },
          { label: 'Store IDs', value: listOf(s.storeIds) },
          { label: 'Business line ID', value: s.businessLineId },
          { label: 'Shopper interaction', value: s.shopperInteraction },
          { label: 'Custom routing flags', value: listOf(s.customRoutingFlags) },
          { label: 'Reference', value: s.reference },
        ])
      : [];
  });

  protected reload(): void {
    this.reloads.update((n) => n + 1);
  }
}
