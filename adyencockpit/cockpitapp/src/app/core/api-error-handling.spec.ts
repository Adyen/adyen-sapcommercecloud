import { HttpErrorResponse, HttpHeaders } from '@angular/common/http';

import { ApiError } from './api-error';
import { GENERIC_ERROR_MESSAGE, isConcurrentModification, toApiError } from './api-error-handling';

describe('toApiError', () => {
  it('returns the envelope of a failed response', () => {
    const envelope: ApiError = { code: 'INVALID_REQUEST', message: 'Bad value.', field: 'a.b', correlationId: 'c-1' };
    expect(toApiError(new HttpErrorResponse({ status: 400, error: envelope }))).toEqual(envelope);
  });

  it('takes the correlation id from the header when the body has none', () => {
    const error = new HttpErrorResponse({
      status: 400,
      error: { code: 'X', message: 'm', correlationId: '' },
      headers: new HttpHeaders({ 'X-Correlation-Id': 'from-header' }),
    });
    expect(toApiError(error).correlationId).toBe('from-header');
  });

  it('synthesises an UNKNOWN error from a response that is not the envelope, keeping the header id', () => {
    const error = new HttpErrorResponse({
      status: 502,
      error: '<html>Bad gateway</html>',
      headers: new HttpHeaders({ 'X-Correlation-Id': 'gw-7' }),
    });
    expect(toApiError(error)).toEqual({ code: 'UNKNOWN', message: GENERIC_ERROR_MESSAGE, correlationId: 'gw-7' });
  });

  it('synthesises an UNKNOWN error with an empty reference for anything else', () => {
    expect(toApiError(new Error('boom'))).toEqual({ code: 'UNKNOWN', message: GENERIC_ERROR_MESSAGE, correlationId: '' });
    expect(toApiError(null).code).toBe('UNKNOWN');
  });
});

describe('isConcurrentModification', () => {
  const base = { message: 'm', correlationId: 'c' };

  it('needs the code and both details', () => {
    const details = { modifiedBy: 'a.nowak', modifiedAt: '2026-11-27T10:15:00Z' };
    expect(isConcurrentModification({ ...base, code: 'CONCURRENT_MODIFICATION', details })).toBe(true);
    expect(isConcurrentModification({ ...base, code: 'CONCURRENT_MODIFICATION' })).toBe(false);
    expect(isConcurrentModification({ ...base, code: 'CONCURRENT_MODIFICATION', details: { modifiedBy: 'a.nowak' } })).toBe(false);
    expect(isConcurrentModification({ ...base, code: 'OPERATION_IN_PROGRESS', details })).toBe(false);
  });
});
