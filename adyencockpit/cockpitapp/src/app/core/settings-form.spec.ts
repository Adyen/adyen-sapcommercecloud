import { valuesEqual } from './settings-form';

describe('valuesEqual', () => {
  it('treats dates with the same time as equal', () => {
    expect(valuesEqual(new Date('2026-01-01T00:00:00Z'), new Date('2026-01-01T00:00:00Z'))).toBe(true);
  });

  it('treats dates with a different time as unequal', () => {
    expect(valuesEqual(new Date('2026-01-01T00:00:00Z'), new Date('2026-01-02T00:00:00Z'))).toBe(false);
  });

  it('treats a date and a non-date as unequal, in both orders', () => {
    expect(valuesEqual(new Date('2026-01-01T00:00:00Z'), '2026-01-01T00:00:00.000Z')).toBe(false);
    expect(valuesEqual({}, new Date())).toBe(false);
  });

  it('finds a date that differs inside a nested object or array', () => {
    expect(valuesEqual({ range: [new Date(1)] }, { range: [new Date(2)] })).toBe(false);
    expect(valuesEqual({ range: [new Date(1)] }, { range: [new Date(1)] })).toBe(true);
  });

  it('compares arrays by length and element', () => {
    expect(valuesEqual([1, 2], [1, 2])).toBe(true);
    expect(valuesEqual([1, 2], [1, 2, 3])).toBe(false);
    expect(valuesEqual([1, 2], [2, 1])).toBe(false);
    expect(valuesEqual([], {})).toBe(false);
  });

  it('compares plain objects by keys and values, and other objects only by identity', () => {
    expect(valuesEqual({ a: 1, b: { c: 'x' } }, { a: 1, b: { c: 'x' } })).toBe(true);
    expect(valuesEqual({ a: 1 }, { b: 1 })).toBe(false);
    expect(valuesEqual(new Map(), new Map())).toBe(false);
  });
});
