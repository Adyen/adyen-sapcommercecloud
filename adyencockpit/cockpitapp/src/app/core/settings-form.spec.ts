import { TestBed } from '@angular/core/testing';
import { AbstractControl, FormArray, FormControl, FormGroup, ValidationErrors, Validators } from '@angular/forms';
import { Observable, Subject, of, throwError } from 'rxjs';
import { HttpErrorResponse } from '@angular/common/http';

import { SecretChange, UNTOUCHED, markSecretControl, secretControl } from './secret-change';
import { SettingsFormController, valuesEqual } from './settings-form';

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

describe('SettingsFormController', () => {
  interface Value {
    name: string;
    hmacKey: SecretChange;
    advanced: { apiKey: SecretChange; delay: string };
  }

  function setup(options: { nullable: boolean; loaded: Record<string, unknown>; save?: (body: Record<string, unknown>) => Observable<Value> }) {
    const secret = () => (options.nullable ? markSecretControl(new FormControl<SecretChange | null>(UNTOUCHED)) : secretControl());
    const form = new FormGroup({
      name: new FormControl('', { nonNullable: true, validators: [Validators.required] }),
      hmacKey: secret(),
      advanced: new FormGroup({ apiKey: secret(), delay: new FormControl('', { nonNullable: true }) }),
    });
    const bodies: Record<string, unknown>[] = [];
    const controller = TestBed.runInInjectionContext(
      () =>
        new SettingsFormController<Value>({
          form,
          load: () => of(options.loaded as unknown as Value),
          save: (body) => {
            bodies.push(body);
            return options.save ? options.save(body) : of(options.loaded as unknown as Value);
          },
        }),
    );
    controller.load();
    return { form, controller, bodies };
  }

  // The GET omits write-only secrets.
  const withoutSecrets = { name: 'Acme', advanced: { delay: '2' } };

  it('never sends a property for a nullable secret control whose load omitted the secret', () => {
    const { form, controller, bodies } = setup({ nullable: true, loaded: withoutSecrets });
    form.controls.name.setValue('Other');
    controller.save();

    expect(bodies).toEqual([{ name: 'Other', advanced: { delay: '2' } }]);
    expect('hmacKey' in bodies[0]).toBe(false);
    expect('apiKey' in (bodies[0]['advanced'] as object)).toBe(false);
  });

  it('puts every secret control back to untouched after a reset, nested groups included', () => {
    const { form } = setup({ nullable: true, loaded: withoutSecrets });
    expect(form.controls.hmacKey.value).toEqual(UNTOUCHED);
    expect(form.controls.advanced.controls.apiKey.value).toEqual(UNTOUCHED);
  });

  it('still sends a removal the user asked for', () => {
    const { form, controller, bodies } = setup({ nullable: true, loaded: withoutSecrets });
    form.controls.hmacKey.setValue({ kind: 'remove' });
    controller.save();
    expect(bodies[0]['hmacKey']).toBeNull();
    expect('hmacKey' in bodies[0]).toBe(true);
  });

  it('treats a secret control that someone set to null as untouched when saving', () => {
    const { form, controller, bodies } = setup({ nullable: true, loaded: withoutSecrets });
    form.controls.hmacKey.setValue(null);
    form.controls.name.setValue('Other');
    controller.save();
    expect('hmacKey' in bodies[0]).toBe(false);
  });

  describe('canSave and validity', () => {
    it('disables saving while a required field is empty, and enables it once it is filled', () => {
      const { form, controller, bodies } = setup({ nullable: false, loaded: withoutSecrets });
      form.controls.name.setValue('');
      expect(controller.dirty()).toBe(true);
      expect(controller.canSave()).toBe(false);
      controller.save();
      expect(bodies).toEqual([]);

      form.controls.name.setValue('Other');
      expect(controller.canSave()).toBe(true);
      controller.save();
      expect(bodies.length).toBe(1);
    });

    it('allows resubmitting after the server rejected a field, and after an edit of it', () => {
      let calls = 0;
      const { form, controller, bodies } = setup({
        nullable: false,
        loaded: withoutSecrets,
        save: () =>
          ++calls === 1
            ? throwError(() => new HttpErrorResponse({ status: 400, error: { code: 'INVALID', message: 'Unknown merchant', field: 'name', correlationId: 'c' } }))
            : of(withoutSecrets as unknown as Value),
      });
      form.controls.name.setValue('Wrong');
      controller.save();
      expect(form.controls.name.errors).toEqual({ server: 'Unknown merchant' });
      expect(controller.canSave()).toBe(true);

      form.controls.name.setValue('Right');
      expect(form.controls.name.errors).toBeNull();
      expect(controller.canSave()).toBe(true);
      controller.save();
      expect(bodies.length).toBe(2);
    });

    it('is not blocked by the form being disabled while it saves, and is enabled again afterwards', () => {
      const answer = new Subject<Value>();
      const { form, controller, bodies } = setup({ nullable: false, loaded: withoutSecrets, save: () => answer });
      form.controls.name.setValue('Other');
      controller.save();
      expect(controller.pending()).toBe(true);
      expect(form.disabled).toBe(true);
      expect(controller.canSave()).toBe(false);
      controller.save();
      expect(bodies.length).toBe(1);

      answer.next(withoutSecrets as unknown as Value);
      answer.complete();
      expect(form.enabled).toBe(true);
      form.controls.name.setValue('Third');
      expect(controller.canSave()).toBe(true);
    });

    it('does not allow saving while an async validator is still running', () => {
      const result = new Subject<ValidationErrors | null>();
      const { form, controller } = setup({ nullable: false, loaded: withoutSecrets });
      form.controls.name.addAsyncValidators(() => result);
      form.controls.name.setValue('Other');
      expect(form.controls.name.pending).toBe(true);
      expect(controller.canSave()).toBe(false);

      result.next(null);
      result.complete();
      expect(controller.canSave()).toBe(true);
    });
  });

  describe('secret controls found by their mark', () => {
    function build(secret: AbstractControl, loaded: Record<string, unknown>) {
      const form = new FormGroup({ name: new FormControl('', { nonNullable: true }), secret });
      const bodies: Record<string, unknown>[] = [];
      const controller = TestBed.runInInjectionContext(
        () =>
          new SettingsFormController<unknown>({
            form,
            load: () => of(loaded),
            save: (body) => {
              bodies.push(body);
              return of(loaded);
            },
          }),
      );
      controller.load();
      return { form, controller, bodies };
    }

    it('protects a marked control that starts out null and that the load omits', () => {
      const { form, controller, bodies } = build(markSecretControl(new FormControl<SecretChange | null>(null)), { name: 'Acme' });
      expect(form.controls.secret.value).toEqual(UNTOUCHED);
      form.controls.name.setValue('Other');
      controller.save();
      expect(bodies).toEqual([{ name: 'Other' }]);
    });

    it('protects a marked control that is added after construction', () => {
      const { form, controller, bodies } = build(secretControl(), { name: 'Acme' });
      form.addControl('late' as never, markSecretControl(new FormControl<SecretChange | null>(null)) as never);
      form.controls.name.setValue('Other');
      controller.save();
      expect(bodies).toEqual([{ name: 'Other' }]);
    });

    it('does not rewrite an ordinary null control, even after the array it sits in changed shape', () => {
      const list = new FormArray<AbstractControl>([markSecretControl(new FormControl<SecretChange | null>(null)), new FormControl<string | null>(null)]);
      const { form, controller, bodies } = build(list, { name: 'Acme', secret: [UNTOUCHED, null] });
      list.removeAt(0);
      form.controls.name.setValue('Other');
      controller.save();
      expect(bodies[0]['secret']).toEqual([null]);
    });
  });
});
