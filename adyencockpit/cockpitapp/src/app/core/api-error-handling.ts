import { HttpErrorResponse } from '@angular/common/http';

import { ApiError, ConcurrentModificationDetails } from './api-error';

export const CORRELATION_ID_HEADER = 'X-Correlation-Id';
export const GENERIC_ERROR_MESSAGE = 'Something went wrong. Try again, and quote the reference if it keeps happening.';

function isEnvelope(body: unknown): body is ApiError {
  if (typeof body !== 'object' || body === null) {
    return false;
  }
  const candidate = body as Record<string, unknown>;
  return typeof candidate['code'] === 'string' && typeof candidate['message'] === 'string';
}

/**
 * The error envelope of a failed cockpit call. Anything else (a network failure, a proxy's HTML page,
 * a thrown Error) becomes an UNKNOWN error that still carries the correlation id when the response had one.
 */
export function toApiError(error: unknown): ApiError {
  const headerId = error instanceof HttpErrorResponse ? (error.headers?.get(CORRELATION_ID_HEADER) ?? '') : '';
  if (error instanceof HttpErrorResponse && isEnvelope(error.error)) {
    const envelope = error.error;
    return { ...envelope, correlationId: envelope.correlationId || headerId };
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
