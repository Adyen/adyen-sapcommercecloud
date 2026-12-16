import { DestroyRef, Signal, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { AbstractControl, FormArray, FormGroup } from '@angular/forms';
import { Observable, defer, take } from 'rxjs';

import { BToastService } from '../bento/toast.service';
import { ApiError } from './api-error';
import { ConcurrentModificationError, isConcurrentModification, toApiError } from './api-error-handling';
import { UNTOUCHED, isPlainObject, isSecretChange, isSecretControl, toWireBody } from './secret-change';

export interface SettingsFormOptions<T, W = Record<string, unknown>> {
  /** The form the page renders; the controller reads and writes its values. */
  form: FormGroup;
  /** The settings as the server has them. Secret controls must come back as untouched. */
  load: () => Observable<T>;
  /**
   * Persists the settings and answers with them as stored now. It receives the wire body: the form
   * value with every secret change already turned into a property (untouched: none, set: the
   * string, remove: null), so a `{kind: ...}` object never reaches the request.
   */
  save: (body: W) => Observable<T>;
  successMessage?: string;
}

export function valuesEqual(a: unknown, b: unknown): boolean {
  if (a === b) {
    return true;
  }
  if (a instanceof Date || b instanceof Date) {
    return a instanceof Date && b instanceof Date && a.getTime() === b.getTime();
  }
  if (Array.isArray(a) || Array.isArray(b)) {
    return Array.isArray(a) && Array.isArray(b) && a.length === b.length && a.every((item, index) => valuesEqual(item, b[index]));
  }
  if (!isPlainObject(a) || !isPlainObject(b)) {
    return false;
  }
  const keys = Object.keys(a);
  return keys.length === Object.keys(b).length && keys.every((key) => key in b && valuesEqual(a[key], b[key]));
}

/** A typed secret must never survive a save, whatever the server's answer looked like. */
function withoutPendingSecrets<T>(value: T): T {
  if (isSecretChange(value)) {
    return UNTOUCHED as T;
  }
  if (Array.isArray(value)) {
    return value.map((item) => withoutPendingSecrets(item)) as T;
  }
  if (isPlainObject(value)) {
    return Object.fromEntries(Object.entries(value).map(([key, item]) => [key, withoutPendingSecrets(item)])) as T;
  }
  return value;
}

/**
 * What `b-settings-form` reads and calls on a controller. The frame never touches the settings or the
 * write body, so the interface carries neither type: a controller of any T and W satisfies it (W
 * appears in the controller's `save` option as a parameter, which makes the class invariant in W).
 */
export interface SettingsFormFrame {
  readonly pending: Signal<boolean>;
  readonly loading: Signal<boolean>;
  readonly loadError: Signal<ApiError | null>;
  readonly formError: Signal<ApiError | null>;
  readonly conflict: Signal<ConcurrentModificationError | null>;
  readonly focusRequest: Signal<number>;
  readonly dirty: Signal<boolean>;
  readonly canSave: Signal<boolean>;
  hasUnsavedChanges(): boolean;
  load(): void;
  reload(): void;
  keepEditing(): void;
  cancel(): void;
  save(): void;
}

/**
 * The state machine of a settings page: load, track what differs from the loaded values, save, and
 * turn a failed save into something the user can act on (a field error, an alert, or the choice to
 * reload after a concurrent edit). Create it in an injection context, typically a page's field.
 */
export class SettingsFormController<T, W = Record<string, unknown>> implements SettingsFormFrame {
  private readonly toasts = inject(BToastService);
  private readonly destroyRef = inject(DestroyRef);

  readonly form: FormGroup;

  private readonly current = signal<T | null>(null);
  readonly loaded = signal<T | null>(null);
  readonly loading = signal(false);
  readonly pending = signal(false);
  /** Why the settings could not be loaded; shown with a retry, apart from save errors. */
  readonly loadError = signal<ApiError | null>(null);
  /** An error that belongs to no field: shown above the form with its reference. */
  readonly formError = signal<ApiError | null>(null);
  /** Set by a 409: the user decides between reloading and keeping what they typed. */
  readonly conflict = signal<ConcurrentModificationError | null>(null);
  private lockedOut = false;
  private disabledBefore: AbstractControl[] = [];
  private readonly fieldErrors = signal<Record<string, string>>({});
  /** Counts up on every server error that landed on a field; the form component moves focus on change. */
  readonly focusRequest = signal(0);

  /** Compares values rather than reading the `dirty` flag, so typing the original back clears it. */
  readonly dirty = computed(() => {
    const loaded = this.loaded();
    return loaded !== null && !valuesEqual(this.current(), loaded);
  });
  /** Whether the form is valid apart from the `server` errors this controller sets on fields itself. */
  private readonly valid = signal(true);
  readonly canSave = computed(() => this.dirty() && this.valid() && !this.pending() && !this.loading());

  constructor(private readonly options: SettingsFormOptions<T, W>) {
    this.form = options.form;
    this.current.set(this.snapshot());
    this.refreshValidity();
    this.form.valueChanges.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(() => {
      this.current.set(this.snapshot());
    });
    this.form.statusChanges.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(() => this.refreshValidity());
  }

  hasUnsavedChanges(): boolean {
    return this.dirty();
  }

  /** The message to show on the control at this path (`a.b` for nested groups), if the server rejected it. */
  fieldError(path: string): string | null {
    return this.fieldErrors()[path] ?? null;
  }

  load(): void {
    this.loading.set(true);
    this.loadError.set(null);
    this.formError.set(null);
    this.lock();
    defer(() => this.options.load()).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (value) => {
        this.unlock();
        this.loading.set(false);
        this.conflict.set(null);
        this.adopt(value);
      },
      error: (error: unknown) => {
        this.unlock();
        this.loading.set(false);
        this.loadError.set(toApiError(error));
      },
    });
  }

  /** Discards the edits and loads again (the "Reload" of a conflict). */
  reload(): void {
    this.load();
  }

  keepEditing(): void {
    this.conflict.set(null);
  }

  cancel(): void {
    const loaded = this.loaded();
    if (loaded !== null) {
      this.formError.set(null);
      this.conflict.set(null);
      this.adopt(loaded);
    }
  }

  save(): void {
    if (!this.canSave()) {
      return;
    }
    this.pending.set(true);
    this.formError.set(null);
    this.conflict.set(null);
    this.clearFieldErrors();
    const body = toWireBody(this.snapshot() as Record<string, unknown>) as W;
    this.lock();
    // defer: a save that throws before it returns an observable ends the pending state like any failure.
    defer(() => this.options.save(body)).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (stored) => {
        this.unlock();
        this.pending.set(false);
        this.adopt(stored);
        this.toasts.show({ message: this.options.successMessage ?? 'Settings saved.', variant: 'success' });
      },
      error: (error: unknown) => {
        this.unlock();
        this.pending.set(false);
        this.fail(toApiError(error));
      },
    });
  }

  /**
   * Typed text cannot be overwritten by an answer that arrives later if the form cannot be edited
   * meanwhile. Controls that were disabled before stay disabled afterwards; values are read with
   * getRawValue, which includes disabled controls.
   */
  private lock(): void {
    if (this.lockedOut) {
      return;
    }
    const disabled: AbstractControl[] = [];
    const walk = (control: AbstractControl): void => {
      if (control instanceof FormGroup || control instanceof FormArray) {
        Object.values(control.controls).forEach(walk);
      } else if (control.disabled) {
        disabled.push(control);
      }
    };
    walk(this.form);
    this.disabledBefore = disabled;
    this.lockedOut = true;
    this.form.disable({ emitEvent: false });
  }

  private unlock(): void {
    if (!this.lockedOut) {
      return;
    }
    this.lockedOut = false;
    this.form.enable({ emitEvent: false });
    this.disabledBefore.forEach((control) => control.disable({ emitEvent: false }));
    this.disabledBefore = [];
    this.refreshValidity();
  }

  private fail(error: ApiError): void {
    if (isConcurrentModification(error)) {
      this.conflict.set(error);
      return;
    }
    const control = error.field ? this.form.get(error.field) : null;
    if (error.field && control) {
      this.showOnField(error.field, control, error.message);
      return;
    }
    this.formError.set(error);
  }

  private showOnField(path: string, control: AbstractControl, message: string): void {
    control.setErrors({ ...control.errors, server: message });
    control.markAsTouched();
    this.fieldErrors.update((errors) => ({ ...errors, [path]: message }));
    this.focusRequest.update((n) => n + 1);
    // The message describes the value that was sent; the first edit of that control retires it.
    control.valueChanges.pipe(take(1), takeUntilDestroyed(this.destroyRef)).subscribe(() => this.clearFieldError(path));
  }

  private clearFieldError(path: string): void {
    if (!(path in this.fieldErrors())) {
      return;
    }
    const control = this.form.get(path);
    if (control?.errors?.['server']) {
      const { server: _gone, ...rest } = control.errors;
      control.setErrors(Object.keys(rest).length > 0 ? rest : null);
    }
    this.fieldErrors.update(({ [path]: _removed, ...others }) => others);
  }

  private clearFieldErrors(): void {
    for (const path of Object.keys(this.fieldErrors())) {
      this.clearFieldError(path);
    }
  }

  /** The loaded values become the form's values and the baseline of the dirty check. */
  private adopt(value: T): void {
    this.clearFieldErrors();
    this.form.reset(withoutPendingSecrets(value) as never);
    this.restoreSecretControls();
    this.refreshValidity();
    const snapshot = this.snapshot();
    this.loaded.set(snapshot);
    this.current.set(snapshot);
    this.form.markAsPristine();
    this.form.markAsUntouched();
  }

  /** A secret control is one marked with `markSecretControl` (or one that holds a secret change right now). */
  protected isSecret(control: AbstractControl): boolean {
    return isSecretControl(control) || isSecretChange(control.value);
  }

  /** A reset with a value that lacks the secret leaves a nullable control null; a secret control always rests at untouched. */
  protected restoreSecretControls(control: AbstractControl = this.form): void {
    if (control instanceof FormGroup || control instanceof FormArray) {
      Object.values(control.controls).forEach((child) => this.restoreSecretControls(child));
    } else if (isSecretControl(control) && !isSecretChange(control.value)) {
      control.setValue(UNTOUCHED, { emitEvent: false });
    }
  }

  /** Valid if no enabled control has an error other than the server's, and none is still validating; server errors are retired by the next edit. */
  protected refreshValidity(): void {
    if (this.lockedOut) {
      return;
    }
    const check = (control: AbstractControl): boolean => {
      if (control.disabled) {
        return true;
      }
      if (control.pending) {
        return false;
      }
      const { server: _server, ...errors } = control.errors ?? {};
      if (Object.keys(errors).length > 0) {
        return false;
      }
      return control instanceof FormGroup || control instanceof FormArray ? Object.values(control.controls).every(check) : true;
    };
    this.valid.set(check(this.form));
  }

  /** The form value; a secret control that holds anything but a well-formed change counts as untouched, never as null. */
  protected snapshot(): T {
    const read = (control: AbstractControl): unknown => {
      if (control instanceof FormGroup) {
        return Object.fromEntries(Object.entries(control.controls).map(([key, child]) => [key, read(child)]));
      }
      if (control instanceof FormArray) {
        return control.controls.map(read);
      }
      const value = structuredClone(control.getRawValue());
      return isSecretControl(control) && !isSecretChange(value) ? { ...UNTOUCHED } : value;
    };
    return read(this.form) as T;
  }
}
