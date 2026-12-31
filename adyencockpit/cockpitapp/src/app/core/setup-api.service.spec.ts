import { HttpErrorResponse } from '@angular/common/http';

import { ACCESS_ERROR_MESSAGES } from './api-error-handling';
import { describeFailure } from './setup-api.service';

describe('describeFailure', () => {
  const ended = 'Your Backoffice session has ended. Reload the page and sign in again.';

  it('explains an ended session for a 401 and for the login page answered with 200', () => {
    expect(describeFailure(new HttpErrorResponse({ status: 401 }))).toBe(ended);
    expect(describeFailure(new HttpErrorResponse({ status: 200, error: { text: '<html>login</html>' } }))).toBe(ended);
  });

  it('prefers the message the server sent', () => {
    expect(describeFailure(new HttpErrorResponse({ status: 401, error: { message: 'Key rejected' } }))).toBe('Key rejected');
  });

  it('uses the cockpit text for an access refusal, not the server wording', () => {
    const err = new HttpErrorResponse({ status: 403, error: { code: 'ORIGIN_ALLOWLIST_EMPTY', message: 'server text' } });
    expect(describeFailure(err)).toBe(ACCESS_ERROR_MESSAGES['ORIGIN_ALLOWLIST_EMPTY']);
  });

  it('keeps the messages for an unreachable server, another status and a non-HTTP error', () => {
    expect(describeFailure(new HttpErrorResponse({ status: 0 }))).toBe('The request did not reach SAP Commerce.');
    expect(describeFailure(new HttpErrorResponse({ status: 500 }))).toBe('SAP Commerce answered 500.');
    expect(describeFailure(new Error('x'))).toBe('An unexpected error occurred.');
  });
});
