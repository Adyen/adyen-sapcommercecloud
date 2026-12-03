/** One page of a listing; the same shape as the backend's com.adyen.cockpit.api.page.Page (ADR 0002). */
export interface Page<T> {
  items: T[];
  pageNumber: number;
  pageSize: number;
  totalItems?: number;
  next?: string;
}

export type SortDirection = 'asc' | 'desc';

/** One sort key; sent as `sort=<field>,<direction>`. */
export interface SortSpec {
  field: string;
  direction: SortDirection;
}

/**
 * What a list request may carry; names match the backend's query parameters (see ListQuery).
 *
 * `sort` is one key per entry, in priority order. `filters` maps a field to its values; several values are sent
 * as the repeated parameter (`status=stuck&status=failed`).
 *
 * Client rule: changing the sort or any filter restarts the listing, so the caller sets `pageNumber` to 1 and
 * drops `next` (a cursor of the previous listing means nothing for the new one). The server does not do it.
 */
export interface PageQuery {
  pageNumber?: number;
  pageSize?: number;
  next?: string;
  sort?: SortSpec[];
  filters?: Record<string, string[]>;
}

/** Names the backend reserves for paging and sort; a filter of this name would overwrite them. */
const RESERVED_PARAMS = ['pageNumber', 'pageSize', 'next', 'sort'];

/**
 * Query parameters for a list route: only the fields that are set, `next` passed back unchanged. A repeated
 * parameter (sort keys, several filter values) becomes an array; empty arrays and blank values are skipped.
 */
export function pageParams(query: PageQuery): Record<string, string | string[]> {
  const params: Record<string, string | string[]> = {};
  if (query.pageNumber !== undefined) {
    params['pageNumber'] = String(query.pageNumber);
  }
  if (query.pageSize !== undefined) {
    params['pageSize'] = String(query.pageSize);
  }
  if (query.next) {
    params['next'] = query.next;
  }
  const sort = (query.sort ?? []).filter((s) => s.field.trim()).map((s) => `${s.field.trim()},${s.direction}`);
  if (sort.length > 0) {
    params['sort'] = sort;
  }
  for (const [name, values] of Object.entries(query.filters ?? {})) {
    if (RESERVED_PARAMS.includes(name)) {
      continue;
    }
    const kept = values.map((v) => v.trim()).filter((v) => v);
    if (kept.length > 0) {
      params[name] = kept;
    }
  }
  return params;
}
