import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute } from '@angular/router';

import { BAlert, BCard, BPageHeader, BSkeleton, BStructuredList, BTag } from '../../bento';
import { AccountApiService } from '../../core/account-api.service';
import { Merchant } from '../../core/account.types';
import { AccountError } from './account-error.component';
import { present } from './account-format';
import { loadOnChange, statusColor } from './account-load';
import { MerchantNav } from './merchant-nav.component';

/**
 * One merchant account. A field Adyen did not send renders nothing, so there is no empty section. The hints
 * compare the merchant with the store's own settings and only appear for the store's own merchant account.
 */
@Component({
  selector: 'adyen-merchant-details-page',
  imports: [AccountError, BAlert, BCard, BPageHeader, BSkeleton, BStructuredList, BTag, MerchantNav],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'b-page', style: 'display: block;' },
  styles: [':host .stack { display: flex; flex-direction: column; gap: var(--b-spacer-070); }'],
  template: `
    <b-page-header [title]="title()" description="Merchant account details read from Adyen.">
      @if (merchant()?.status; as status) {
        <b-tag [color]="color(status)">{{ status }}</b-tag>
      }
    </b-page-header>
    <adyen-merchant-nav [store]="store()" [merchantId]="merchantId()" current="details" />

    @if (loaded().error; as error) {
      <adyen-account-error [error]="error" (retry)="reload()" />
    } @else if (merchant(); as m) {
      <div class="stack">
        @for (hint of hints(); track hint.code) {
          <b-alert variant="warning" [title]="hintTitle(hint.code)">{{ hint.message }}</b-alert>
        }
        @if (fields().length > 0) {
          <b-card title="Merchant account"><b-structured-list [items]="fields()" /></b-card>
        }
        @if (dataCenters().length > 0) {
          <b-card title="Data centers"><b-structured-list [items]="dataCenters()" [mono]="true" /></b-card>
        }
      </div>
    } @else {
      <b-skeleton variant="text" [lines]="6" label="Loading the merchant account" />
    }
  `,
})
export class MerchantDetailsPage {
  private readonly api = inject(AccountApiService);
  private readonly params = toSignal(inject(ActivatedRoute).paramMap, { requireSync: false });

  protected readonly store = computed(() => this.params()?.get('store') ?? '');
  protected readonly merchantId = computed(() => this.params()?.get('merchantId') ?? '');
  private readonly reloads = signal(0);

  protected readonly loaded = loadOnChange(
    computed(() => ({ store: this.store(), id: this.merchantId(), reloads: this.reloads() })),
    ({ store, id }) => this.api.merchant(store, id),
    ({ store, id }) => [store, id],
  );

  protected readonly merchant = computed<Merchant | null>(() => this.loaded().data?.merchant ?? null);
  protected readonly hints = computed(() => this.loaded().data?.hints ?? []);
  protected readonly title = computed(() => this.merchant()?.name || this.merchantId() || 'Merchant account');

  protected readonly fields = computed(() => {
    const m = this.merchant();
    return m
      ? present([
          { label: 'ID', value: m.id },
          { label: 'Name', value: m.name },
          { label: 'Company ID', value: m.companyId },
          { label: 'Capture delay', value: m.captureDelay },
          { label: 'Default shopper interaction', value: m.defaultShopperInteraction },
          { label: 'Reference', value: m.reference },
          { label: 'Pricing plan', value: m.pricingPlan },
          { label: 'City', value: m.merchantCity },
          { label: 'Settlement currency', value: m.primarySettlementCurrency },
          { label: 'Website', value: m.shopWebAddress },
        ])
      : [];
  });

  protected readonly dataCenters = computed(() =>
    present(
      (this.merchant()?.dataCenters ?? []).map((dc) =>
        // A data center without a prefix still shows its name.
        dc.livePrefix
          ? { label: dc.name ? `${dc.name}: live prefix` : 'Live prefix', value: dc.livePrefix }
          : { label: 'Data center', value: dc.name },
      ),
    ),
  );

  protected color = statusColor;

  protected hintTitle(code: string): string {
    switch (code) {
      case 'CAPTURE_DELAY_MISMATCH':
        return 'Capture delay does not match this store';
      case 'LIVE_PREFIX_MISMATCH':
        return 'Live endpoint prefix does not match this store';
      default:
        return 'Check this store\'s Adyen settings';
    }
  }

  protected reload(): void {
    this.reloads.update((n) => n + 1);
  }
}
