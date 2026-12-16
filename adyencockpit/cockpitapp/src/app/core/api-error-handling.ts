import { HttpErrorResponse } from '@angular/common/http';

import { ApiError, ConcurrentModificationDetails } from './api-error';

export const CORRELATION_ID_HEADER = 'X-Correlation-Id';
export const GENERIC_ERROR_MESSAGE = 'Something went wrong. Try again, and quote the reference if it keeps happening.';

/** Client-side code of an error that never came from the cockpit API: the Backoffice session has ended. */
export const SESSION_ENDED_CODE = 'SESSION_ENDED';
export const SESSION_ENDED_MESSAGE = 'Your Backoffice session has ended. Reload the page and sign in again.';

/**
 * An ended Backoffice session is answered with the login page. The browser follows that redirect and the
 * request then "succeeds" with HTML, which surfaces as a parse failure on a 200.
 */
export function isSessionEnded(err: HttpErrorResponse): boolean {
  if (err.status === 401) {
    return true;
  }
  const text = err.error && typeof err.error === 'object' && 'text' in err.error ? String((err.error as { text: unknown }).text) : '';
  return err.status === 200 || text.trimStart().startsWith('<');
}

/**
 * The strict variant for classifying an error: a 401, or an HTML page (the login page) where JSON was expected.
 * A 200 with plain non-JSON text is not a reason to tell the user to sign in again.
 */
export function isLoginPageResponse(err: HttpErrorResponse): boolean {
  if (err.status === 401) {
    return true;
  }
  const text = err.error && typeof err.error === 'object' && 'text' in err.error ? String((err.error as { text: unknown }).text) : '';
  return text.trimStart().startsWith('<');
}

function isEnvelope(body: unknown): body is ApiError {
  if (typeof body !== 'object' || body === null) {
    return false;
  }
  const candidate = body as Record<string, unknown>;
  return typeof candidate['code'] === 'string' && typeof candidate['message'] === 'string';
}

/**
 * The error envelope of a failed cockpit call. An ended Backoffice session becomes SESSION_ENDED. Anything
 * else (a network failure, a thrown Error) becomes an UNKNOWN error that still carries the correlation id
 * when the response had one.
 */
export function toApiError(error: unknown): ApiError {
  const headerId = error instanceof HttpErrorResponse ? (error.headers?.get(CORRELATION_ID_HEADER) ?? '') : '';
  if (error instanceof HttpErrorResponse && isEnvelope(error.error)) {
    const envelope = error.error;
    return { ...envelope, correlationId: envelope.correlationId || headerId };
  }
  if (error instanceof HttpErrorResponse && isLoginPageResponse(error)) {
    return { code: SESSION_ENDED_CODE, message: SESSION_ENDED_MESSAGE, correlationId: headerId };
  }
  return { code: 'UNKNOWN', message: GENERIC_ERROR_MESSAGE, correlationId: headerId };
}

export type ConcurrentModificationError = ApiError & { details: ConcurrentModificationDetails };

export function isConcurrentModification(error: ApiError): error is ConcurrentModificationError {
  const details = error.details;
  return (
    error.code === 'CONCURRENT_MODIFICATION' &&
    !!details &&
    typeof details['modifiedBy'] === 'string' &&
    typeof details['modifiedAt'] === 'string'
  );
}
