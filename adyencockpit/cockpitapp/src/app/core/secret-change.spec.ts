import { applySecretChange, isSecretChange, toWireBody } from './secret-change';

describe('applySecretChange', () => {
  it('adds no property at all for an untouched secret', () => {
    const body: Record<string, unknown> = { merchantAccount: 'Acme' };
    applySecretChange(body, 'hmacKey', { kind: 'untouched' });
    expect('hmacKey' in body).toBe(false);
    expect(Object.keys(body)).toEqual(['merchantAccount']);
  });

  it('sends the typed value for a new secret', () => {
    const body: Record<string, unknown> = {};
    applySecretChange(body, 'hmacKey', { kind: 'set', value: 'abc123' });
    expect(body).toEqual({ hmacKey: 'abc123' });
  });

  it('sends an explicit null for a removal', () => {
    const body: Record<string, unknown> = {};
    applySecretChange(body, 'hmacKey', { kind: 'remove' });
    expect('hmacKey' in body).toBe(true);
    expect(body['hmacKey']).toBeNull();
  });
});

describe('applySecretChange with something that is not a secret change', () => {
  it.each([null, undefined, '', '****', 'plain', { kind: 'set' }, { kind: 'set', value: 3 }, { kind: 'other' }, []])(
    'treats %j as untouched',
    (change) => {
      const body: Record<string, unknown> = {};
      applySecretChange(body, 'hmacKey', change);
      expect('hmacKey' in body).toBe(false);
    },
  );
});

describe('isSecretChange', () => {
  it('accepts only plain objects with a known kind, and a string value for set', () => {
    expect(isSecretChange({ kind: 'untouched' })).toBe(true);
    expect(isSecretChange({ kind: 'remove' })).toBe(true);
    expect(isSecretChange({ kind: 'set', value: '' })).toBe(true);
    expect(isSecretChange({ kind: 'set' })).toBe(false);
    expect(isSecretChange(new (class { kind = 'remove'; })())).toBe(false);
    expect(isSecretChange(null)).toBe(false);
  });
});

describe('toWireBody', () => {
  it('turns secret changes into properties at any depth and copies everything else as it is', () => {
    const body = toWireBody({
      name: 'Acme',
      note: null,
      untouched: { kind: 'untouched' },
      replaced: { kind: 'set', value: 'abc' },
      removed: { kind: 'remove' },
      nested: { inner: { kind: 'set', value: 'xyz' }, left: { kind: 'untouched' }, n: 1 },
    });
    expect(body).toEqual({ name: 'Acme', note: null, replaced: 'abc', removed: null, nested: { inner: 'xyz', n: 1 } });
    expect('untouched' in body).toBe(false);
  });
});
