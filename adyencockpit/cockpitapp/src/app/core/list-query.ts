import { PageQuery, pageParams } from './page.types';

export type SortDirection = 'asc' | 'desc';

export interface SortOrder {
  field: string;
  direction: SortDirection;
}

/**
 * What a listing request may carry: the paging fields of AD-981 plus sort and filters. The query is
 * plain data owned by the page that shows the list; the helpers below return new queries and never
 * modify their argument.
 */
export interface ListQuery extends PageQuery {
  sort?: SortOrder[];
  /** Filter key to the selected values; several values of one key are repeated parameters. */
  filters?: Record<string, string[]>;
}

/** Parameter names the paging and sorting fields use; a filter may not take them over. */
const RESERVED_KEYS: readonly string[] = ['pageNumber', 'pageSize', 'next', 'sort'];

function assertFilterKey(key: string): void {
  if (RESERVED_KEYS.includes(key)) {
    throw new Error(`Filter key "${key}" is reserved for paging and sorting`);
  }
}

/**
 * HTTP query parameters for a list route. `sort` becomes a repeated parameter with `<field>,asc|desc`
 * values in order; each filter value is a repeated plain parameter. Accepted by HttpClient as `params`.
 * The encoding is AD-981's `pageParams`; this only refuses a reserved filter key loudly instead of
 * letting `pageParams` drop it.
 */
export function listParams(query: ListQuery): Record<string, string | string[]> {
  Object.keys(query.filters ?? {}).forEach(assertFilterKey);
  return pageParams(query);
}

/** The query with a new sort or filter state: back to page 1, no cursor, page size kept. */
function restarted(query: ListQuery, change: Pick<ListQuery, 'sort' | 'filters'>): ListQuery {
  const { next: _next, pageNumber: _pageNumber, ...rest } = query;
  return { ...rest, ...change, pageNumber: 1 };
}

/**
 * Cycles one column: none, ascending, descending, none. Without `additive` the column replaces any
 * other sort; with it the other columns stay and this one keeps its place in the order.
 */
export function toggleSort(query: ListQuery, field: string, additive = false): ListQuery {
  const current = query.sort ?? [];
  const existing = current.find((order) => order.field === field);
  const direction: SortDirection | null = !existing ? 'asc' : existing.direction === 'asc' ? 'desc' : null;
  let sort: SortOrder[];
  if (!additive) {
    sort = direction ? [{ field, direction }] : [];
  } else if (!existing) {
    sort = [...current, { field, direction: 'asc' }];
  } else {
    sort = direction
      ? current.map((order) => (order.field === field ? { field, direction } : order))
      : current.filter((order) => order.field !== field);
  }
  return restarted(query, { sort });
}

export function withFilter(query: ListQuery, key: string, value: string): ListQuery {
  assertFilterKey(key);
  const filters = { ...(query.filters ?? {}) };
  const values = filters[key] ?? [];
  filters[key] = values.includes(value) ? [...values] : [...values, value];
  return restarted(query, { filters });
}

export function withoutFilter(query: ListQuery, key: string, value: string): ListQuery {
  const filters = { ...(query.filters ?? {}) };
  const values = (filters[key] ?? []).filter((candidate) => candidate !== value);
  if (values.length > 0) {
    filters[key] = values;
  } else {
    delete filters[key];
  }
  return restarted(query, { filters });
}

export function clearFilters(query: ListQuery): ListQuery {
  return restarted(query, { filters: {} });
}

/** Moves to another page of the same sort and filters; `next` is the cursor, if the backend gave one. */
export function toPage(query: ListQuery, pageNumber: number, next?: string): ListQuery {
  const { next: _next, ...rest } = query;
  return next ? { ...rest, pageNumber, next } : { ...rest, pageNumber };
}
