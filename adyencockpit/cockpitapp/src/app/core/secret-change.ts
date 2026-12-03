/**
 * What the user did with a write-only secret in a form. The stored value is never read back, so the
 * form can only say "leave it", "replace it with this" or "remove it".
 */
export type SecretChange =
  | { kind: 'untouched' }
  | { kind: 'set'; value: string }
  | { kind: 'remove' };

export const UNTOUCHED: SecretChange = { kind: 'untouched' };

export function isPlainObject(value: unknown): value is Record<string, unknown> {
  if (typeof value !== 'object' || value === null) {
    return false;
  }
  const prototype = Object.getPrototypeOf(value);
  return prototype === Object.prototype || prototype === null;
}

/** Strict: a plain object with a known `kind`, and for `set` a string `value`. */
export function isSecretChange(value: unknown): value is SecretChange {
  if (!isPlainObject(value)) {
    return false;
  }
  return value['kind'] === 'untouched' || value['kind'] === 'remove' || (value['kind'] === 'set' && typeof value['value'] === 'string');
}

/**
 * Writes a secret change into a request body. Untouched, or anything that is not a secret change, adds no property at all, so a save never
 * overwrites a stored secret with an empty or masked value.
 *
 * The wire shape of a removal (`null` here) is provisional until the store settings API (T2.1.1)
 * defines it; this is the one place to change when it does.
 */
export function applySecretChange(body: Record<string, unknown>, key: string, change: unknown): void {
  // Anything that is not a well-formed change (null, a bare string, a malformed object) leaves the secret alone.
  if (!isSecretChange(change)) {
    return;
  }
  switch (change.kind) {
    case 'set':
      body[key] = change.value;
      break;
    case 'remove':
      body[key] = null;
      break;
    default:
      break;
  }
}

/**
 * A copy of a form value as it goes on the wire: every secret change inside plain objects becomes
 * its property (or none), everything else is copied as it is. A page can therefore hand the result
 * to HTTP without a `{kind: ...}` object ever leaving the form.
 */
export function toWireBody(value: Record<string, unknown>): Record<string, unknown> {
  const body: Record<string, unknown> = {};
  for (const [key, child] of Object.entries(value)) {
    if (isSecretChange(child)) {
      applySecretChange(body, key, child);
    } else if (isPlainObject(child)) {
      body[key] = toWireBody(child);
    } else {
      body[key] = child;
    }
  }
  return body;
}
