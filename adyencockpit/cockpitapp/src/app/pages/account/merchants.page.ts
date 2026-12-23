import { ChangeDetectionStrategy, Component, DestroyRef, computed, effect, inject, linkedSignal, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router } from '@angular/router';
import { toSignal } from '@angular/core/rxjs-interop';
import { map } from 'rxjs';

import { BAlert, BCell, BDataGrid, BDataGridColumn, BInputField, BPageHeader, BSkeleton, BTag } from '../../bento';
import { AccountApiService } from '../../core/account-api.service';
import { Merchant, MerchantPage } from '../../core/account.types';
import { ListQuery } from '../../core/list-query';
import { Page } from '../../core/page.types';
import { AccountError } from './account-error.component';
import { loadOnChange, statusColor } from './account-load';
import { MerchantNav } from './merchant-nav.component';
import { sameFilters } from './account-format';

/** How long typing pauses before the search is sent. */
export const SEARCH_DEBOUNCE_MS = 300;

const FIRST_PAGE: ListQuery = { pageNumber: 1, pageSize: 20 };

/**
 * The merchant accounts the store's Management API key can see. A search or a status filter is answered by the
 * backend over the whole account, not over the page on screen, so it finds a merchant on any page.
 */
@Component({
  selector: 'adyen-merchants-page',
  imports: [FormsModule, AccountError, BAlert, BCell, BDataGrid, BInputField, BPageHeader, BSkeleton, BTag, MerchantNav],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'b-page', style: 'display: block;' },
  styles: [`
    .filters { display: flex; align-items: flex-end; gap: var(--b-spacer-060); margin-bottom: var(--b-spacer-070); flex-wrap: wrap; }
    .filters b-input-field { min-width: 280px; }
    b-alert { display: block; margin-bottom: var(--b-spacer-070); }
  `],
  template: `
    <b-page-header title="Merchant accounts" description="The merchant accounts of the Adyen account behind this store." />
    <adyen-merchant-nav [store]="store()" />

    @if (loaded().error; as error) {
      <adyen-account-error [error]="error" (retry)="reload()" />
    }

    <div class="filters">
      <b-input-field label="Search" placeholder="ID, name or city" icon="search"
                     [ngModel]="searchText()" (ngModelChange)="typed('search', $event)" />
      <b-input-field label="Status" placeholder="For example Active"
                     [ngModel]="statusText()" (ngModelChange)="typed('status', $event)" />
    </div>

    @if (result(); as r) {
      @if (r.truncated) {
        <b-alert variant="warning" title="The search may be incomplete">
          @if (r.truncatedReason === 'TIME') {
            Search stopped before the whole account was read; results may be incomplete.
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
                   [pageSizes]="[10, 20, 50, 100]" caption="Merchant accounts" [filterLabels]="{ q: 'Search', status: 'Status' }"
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
  private readonly debounce = SEARCH_DEBOUNCE_MS;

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
  // Another store is another listing: the page, the filters and the typed text start again.
  protected readonly query = linkedSignal<string, ListQuery>({ source: this.store, computation: () => FIRST_PAGE });
  protected readonly searchText = linkedSignal<string, string>({ source: this.store, computation: () => '' });
  protected readonly statusText = linkedSignal<string, string>({ source: this.store, computation: () => '' });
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
  protected readonly singleMerchant = computed(() => {
    const r = this.result();
    return !!r && !r.truncated && Object.keys(this.query().filters ?? {}).length === 0 && r.page.items.length === 1
      && (r.page.totalItems ?? 1) === 1;
  });

  constructor() {
    inject(DestroyRef).onDestroy(() => this.cancelTimer());
    // Text typed for the previous store must not be applied to the next one.
    effect(() => {
      this.store();
      this.cancelTimer();
    });
  }

  protected color = statusColor;

  /** Typing restarts the listing at page 1 once it pauses, so each keystroke is not a request. */
  protected typed(field: 'search' | 'status', value: string): void {
    (field === 'search' ? this.searchText : this.statusText).set(value ?? '');
    this.cancelTimer();
    this.timer = setTimeout(() => {
      this.timer = null;
      this.applyFilters();
    }, this.debounce);
  }

  private applyFilters(): void {
    const filters: Record<string, string[]> = {};
    const q = this.searchText().trim();
    const status = this.statusText().trim();
    if (q) {
      filters['q'] = [q];
    }
    if (status) {
      filters['status'] = [status];
    }
    this.query.update((query) => (sameFilters(query.filters, filters) ? query : { pageNumber: 1, pageSize: query.pageSize, filters }));
  }

  /** A page, page size or removed filter chip from the grid. */
  protected changed(next: ListQuery): void {
    if (!sameFilters(this.query().filters, next.filters)) {
      // A removed filter chip: the fields follow it and anything still being typed is dropped.
      this.cancelTimer();
      this.searchText.set(next.filters?.['q']?.[0] ?? '');
      this.statusText.set(next.filters?.['status']?.[0] ?? '');
    }
    // A page or page size change leaves what is being typed alone; it is applied when the typing pauses.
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
