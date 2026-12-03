import { ChangeDetectionStrategy, Component } from '@angular/core';
import { FormControl, ReactiveFormsModule } from '@angular/forms';

import { BCard, BSecretField } from '../../bento';
import { SecretChange } from '../../core/secret-change';

/** Stub data only. Each field shows the value it reports, which is what a save would turn into a request. */
@Component({
  selector: 'adyen-secret-field-section',
  imports: [ReactiveFormsModule, BCard, BSecretField],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'b-section' },
  template: `
    <h2 class="b-typography b-typography--title-m">Secret field</h2>
    <p class="b-typography b-typography--caption muted">Pending UX review</p>
    <div class="grid-2">
      <b-card title="Not configured">
        <b-secret-field label="API key" technicalName="adyenApiKey" [configured]="false" [formControl]="notConfigured" />
        <p class="b-typography b-typography--caption muted">Reports: {{ describe(notConfigured.value) }}</p>
      </b-card>
      <b-card title="Configured">
        <b-secret-field label="HMAC key" technicalName="adyenHmacKey" [configured]="true"
                        changedAt="2026-11-20T09:30:00Z" changedBy="k.pieloch" [formControl]="configured" />
        <p class="b-typography b-typography--caption muted">Reports: {{ describe(configured.value) }}</p>
      </b-card>
      <b-card title="Replacing">
        <b-secret-field label="HMAC key" technicalName="adyenHmacKey" [configured]="true"
                        changedAt="2026-11-20T09:30:00Z" changedBy="k.pieloch" [formControl]="replacing" />
        <p class="b-typography b-typography--caption muted">Press Replace and type to see Show and Hide.</p>
      </b-card>
      <b-card title="Will be removed">
        <b-secret-field label="Client key" technicalName="adyenClientKey" [configured]="true" [formControl]="removed" />
        <p class="b-typography b-typography--caption muted">Reports: {{ describe(removed.value) }}</p>
      </b-card>
      <b-card title="Disabled">
        <b-secret-field label="HMAC key" technicalName="adyenHmacKey" [configured]="true"
                        changedAt="2026-11-20T09:30:00Z" changedBy="k.pieloch" [formControl]="disabled" />
      </b-card>
      <b-card title="With an error">
        <b-secret-field label="HMAC key" technicalName="adyenHmacKey" [configured]="true" [formControl]="withError"
                        error="This key is not a valid hexadecimal string." />
      </b-card>
    </div>
  `,
  styles: [`
    .grid-2 { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: var(--b-spacer-060); }
    .muted { margin: var(--b-spacer-040) 0 0; color: var(--b-color-label-secondary); }
  `],
})
export class SecretFieldSection {
  protected readonly notConfigured = new FormControl<SecretChange>({ kind: 'untouched' }, { nonNullable: true });
  protected readonly configured = new FormControl<SecretChange>({ kind: 'untouched' }, { nonNullable: true });
  protected readonly replacing = new FormControl<SecretChange>({ kind: 'untouched' }, { nonNullable: true });
  protected readonly removed = new FormControl<SecretChange>({ kind: 'remove' }, { nonNullable: true });
  protected readonly disabled = new FormControl<SecretChange>({ value: { kind: 'untouched' }, disabled: true }, { nonNullable: true });
  protected readonly withError = new FormControl<SecretChange>({ kind: 'untouched' }, { nonNullable: true });

  /** The kind only: even in a gallery the typed text is not echoed back onto the page. */
  protected describe(change: SecretChange): string {
    return change.kind;
  }
}
