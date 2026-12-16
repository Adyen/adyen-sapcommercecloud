import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  Directive,
  TemplateRef,
  computed,
  contentChildren,
  effect,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import { ListQuery, SortDirection, clearFilters, toPage, toggleSort, withoutFilter } from '../core/list-query';
import { Page } from '../core/page.types';
import { BButton } from './button.component';
import { BEmptyState } from './empty-state.component';
import { BIcon } from './icon.component';

export interface BDataGridColumn {
  key: string;
  label: string;
  numeric?: boolean;
  nowrap?: boolean;
  /** The header becomes a button that asks the parent for this column's sort through `queryChange`. */
  sortable?: boolean;
}

/**
 * Every user-visible string the paging, filter and error parts show. `{page}`, `{pages}` and `{total}`
 * are replaced in the footer texts.
 */
export interface BDataGridLabels {
  loading: string;
  previous: string;
  next: string;
  pageOfTotal: string;
  pageOnly: string;
  itemCount: string;
  itemCountOne: string;
  pageSize: string;
  clearAll: string;
  removeFilter: string;
  filtersLabel: string;
  noResultsTitle: string;
  noResultsDetails: string;
  clearFilters: string;
  retry: string;
}

export const DEFAULT_GRID_LABELS: BDataGridLabels = {
  loading: 'Loading…',
  previous: 'Previous',
  next: 'Next',
  pageOfTotal: 'Page {page} of {pages}',
  pageOnly: 'Page {page}',
  itemCount: '{total} items',
  itemCountOne: '{total} item',
  pageSize: 'Rows per page',
  clearAll: 'Clear all',
  removeFilter: 'Remove filter',
  filtersLabel: 'Active filters',
  noResultsTitle: 'No results match these filters',
  noResultsDetails: 'Try removing a filter to see more results.',
  clearFilters: 'Clear filters',
  retry: 'Try again',
};

interface FilterChip { id: string; key: string; value: string; label: string; }

// The grid cannot pass its row type down to a template declared in the consumer, so the row is
// typed loosely here and the consumer's template reads the fields it knows are there.
// eslint-disable-next-line @typescript-eslint/no-explicit-any -- the consumer's row type is unknown to the grid (see above)
export interface BCellContext { $implicit: any; value: unknown; }

/** A custom cell: <ng-template bCell="status" let-row>…</ng-template>. */
@Directive({ selector: 'ng-template[bCell]' })
export class BCell {
  readonly bCell = input.required<string>();
  readonly template = inject<TemplateRef<BCellContext>>(TemplateRef);

  // eslint-disable-next-line @typescript-eslint/no-unused-vars -- ctx is used only in the type predicate of ngTemplateContextGuard
  static ngTemplateContextGuard(_dir: BCell, ctx: unknown): ctx is BCellContext {
    return true;
  }
}

@Component({
  selector: 'b-data-grid',
  imports: [NgTemplateOutlet, BButton, BEmptyState, BIcon],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'b-data-grid', '[class.b-data-grid--condensed]': 'condensed()' },
  template: `
    @if (chips().length > 0) {
      <div class="b-data-grid__filters" role="group" [attr.aria-label]="text().filtersLabel">
        @for (chip of chips(); track chip.id) {
          <span class="b-data-grid__chip b-typography b-typography--caption">
            <span class="b-data-grid__chip-label">{{ chip.label }}</span>
            <button type="button" class="b-data-grid__chip-remove"
                    [attr.aria-label]="text().removeFilter + ' ' + chip.label"
                    (click)="queryChange.emit(withoutFilterOf(chip))">
              <b-icon name="close" [size]="12" />
            </button>
          </span>
        }
        @if (chips().length > 1) {
          <button bButton type="button" variant="tertiary" [condensed]="true" (click)="clearAllFilters()">
            {{ text().clearAll }}
          </button>
        }
      </div>
    }
    <table class="b-data-grid__table b-typography b-typography--body"
           [class.b-data-grid__table--busy]="refreshing()" [attr.aria-busy]="refreshing() || null">
      @if (caption()) {
        <caption class="b-visually-hidden">{{ caption() }}</caption>
      }
      <thead>
        <tr>
          @for (column of columns(); track column.key) {
            <th scope="col" class="b-data-grid__column" [class.b-data-grid__column--numeric]="!!column.numeric"
                [attr.aria-sort]="column.sortable ? ariaSort(column.key) : null">
              @if (column.sortable) {
                <button type="button" class="b-data-grid__sort" (click)="queryChange.emit(sortBy(column.key))">
                  <span>{{ column.label }}</span>
                  <span class="b-data-grid__sort-indicator" aria-hidden="true">
                    @switch (directionOf(column.key)) {
                      @case ('asc') { <b-icon name="chevron-up" [size]="14" /> }
                      @case ('desc') { <b-icon name="chevron-down" [size]="14" /> }
                    }
                  </span>
                </button>
              } @else {
                {{ column.label }}
              }
            </th>
          }
        </tr>
      </thead>
      <tbody>
        @if (error()) {
          <tr class="b-data-grid__error-row">
            <td [attr.colspan]="columns().length">
              <div class="b-data-grid__error" role="alert">
                <span>{{ error() }}</span>
                <button bButton type="button" variant="secondary" [condensed]="true" (click)="retry.emit()">
                  {{ text().retry }}
                </button>
              </div>
            </td>
          </tr>
        }
        @if (showLoadingRow()) {
          <tr><td [attr.colspan]="columns().length"><div class="b-data-grid__loading" role="status">{{ text().loading }}</div></td></tr>
        } @else {
          @for (row of shownRows(); track $index) {
            <tr class="b-data-grid__row"
                [class.b-data-grid__row--clickable]="clickable()"
                [attr.tabindex]="clickable() ? 0 : null"
                (click)="clickable() && rowClick.emit(row)"
                (keydown.enter)="onRowKey($event, row)"
                (keydown.space)="onRowKey($event, row)">
              @for (column of columns(); track column.key) {
                <td class="b-data-grid__cell"
                    [class.b-data-grid__cell--numeric]="!!column.numeric"
                    [class.b-data-grid__cell--nowrap]="!!column.nowrap">
                  @if (templates().get(column.key); as template) {
                    <ng-container *ngTemplateOutlet="template; context: { $implicit: row, value: valueOf(row, column.key) }" />
                  } @else {
                    {{ valueOf(row, column.key) }}
                  }
                </td>
              }
            </tr>
          } @empty {
            @if (!error()) {
              <tr>
                <td [attr.colspan]="columns().length">
                  @if (chips().length > 0) {
                    <b-empty-state [title]="text().noResultsTitle" [details]="text().noResultsDetails">
                      <button bButton type="button" variant="secondary" (click)="clearAllFilters()">{{ text().clearFilters }}</button>
                    </b-empty-state>
                  } @else {
                    <b-empty-state [title]="emptyTitle()" [details]="emptyDetails()" />
                  }
                </td>
              </tr>
            }
          }
        }
      </tbody>
    </table>
    @if (footer(); as info) {
      <div class="b-data-grid__footer b-typography b-typography--body">
        <span class="b-data-grid__summary" aria-live="polite">{{ info.summary }}</span>
        @if (info.showPageSize) {
          <label class="b-data-grid__page-size">
            <span>{{ text().pageSize }}</span>
            <select class="b-select__control" [disabled]="loading()" (change)="changePageSize($any($event.target).value)">
              @for (size of pageSizes(); track size) {
                <option [value]="size" [selected]="size === info.pageSize">{{ size }}</option>
              }
            </select>
          </label>
        }
        <span class="b-data-grid__pager">
          <button bButton type="button" variant="secondary" [condensed]="true" [disabled]="!info.canPrevious || loading()"
                  (click)="previousPage()">{{ text().previous }}</button>
          <button bButton type="button" variant="secondary" [condensed]="true" [disabled]="!info.canNext || loading()"
                  (click)="nextPage()">{{ text().next }}</button>
        </span>
      </div>
    }
  `,
  styles: [`
    .b-visually-hidden {
      position: absolute; width: 1px; height: 1px; margin: -1px; padding: 0;
      overflow: hidden; clip: rect(0 0 0 0); white-space: nowrap; border: 0;
    }
  `],
})
export class BDataGrid<T> {
  readonly columns = input.required<BDataGridColumn[]>();
  readonly rows = input<readonly T[]>([]);
  /** A page from the backend; when set its items are shown instead of `rows`. */
  readonly page = input<Page<T> | null>(null);
  /** The current sort, filters and paging. Owned by the parent, which loads and passes the page back. */
  readonly query = input<ListQuery>({});
  /** Filter key to the label shown on its chip. A key with no label shows as the key. */
  readonly filterLabels = input<Record<string, string>>({});
  /** Filter key, then value, to the label shown on a chip; a value with no label shows as itself. */
  readonly filterValueLabels = input<Record<string, Record<string, string>>>({});
  /** Offered in the footer's page-size select; an empty list hides the select. */
  readonly pageSizes = input<readonly number[]>([20, 50, 100]);
  readonly labels = input<Partial<BDataGridLabels>>({});
  readonly caption = input<string | null>(null);
  readonly loading = input(false);
  /** A message for an inline error row above the rows; the parent keeps the rows it has. */
  readonly error = input<string | null>(null);
  readonly clickable = input(false);
  readonly condensed = input(false);
  readonly emptyTitle = input('Nothing here yet');
  readonly emptyDetails = input<string | null>(null);
  readonly rowClick = output<T>();
  /** The query the user asks for: a sort, a removed filter, another page or page size. */
  readonly queryChange = output<ListQuery>();
  readonly retry = output<void>();

  private readonly cells = contentChildren(BCell);
  protected readonly templates = computed(
    () => new Map(this.cells().map((cell) => [cell.bCell(), cell.template] as const)),
  );
  protected readonly text = computed(() => ({ ...DEFAULT_GRID_LABELS, ...this.labels() }));

  protected readonly shownRows = computed<readonly T[]>(() => this.page()?.items ?? this.rows());
  /** A page is on screen while the next one loads: keep it, dimmed, rather than blanking the table. */
  protected readonly refreshing = computed(() => this.loading() && (this.page()?.items.length ?? 0) > 0);
  protected readonly showLoadingRow = computed(() => this.loading() && !this.refreshing());

  protected readonly chips = computed<FilterChip[]>(() => {
    const names = this.filterLabels();
    const valueNames = this.filterValueLabels();
    return Object.entries(this.query().filters ?? {}).flatMap(([key, values]) =>
      values.map((value) => ({
        id: `${key}\u0000${value}`,
        key,
        value,
        label: `${names[key] ?? key}: ${valueNames[key]?.[value] ?? value}`,
      })),
    );
  });

  private readonly currentPage = computed(() => this.page()?.pageNumber ?? this.query().pageNumber ?? 1);
  private readonly pageSize = computed(() => this.query().pageSize ?? this.page()?.pageSize ?? 20);

  protected readonly footer = computed(() => {
    const page = this.page();
    if (!page) {
      return null;
    }
    const number = this.currentPage();
    const size = this.pageSize();
    const total = page.totalItems;
    const sizes = this.pageSizes();
    // Someone who picked a larger page size must be able to go back, even when it leaves one page.
    const nonDefaultSize = sizes.length > 0 && size !== Math.min(...sizes);
    if (number === 1 && total === undefined && !page.next && page.items.length < size && !nonDefaultSize) {
      return null;
    }
    const text = this.text();
    if (total !== undefined) {
      const pages = Math.max(1, Math.ceil(total / size));
      const count = (total === 1 ? text.itemCountOne : text.itemCount).replace('{total}', String(total));
      return {
        summary: `${text.pageOfTotal.replace('{page}', String(number)).replace('{pages}', String(pages))} · ${count}`,
        pageSize: size,
        canPrevious: number > 1,
        canNext: number < pages,
        showPageSize: sizes.length > 0 && (pages > 1 || nonDefaultSize),
      };
    }
    return {
      summary: text.pageOnly.replace('{page}', String(number)),
      pageSize: size,
      canPrevious: number > 1 && (number === 2 || this.cursors().has(number - 1)),
      canNext: !!page.next,
      showPageSize: sizes.length > 0 && (!!page.next || number > 1 || nonDefaultSize),
    };
  });

  /**
   * The cursor that loaded each page of the current sort and filters, for walking back through a
   * listing that only knows `next`. Page 1 needs none. Forgotten when sort, filters or page size change.
   */
  private readonly cursors = signal<ReadonlyMap<number, string>>(new Map());
  private cursorScope = '';

  constructor() {
    effect(() => {
      const { sort, filters, pageSize, pageNumber, next } = this.query();
      const scope = JSON.stringify([sort ?? [], filters ?? {}, pageSize ?? null]);
      if (scope !== this.cursorScope) {
        this.cursorScope = scope;
        this.cursors.set(new Map());
      }
      if (next && pageNumber) {
        this.cursors.update((known) => new Map(known).set(pageNumber, next));
      }
    });
  }

  protected directionOf(key: string): SortDirection | null {
    return this.query().sort?.find((order) => order.field === key)?.direction ?? null;
  }

  protected ariaSort(key: string): 'ascending' | 'descending' | 'none' {
    const direction = this.directionOf(key);
    return direction === 'asc' ? 'ascending' : direction === 'desc' ? 'descending' : 'none';
  }

  protected sortBy(key: string): ListQuery {
    return toggleSort(this.query(), key);
  }

  protected withoutFilterOf(chip: FilterChip): ListQuery {
    return withoutFilter(this.query(), chip.key, chip.value);
  }

  protected clearAllFilters(): void {
    this.queryChange.emit(clearFilters(this.query()));
  }

  protected nextPage(): void {
    const page = this.page();
    if (page) {
      if (page.next) {
        const target = this.currentPage() + 1;
        const cursor = page.next;
        this.cursors.update((known) => new Map(known).set(target, cursor));
      }
      this.queryChange.emit(toPage(this.query(), this.currentPage() + 1, page.next));
    }
  }

  protected previousPage(): void {
    const target = this.currentPage() - 1;
    const cursor = this.cursors().get(target);
    // Without a total the listing is walked by cursor, so going back means replaying the cursor
    // that loaded the earlier page; page 1 has none.
    this.queryChange.emit(toPage(this.query(), target, target > 1 ? cursor : undefined));
  }

  protected changePageSize(value: string): void {
    this.queryChange.emit(toPage({ ...this.query(), pageSize: Number(value) }, 1));
  }

  /** Enter and Space activate a clickable row, but only when the row itself has focus, not a control inside a cell. */
  protected onRowKey(event: Event, row: T): void {
    if (!this.clickable() || event.target !== event.currentTarget) {
      return;
    }
    event.preventDefault(); // Space must not scroll the page
    this.rowClick.emit(row);
  }

  protected valueOf(row: T, key: string): unknown {
    return (row as Record<string, unknown>)[key];
  }
}
