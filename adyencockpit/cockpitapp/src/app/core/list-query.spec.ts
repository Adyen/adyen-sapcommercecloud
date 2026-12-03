import {
  ListQuery,
  clearFilters,
  listParams,
  toPage,
  toggleSort,
  withFilter,
  withoutFilter,
} from './list-query';

describe('listParams', () => {
  it('builds on the paging parameters and omits what is not set', () => {
    expect(listParams({})).toEqual({});
    expect(listParams({ pageNumber: 2, pageSize: 50, next: 'c1' })).toEqual({
      pageNumber: '2', pageSize: '50', next: 'c1',
    });
  });

  it('repeats sort in order, as field,direction', () => {
    const params = listParams({ sort: [{ field: 'received', direction: 'desc' }, { field: 'status', direction: 'asc' }] });
    expect(params['sort']).toEqual(['received,desc', 'status,asc']);
  });

  it('repeats a filter once per value and omits empty ones', () => {
    const params = listParams({ filters: { status: ['failed', 'pending'], eventCode: [] } });
    expect(params['status']).toEqual(['failed', 'pending']);
    expect('eventCode' in params).toBe(false);
  });

  it('encodes like pageParams: trims sort fields and filter values, drops blank ones', () => {
    const params = listParams({
      sort: [{ field: ' status ', direction: 'asc' }, { field: '  ', direction: 'desc' }],
      filters: { status: [' failed ', '   '], eventCode: ['  '] },
    });
    expect(params['sort']).toEqual(['status,asc']);
    expect(params['status']).toEqual(['failed']);
    expect('eventCode' in params).toBe(false);
  });

  it('rejects filter keys that collide with paging or sorting', () => {
    for (const key of ['pageNumber', 'pageSize', 'next', 'sort']) {
      expect(() => listParams({ filters: { [key]: ['x'] } })).toThrowError(/reserved/);
    }
  });

  it('can be handed to HttpParams-style consumers as a plain record of strings and string arrays', () => {
    const params = listParams({ pageNumber: 1, filters: { status: ['a'] } });
    for (const value of Object.values(params)) {
      expect(typeof value === 'string' || Array.isArray(value)).toBe(true);
    }
  });
});

describe('toggleSort', () => {
  it('cycles none, asc, desc, none for a column', () => {
    const asc = toggleSort({}, 'status');
    expect(asc.sort).toEqual([{ field: 'status', direction: 'asc' }]);
    const desc = toggleSort(asc, 'status');
    expect(desc.sort).toEqual([{ field: 'status', direction: 'desc' }]);
    expect(toggleSort(desc, 'status').sort).toEqual([]);
  });

  it('replaces another column unless additive', () => {
    const first = toggleSort({}, 'status');
    expect(toggleSort(first, 'received').sort).toEqual([{ field: 'received', direction: 'asc' }]);
    expect(toggleSort(first, 'received', true).sort).toEqual([
      { field: 'status', direction: 'asc' },
      { field: 'received', direction: 'asc' },
    ]);
  });

  it('keeps the place of an additive column when its direction changes or it is removed', () => {
    const two = toggleSort(toggleSort({}, 'a'), 'b', true);
    expect(toggleSort(two, 'a', true).sort).toEqual([{ field: 'a', direction: 'desc' }, { field: 'b', direction: 'asc' }]);
    expect(toggleSort(toggleSort(two, 'a', true), 'a', true).sort).toEqual([{ field: 'b', direction: 'asc' }]);
  });
});

describe('filters and the reset rule', () => {
  const paged: ListQuery = { pageNumber: 3, pageSize: 50, next: 'c2', sort: [{ field: 'a', direction: 'asc' }] };

  it('adds and removes values, dropping a key when its last value goes', () => {
    const one = withFilter(paged, 'status', 'failed');
    const two = withFilter(one, 'status', 'pending');
    expect(two.filters).toEqual({ status: ['failed', 'pending'] });
    expect(withFilter(two, 'status', 'failed').filters).toEqual({ status: ['failed', 'pending'] });
    expect(withoutFilter(two, 'status', 'failed').filters).toEqual({ status: ['pending'] });
    expect(withoutFilter(one, 'status', 'failed').filters).toEqual({});
  });

  it('rejects reserved keys', () => {
    expect(() => withFilter({}, 'sort', 'x')).toThrowError(/reserved/);
  });

  it('clears all filters', () => {
    expect(clearFilters(withFilter(paged, 'status', 'failed')).filters).toEqual({});
  });

  it('resets to page 1 without a cursor on any sort or filter change, keeping the page size and sort', () => {
    const changed = [
      withFilter(paged, 'status', 'failed'),
      withoutFilter({ ...paged, filters: { status: ['failed'] } }, 'status', 'failed'),
      clearFilters(paged),
      toggleSort(paged, 'b'),
    ];
    for (const query of changed) {
      expect(query.pageNumber).toBe(1);
      expect(query.next).toBeUndefined();
      expect('next' in query).toBe(false);
      expect(query.pageSize).toBe(50);
    }
    expect(withFilter(paged, 'status', 'failed').sort).toEqual(paged.sort);
  });

  it('toPage moves within the same sort and filters, and replaces or drops the cursor', () => {
    expect(toPage(paged, 4, 'c3')).toEqual({ ...paged, pageNumber: 4, next: 'c3' });
    expect(toPage(paged, 1)).toEqual({ pageNumber: 1, pageSize: 50, sort: paged.sort });
  });

  it('never modifies its argument', () => {
    const query: ListQuery = { pageNumber: 2, next: 'c', sort: [{ field: 'a', direction: 'asc' }], filters: { status: ['x'] } };
    const copy = structuredClone(query);
    withFilter(query, 'status', 'y');
    withoutFilter(query, 'status', 'x');
    clearFilters(query);
    toggleSort(query, 'a', true);
    toPage(query, 3, 'z');
    listParams(query);
    expect(query).toEqual(copy);
  });
});
