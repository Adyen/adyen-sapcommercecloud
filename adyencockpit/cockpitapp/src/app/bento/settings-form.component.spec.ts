import { HttpClient, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component, inject } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { FormControl, FormGroup, ReactiveFormsModule } from '@angular/forms';
import { map, of } from 'rxjs';

import { SecretChange, UNTOUCHED, secretControl } from '../core/secret-change';
import { SettingsFormController, SettingsFormFrame } from '../core/settings-form';
import { BInputField } from './input-field.component';
import { BSecretField } from './secret-field.component';
import { BSettingsForm } from './settings-form.component';
import { BToastService } from './toast.service';

interface Server {
  merchantAccount: string;
  advanced: { delay: string };
}
interface FormValue extends Server {
  hmacKey: SecretChange;
}

const STORED: Server = { merchantAccount: 'AcmeShop', advanced: { delay: '2' } };
const toForm = (server: Server): FormValue => ({ ...server, hmacKey: UNTOUCHED });

@Component({
  imports: [ReactiveFormsModule, BSettingsForm, BInputField, BSecretField],
  template: `
    <form [formGroup]="form">
      <b-settings-form [controller]="settings">
        <b-input-field label="Merchant account" formControlName="merchantAccount" [error]="settings.fieldError('merchantAccount')" />
        <div formGroupName="advanced">
          <b-input-field label="Capture delay" formControlName="delay" [error]="settings.fieldError('advanced.delay')" />
        </div>
        <b-secret-field label="HMAC key" formControlName="hmacKey" [configured]="true" />
      </b-settings-form>
    </form>
  `,
})
class Host {
  private readonly http = inject(HttpClient);
  readonly form = new FormGroup({
    merchantAccount: new FormControl('', { nonNullable: true }),
    advanced: new FormGroup({ delay: new FormControl('', { nonNullable: true }) }),
    hmacKey: secretControl(),
  });
  throwOnSave = false;
  readonly settings = new SettingsFormController<FormValue>({
    form: this.form,
    load: () => this.http.get<Server>('/settings').pipe(map(toForm)),
    // The controller hands over the wire body, so the page sends it as it is.
    save: (body) => {
      if (this.throwOnSave) {
        throw new Error('boom');
      }
      return this.http.put<Server>('/settings', body).pipe(map(toForm));
    },
    successMessage: 'Checkout settings saved.',
  });
}

describe('settings form', () => {
  let fixture: ComponentFixture<Host>;
  let http: HttpTestingController;
  let toasts: BToastService;

  beforeEach(async () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    toasts = TestBed.inject(BToastService);
    fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    fixture.componentInstance.settings.load();
    http.expectOne('/settings').flush(STORED);
    await fixture.whenStable();
  });

  afterEach(() => {
    document.querySelectorAll('b-toast-region').forEach((region) => region.remove());
    toasts.toasts().forEach((toast) => toasts.dismiss(toast.id));
    http.verify();
  });

  const root = (): HTMLElement => fixture.nativeElement;
  const inputs = (): HTMLInputElement[] => Array.from(root().querySelectorAll<HTMLInputElement>('b-input-field input'));
  const bar = (): HTMLButtonElement[] => Array.from(root().querySelectorAll<HTMLButtonElement>('.b-settings-form__bar button'));
  const cancelButton = (): HTMLButtonElement => bar()[0];
  const saveButton = (): HTMLButtonElement => bar()[1];
  const buttonByText = (text: string): HTMLButtonElement =>
    Array.from(root().querySelectorAll<HTMLButtonElement>('button')).find((b) => b.textContent?.trim() === text)!;

  async function type(input: HTMLInputElement, text: string): Promise<void> {
    input.value = text;
    input.dispatchEvent(new Event('input'));
    await fixture.whenStable();
  }

  async function click(button: HTMLButtonElement): Promise<void> {
    button.click();
    await fixture.whenStable();
  }

  async function failSave(status: number, body: object): Promise<TestRequest> {
    const request = http.expectOne('/settings');
    request.flush(body, { status, statusText: 'Error', headers: { 'X-Correlation-Id': 'corr-42' } });
    await fixture.whenStable();
    return request;
  }

  async function editAndSave(text = 'Other'): Promise<void> {
    await type(inputs()[0], text);
    await click(saveButton());
  }

  it('fills the fields from the loaded values and keeps Save and Cancel disabled', () => {
    expect(inputs().map((i) => i.value)).toEqual(['AcmeShop', '2']);
    expect(saveButton().disabled).toBe(true);
    expect(cancelButton().disabled).toBe(true);
  });

  it('enables the bar on a change and disables it again when the original is typed back', async () => {
    await type(inputs()[0], 'Other');
    expect(saveButton().disabled).toBe(false);
    expect(cancelButton().disabled).toBe(false);

    await type(inputs()[0], 'AcmeShop');
    expect(saveButton().disabled).toBe(true);
    expect(cancelButton().disabled).toBe(true);
    expect(fixture.componentInstance.settings.hasUnsavedChanges()).toBe(false);
  });

  it('restores the loaded values on Cancel', async () => {
    await type(inputs()[0], 'Other');
    await type(inputs()[1], '9');
    await click(cancelButton());

    expect(inputs().map((i) => i.value)).toEqual(['AcmeShop', '2']);
    expect(saveButton().disabled).toBe(true);
  });

  it('shows a pending state and disables the bar while saving', async () => {
    await type(inputs()[0], 'Other');
    await click(saveButton());

    expect(saveButton().disabled).toBe(true);
    expect(cancelButton().disabled).toBe(true);
    expect(saveButton().getAttribute('aria-busy')).toBe('true');
    http.expectOne('/settings').flush(STORED);
  });

  it('locks the form while saving and restores which controls were disabled before', async () => {
    fixture.componentInstance.form.get('advanced.delay')!.disable();
    await fixture.whenStable();
    await type(inputs()[0], 'Other');
    await click(saveButton());
    expect(inputs().every((input) => input.disabled)).toBe(true);

    http.expectOne('/settings').flush(STORED);
    await fixture.whenStable();
    expect(inputs()[0].disabled).toBe(false);
    expect(inputs()[1].disabled).toBe(true);
  });

  it('keeps typed text through a failed save and unlocks the form', async () => {
    await editAndSave('Mine');
    expect(inputs()[0].disabled).toBe(true);
    await failSave(502, { code: 'PROVIDER_UNREACHABLE', message: 'Adyen could not be reached.', correlationId: 'corr-42' });
    expect(inputs()[0].disabled).toBe(false);
    expect(inputs()[0].value).toBe('Mine');
  });

  it('ends the pending state and shows an error when the save throws before returning a request', async () => {
    fixture.componentInstance.throwOnSave = true;
    await editAndSave('Mine');

    expect(fixture.componentInstance.settings.pending()).toBe(false);
    expect(root().querySelector('b-alert')?.textContent).toContain('Something went wrong');
    expect(saveButton().disabled).toBe(false);
    expect(inputs()[0].disabled).toBe(false);
  });

  it('shows a failed load apart from save errors, with a retry', async () => {
    fixture.componentInstance.settings.load();
    await failSave(500, { code: 'INTERNAL_ERROR', message: 'The request could not be completed.', correlationId: 'corr-42' });

    const alert = root().querySelector('b-alert')!;
    expect(alert.textContent).toContain('could not be loaded');
    expect(alert.textContent).not.toContain('could not be saved');
    expect(alert.querySelector('.b-reference-id')?.textContent).toBe('corr-42');
    expect(fixture.componentInstance.settings.formError()).toBeNull();

    await click(buttonByText('Try again'));
    http.expectOne('/settings').flush(STORED);
    await fixture.whenStable();
    expect(root().querySelector('b-alert')).toBeNull();
  });

  it('puts a server error with a field on that control and moves focus to it', async () => {
    await editAndSave('Missing');
    await failSave(400, { code: 'INVALID_REQUEST', message: 'This merchant account does not exist.', field: 'merchantAccount', correlationId: 'corr-42' });

    const control = fixture.componentInstance.form.get('merchantAccount')!;
    expect(control.errors).toEqual({ server: 'This merchant account does not exist.' });
    const field = root().querySelector('b-input-field')!;
    expect(field.querySelector('.b-error-message')?.textContent).toContain('This merchant account does not exist.');
    expect(document.activeElement).toBe(inputs()[0]);
    expect(root().querySelector('.b-settings-form > b-alert')).toBeNull();
    expect(inputs()[0].value).toBe('Missing');
  });

  it('maps a nested field name to the nested control', async () => {
    await type(inputs()[1], 'x');
    await click(saveButton());
    await failSave(400, { code: 'INVALID_REQUEST', message: 'Use a number of hours.', field: 'advanced.delay', correlationId: 'corr-42' });

    expect(fixture.componentInstance.form.get('advanced.delay')!.errors).toEqual({ server: 'Use a number of hours.' });
    expect(root().querySelectorAll('.b-error-message')[0].textContent).toContain('Use a number of hours.');
    expect(document.activeElement).toBe(inputs()[1]);
  });

  it('clears the field error when that field is edited', async () => {
    await editAndSave('Missing');
    await failSave(400, { code: 'INVALID_REQUEST', message: 'No such account.', field: 'merchantAccount', correlationId: 'corr-42' });

    await type(inputs()[0], 'Missing2');
    expect(fixture.componentInstance.form.get('merchantAccount')!.errors).toBeNull();
    expect(root().querySelector('.b-error-message')).toBeNull();
  });

  it('shows an error without a known field above the form with its message and reference', async () => {
    await editAndSave();
    await failSave(502, { code: 'PROVIDER_UNREACHABLE', message: 'Adyen could not be reached.', correlationId: 'corr-42' });

    const alert = root().querySelector('b-alert')!;
    expect(alert.textContent).toContain('Adyen could not be reached.');
    expect(alert.textContent).toContain('Reference:');
    expect(alert.querySelector('.b-reference-id')?.textContent).toBe('corr-42');
    expect(root().querySelector('.b-error-message')).toBeNull();
    // What the user typed is still there to retry with.
    expect(inputs()[0].value).toBe('Other');
    expect(saveButton().disabled).toBe(false);
  });

  it('treats an error naming an unknown field like one without a field', async () => {
    await editAndSave();
    await failSave(400, { code: 'INVALID_REQUEST', message: 'No such setting.', field: 'nope', correlationId: 'corr-42' });
    expect(root().querySelector('b-alert')?.textContent).toContain('No such setting.');
  });

  describe('a concurrent modification', () => {
    const conflict = {
      code: 'CONCURRENT_MODIFICATION',
      message: 'Changed.',
      details: { modifiedBy: 'a.nowak', modifiedAt: '2026-11-27T10:15:00Z' },
      correlationId: 'corr-42',
    };

    beforeEach(async () => {
      await editAndSave('Mine');
      await failSave(409, conflict);
    });

    it('says who changed the settings and when, and keeps what was typed', () => {
      const alert = root().querySelector('b-alert')!;
      expect(alert.textContent).toContain('These settings were changed by a.nowak on');
      expect(alert.textContent).toContain('2026');
      expect(inputs()[0].value).toBe('Mine');
      expect(fixture.componentInstance.settings.dirty()).toBe(true);
    });

    it('keeps the typed values when the user chooses to keep editing, and the next save may conflict again', async () => {
      await click(buttonByText('Keep editing'));
      expect(root().querySelector('b-alert')).toBeNull();
      expect(inputs()[0].value).toBe('Mine');

      await click(saveButton());
      await failSave(409, conflict);
      expect(root().querySelector('b-alert')?.textContent).toContain('a.nowak');
    });

    it('discards the edits and loads again on Reload', async () => {
      await click(buttonByText('Reload'));
      expect(inputs()[0].value).toBe('Mine'); // nothing is discarded until the server has answered
      http.expectOne('/settings').flush({ merchantAccount: 'FromColleague', advanced: { delay: '5' } });
      await fixture.whenStable();

      expect(inputs().map((i) => i.value)).toEqual(['FromColleague', '5']);
      expect(root().querySelector('b-alert')).toBeNull();
      expect(saveButton().disabled).toBe(true);
    });
  });

  it('makes the saved value the loaded one, resets the form and raises a success toast', async () => {
    await editAndSave('Other');
    const request = http.expectOne('/settings');
    expect(request.request.method).toBe('PUT');
    expect(request.request.body).toEqual({ merchantAccount: 'Other', advanced: { delay: '2' } });
    request.flush({ merchantAccount: 'Other', advanced: { delay: '2' } });
    await fixture.whenStable();

    expect(saveButton().disabled).toBe(true);
    expect(cancelButton().disabled).toBe(true);
    expect(fixture.componentInstance.form.pristine).toBe(true);
    expect(fixture.componentInstance.settings.loaded()?.merchantAccount).toBe('Other');
    expect(toasts.toasts().map((t) => [t.variant, t.message])).toEqual([['success', 'Checkout settings saved.']]);

    await click(cancelButton()); // disabled: Cancel now keeps the saved value
    expect(inputs()[0].value).toBe('Other');
  });

  describe('the secret field', () => {
    const secretInput = (): HTMLInputElement | null => root().querySelector<HTMLInputElement>('b-secret-field input');

    it('sends no property for an untouched secret', async () => {
      await editAndSave();
      const request = http.expectOne('/settings');
      const body = request.request.body as Record<string, unknown>;
      expect('hmacKey' in body).toBe(false);
      request.flush(STORED);
    });

    it('never lets a secret change object reach the request, even inside nested groups', async () => {
      await click(buttonByText('Replace'));
      await type(secretInput()!, 'abc');
      await click(saveButton());
      const request = http.expectOne('/settings');
      expect(JSON.stringify(request.request.body)).not.toContain('kind');
      request.flush(STORED);
    });

    it('sends the typed value for a replaced secret', async () => {
      await click(buttonByText('Replace'));
      const field = secretInput()!;
      await type(field, 'new-secret-value');
      await click(saveButton());

      const request = http.expectOne('/settings');
      expect((request.request.body as Record<string, unknown>)['hmacKey']).toBe('new-secret-value');
      request.flush(STORED);
    });

    it('sends an explicit removal only after the user confirmed it', async () => {
      await click(buttonByText('Remove'));
      expect(saveButton().disabled).toBe(true); // asking is not removing

      await click(root().querySelector<HTMLButtonElement>('.b-modal__actions .b-button--primary-critical')!);
      expect(root().textContent).toContain('Will be removed on save');
      await click(saveButton());

      const request = http.expectOne('/settings');
      const body = request.request.body as Record<string, unknown>;
      expect('hmacKey' in body).toBe(true);
      expect(body['hmacKey']).toBeNull();
      request.flush(STORED);
    });

    it('leaves the typed secret nowhere on the page or in the component after a successful save', async () => {
      const secret = 'zq-very-secret-9917';
      await click(buttonByText('Replace'));
      await type(secretInput()!, secret);
      await click(buttonByText('Show'));
      expect(secretInput()!.value).toBe(secret);

      await click(saveButton());
      http.expectOne('/settings').flush(STORED);
      await fixture.whenStable();

      expect(root().outerHTML).not.toContain(secret);
      expect(Array.from(root().querySelectorAll('input')).every((input) => !input.value.includes(secret))).toBe(true);
      expect(secretInput()).toBeNull();
      const component = fixture.debugElement.query((e) => e.name === 'b-secret-field').componentInstance as { value(): SecretChange };
      expect(component.value()).toEqual({ kind: 'untouched' });
      expect(fixture.componentInstance.form.getRawValue().hmacKey).toEqual({ kind: 'untouched' });
    });

    it('keeps a typed secret when the save fails, so the user can retry', async () => {
      await click(buttonByText('Replace'));
      await type(secretInput()!, 'retry-me');
      await click(saveButton());
      await failSave(502, { code: 'PROVIDER_UNREACHABLE', message: 'Adyen could not be reached.', correlationId: 'corr-42' });

      expect(secretInput()!.value).toBe('retry-me');
    });
  });

  describe('leaving the page', () => {
    function beforeUnload(): boolean {
      const event = new Event('beforeunload', { cancelable: true });
      window.dispatchEvent(event);
      return event.defaultPrevented;
    }

    it('prevents beforeunload only while there are unsaved changes', async () => {
      expect(beforeUnload()).toBe(false);
      await type(inputs()[0], 'Other');
      expect(beforeUnload()).toBe(true);
      await type(inputs()[0], 'AcmeShop');
      expect(beforeUnload()).toBe(false);
    });

    it('stops listening once the form is destroyed', async () => {
      await type(inputs()[0], 'Other');
      expect(beforeUnload()).toBe(true);
      fixture.destroy();
      expect(beforeUnload()).toBe(false);
    });
  });
});

describe('settings form with a date control', () => {
  it('becomes dirty when only the date changes, and clean again when it is set back', async () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const form = new FormGroup({ validFrom: new FormControl<Date>(new Date('2026-01-01T00:00:00Z'), { nonNullable: true }) });
    const settings = TestBed.runInInjectionContext(
      () => new SettingsFormController<{ validFrom: Date }>({ form, load: () => of({ validFrom: new Date('2026-01-01T00:00:00Z') }), save: (body) => of(body as { validFrom: Date }) }),
    );
    settings.load();
    expect(settings.hasUnsavedChanges()).toBe(false);

    form.controls.validFrom.setValue(new Date('2026-02-01T00:00:00Z'));
    expect(settings.hasUnsavedChanges()).toBe(true);
    expect(settings.canSave()).toBe(true);

    form.controls.validFrom.setValue(new Date('2026-01-01T00:00:00Z'));
    expect(settings.hasUnsavedChanges()).toBe(false);
  });
});

interface Account {
  merchantAccount: string;
}

// strictTemplates checks the binding below: a controller with a specific write type must fit the frame's input.
@Component({
  imports: [ReactiveFormsModule, BSettingsForm],
  template: `
    <form [formGroup]="form">
      <b-settings-form [controller]="settings" />
    </form>
  `,
})
class TypedHost {
  readonly form = new FormGroup({ merchantAccount: new FormControl('', { nonNullable: true }) });
  readonly settings = new SettingsFormController<Account, Account>({
    form: this.form,
    load: () => of({ merchantAccount: 'AcmeShop' }),
    save: (body) => of(body),
  });
}

describe('settings form typing', () => {
  it('accepts a controller with a specific value type and write type', () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const fixture = TestBed.createComponent(TypedHost);
    const frame: SettingsFormFrame = fixture.componentInstance.settings;
    fixture.detectChanges();
    expect(frame.canSave()).toBe(false);
    expect(fixture.nativeElement.querySelector('b-settings-form')).not.toBeNull();
  });
});
