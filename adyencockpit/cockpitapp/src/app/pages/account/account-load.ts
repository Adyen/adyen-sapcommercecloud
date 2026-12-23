import { Injector, Signal, assertInInjectionContext, inject } from '@angular/core';
import { toObservable, toSignal } from '@angular/core/rxjs-interop';
import { Observable, catchError, concat, map, of, scan, switchMap } from 'rxjs';

import { ApiError } from '../../core/api-error';
import { toApiError } from '../../core/api-error-handling';
import { BTagColor } from '../../bento';

/** What a page shows of one load: data once it arrived, the error envelope when it failed. */
export interface Loaded<T> {
  loading: boolean;
  /** Kept while the next load runs, so a grid can dim the page it shows instead of blanking it. */
  data: T | null;
  error: ApiError | null;
}

/**
 * Loads again whenever `key` changes; a newer key abandons the request still running for the older one.
 * Must be called where `inject` works (a field initialiser).
 *
 * `identity` names what is being read (the store and the merchant, say). When it changes the data of the
 * previous identity is dropped at once, so the page never shows one merchant under another one's address; a
 * change of page, filter or a reload keeps it until the new answer arrives.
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

/** Adyen's status text decides the colour; an unknown status is grey, never rewritten. */
export function statusColor(status: string | undefined): BTagColor {
  switch (status?.trim().toLowerCase()) {
    case 'active':
      return 'green';
    case 'closed':
    case 'inactive':
    case 'suspended':
      return 'red';
    case 'pending':
    case 'preactive':
    case 'inactivewithaccountholder':
      return 'orange';
    default:
      return 'grey';
  }
}
