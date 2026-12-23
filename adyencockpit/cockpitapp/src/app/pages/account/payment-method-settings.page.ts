import { ChangeDetectionStrategy, Component, DestroyRef, computed, effect, inject, linkedSignal, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router } from '@angular/router';

import { BDataGrid, BDataGridColumn, BInputField, BPageHeader, BSkeleton } from '../../bento';
import { AccountApiService } from '../../core/account-api.service';
import { PaymentMethodSetting } from '../../core/account.types';
import { ListQuery } from '../../core/list-query';
import { Page } from '../../core/page.types';
import { AccountError } from './account-error.component';
import { listOf, sameFilters, yesNo } from './account-format';
import { loadOnChange } from './account-load';
import { MerchantNav } from './merchant-nav.component';
import { SEARCH_DEBOUNCE_MS } from './merchants.page';

interface SettingRow {
  id: string;
  type: string;
  enabled: string;
  allowed: string;
  verificationStatus: string;
  currencies: string;
  countries: string;
  storeIds: string;
}

/**
 * The payment method settings of a merchant account, read-only. The Adyen store and business line filters are
 * sent to Adyen, so they narrow the whole list, not just the page on screen.
 */
@Component({
  selector: 'adyen-payment-method-settings-page',
  imports: [FormsModule, AccountError, BDataGrid, BInputField, BPageHeader, BSkeleton, MerchantNav],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'b-page', style: 'display: block;' },
  styles: [`
    .filters { display: flex; align-items: flex-end; gap: var(--b-spacer-060); margin-bottom: var(--b-spacer-070); flex-wrap: wrap; }
    .filters b-input-field { min-width: 240px; }
  `],
  template: `
    <b-page-header title="Payment method settings" [description]="'Payment methods of merchant account ' + merchantId() + '.'" />
    <adyen-merchant-nav [store]="store()" [merchantId]="merchantId()" current="payment-methods" />

    <div class="filters">
      <b-input-field label="Adyen store ID" placeholder="For example ST00000000000000" [ngModel]="storeText()"
                     (ngModelChange)="typed('storeId', $event)" />
      <b-input-field label="Business line ID" placeholder="For example BL00000000000000" [ngModel]="businessLineText()"
                     (ngModelChange)="typed('businessLineId', $event)" />
    </div>

    @if (loaded().error; as error) {
      <adyen-account-error [error]="error" (retry)="reload()" />
    } @else if (loaded().data === null) {
      <b-skeleton variant="text" [lines]="6" label="Loading the payment method settings" />
    } @else {
      <b-data-grid [columns]="columns" [page]="page()" [query]="query()" [loading]="loaded().loading" [clickable]="true"
                   caption="Payment method settings" [filterLabels]="{ storeId: 'Store', businessLineId: 'Business line' }"
                   emptyTitle="No payment method settings" emptyDetails="Nothing is configured for this merchant account."
                   (queryChange)="changed($event)" (rowClick)="open($event)" />
    }
  `,
})
export class PaymentMethodSettingsPage {
  private readonly api = inject(AccountApiService);
  private readonly router = inject(Router);
  private readonly params = toSignal(inject(ActivatedRoute).paramMap);

  protected readonly columns: BDataGridColumn[] = [
    { key: 'type', label: 'Type', nowrap: true },
    { key: 'enabled', label: 'Enabled' },
    { key: 'allowed', label: 'Allowed' },
    { key: 'verificationStatus', label: 'Verification status' },
    { key: 'currencies', label: 'Currencies' },
    { key: 'countries', label: 'Countries' },
    { key: 'storeIds', label: 'Store IDs' },
  ];

  protected readonly store = computed(() => this.params()?.get('store') ?? '');
  protected readonly merchantId = computed(() => this.params()?.get('merchantId') ?? '');
  // Another store or merchant is another listing: page, filters and typed text start again.
  private readonly listing = computed(() => `${this.store()}\u0000${this.merchantId()}`);
  protected readonly query = linkedSignal<string, ListQuery>({
    source: this.listing,
    computation: () => ({ pageNumber: 1, pageSize: 20 }),
  });
  protected readonly storeText = linkedSignal<string, string>({ source: this.listing, computation: () => '' });
  protected readonly businessLineText = linkedSignal<string, string>({ source: this.listing, computation: () => '' });
  private readonly reloads = signal(0);
  private timer: ReturnType<typeof setTimeout> | null = null;

  protected readonly loaded = loadOnChange(
    computed(() => ({ store: this.store(), id: this.merchantId(), query: this.query(), reloads: this.reloads() })),
    ({ store, id, query }) =>
      this.api.paymentMethodSettings(
        store,
        id,
        { pageNumber: query.pageNumber, pageSize: query.pageSize },
        { storeId: query.filters?.['storeId']?.[0], businessLineId: query.filters?.['businessLineId']?.[0] },
      ),
    ({ store, id }) => [store, id],
  );

  protected readonly page = computed<Page<SettingRow> | null>(() => {
    const data = this.loaded().data;
    return data ? { ...data, items: data.items.map(toRow) } : null;
  });

  constructor() {
    inject(DestroyRef).onDestroy(() => this.cancelTimer());
    effect(() => {
      this.listing();
      this.cancelTimer();
    });
  }

  protected typed(field: 'storeId' | 'businessLineId', value: string): void {
    (field === 'storeId' ? this.storeText : this.businessLineText).set(value ?? '');
    this.cancelTimer();
    this.timer = setTimeout(() => {
      this.timer = null;
      const filters: Record<string, string[]> = {};
      const storeId = this.storeText().trim();
      const businessLineId = this.businessLineText().trim();
      if (storeId) {
        filters['storeId'] = [storeId];
      }
      if (businessLineId) {
        filters['businessLineId'] = [businessLineId];
      }
      this.query.update((query) => (sameFilters(query.filters, filters) ? query : { pageNumber: 1, pageSize: query.pageSize, filters }));
    }, SEARCH_DEBOUNCE_MS);
  }

  protected changed(next: ListQuery): void {
    if (!sameFilters(this.query().filters, next.filters)) {
      // A removed filter chip: the fields follow it and anything still being typed is dropped.
      this.cancelTimer();
      this.storeText.set(next.filters?.['storeId']?.[0] ?? '');
      this.businessLineText.set(next.filters?.['businessLineId']?.[0] ?? '');
    }
    // A page change leaves what is being typed alone; it is applied when the typing pauses.
    this.query.set(next);
  }

  protected reload(): void {
    this.reloads.update((n) => n + 1);
  }

  protected open(row: SettingRow): void {
    if (row.id) {
      void this.router.navigate(['/account', this.store(), 'merchants', this.merchantId(), 'payment-method-settings', row.id]);
    }
  }

  private cancelTimer(): void {
    if (this.timer !== null) {
      clearTimeout(this.timer);
      this.timer = null;
    }
  }
}

function toRow(setting: PaymentMethodSetting): SettingRow {
  return {
    id: setting.id ?? '',
    type: setting.type ?? '',
    enabled: yesNo(setting.enabled),
    allowed: yesNo(setting.allowed),
    verificationStatus: setting.verificationStatus ?? '',
    currencies: listOf(setting.currencies),
    countries: listOf(setting.countries),
    storeIds: listOf(setting.storeIds),
  };
}
