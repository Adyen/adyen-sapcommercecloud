import { HttpErrorResponse, HttpHeaders } from '@angular/common/http';

import { ApiError } from './api-error';
import { ACCESS_ERROR_MESSAGES, GENERIC_ERROR_MESSAGE, SESSION_ENDED_CODE, SESSION_ENDED_MESSAGE, isConcurrentModification, isSessionEnded, toApiError } from './api-error-handling';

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

describe('ended Backoffice session', () => {
  const loginPage = new HttpErrorResponse({
    status: 200,
    error: { error: new SyntaxError('Unexpected token <'), text: '<!DOCTYPE html><html>login</html>' },
    headers: new HttpHeaders({ 'X-Correlation-Id': 'gw-1' }),
  });

  it('is recognised from a 401, from a 200 whose body failed to parse, and from HTML text', () => {
    expect(isSessionEnded(new HttpErrorResponse({ status: 401 }))).toBe(true);
    expect(isSessionEnded(loginPage)).toBe(true);
    expect(isSessionEnded(new HttpErrorResponse({ status: 500, error: 'boom' }))).toBe(false);
    expect(isSessionEnded(new HttpErrorResponse({ status: 0 }))).toBe(false);
  });

  it('does not read a 200 with plain non-JSON text as an ended session, nor an HTML 502 body', () => {
    const plain = new HttpErrorResponse({ status: 200, error: { error: new SyntaxError('bad json'), text: 'OK' } });
    expect(toApiError(plain).code).toBe('UNKNOWN');
    expect(toApiError(new HttpErrorResponse({ status: 502, error: '<html>Bad gateway</html>' })).code).toBe('UNKNOWN');
    // The lenient check used for setup messages is unchanged.
    expect(isSessionEnded(plain)).toBe(true);
  });

  it('maps a 401 to a SESSION_ENDED error with the correlation id', () => {
    const error = new HttpErrorResponse({ status: 401, headers: new HttpHeaders({ 'X-Correlation-Id': 'c-9' }) });
    expect(toApiError(error)).toEqual({ code: SESSION_ENDED_CODE, message: SESSION_ENDED_MESSAGE, correlationId: 'c-9' });
  });

  it('maps the login page answered with 200 to SESSION_ENDED', () => {
    expect(toApiError(loginPage)).toEqual({ code: 'SESSION_ENDED', message: SESSION_ENDED_MESSAGE, correlationId: 'gw-1' });
  });

  it('keeps the error envelope when the server sent one with the 401', () => {
    const envelope: ApiError = { code: 'FORBIDDEN', message: 'No.', correlationId: 'x' };
    expect(toApiError(new HttpErrorResponse({ status: 401, error: envelope })).code).toBe('FORBIDDEN');
  });
});

describe('access error codes', () => {
  const codes: [string, number][] = [
    ['PERMISSION_DENIED', 403],
    ['CROSS_SITE_REQUEST', 403],
    ['ORIGIN_NOT_ALLOWED', 403],
    ['STORE_NOT_ASSIGNED', 403],
    ['ORIGIN_ALLOWLIST_EMPTY', 403],
    ['LIVE_STORE_ADMIN_ONLY', 403],
    ['UNAUTHENTICATED', 401],
    ['UNKNOWN_STORE', 404],
  ];

  it.each(codes)('shows the cockpit text for %s and keeps the code and reference', (code, status) => {
    const error = new HttpErrorResponse({
      status,
      error: { code, message: 'server text', correlationId: 'c-9' },
    });
    const result = toApiError(error);
    expect(result.code).toBe(code);
    expect(result.correlationId).toBe('c-9');
    expect(result.message).toBe(ACCESS_ERROR_MESSAGES[code]);
    expect(result.message).not.toBe('server text');
  });

  it('leaves other codes with the server text', () => {
    const error = new HttpErrorResponse({ status: 400, error: { code: 'INVALID_REQUEST', message: 'Bad value.', correlationId: '' } });
    expect(toApiError(error).message).toBe('Bad value.');
  });
});
