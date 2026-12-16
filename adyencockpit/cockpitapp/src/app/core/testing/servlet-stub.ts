import { HttpErrorResponse, HttpEvent, HttpHeaders, HttpInterceptorFn, HttpResponse } from '@angular/common/http';
import { Observable, of, throwError } from 'rxjs';

import { ApiError } from '../api-error';

/**
 * A stand-in for a dangerous route of AdyenCockpitApiServlet (AD-981), applying exactly the two checks
 * the servlet applies before the route runs and answering with the same envelope:
 *  - `confirmation` missing or not an object: 400 CONFIRMATION_REQUIRED, field `confirmation`;
 *  - `confirmation.reason` missing, not text or blank: 400 REASON_REQUIRED, field `confirmation.reason`.
 * `confirmation.storeName` is reserved on the server and is not checked here either.
 */
export const dangerousRouteStub: HttpInterceptorFn = (request): Observable<HttpEvent<unknown>> => {
  const body = request.body as { confirmation?: unknown } | null;
  const confirmation = body && typeof body === 'object' ? body.confirmation : undefined;
  if (typeof confirmation !== 'object' || confirmation === null || Array.isArray(confirmation)) {
    return refuse(400, { code: 'CONFIRMATION_REQUIRED', message: 'Confirm this action to continue.', field: 'confirmation' });
  }
  const reason = (confirmation as { reason?: unknown }).reason;
  if (typeof reason !== 'string' || reason.trim() === '') {
    return refuse(400, { code: 'REASON_REQUIRED', message: 'Give a reason for this action.', field: 'confirmation.reason' });
  }
  return of(new HttpResponse({ status: 200, body: { done: true } }));
};

function refuse(status: number, partial: Omit<ApiError, 'correlationId'>): Observable<never> {
  const correlationId = 'stub-correlation-1';
  return throwError(
    () =>
      new HttpErrorResponse({
        status,
        error: { ...partial, correlationId } satisfies ApiError,
        headers: new HttpHeaders({ 'X-Correlation-Id': correlationId }),
      }),
  );
}
