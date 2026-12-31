import { Subject } from 'rxjs';
import { Router } from '@angular/router';
import { TestBed } from '@angular/core/testing';

import { AccountBackend, envelope } from './testing/account-backend';
import { button, choose, firstColumn, openPage, rows, settle, type, typeInto } from './testing/account-harness';
import { MerchantsPage, SEARCH_DEBOUNCE_MS } from './merchants.page';

describe('MerchantsPage', () => {
  let backend: AccountBackend;
  const URL = '/account/us/merchants';

  beforeEach(() => {
    backend = new AccountBackend();
  });

  it('shows a skeleton while the first page loads', async () => {
    backend.gate = new Subject<void>();
    const opened = await openPage(backend, URL, MerchantsPage);

    expect(opened.root.querySelector('b-skeleton')).not.toBeNull();
    expect(opened.root.querySelector('table')).toBeNull();

    backend.gate.next();
    await settle(opened.harness);
    expect(opened.root.querySelector('b-skeleton')).toBeNull();
    expect(opened.root.querySelector('table')).not.toBeNull();
  });

  it('lists the first page of the named store with the six columns and Adyen\'s status as is', async () => {
    const { root } = await openPage(backend, URL, MerchantsPage);

    const request = backend.to(/account\/merchants$/)[0];
    expect(request.params.get('store')).toBe('us');
    expect(request.params.get('pageNumber')).toBe('1');
    expect(Array.from(root.querySelectorAll('th')).map((h) => h.textContent?.trim())).toEqual([
      'ID', 'Name', 'Status', 'City', 'Settlement currency', 'Website',
    ]);
    expect(rows(root).length).toBe(20);
    const first = rows(root)[0].querySelectorAll('td');
    expect(first[0].textContent?.trim()).toBe('StubMerchant01');
    expect(first[1].textContent?.trim()).toBe('Stub merchant 1');
    expect(first[2].querySelector('b-tag')?.textContent?.trim()).toBe('Active');
    expect(first[3].textContent?.trim()).toBe('Stub City');
    expect(first[4].textContent?.trim()).toBe('EUR');
    expect(first[5].textContent?.trim()).toBe('https://shop1.stub.example');
    expect(root.textContent).toContain('Page 1 of 3');
    expect(root.textContent).toContain('45 items');
  });

  it('pages through the account from the server', async () => {
    const opened = await openPage(backend, URL, MerchantsPage);

    button(opened.root, 'Next').click();
    await settle(opened.harness);

    expect(backend.to(/account\/merchants$/).at(-1)?.params.get('pageNumber')).toBe('2');
    expect(firstColumn(opened.root)[0]).toBe('StubMerchant21');
    expect(opened.root.textContent).toContain('Page 2 of 3');
  });

  it('finds a merchant that is not on the first page, and starts again at page 1', async () => {
    const opened = await openPage(backend, URL, MerchantsPage);
    button(opened.root, 'Next').click();
    await settle(opened.harness);

    await typeInto(opened, 'Search', 'needleville');

    const request = backend.to(/account\/merchants$/).at(-1)!;
    expect(request.params.get('q')).toBe('needleville');
    expect(request.params.get('pageNumber')).toBe('1');
    expect(firstColumn(opened.root)).toEqual(['StubMerchant41']);
  });

  it('lets an account that fits one page of 20 be split into pages of 10, and searches beyond the first', async () => {
    backend.merchants = backend.merchants.slice(0, 14);
    const opened = await openPage(backend, URL, MerchantsPage);
    expect(rows(opened.root).length).toBe(14);

    const select = opened.root.querySelector('.b-data-grid__page-size select') as HTMLSelectElement;
    expect(select).not.toBeNull();
    expect(select.value).toBe('20');
    select.value = '10';
    select.dispatchEvent(new Event('change'));
    await settle(opened.harness);

    expect(backend.to(/account\/merchants$/).at(-1)?.params.get('pageSize')).toBe('10');
    expect(opened.root.textContent).toContain('Page 1 of 2');
    expect(firstColumn(opened.root)).not.toContain('StubMerchant14');

    await typeInto(opened, 'Search', 'merchant14');

    expect(firstColumn(opened.root)).toEqual(['StubMerchant14']);
  });

  it('starts again at page 1 with empty fields when the address names another store', async () => {
    const opened = await openPage(backend, URL, MerchantsPage);
    await typeInto(opened, 'Search', 'stub');
    button(opened.root, 'Next').click();
    await settle(opened.harness);
    expect(backend.to(/account\/merchants$/).at(-1)?.params.get('pageNumber')).toBe('2');

    await opened.harness.navigateByUrl('/account/eu/merchants', MerchantsPage);
    await settle(opened.harness);

    const request = backend.to(/account\/merchants$/).at(-1)!;
    expect(request.params.get('store')).toBe('eu');
    expect(request.params.get('pageNumber')).toBe('1');
    expect(request.params.has('q')).toBe(false);
    expect((opened.root.querySelector('input') as HTMLInputElement).value).toBe('');
    expect(firstColumn(opened.root)[0]).toBe('StubMerchant01');
  });

  it('does not apply text typed for the previous store to the next one', async () => {
    const opened = await openPage(backend, URL, MerchantsPage);
    const input = opened.root.querySelector('input') as HTMLInputElement;
    input.value = 'needle';
    input.dispatchEvent(new Event('input'));

    await opened.harness.navigateByUrl('/account/eu/merchants', MerchantsPage);
    await new Promise((resolve) => setTimeout(resolve, SEARCH_DEBOUNCE_MS + 60));
    await settle(opened.harness);

    expect(backend.to(/account\/merchants$/).filter((r) => r.params.has('q'))).toEqual([]);
  });

  it('keeps the page on screen, dimmed, while the next page loads', async () => {
    const opened = await openPage(backend, URL, MerchantsPage);
    backend.gate = new Subject<void>();

    button(opened.root, 'Next').click();
    for (let i = 0; i < 4; i++) {
      opened.harness.detectChanges();
      await new Promise((resolve) => setTimeout(resolve, 0));
    }

    expect(firstColumn(opened.root)[0]).toBe('StubMerchant01');
    expect(opened.root.querySelector('b-skeleton')).toBeNull();
    backend.gate.next();
    await settle(opened.harness);
    expect(firstColumn(opened.root)[0]).toBe('StubMerchant21');
  });

  it('keeps what is being typed when the page changes before the typing pauses', async () => {
    const opened = await openPage(backend, URL, MerchantsPage);
    const input = opened.root.querySelector('input') as HTMLInputElement;
    input.value = 'needle';
    input.dispatchEvent(new Event('input'));

    button(opened.root, 'Next').click();
    await settle(opened.harness);

    expect(input.value).toBe('needle');
    await new Promise((resolve) => setTimeout(resolve, SEARCH_DEBOUNCE_MS + 60));
    await settle(opened.harness);
    expect(backend.to(/account\/merchants$/).at(-1)?.params.get('q')).toBe('needle');
    expect(input.value).toBe('needle');
  });

  it('does not go back to page 1 when the debounced text is the filter already in force', async () => {
    const opened = await openPage(backend, URL, MerchantsPage);
    await typeInto(opened, 'Search', 'stub');
    button(opened.root, 'Next').click();
    await settle(opened.harness);
    const before = backend.to(/account\/merchants$/).length;

    await typeInto(opened, 'Search', 'stub');

    expect(backend.to(/account\/merchants$/).length).toBe(before);
    expect(firstColumn(opened.root)[0]).toBe('StubMerchant21');
  });

  it('sends one request for a burst of typing', async () => {
    const opened = await openPage(backend, URL, MerchantsPage);
    const before = backend.to(/account\/merchants$/).length;
    const input = opened.root.querySelector('input') as HTMLInputElement;

    for (const text of ['n', 'ne', 'nee']) {
      input.value = text;
      input.dispatchEvent(new Event('input'));
    }
    await typeInto(opened, 'Search', 'needle');

    expect(backend.to(/account\/merchants$/).length).toBe(before + 1);
  });

  it('filters by status on the whole account', async () => {
    const opened = await openPage(backend, URL, MerchantsPage);

    await choose(opened, 'Status', 'Closed');

    expect(backend.to(/account\/merchants$/).at(-1)?.params.get('status')).toBe('Closed');
    expect(firstColumn(opened.root)).toEqual(['StubMerchant10', 'StubMerchant20', 'StubMerchant30', 'StubMerchant40']);
  });

  it('warns that a search covers the first merchants only when the backend hit its limit', async () => {
    backend.truncated = { reason: 'LIMIT', scanLimit: 1000 };
    const opened = await openPage(backend, URL, MerchantsPage);
    await typeInto(opened, 'Search', 'stub');
    const { root } = opened;

    expect(root.querySelector('b-alert')?.textContent).toContain('Search covers the first 1000 merchants only.');
  });

  it('warns that results may be incomplete when the search ran out of time', async () => {
    backend.truncated = { reason: 'TIME', scanLimit: 1000 };
    const opened = await openPage(backend, URL, MerchantsPage);
    await typeInto(opened, 'Search', 'stub');
    const { root } = opened;

    const text = root.querySelector('b-alert')?.textContent ?? '';
    expect(text).toContain('Search stopped before the whole account was read; results may be incomplete.');
    expect(text).not.toContain('first 1000');
  });

  it('says that Adyen stopped answering when that cut the search short', async () => {
    backend.truncated = { reason: 'PROVIDER', scanLimit: 1000 };
    const opened = await openPage(backend, URL, MerchantsPage);
    await typeInto(opened, 'Search', 'stub');

    expect(opened.root.querySelector('b-alert')?.textContent).toContain('Adyen stopped answering');
  });

  it('shows no truncation warning for a complete answer', async () => {
    const { root } = await openPage(backend, URL, MerchantsPage);

    expect(root.textContent).not.toContain('Search covers');
    expect(root.textContent).not.toContain('Search stopped');
    expect(root.querySelector('b-alert')).toBeNull();
  });

  it('tells a merchant-level key that a company-level key shows every merchant account', async () => {
    backend.merchants = backend.merchants.slice(0, 1);
    const { root } = await openPage(backend, URL, MerchantsPage);

    expect(root.querySelector('b-alert')?.textContent).toContain('company-level Management API key shows all merchant accounts');
  });

  it('does not show that note when a search found one merchant among many', async () => {
    const opened = await openPage(backend, URL, MerchantsPage);

    await typeInto(opened, 'Search', 'needleville');

    expect(opened.root.textContent).not.toContain('company-level');
  });

  it('does not claim one merchant account while the list without the removed filter is loading', async () => {
    const opened = await openPage(backend, URL, MerchantsPage);
    await typeInto(opened, 'Search', 'needleville');
    backend.gate = new Subject<void>();

    (opened.root.querySelector('.b-data-grid__chip-remove') as HTMLButtonElement).click();
    for (let i = 0; i < 4; i++) {
      opened.harness.detectChanges();
      await new Promise((resolve) => setTimeout(resolve, 0));
    }

    expect(opened.root.textContent).not.toContain('company-level');
    backend.gate.next();
    await settle(opened.harness);
  });

  it('offers Adyen\'s five statuses and Any', async () => {
    const { root } = await openPage(backend, URL, MerchantsPage);

    expect(Array.from(root.querySelectorAll('b-select option')).map((o) => o.textContent?.trim())).toEqual([
      'Any', 'PreActive', 'Active', 'InactiveWithModifications', 'Inactive', 'Closed',
    ]);
  });

  it('applies a chosen status at once, and Any removes it', async () => {
    const opened = await openPage(backend, URL, MerchantsPage);

    await choose(opened, 'Status', 'Closed');
    expect(backend.to(/account\/merchants$/).at(-1)?.params.get('status')).toBe('Closed');
    await choose(opened, 'Status', '');

    expect(backend.to(/account\/merchants$/).at(-1)?.params.has('status')).toBe(false);
  });

  it('searches from two characters up and says so', async () => {
    const opened = await openPage(backend, URL, MerchantsPage);
    expect((opened.root.querySelector('b-input-field input') as HTMLInputElement).placeholder).toContain('at least 2 characters');
    const before = backend.to(/account\/merchants$/).length;

    await typeInto(opened, 'Search', 'n');
    expect(backend.to(/account\/merchants$/).length).toBe(before);

    await typeInto(opened, 'Search', 'ne');
    expect(backend.to(/account\/merchants$/).at(-1)?.params.get('q')).toBe('ne');

    await typeInto(opened, 'Search', 'n');
    expect(backend.to(/account\/merchants$/).at(-1)?.params.has('q')).toBe(false);
    expect((opened.root.querySelector('b-input-field input') as HTMLInputElement).value).toBe('n');
  });

  it('keeps one typed character out of a status choice', async () => {
    const opened = await openPage(backend, URL, MerchantsPage);
    type(opened.root, 'Search', 'n');

    await choose(opened, 'Status', 'Closed');

    expect(backend.to(/account\/merchants$/).at(-1)?.params.has('q')).toBe(false);
  });

  it('puts the error box below the filters', async () => {
    backend.failure = { status: 502, body: envelope('PROVIDER_FORBIDDEN', 'No.', 'c') };
    const { root } = await openPage(backend, URL, MerchantsPage);

    const filters = root.querySelector('.filters')!;
    const error = root.querySelector('adyen-account-error')!;
    expect(filters.compareDocumentPosition(error) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it('offers no page size for ten merchants or fewer', async () => {
    backend.merchants = backend.merchants.slice(0, 10);
    const { root } = await openPage(backend, URL, MerchantsPage);

    expect(rows(root).length).toBe(10);
    expect(root.querySelector('.b-data-grid__page-size')).toBeNull();
  });

  it('opens the details of the clicked merchant', async () => {
    const { root, harness } = await openPage(backend, URL, MerchantsPage);

    rows(root)[2].click();
    await settle(harness);

    expect(TestBed.inject(Router).url).toBe('/account/us/merchants/StubMerchant03');
  });

  it('shows an empty state for an account with no merchants', async () => {
    backend.merchants = [];
    const { root } = await openPage(backend, URL, MerchantsPage);

    expect(root.textContent).toContain('No merchant accounts');
  });

  it('shows the message and the correlation id of a refused request, and no table', async () => {
    backend.failure = {
      status: 502,
      body: envelope('PROVIDER_FORBIDDEN', 'This store\'s Management API key may not read the merchant accounts.', 'corr-77'),
    };
    const { root } = await openPage(backend, URL, MerchantsPage);

    expect(root.querySelector('adyen-account-error')?.textContent).toContain('may not read the merchant accounts');
    expect(root.querySelector('adyen-account-error')?.textContent).toContain('corr-77');
    expect(root.querySelector('table')).toBeNull();
  });

  it('takes the correlation id from the header when the body has none', async () => {
    backend.failure = { status: 502, body: { code: 'PROVIDER_NOT_FOUND', message: 'Adyen does not know this.', correlationId: '' }, correlationId: 'hdr-5' };
    const { root } = await openPage(backend, URL, MerchantsPage);

    expect(root.querySelector('adyen-account-error')?.textContent).toContain('hdr-5');
  });

  it('loads again when the error state is retried', async () => {
    backend.failure = { status: 502, body: envelope('PROVIDER_UNAUTHORISED', 'Key not accepted.', 'corr-1') };
    const opened = await openPage(backend, URL, MerchantsPage);

    backend.failure = null;
    button(opened.root, 'Try again').click();
    await settle(opened.harness);

    expect(opened.root.querySelector('adyen-account-error')).toBeNull();
    expect(rows(opened.root).length).toBe(20);
  });
});
