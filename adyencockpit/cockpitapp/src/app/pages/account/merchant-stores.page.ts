import { ChangeDetectionStrategy, Component, computed, inject, linkedSignal, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute } from '@angular/router';

import { BCell, BDataGrid, BDataGridColumn, BPageHeader, BSkeleton, BTag } from '../../bento';
import { AccountApiService } from '../../core/account-api.service';
import { AdyenStore } from '../../core/account.types';
import { ListQuery } from '../../core/list-query';
import { Page } from '../../core/page.types';
import { AccountError } from './account-error.component';
import { listOf, pageSizesFor } from './account-format';
import { loadOnChange, statusColor } from './account-load';
import { MerchantNav } from './merchant-nav.component';

interface StoreRow {
  id: string;
  reference: string;
  description: string;
  status: string;
  location: string;
  businessLineIds: string;
}

@Component({
  selector: 'adyen-merchant-stores-page',
  imports: [AccountError, BCell, BDataGrid, BPageHeader, BSkeleton, BTag, MerchantNav],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'b-page', style: 'display: block;' },
  template: `
    <b-page-header title="Adyen stores" [description]="'Stores of merchant account ' + merchantId() + '.'" />
    <adyen-merchant-nav [store]="store()" [merchantId]="merchantId()" />

    @if (loaded().error; as error) {
      <adyen-account-error [error]="error" (retry)="reload()" />
    } @else if (loaded().data === null) {
      <b-skeleton variant="text" [lines]="6" label="Loading the stores" />
    } @else {
      <b-data-grid [columns]="columns" [page]="page()" [query]="query()" [loading]="loaded().loading" [pageSizes]="pageSizes()"
                   caption="Adyen stores" emptyTitle="No stores" emptyDetails="This merchant account has no Adyen stores."
                   (queryChange)="query.set($event)">
        <ng-template bCell="status" let-store>
          @if (store.status) { <b-tag [color]="color(store.status)">{{ store.status }}</b-tag> }
        </ng-template>
      </b-data-grid>
    }
  `,
})
export class MerchantStoresPage {
  private readonly api = inject(AccountApiService);
  private readonly params = toSignal(inject(ActivatedRoute).paramMap);

  protected readonly columns: BDataGridColumn[] = [
    { key: 'id', label: 'ID', nowrap: true },
    { key: 'reference', label: 'Reference' },
    { key: 'description', label: 'Description' },
    { key: 'status', label: 'Status' },
    { key: 'location', label: 'City / country' },
    { key: 'businessLineIds', label: 'Business lines' },
  ];

  protected readonly store = computed(() => this.params()?.get('store') ?? '');
  protected readonly merchantId = computed(() => this.params()?.get('merchantId') ?? '');
  // Another store or merchant starts again at page 1.
  protected readonly query = linkedSignal<string, ListQuery>({
    source: computed(() => `${this.store()}\u0000${this.merchantId()}`),
    computation: () => ({ pageNumber: 1, pageSize: 10 }),
  });
  private readonly reloads = signal(0);

  protected readonly loaded = loadOnChange(
    computed(() => ({ store: this.store(), id: this.merchantId(), query: this.query(), reloads: this.reloads() })),
    ({ store, id, query }) => this.api.stores(store, id, { pageNumber: query.pageNumber, pageSize: query.pageSize }),
    ({ store, id }) => [store, id],
  );

  protected readonly page = computed<Page<StoreRow> | null>(() => {
    const data = this.loaded().data;
    return data ? { ...data, items: data.items.map(toRow) } : null;
  });

  protected readonly pageSizes = computed(() => pageSizesFor(this.page()?.totalItems));
  protected color = statusColor;

  protected reload(): void {
    this.reloads.update((n) => n + 1);
  }
}

function toRow(store: AdyenStore): StoreRow {
  return {
    id: store.id ?? '',
    reference: store.reference ?? '',
    description: store.description ?? '',
    status: store.status ?? '',
    location: [store.address?.city, store.address?.country].filter((part) => !!part).join(', '),
    businessLineIds: listOf(store.businessLineIds),
  };
}
