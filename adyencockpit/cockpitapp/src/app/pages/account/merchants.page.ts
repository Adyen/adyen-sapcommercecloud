import { ChangeDetectionStrategy, Component, DestroyRef, computed, inject, linkedSignal, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router } from '@angular/router';
import { toSignal } from '@angular/core/rxjs-interop';
import { map } from 'rxjs';

import { BAlert, BCell, BDataGrid, BDataGridColumn, BInputField, BPageHeader, BSelect, BSelectOption, BSkeleton, BTag } from '../../bento';
import { AccountApiService } from '../../core/account-api.service';
import { Merchant, MerchantPage } from '../../core/account.types';
import { ListQuery } from '../../core/list-query';
import { Page } from '../../core/page.types';
import { AccountError } from './account-error.component';
import { loadOnChange, statusColor } from './account-load';
import { MerchantNav } from './merchant-nav.component';
import { pageSizesFor, sameFilters, withFilters } from './account-format';

export const SEARCH_DEBOUNCE_MS = 300;

const FIRST_PAGE: ListQuery = { pageNumber: 1, pageSize: 20 };
const MIN_SEARCH_LENGTH = 2;
const STATUS_OPTIONS: BSelectOption[] = [
  { value: '', label: 'Any' },
  ...['PreActive', 'Active', 'InactiveWithModifications', 'Inactive', 'Closed'].map((status) => ({ value: status, label: status })),
];

/** Search and status filter run in the backend over the whole account, not over the page on screen. */
@Component({
  selector: 'adyen-merchants-page',
  imports: [FormsModule, AccountError, BAlert, BCell, BDataGrid, BInputField, BPageHeader, BSelect, BSkeleton, BTag, MerchantNav],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'b-page', style: 'display: block;' },
  styles: [`
    .filters { display: flex; align-items: flex-end; gap: var(--b-spacer-060); margin-bottom: var(--b-spacer-070); flex-wrap: wrap; }
    .filters b-input-field { min-width: 340px; }
    .filters b-select { min-width: 240px; }
    b-alert { display: block; margin-bottom: var(--b-spacer-070); }
  `],
  template: `
    <b-page-header title="Merchant accounts" description="The merchant accounts of the Adyen account behind this store." />
    <adyen-merchant-nav [store]="store()" />

    <div class="filters">
      <b-input-field label="Search" placeholder="ID, name or city, at least 2 characters" icon="search"
                     [ngModel]="searchText()" (ngModelChange)="typed($event)" />
      <b-select label="Status" [options]="statusOptions" [ngModel]="status()" (ngModelChange)="chosen($event)" />
    </div>

    @if (loaded().error; as error) {
      <adyen-account-error [error]="error" (retry)="reload()" />
    }

    @if (result(); as r) {
      @if (r.truncated) {
        <b-alert variant="warning" title="The search may be incomplete">
          @if (r.truncatedReason === 'TIME') {
            Search stopped before the whole account was read; results may be incomplete.
          } @else if (r.truncatedReason === 'PROVIDER') {
            Adyen stopped answering before the whole account was read; results may be incomplete. Try again later.
          } @else {
            Search covers the first {{ r.scanLimit }} merchants only.
          }
        </b-alert>
      }
      @if (singleMerchant()) {
        <b-alert variant="highlight" title="This key sees one merchant account">
          A company-level Management API key shows all merchant accounts of the company.
        </b-alert>
      }
    }

    @if (firstLoad()) {
      <b-skeleton variant="text" [lines]="6" label="Loading merchant accounts" />
    } @else if (!loaded().error) {
      <b-data-grid [columns]="columns" [page]="page()" [query]="query()" [loading]="loaded().loading" [clickable]="true"
                   [pageSizes]="pageSizes()" caption="Merchant accounts" [filterLabels]="{ q: 'Search', status: 'Status' }"
                   emptyTitle="No merchant accounts" emptyDetails="This key does not see any merchant account."
                   (queryChange)="changed($event)" (rowClick)="open($event)">
        <ng-template bCell="status" let-merchant>
          @if (merchant.status) { <b-tag [color]="color(merchant.status)">{{ merchant.status }}</b-tag> }
        </ng-template>
      </b-data-grid>
    }
  `,
})
export class MerchantsPage {
  private readonly router = inject(Router);
  private readonly api = inject(AccountApiService);
  protected readonly statusOptions = STATUS_OPTIONS;

  protected readonly columns: BDataGridColumn[] = [
    { key: 'id', label: 'ID', nowrap: true },
    { key: 'name', label: 'Name' },
    { key: 'status', label: 'Status' },
    { key: 'merchantCity', label: 'City' },
    { key: 'primarySettlementCurrency', label: 'Settlement currency' },
    { key: 'shopWebAddress', label: 'Website' },
  ];

  protected readonly store = toSignal(
    inject(ActivatedRoute).paramMap.pipe(map((params) => params.get('store') ?? '')),
    { initialValue: '' },
  );
  // Another store starts again at page 1 with empty filters.
  protected readonly query = linkedSignal<string, ListQuery>({ source: this.store, computation: () => FIRST_PAGE });
  protected readonly searchText = linkedSignal<string, string>({ source: this.store, computation: () => '' });
  protected readonly status = linkedSignal<string, string>({ source: this.store, computation: () => '' });
  private readonly reloads = signal(0);
  private timer: ReturnType<typeof setTimeout> | null = null;

  protected readonly loaded = loadOnChange(
    computed(() => ({ store: this.store(), query: this.query(), reloads: this.reloads() })),
    ({ store, query }) =>
      this.api.merchants(
        store,
        { pageNumber: query.pageNumber, pageSize: query.pageSize },
        { q: query.filters?.['q']?.[0], status: query.filters?.['status']?.[0] },
      ),
    ({ store }) => store,
  );

  protected readonly result = computed<MerchantPage | null>(() => this.loaded().data);
  protected readonly page = computed<Page<Merchant> | null>(() => this.result()?.page ?? null);
  protected readonly firstLoad = computed(() => this.loaded().loading && this.loaded().data === null);
  protected readonly pageSizes = computed(() => pageSizesFor(this.page()?.totalItems));
  protected readonly singleMerchant = computed(() => {
    const r = this.result();
    // While loading, the answer on screen may belong to filters already removed.
    return !this.loaded().loading && !!r && !r.truncated && Object.keys(this.query().filters ?? {}).length === 0
      && r.page.pageNumber === 1 && !r.page.next && r.page.items.length === 1 && (r.page.totalItems ?? 1) === 1;
  });

  constructor() {
    inject(DestroyRef).onDestroy(() => this.cancelTimer());
  }

  protected color = statusColor;

  protected typed(value: string): void {
    this.searchText.set(value ?? '');
    this.cancelTimer();
    this.timer = setTimeout(() => {
      this.timer = null;
      this.applyFilters();
    }, SEARCH_DEBOUNCE_MS);
  }

  protected chosen(status: string): void {
    this.status.set(status);
    this.cancelTimer();
    this.applyFilters();
  }

  private applyFilters(): void {
    const q = this.searchText().trim();
    this.query.update((query) => withFilters(query, { q: q.length < MIN_SEARCH_LENGTH ? '' : q, status: this.status() }));
  }

  protected changed(next: ListQuery): void {
    // Paging leaves pending text alone; the timer applies it.
    if (!sameFilters(this.query().filters, next.filters)) {
      // A filter chip was removed: the fields follow it.
      this.cancelTimer();
      this.searchText.set(next.filters?.['q']?.[0] ?? '');
      this.status.set(next.filters?.['status']?.[0] ?? '');
    }
    this.query.set(next);
  }

  protected reload(): void {
    this.reloads.update((n) => n + 1);
  }

  protected open(merchant: Merchant): void {
    if (merchant.id) {
      void this.router.navigate(['/account', this.store(), 'merchants', merchant.id]);
    }
  }

  private cancelTimer(): void {
    if (this.timer !== null) {
      clearTimeout(this.timer);
      this.timer = null;
    }
  }
}
