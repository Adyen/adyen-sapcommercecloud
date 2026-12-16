import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { ListQuery, listParams, withFilter } from '../core/list-query';
import { Page } from '../core/page.types';
import { BDataGrid, BDataGridColumn } from './data-grid.component';

interface Row { id: string; status: string; }

const ALL: Row[] = Array.from({ length: 41 }, (_, index) => ({
  id: `n${String(index + 1).padStart(2, '0')}`,
  status: index % 4 === 0 ? 'failed' : 'ok',
}));

/** Answers like the backend would, from the request parameters `listParams` builds. */
function stubLoad(query: ListQuery, mode: 'total' | 'cursor'): Page<Row> {
  const params = listParams({ ...query, pageNumber: undefined });
  const statuses = ([] as string[]).concat(params['status'] ?? []);
  let rows = ALL.filter((row) => statuses.length === 0 || statuses.includes(row.status));
  const sort = ([] as string[]).concat(params['sort'] ?? [])[0];
  if (sort?.endsWith(',desc')) {
    rows = [...rows].reverse();
  }
  const size = query.pageSize ?? 20;
  const number = query.pageNumber ?? 1;
  const offset = mode === 'cursor' && query.next ? Number(query.next) : (number - 1) * size;
  const items = rows.slice(offset, offset + size);
  const more = offset + size < rows.length;
  return mode === 'total'
    ? { items, pageNumber: number, pageSize: size, totalItems: rows.length }
    : { items, pageNumber: number, pageSize: size, ...(more ? { next: String(offset + size) } : {}) };
}

@Component({
  imports: [BDataGrid],
  template: `
    <b-data-grid [columns]="columns" [page]="page()" [query]="query()" [loading]="loading()" [error]="error()" [clickable]="true"
                 [filterLabels]="{ status: 'Status' }" [filterValueLabels]="{ status: { failed: 'Failed' } }"
                 (queryChange)="change($event)" (rowClick)="clicked.push($event.id)" (retry)="retried = retried + 1" />
  `,
})
class Host {
  readonly columns: BDataGridColumn[] = [
    { key: 'id', label: 'ID', sortable: true },
    { key: 'status', label: 'Status' },
  ];
  mode: 'total' | 'cursor' = 'total';
  retried = 0;
  readonly clicked: string[] = [];
  readonly emitted: ListQuery[] = [];
  readonly query = signal<ListQuery>({ pageNumber: 1, pageSize: 20 });
  readonly page = signal<Page<Row> | null>(null);
  readonly loading = signal(false);
  readonly error = signal<string | null>(null);

  load(query: ListQuery): void {
    this.query.set(query);
    this.page.set(stubLoad(query, this.mode));
  }

  change(query: ListQuery): void {
    this.emitted.push(query);
    this.load(query);
  }
}

describe('BDataGrid with a page, sort and filters', () => {
  function setup(mode: 'total' | 'cursor', query: ListQuery = { pageNumber: 1, pageSize: 20 }) {
    const fixture = TestBed.createComponent(Host);
    fixture.componentInstance.mode = mode;
    fixture.componentInstance.load(query);
    fixture.detectChanges();
    return fixture;
  }

  const root = (fixture: ComponentFixture<Host>) => fixture.nativeElement as HTMLElement;
  const footer = (fixture: ComponentFixture<Host>) => root(fixture).querySelector('.b-data-grid__footer')?.textContent ?? '';
  const button = (fixture: ComponentFixture<Host>, text: string) =>
    Array.from(root(fixture).querySelectorAll('button')).find((candidate) => candidate.textContent?.trim() === text)!;
  const click = (fixture: ComponentFixture<Host>, element: HTMLElement) => {
    element.click();
    fixture.detectChanges();
  };
  const rowCount = (fixture: ComponentFixture<Host>) => root(fixture).querySelectorAll('tbody tr.b-data-grid__row').length;

  it('shows page 2 of 3 with the item count, both buttons enabled, and emits the neighbouring pages', () => {
    const fixture = setup('total', { pageNumber: 2, pageSize: 20 });
    expect(footer(fixture)).toContain('Page 2 of 3 · 41 items');
    expect(rowCount(fixture)).toBe(20);
    expect(button(fixture, 'Previous').disabled).toBe(false);
    expect(button(fixture, 'Next').disabled).toBe(false);

    click(fixture, button(fixture, 'Next'));
    expect(fixture.componentInstance.emitted.at(-1)).toEqual({ pageNumber: 3, pageSize: 20 });
    expect(footer(fixture)).toContain('Page 3 of 3');
    expect(rowCount(fixture)).toBe(1);
    expect(button(fixture, 'Next').disabled).toBe(true);

    click(fixture, button(fixture, 'Previous'));
    expect(fixture.componentInstance.emitted.at(-1)).toEqual({ pageNumber: 2, pageSize: 20 });
  });

  it('disables Previous on the first page', () => {
    const fixture = setup('total');
    expect(footer(fixture)).toContain('Page 1 of 3');
    expect(button(fixture, 'Previous').disabled).toBe(true);
  });

  it('walks a cursor-only listing forward and back, replaying the cursors it has seen', () => {
    const fixture = setup('cursor');
    expect(footer(fixture)).toContain('Page 1');
    expect(footer(fixture)).not.toContain(' of ');
    expect(button(fixture, 'Previous').disabled).toBe(true);

    click(fixture, button(fixture, 'Next'));
    expect(fixture.componentInstance.emitted.at(-1)).toEqual({ pageNumber: 2, pageSize: 20, next: '20' });
    click(fixture, button(fixture, 'Next'));
    expect(fixture.componentInstance.emitted.at(-1)).toEqual({ pageNumber: 3, pageSize: 20, next: '40' });
    expect(button(fixture, 'Next').disabled).toBe(true);

    click(fixture, button(fixture, 'Previous'));
    expect(fixture.componentInstance.emitted.at(-1)).toEqual({ pageNumber: 2, pageSize: 20, next: '20' });
    click(fixture, button(fixture, 'Previous'));
    expect(fixture.componentInstance.emitted.at(-1)).toEqual({ pageNumber: 1, pageSize: 20 });
    expect(footer(fixture)).toContain('Page 1');
    expect(rowCount(fixture)).toBe(20);
  });

  it('forgets the cursors when the filters change', () => {
    const fixture = setup('cursor', { pageNumber: 1, pageSize: 5 });
    click(fixture, button(fixture, 'Next'));
    expect(button(fixture, 'Previous').disabled).toBe(false);
    // The parent applies a filter and lands straight on page 3 of the filtered listing.
    fixture.componentInstance.load({ pageNumber: 3, pageSize: 5, next: '10', filters: { status: ['failed'] } });
    fixture.detectChanges();
    // The cursor of page 2 belonged to the unfiltered listing and must not be replayed.
    expect(button(fixture, 'Previous').disabled).toBe(true);
  });

  it('enables Previous as cursors are learned on a cursor-only listing and disables it once they are cleared', () => {
    const fixture = setup('cursor', { pageNumber: 1, pageSize: 5 });
    expect(button(fixture, 'Previous').disabled).toBe(true);
    click(fixture, button(fixture, 'Next'));
    click(fixture, button(fixture, 'Next'));
    expect(footer(fixture)).toContain('Page 3');
    expect(button(fixture, 'Previous').disabled).toBe(false);

    // A filter change clears the cursors and lands on page 1.
    fixture.componentInstance.load({ pageNumber: 1, pageSize: 5, filters: { status: ['failed'] } });
    fixture.detectChanges();
    expect(footer(fixture)).toContain('Page 1');
    expect(button(fixture, 'Previous').disabled).toBe(true);
  });

  it('shows no footer for a single short page with neither a total nor a cursor', () => {
    const fixture = setup('cursor', { pageNumber: 1, pageSize: 20, filters: { status: ['failed'] } });
    expect(root(fixture).querySelector('.b-data-grid__footer')).toBeNull();
    expect(rowCount(fixture)).toBe(11);
  });

  it('keeps the footer with its page-size select for a single page at a larger size, so the size can be changed back', () => {
    const fixture = setup('cursor', { pageNumber: 1, pageSize: 100 });
    expect(root(fixture).querySelector('.b-data-grid__page-size select')).not.toBeNull();
    expect(rowCount(fixture)).toBe(41);
  });

  it('changing the page size returns to page 1', () => {
    const fixture = setup('total', { pageNumber: 2, pageSize: 20 });
    const select = root(fixture).querySelector('select')!;
    select.value = '50';
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    expect(fixture.componentInstance.emitted.at(-1)).toEqual({ pageNumber: 1, pageSize: 50 });
  });

  it('shows the empty state of the grid when there are no rows and no filters', () => {
    const fixture = setup('total');
    fixture.componentInstance.page.set({ items: [], pageNumber: 1, pageSize: 20, totalItems: 0 });
    fixture.detectChanges();
    expect(root(fixture).textContent).toContain('Nothing here yet');
    expect(root(fixture).textContent).not.toContain('No results match');
  });

  it('says no results match when filters are active, and offers to clear them', () => {
    const fixture = setup('total');
    fixture.componentInstance.query.set({ pageNumber: 1, pageSize: 20, filters: { status: ['missing'] } });
    fixture.componentInstance.page.set({ items: [], pageNumber: 1, pageSize: 20, totalItems: 0 });
    fixture.detectChanges();
    expect(root(fixture).textContent).toContain('No results match these filters');
    click(fixture, button(fixture, 'Clear filters'));
    expect(fixture.componentInstance.emitted.at(-1)).toEqual({ pageNumber: 1, pageSize: 20, filters: {} });
  });

  it('removing a chip asks for page 1 without a cursor and without that filter', () => {
    const fixture = setup('total', { pageNumber: 2, pageSize: 20, next: 'c', filters: { status: ['failed', 'ok'] } });
    const remove = root(fixture).querySelector('button[aria-label="Remove filter Status: Failed"]') as HTMLButtonElement;
    expect(remove).not.toBeNull();
    expect(remove.tagName).toBe('BUTTON');
    click(fixture, remove);
    const emitted = fixture.componentInstance.emitted.at(-1)!;
    expect(emitted.pageNumber).toBe(1);
    expect('next' in emitted).toBe(false);
    expect(emitted.filters).toEqual({ status: ['ok'] });
    expect(emitted.pageSize).toBe(20);
    expect(root(fixture).querySelector('button[aria-label="Remove filter Status: Failed"]')).toBeNull();
  });

  it('offers Clear all only when more than one filter value is active', () => {
    const fixture = setup('total', { pageNumber: 1, pageSize: 20, filters: { status: ['failed'] } });
    expect(button(fixture, 'Clear all')).toBeUndefined();
    fixture.componentInstance.load({ pageNumber: 1, pageSize: 20, filters: { status: ['failed', 'ok'] } });
    fixture.detectChanges();
    click(fixture, button(fixture, 'Clear all'));
    expect(fixture.componentInstance.emitted.at(-1)).toEqual({ pageNumber: 1, pageSize: 20, filters: {} });
  });

  it('cycles a sortable header through ascending, descending and none, with aria-sort on the th', () => {
    const fixture = setup('total', { pageNumber: 2, pageSize: 20 });
    const header = () => root(fixture).querySelector('th')!;
    const sorter = () => header().querySelector('button') as HTMLButtonElement;
    expect(sorter().tagName).toBe('BUTTON');
    expect(header().getAttribute('aria-sort')).toBe('none');
    expect(root(fixture).querySelectorAll('th')[1].hasAttribute('aria-sort')).toBe(false);

    click(fixture, sorter());
    expect(fixture.componentInstance.emitted.at(-1)).toEqual({
      pageNumber: 1, pageSize: 20, sort: [{ field: 'id', direction: 'asc' }],
    });
    expect(header().getAttribute('aria-sort')).toBe('ascending');
    click(fixture, sorter());
    expect(header().getAttribute('aria-sort')).toBe('descending');
    click(fixture, sorter());
    expect(header().getAttribute('aria-sort')).toBe('none');
    expect(fixture.componentInstance.emitted.at(-1)!.sort).toEqual([]);
  });

  it('keeps the previous rows, dimmed and busy, while the next page loads', () => {
    const fixture = setup('total');
    fixture.componentInstance.loading.set(true);
    fixture.detectChanges();
    const table = root(fixture).querySelector('table')!;
    expect(table.getAttribute('aria-busy')).toBe('true');
    expect(rowCount(fixture)).toBe(20);
    expect(root(fixture).textContent).not.toContain('Loading…');
  });

  it('shows the Loading row when nothing is on screen yet', () => {
    const fixture = TestBed.createComponent(Host);
    fixture.componentInstance.loading.set(true);
    fixture.detectChanges();
    expect(root(fixture).textContent).toContain('Loading…');
    expect(root(fixture).querySelector('table')!.hasAttribute('aria-busy')).toBe(false);
  });

  it('shows an inline error with Try again, keeping the rows, and emits retry', () => {
    const fixture = setup('total');
    fixture.componentInstance.error.set('Could not load notifications.');
    fixture.detectChanges();
    expect(root(fixture).querySelector('[role="alert"]')?.textContent).toContain('Could not load notifications.');
    expect(rowCount(fixture)).toBe(20);
    click(fixture, button(fixture, 'Try again'));
    expect(fixture.componentInstance.retried).toBe(1);
  });
});

@Component({
  imports: [BDataGrid],
  template: `<b-data-grid [columns]="columns" [rows]="rows" />`,
})
class LegacyHost {
  readonly columns: BDataGridColumn[] = [{ key: 'id', label: 'ID' }, { key: 'status', label: 'Status' }];
  readonly rows = ALL.slice(0, 3);
}

describe('BDataGrid without a page', () => {
  it('renders as before: rows, plain headers, no footer, no chips', () => {
    const fixture = TestBed.createComponent(LegacyHost);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelectorAll('tbody tr').length).toBe(3);
    expect(root.querySelectorAll('thead button').length).toBe(0);
    expect(root.querySelector('thead th')!.hasAttribute('aria-sort')).toBe(false);
    expect(root.querySelector('.b-data-grid__footer')).toBeNull();
    expect(root.querySelector('.b-data-grid__filters')).toBeNull();
    expect(root.querySelector('table')!.hasAttribute('aria-busy')).toBe(false);
  });
});

describe('BDataGrid keyboard, loading and page size', () => {
  function render(query: ListQuery = { pageNumber: 1, pageSize: 20 }) {
    const fixture = TestBed.createComponent(Host);
    fixture.componentInstance.load(query);
    fixture.detectChanges();
    return fixture;
  }
  const rootOf = (fixture: ComponentFixture<Host>) => fixture.nativeElement as HTMLElement;

  it.each(['Enter', ' '])('emits rowClick when %j is pressed on a focused row, and keeps the page from scrolling', (key) => {
    const fixture = render();
    const row = rootOf(fixture).querySelector('tbody tr.b-data-grid__row')!;
    const event = new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true });
    row.dispatchEvent(event);
    expect(fixture.componentInstance.clicked).toEqual(['n01']);
    expect(event.defaultPrevented).toBe(true);
  });

  it('ignores Space typed in a control inside a row', () => {
    const fixture = render();
    const cell = rootOf(fixture).querySelector('tbody td')!;
    cell.dispatchEvent(new KeyboardEvent('keydown', { key: ' ', bubbles: true, cancelable: true }));
    expect(fixture.componentInstance.clicked).toEqual([]);
  });

  it('disables the pager and the page-size select while loading', () => {
    const fixture = render({ pageNumber: 2, pageSize: 20 });
    fixture.componentInstance.loading.set(true);
    fixture.detectChanges();
    const root = rootOf(fixture);
    expect(Array.from(root.querySelectorAll<HTMLButtonElement>('.b-data-grid__pager button')).every((b) => b.disabled)).toBe(true);
    expect(root.querySelector<HTMLSelectElement>('.b-data-grid__page-size select')!.disabled).toBe(true);
  });

  it('keeps the page-size select when a larger size leaves a single page, so it can be undone', () => {
    const fixture = render({ pageNumber: 1, pageSize: 100 });
    expect(rootOf(fixture).querySelector('.b-data-grid__page-size select')).not.toBeNull();
  });

  it('keeps one chip per filter value even when two labels are equal', () => {
    const fixture = render({ pageNumber: 1, pageSize: 20, filters: { status: ['failed', 'ok'] } });
    expect(rootOf(fixture).querySelectorAll('.b-data-grid__chip').length).toBe(2);
  });
});
