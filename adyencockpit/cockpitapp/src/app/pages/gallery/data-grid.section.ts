import { ChangeDetectionStrategy, Component, DestroyRef, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule } from '@angular/forms';

import { BCard, BCell, BDataGrid, BDataGridColumn, BSelect, BSelectOption, BStatus, BStatusColor } from '../../bento';
import { ListQuery, listParams, withFilter } from '../../core/list-query';
import { Page } from '../../core/page.types';

interface Notification {
  eventCode: string;
  pspReference: string;
  status: string;
  received: string;
}

const STATUSES = ['processed', 'failed', 'pending'];
const EVENT_CODES = ['AUTHORISATION', 'CAPTURE', 'REFUND', 'CANCELLATION'];

/** About 45 made-up notifications, newest first. */
const NOTIFICATIONS: Notification[] = Array.from({ length: 45 }, (_, index) => ({
  eventCode: EVENT_CODES[index % EVENT_CODES.length],
  pspReference: `88161234567${String(10000 + index * 37)}`,
  status: STATUSES[(index * 7) % 5 === 0 ? 1 : index % 3 === 2 ? 2 : 0],
  received: new Date(Date.UTC(2026, 10, 27, 12, 0) - index * 41 * 60_000).toISOString().replace('T', ' ').slice(0, 16),
}));

/**
 * Stands in for the backend: filters, sorts and slices the list from the parameters `listParams`
 * builds, answering with a total or, for the cursor variant, only with an opaque `next`.
 */
function stubLoad(query: ListQuery, cursorOnly: boolean): Page<Notification> {
  const params = listParams({ ...query, pageNumber: undefined, next: undefined });
  let rows = NOTIFICATIONS.filter((row) =>
    Object.keys(query.filters ?? {}).every((key) => {
      const wanted = ([] as string[]).concat(params[key] ?? []);
      return wanted.length === 0 || wanted.includes((row as unknown as Record<string, string>)[key]);
    }),
  );
  for (const order of [...(query.sort ?? [])].reverse()) {
    const key = order.field as keyof Notification;
    const sign = order.direction === 'asc' ? 1 : -1;
    rows = [...rows].sort((a, b) => sign * a[key].localeCompare(b[key]));
  }
  const size = query.pageSize ?? 20;
  const number = query.pageNumber ?? 1;
  const offset = cursorOnly && query.next ? Number(atob(query.next)) : (number - 1) * size;
  const items = rows.slice(offset, offset + size);
  if (!cursorOnly) {
    return { items, pageNumber: number, pageSize: size, totalItems: rows.length };
  }
  return { items, pageNumber: number, pageSize: size, ...(offset + size < rows.length ? { next: btoa(String(offset + size)) } : {}) };
}

@Component({
  selector: 'adyen-data-grid-section',
  imports: [ReactiveFormsModule, BCard, BCell, BDataGrid, BSelect, BStatus],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'b-section' },
  template: `
    <h2 class="b-typography b-typography--title-m">Data grid: paging, sorting and filters</h2>
    <p class="b-typography b-typography--caption muted">Pending UX review</p>

    <b-card title="With a total">
      <div class="toolbar">
        <b-select label="Add a status filter" placeholder="Choose a status" [options]="statusOptions"
                  [formControl]="statusPicker" />
      </div>
      <b-data-grid [columns]="columns" [page]="page()" [query]="query()" [loading]="loading()" [error]="error()"
                   [filterLabels]="filterLabels" [filterValueLabels]="filterValueLabels"
                   caption="Notifications" (queryChange)="load($event)" (retry)="load(query())">
        <ng-template bCell="status" let-row>
          <b-status [color]="statusColor(row.status)">{{ filterValueLabels['status'][row.status] }}</b-status>
        </ng-template>
      </b-data-grid>
    </b-card>

    <b-card title="Cursor only (no total)">
      <b-data-grid [columns]="columns" [page]="cursorPage()" [query]="cursorQuery()" [pageSizes]="[10, 20]"
                   caption="Notifications by cursor" (queryChange)="loadCursor($event)">
        <ng-template bCell="status" let-row>
          <b-status [color]="statusColor(row.status)">{{ filterValueLabels['status'][row.status] }}</b-status>
        </ng-template>
      </b-data-grid>
    </b-card>

    <div class="grid-3">
      <b-card title="Loading">
        <b-data-grid [columns]="columns" [page]="null" [loading]="true" />
      </b-card>
      <b-card title="Error">
        <b-data-grid [columns]="columns" [page]="emptyPage" error="Notifications could not be loaded. Correlation ID: stub-0002." />
      </b-card>
      <b-card title="No results for the filters">
        <b-data-grid [columns]="columns" [page]="emptyPage" [query]="noMatchQuery" [filterLabels]="filterLabels"
                     [filterValueLabels]="filterValueLabels" />
      </b-card>
    </div>
  `,
  styles: [`
    .muted { margin: 0; color: var(--b-color-label-secondary); }
    .toolbar { display: flex; align-items: flex-end; gap: var(--b-spacer-060); padding-bottom: var(--b-spacer-060); max-width: 320px; }
    .grid-3 { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: var(--b-spacer-060); }
    :host { display: flex; flex-direction: column; gap: var(--b-spacer-060); }
  `],
})
export class DataGridSection {
  protected readonly columns: BDataGridColumn[] = [
    { key: 'eventCode', label: 'Event code', sortable: true, nowrap: true },
    { key: 'pspReference', label: 'PSP reference', nowrap: true },
    { key: 'status', label: 'Status', sortable: true, nowrap: true },
    { key: 'received', label: 'Received', sortable: true, nowrap: true },
  ];
  protected readonly filterLabels = { status: 'Status' };
  protected readonly filterValueLabels: Record<string, Record<string, string>> = {
    status: { processed: 'Processed', failed: 'Failed', pending: 'Pending' },
  };
  protected readonly statusOptions: BSelectOption[] = STATUSES.map((value) => ({
    value,
    label: this.filterValueLabels['status'][value],
  }));
  protected readonly emptyPage: Page<Notification> = { items: [], pageNumber: 1, pageSize: 20, totalItems: 0 };
  protected readonly noMatchQuery: ListQuery = { pageNumber: 1, pageSize: 20, filters: { status: ['failed', 'pending'] } };

  protected readonly query = signal<ListQuery>({ pageNumber: 1, pageSize: 10 });
  protected readonly page = signal<Page<Notification> | null>(null);
  protected readonly loading = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly cursorQuery = signal<ListQuery>({ pageNumber: 1, pageSize: 10 });
  protected readonly cursorPage = signal<Page<Notification> | null>(null);

  /** How a parent adds a filter: the grid shows and removes chips, the parent owns the choice of values. */
  protected readonly statusPicker = new FormControl<string>('', { nonNullable: true });

  private readonly destroyRef = inject(DestroyRef);

  constructor() {
    this.page.set(stubLoad(this.query(), false));
    this.cursorPage.set(stubLoad(this.cursorQuery(), true));
    this.statusPicker.valueChanges.pipe(takeUntilDestroyed()).subscribe((value) => {
      if (value) {
        this.load(withFilter(this.query(), 'status', value));
        this.statusPicker.setValue('', { emitEvent: false });
      }
    });
    this.destroyRef.onDestroy(() => clearTimeout(this.timer));
  }

  private timer: ReturnType<typeof setTimeout> | undefined;

  /** Simulates the round trip so the dimmed, busy state can be seen. */
  protected load(query: ListQuery): void {
    this.query.set(query);
    this.error.set(null);
    this.loading.set(true);
    clearTimeout(this.timer);
    this.timer = setTimeout(() => {
      this.page.set(stubLoad(query, false));
      this.loading.set(false);
    }, 400);
  }

  protected loadCursor(query: ListQuery): void {
    this.cursorQuery.set(query);
    this.cursorPage.set(stubLoad(query, true));
  }

  protected statusColor(status: string): BStatusColor {
    return status === 'failed' ? 'red' : status === 'pending' ? 'orange' : 'green';
  }
}
