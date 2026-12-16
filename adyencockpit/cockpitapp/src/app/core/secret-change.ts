import { AbstractControl, FormControl } from '@angular/forms';

/**
 * What the user did with a write-only secret in a form. The stored value is never read back, so the
 * form can only say "leave it", "replace it with this" or "remove it".
 */
export type SecretChange =
  | { kind: 'untouched' }
  | { kind: 'set'; value: string }
  | { kind: 'remove' };

export const UNTOUCHED: SecretChange = { kind: 'untouched' };

/** The controls that hold a write-only secret; a settings form keeps them out of the null/removal shape. */
const secretControls = new WeakSet<AbstractControl>();

/** Marks a control as a write-only secret control, so a reset to null never reads as a removal. Returns the control. */
export function markSecretControl<C extends AbstractControl>(control: C): C {
  secretControls.add(control);
  return control;
}

export function isSecretControl(control: AbstractControl): boolean {
  return secretControls.has(control);
}

/**
 * The control for a write-only secret: non-nullable, so a form reset falls back to untouched instead of
 * null, and marked, so a settings form protects it wherever it sits in the form. Pages should create
 * their secret controls with this, or mark their own with `markSecretControl`.
 */
export function secretControl(): FormControl<SecretChange> {
  return markSecretControl(new FormControl<SecretChange>(UNTOUCHED, { nonNullable: true }));
}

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
 * to HTTP without a `{kind: ...}` object ever leaving the form. Arrays are copied as they are: a secret
 * change inside an array has no property to become, so keep secrets in groups.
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
