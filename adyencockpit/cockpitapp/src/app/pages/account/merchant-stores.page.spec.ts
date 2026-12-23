import { AccountBackend, envelope } from './testing/account-backend';
import { button, firstColumn, openPage, rows, settle } from './testing/account-harness';
import { MerchantStoresPage } from './merchant-stores.page';

describe('MerchantStoresPage', () => {
  let backend: AccountBackend;
  const URL = '/account/us/merchants/StubMerchantA/stores';

  beforeEach(() => {
    backend = new AccountBackend();
  });

  it('lists the stores of the merchant with their columns', async () => {
    const { root } = await openPage(backend, URL, MerchantStoresPage);

    const request = backend.to(/stores$/)[0];
    expect(request.params.get('store')).toBe('us');
    expect(request.url).toBe('api/account/merchants/StubMerchantA/stores');
    expect(Array.from(root.querySelectorAll('th')).map((h) => h.textContent?.trim())).toEqual([
      'ID', 'Reference', 'Description', 'Status', 'City / country', 'Business lines',
    ]);
    const cells = Array.from(rows(root)[0].querySelectorAll('td')).map((td) => td.textContent?.trim());
    expect(cells).toEqual(['ST0001', 'StubStore01', 'Stub store 1', 'active', 'Stub City, NL', 'BL01']);
  });

  it('shows the store status as a coloured tag', async () => {
    const { root } = await openPage(backend, URL, MerchantStoresPage);

    const tag = rows(root)[0].querySelector('b-tag');
    expect(tag?.textContent?.trim()).toBe('active');
    expect(tag?.className).toContain('b-tag--green');
  });

  it('offers no page size for ten stores or fewer', async () => {
    backend.adyenStores = backend.adyenStores.slice(0, 10);
    const { root } = await openPage(backend, URL, MerchantStoresPage);

    expect(rows(root).length).toBe(10);
    expect(root.querySelector('.b-data-grid__page-size')).toBeNull();
  });

  it('offers a page size for more than ten stores', async () => {
    const { root } = await openPage(backend, URL, MerchantStoresPage);

    expect(root.querySelector('.b-data-grid__page-size')).not.toBeNull();
  });

  it('shows the eleventh store after paging', async () => {
    const opened = await openPage(backend, URL, MerchantStoresPage);
    expect(firstColumn(opened.root)).toHaveLength(10);
    expect(firstColumn(opened.root)).not.toContain('ST0011');

    button(opened.root, 'Next').click();
    await settle(opened.harness);

    expect(backend.to(/stores$/).at(-1)?.params.get('pageNumber')).toBe('2');
    expect(firstColumn(opened.root)[0]).toBe('ST0011');
    expect(opened.root.textContent).toContain('Page 2 of 3');
    expect(opened.root.textContent).toContain('25 items');
  });

  it('starts again at page 1 when the address names another merchant', async () => {
    const opened = await openPage(backend, URL, MerchantStoresPage);
    button(opened.root, 'Next').click();
    await settle(opened.harness);
    expect(backend.to(/stores$/).at(-1)?.params.get('pageNumber')).toBe('2');

    await opened.harness.navigateByUrl('/account/us/merchants/StubMerchantB/stores', MerchantStoresPage);
    await settle(opened.harness);

    const request = backend.to(/stores$/).at(-1)!;
    expect(request.url).toBe('api/account/merchants/StubMerchantB/stores');
    expect(request.params.get('pageNumber')).toBe('1');
    expect(firstColumn(opened.root)[0]).toBe('ST0001');
  });

  it('shows an empty state for a merchant without stores', async () => {
    backend.adyenStores = [];
    const { root } = await openPage(backend, URL, MerchantStoresPage);

    expect(root.textContent).toContain('No stores');
  });

  it('shows the message and the correlation id when Adyen refuses', async () => {
    backend.failure = { status: 502, body: envelope('PROVIDER_FORBIDDEN', 'The key may not read the stores.', 'corr-3') };
    const { root } = await openPage(backend, URL, MerchantStoresPage);

    expect(root.querySelector('adyen-account-error')?.textContent).toContain('The key may not read the stores.');
    expect(root.querySelector('adyen-account-error')?.textContent).toContain('corr-3');
    expect(root.querySelector('table')).toBeNull();
  });
});
