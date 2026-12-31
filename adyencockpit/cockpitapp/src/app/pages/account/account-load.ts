import { Injector, Signal, assertInInjectionContext, inject } from '@angular/core';
import { toObservable, toSignal } from '@angular/core/rxjs-interop';
import { Observable, catchError, concat, map, of, scan, switchMap } from 'rxjs';

import { ApiError } from '../../core/api-error';
import { toApiError } from '../../core/api-error-handling';
import { BTagColor } from '../../bento';

export interface Loaded<T> {
  loading: boolean;
  /** Kept while the next load runs, so the grid dims instead of going blank. */
  data: T | null;
  error: ApiError | null;
}

/**
 * Loads again whenever `key` changes and drops the request still running. When `identity` changes too (another
 * store or merchant), the old data is cleared at once. Needs an injection context.
 */
export function loadOnChange<K, T>(
  key: Signal<K>,
  fetch: (key: K) => Observable<T>,
  identity: (key: K) => unknown = () => null,
): Signal<Loaded<T>> {
  assertInInjectionContext(loadOnChange);
  const injector = inject(Injector);
  const initial: Loaded<T> = { loading: true, data: null, error: null };
  let lastIdentity: string | undefined;
  const state$ = toObservable(key, { injector }).pipe(
    switchMap((k) => {
      const id = JSON.stringify(identity(k));
      const changed = lastIdentity !== undefined && id !== lastIdentity;
      lastIdentity = id;
      return concat(
        of<Partial<Loaded<T>>>(changed ? { loading: true, data: null, error: null } : { loading: true, error: null }),
        fetch(k).pipe(
          map((data): Partial<Loaded<T>> => ({ loading: false, data, error: null })),
          catchError((err: unknown) => of<Partial<Loaded<T>>>({ loading: false, data: null, error: toApiError(err) })),
        ),
      );
    }),
    scan((state, patch) => ({ ...state, ...patch }), initial),
  );
  return toSignal(state$, { initialValue: initial });
}

export function statusColor(status: string | undefined): BTagColor {
  switch (status?.trim().toLowerCase()) {
    case 'active':
      return 'green';
    case 'closed':
    case 'inactive':
      return 'red';
    case 'preactive':
    case 'inactivewithmodifications':
      return 'orange';
    default:
      return 'grey';
  }
}
