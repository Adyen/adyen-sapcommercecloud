import { ChangeDetectionStrategy, Component, computed, inject, linkedSignal, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router } from '@angular/router';

import { BAlert, BDataGrid, BDataGridColumn, BInputField, BPageHeader, BSkeleton } from '../../bento';
import { AccountApiService } from '../../core/account-api.service';
import { PaymentMethodSetting, PaymentMethodSettingsPage as SettingsAnswer } from '../../core/account.types';
import { ListQuery } from '../../core/list-query';
import { Page } from '../../core/page.types';
import { AccountError } from './account-error.component';
import { listOf, pageSizesFor, sameFilters, withFilters, yesNo } from './account-format';
import { loadOnChange } from './account-load';
import { MerchantNav } from './merchant-nav.component';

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

/** The filters are sent to Adyen, so they narrow the whole list, not the page on screen. */
@Component({
  selector: 'adyen-payment-method-settings-page',
  imports: [FormsModule, AccountError, BAlert, BDataGrid, BInputField, BPageHeader, BSkeleton, MerchantNav],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'b-page', style: 'display: block;' },
  styles: [`
    .filters { display: flex; align-items: flex-end; gap: var(--b-spacer-060); margin-bottom: var(--b-spacer-070); flex-wrap: wrap; }
    .filters b-input-field { min-width: 240px; }
    b-alert { display: block; margin-bottom: var(--b-spacer-070); }
  `],
  template: `
    <b-page-header title="Payment method settings" [description]="'Payment methods of merchant account ' + merchantId() + '.'" />
    <adyen-merchant-nav [store]="store()" [merchantId]="merchantId()" />

    <div class="filters">
      <b-input-field label="Adyen store ID" placeholder="For example ST00000000000000" [ngModel]="storeText()"
                     (ngModelChange)="storeText.set($event)" (keydown.enter)="applyFilters()" (focusout)="applyFilters()"
                     [error]="inputError('storeId')" />
      <b-input-field label="Business line ID" placeholder="For example BL00000000000000" [ngModel]="businessLineText()"
                     (ngModelChange)="businessLineText.set($event)" (keydown.enter)="applyFilters()" (focusout)="applyFilters()"
                     [error]="inputError('businessLineId')" />
    </div>

    @if (missingTypes().length > 0) {
      <b-alert variant="warning" title="Some payment methods are missing">
        Adyen could not load: {{ missingTypes().join(', ') }}. The list may be incomplete.
      </b-alert>
    }

    @if (loaded().error; as error) {
      @if (!inputError('storeId') && !inputError('businessLineId')) {
        <adyen-account-error [error]="error" (retry)="reload()" />
      } @else {
        <p role="alert">{{ error.message }} Correct the filter to see the list.</p>
      }
    } @else if (loaded().data === null) {
      <b-skeleton variant="text" [lines]="6" label="Loading the payment method settings" />
    } @else {
      <b-data-grid [columns]="columns" [page]="page()" [query]="query()" [loading]="loaded().loading" [clickable]="true"
                   [pageSizes]="pageSizes()" caption="Payment method settings" [filterLabels]="{ storeId: 'Store', businessLineId: 'Business line' }"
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
  // Another store or merchant starts again at page 1 with empty filters.
  private readonly listing = computed(() => `${this.store()}\u0000${this.merchantId()}`);
  protected readonly query = linkedSignal<string, ListQuery>({
    source: this.listing,
    computation: () => ({ pageNumber: 1, pageSize: 20 }),
  });
  protected readonly storeText = linkedSignal<string, string>({ source: this.listing, computation: () => '' });
  protected readonly businessLineText = linkedSignal<string, string>({ source: this.listing, computation: () => '' });
  private readonly reloads = signal(0);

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
    const data: SettingsAnswer | null = this.loaded().data;
    return data ? { ...data.page, items: data.page.items.map(toRow) } : null;
  });
  protected readonly pageSizes = computed(() => pageSizesFor(this.page()?.totalItems));
  protected readonly missingTypes = computed(() => this.loaded().data?.typesWithErrors ?? []);

  protected inputError(field: 'storeId' | 'businessLineId'): string | null {
    const error = this.loaded().error;
    return error?.field === field ? error.message : null;
  }

  protected applyFilters(): void {
    this.query.update((query) =>
      withFilters(query, { storeId: this.storeText(), businessLineId: this.businessLineText() }),
    );
  }

  protected changed(next: ListQuery): void {
    if (!sameFilters(this.query().filters, next.filters)) {
      // A filter chip was removed: the fields follow it.
      this.storeText.set(next.filters?.['storeId']?.[0] ?? '');
      this.businessLineText.set(next.filters?.['businessLineId']?.[0] ?? '');
    }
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
