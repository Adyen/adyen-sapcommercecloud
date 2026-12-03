import { HttpErrorResponse, HttpHeaders } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, signal, viewChild } from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule } from '@angular/forms';
import { Observable, delay, of, throwError } from 'rxjs';

import { BCard, BCodeSnippet, BInputField, BSecretField, BSelect, BSettingsForm, BSelectOption } from '../../bento';
import { ApiError } from '../../core/api-error';
import { SecretChange, UNTOUCHED } from '../../core/secret-change';
import { SettingsFormController } from '../../core/settings-form';
import { HasUnsavedChanges } from '../../core/unsaved-changes.guard';

type Answer = 'ok' | 'field' | 'general' | 'conflict';

interface CheckoutValue {
  merchantAccount: string;
  captureMode: string;
  advanced: { captureDelayHours: string };
  hmacKey: SecretChange;
}

interface SecretInfo {
  configured: boolean;
  changedAt: string | null;
  changedBy: string | null;
}

const INITIAL: CheckoutValue = {
  merchantAccount: 'ReplyAccount_Apparel_TEST',
  captureMode: 'automatic',
  advanced: { captureDelayHours: '2' },
  hmacKey: UNTOUCHED,
};

const SECRET_KEYS: readonly string[] = ['hmacKey'];

/** The request shown on the page never carries a typed secret: its text is replaced by a note of its length. */
function redact(value: unknown, secretKeys: readonly string[]): unknown {
  if (Array.isArray(value)) {
    return value.map((item) => redact(item, secretKeys));
  }
  if (typeof value === 'object' && value !== null) {
    return Object.fromEntries(
      Object.entries(value).map(([key, child]) => [
        key,
        secretKeys.includes(key) && typeof child === 'string' ? `<new value, ${child.length} characters>` : redact(child, secretKeys),
      ]),
    );
  }
  return value;
}

function failure(status: number, error: Omit<ApiError, 'correlationId'>): Observable<never> {
  const correlationId = 'stub-7f3a91';
  return throwError(
    () => new HttpErrorResponse({ status, error: { ...error, correlationId }, headers: new HttpHeaders({ 'X-Correlation-Id': correlationId }) }),
  );
}

/** Stub data only: an in-memory "server" that answers a save the way the "Server answer" select says. */
@Component({
  selector: 'adyen-settings-form-section',
  imports: [ReactiveFormsModule, BCard, BCodeSnippet, BInputField, BSecretField, BSelect, BSettingsForm],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'b-section' },
  template: `
    <h2 class="b-typography b-typography--title-m">Settings form</h2>
    <p class="b-typography b-typography--caption muted">Pending UX review</p>
    <div class="grid-2">
      <b-card title="Checkout and capture" subtitle="Stub data">
        <form [formGroup]="form">
          <b-settings-form [controller]="settings">
            <b-input-field label="Merchant account" requirement="required" formControlName="merchantAccount"
                           [error]="settings.fieldError('merchantAccount')" />
            <b-select label="Capture mode" [options]="captureModes" formControlName="captureMode" />
            <div formGroupName="advanced">
              <b-input-field label="Capture delay" suffix="hours" formControlName="captureDelayHours"
                             description="Used only with automatic capture." [error]="settings.fieldError('advanced.captureDelayHours')" />
            </div>
            <b-secret-field label="HMAC key" technicalName="adyenHmacKey" formControlName="hmacKey"
                            [configured]="secret().configured" [changedAt]="secret().changedAt" [changedBy]="secret().changedBy" />
          </b-settings-form>
        </form>
      </b-card>
      <div class="stack">
        <b-select label="Server answer" [options]="answers" [formControl]="answer"
                  description="What the stub replies to the next Save." />
        <b-code-snippet language="Last request body" [code]="lastRequest()" />
      </div>
    </div>
  `,
  styles: [`
    .grid-2 { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: var(--b-spacer-080); align-items: start; }
    .stack { display: flex; flex-direction: column; gap: var(--b-spacer-060); }
    .muted { margin: 0; color: var(--b-color-label-secondary); }
  `],
})
export class SettingsFormSection implements HasUnsavedChanges {
  protected readonly captureModes: BSelectOption[] = [
    { value: 'automatic', label: 'Automatic' },
    { value: 'manual', label: 'Manual' },
  ];
  protected readonly answers: BSelectOption[] = [
    { value: 'ok', label: 'OK' },
    { value: 'field', label: 'Error on the merchant account field' },
    { value: 'general', label: 'Error without a field (with a reference)' },
    { value: 'conflict', label: '409: changed by a.nowak' },
  ];

  protected readonly answer = new FormControl<Answer>('ok', { nonNullable: true });
  protected readonly secret = signal<SecretInfo>({ configured: true, changedAt: '2026-11-20T09:30:00Z', changedBy: 'k.pieloch' });
  protected readonly lastRequest = signal('Nothing sent yet.');

  protected readonly form = new FormGroup({
    merchantAccount: new FormControl('', { nonNullable: true }),
    captureMode: new FormControl('automatic', { nonNullable: true }),
    advanced: new FormGroup({ captureDelayHours: new FormControl('', { nonNullable: true }) }),
    hmacKey: new FormControl<SecretChange>(UNTOUCHED, { nonNullable: true }),
  });

  private stored: CheckoutValue = INITIAL;

  protected readonly settings = new SettingsFormController<CheckoutValue>({
    form: this.form,
    load: () => of(this.stored).pipe(delay(300)),
    save: (value) => this.save(value),
    successMessage: 'Checkout and capture settings saved.',
  });

  constructor() {
    this.settings.load();
  }

  hasUnsavedChanges(): boolean {
    return this.settings.hasUnsavedChanges();
  }

  /** The controller hands over the wire body: `hmacKey` is absent, a string, or null. */
  private save(body: Record<string, unknown>): Observable<CheckoutValue> {
    this.lastRequest.set(JSON.stringify(redact(body, SECRET_KEYS), null, 2));

    switch (this.answer.value) {
      case 'field':
        return failure(400, { code: 'INVALID_REQUEST', message: 'This merchant account does not exist.', field: 'merchantAccount' });
      case 'general':
        return failure(502, { code: 'PROVIDER_UNREACHABLE', message: 'Adyen could not be reached. Try again in a moment.' });
      case 'conflict':
        return failure(409, {
          code: 'CONCURRENT_MODIFICATION',
          message: 'The settings were changed after you opened them.',
          details: { modifiedBy: 'a.nowak', modifiedAt: new Date(Date.now() - 4 * 60_000).toISOString() },
        });
      default:
        if ('hmacKey' in body) {
          this.secret.set({ configured: body['hmacKey'] !== null, changedAt: new Date().toISOString(), changedBy: 'you' });
        }
        this.stored = { ...(body as unknown as Omit<CheckoutValue, 'hmacKey'>), hmacKey: UNTOUCHED };
        return of(this.stored).pipe(delay(500));
    }
  }
}
