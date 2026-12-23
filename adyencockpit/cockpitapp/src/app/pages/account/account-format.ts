import { BStructuredListItem } from '../../bento';
import { ListQuery } from '../../core/list-query';

const PAGE_SIZES: readonly number[] = [10, 20, 50, 100];

/** None when every size would show the same single page. */
export function pageSizesFor(totalItems: number | undefined): readonly number[] {
  return totalItems !== undefined && totalItems <= PAGE_SIZES[0] ? [] : PAGE_SIZES;
}

/** Page 1 of the new filters, or the same query when they are already in force. */
export function withFilters(query: ListQuery, values: Record<string, string>): ListQuery {
  const filters: Record<string, string[]> = {};
  for (const [name, value] of Object.entries(values)) {
    if (value.trim() !== '') {
      filters[name] = [value.trim()];
    }
  }
  return sameFilters(query.filters, filters) ? query : { pageNumber: 1, pageSize: query.pageSize, filters };
}

export function present(items: readonly { label: string; value: string | null | undefined }[]): BStructuredListItem[] {
  return items.filter((item) => typeof item.value === 'string' && item.value.trim() !== '');
}

export function sameFilters(a: Record<string, string[]> | undefined, b: Record<string, string[]> | undefined): boolean {
  const norm = (f: Record<string, string[]> | undefined): string =>
    JSON.stringify(Object.entries(f ?? {}).sort(([x], [y]) => x.localeCompare(y)));
  return norm(a) === norm(b);
}

export function yesNo(value: boolean | undefined): string {
  return value === undefined ? '' : value ? 'Yes' : 'No';
}

export function listOf(values: readonly string[] | undefined): string {
  return values && values.length > 0 ? values.join(', ') : '';
}
