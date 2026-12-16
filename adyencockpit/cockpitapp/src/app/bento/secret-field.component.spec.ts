import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { FormControl, ReactiveFormsModule } from '@angular/forms';

import { BSecretField, SecretChange } from './secret-field.component';

@Component({
  imports: [ReactiveFormsModule, BSecretField],
  template: `
    <b-secret-field label="HMAC key" technicalName="adyenHmacKey" [formControl]="control"
                    [configured]="configured()" [changedAt]="changedAt()" [changedBy]="changedBy()" />
  `,
})
class Host {
  readonly control = new FormControl<SecretChange>({ kind: 'untouched' }, { nonNullable: true });
  readonly configured = signal(true);
  readonly changedAt = signal<string | null>('2026-11-20T09:30:00Z');
  readonly changedBy = signal<string | null>('a.nowak');
}

describe('BSecretField', () => {
  let fixture: ComponentFixture<Host>;
  const root = (): HTMLElement => fixture.nativeElement;
  const input = (): HTMLInputElement | null => root().querySelector('input');
  const button = (text: string): HTMLButtonElement | undefined =>
    Array.from(root().querySelectorAll<HTMLButtonElement>('button')).find((b) => b.textContent?.trim() === text);

  beforeEach(async () => {
    fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    await fixture.whenStable();
  });

  async function click(text: string): Promise<void> {
    button(text)!.click();
    await fixture.whenStable();
  }

  async function typeSecret(text: string): Promise<void> {
    input()!.value = text;
    input()!.dispatchEvent(new Event('input'));
    await fixture.whenStable();
  }

  it('shows who configured it and when, never a value', () => {
    const status = root().querySelector('.b-secret-field__status')!.textContent!;
    expect(status).toContain('Configured · changed');
    expect(status).toContain('2026');
    expect(status).toContain('by a.nowak');
    expect(input()).toBeNull();
    expect(root().textContent).not.toMatch(/[*•]{3,}/);
  });

  it('omits the parts that are missing', async () => {
    fixture.componentInstance.changedBy.set(null);
    fixture.componentInstance.changedAt.set(null);
    await fixture.whenStable();
    expect(root().querySelector('.b-secret-field__status')!.textContent!.trim()).toBe('Configured');

    fixture.componentInstance.changedBy.set('a.nowak');
    await fixture.whenStable();
    expect(root().querySelector('.b-secret-field__status')!.textContent!.trim()).toBe('Configured · changed by a.nowak');
  });

  it('says "Not configured" and offers Set but not Remove', async () => {
    fixture.componentInstance.configured.set(false);
    await fixture.whenStable();
    expect(root().querySelector('.b-secret-field__status')!.textContent!.trim()).toBe('Not configured');
    expect(button('Set')).toBeDefined();
    expect(button('Replace')).toBeUndefined();
    expect(root().querySelector('.b-secret-field__actions')!.textContent).not.toContain('Remove');
  });

  it('opens a password input on Replace and reports the typed value as a set', async () => {
    await click('Replace');
    expect(input()!.type).toBe('password');
    expect(input()!.getAttribute('autocomplete')).toBe('off');
    expect(input()!.hasAttribute('data-1p-ignore')).toBe(true);
    expect(input()!.getAttribute('data-lpignore')).toBe('true');
    expect(input()!.getAttribute('data-form-type')).toBe('other');
    await typeSecret('s3cret');
    expect(fixture.componentInstance.control.value).toEqual({ kind: 'set', value: 's3cret' });
  });

  it('treats an emptied input as untouched, never as an empty secret', async () => {
    await click('Replace');
    await typeSecret('abc');
    await typeSecret('');
    expect(fixture.componentInstance.control.value).toEqual({ kind: 'untouched' });
  });

  it('treats a whitespace-only input as untouched and sends a real value exactly as typed', async () => {
    await click('Replace');
    await typeSecret('   ');
    expect(fixture.componentInstance.control.value).toEqual({ kind: 'untouched' });
    await typeSecret(' pa ss ');
    expect(fixture.componentInstance.control.value).toEqual({ kind: 'set', value: ' pa ss ' });
  });

  it('moves focus to the input after Replace and to the control that takes over after Cancel, Remove and Undo', async () => {
    await click('Replace');
    expect(document.activeElement).toBe(input());

    await click('Cancel');
    expect(document.activeElement).toBe(button('Replace'));

    await click('Remove');
    root().querySelector<HTMLButtonElement>('.b-modal__actions .b-button--primary-critical')!.click();
    await fixture.whenStable();
    expect(document.activeElement).toBe(button('Undo'));

    await click('Undo');
    expect(document.activeElement).toBe(button('Replace'));
  });

  it('offers Show and Hide only while the user is typing, and toggles the input type', async () => {
    expect(button('Show')).toBeUndefined();
    await click('Replace');
    await typeSecret('s3cret');
    await click('Show');
    expect(input()!.type).toBe('text');
    expect(button('Hide')).toBeDefined();
    await click('Hide');
    expect(input()!.type).toBe('password');

    await click('Cancel');
    expect(button('Show')).toBeUndefined();
    expect(button('Hide')).toBeUndefined();
  });

  it('clears the typed value on Cancel and goes back to untouched', async () => {
    await click('Replace');
    await typeSecret('s3cret');
    await click('Cancel');

    expect(fixture.componentInstance.control.value).toEqual({ kind: 'untouched' });
    expect(input()).toBeNull();
    expect(root().outerHTML).not.toContain('s3cret');
    await click('Replace');
    expect(input()!.value).toBe('');
  });

  it('asks before removing, and Undo takes the removal back', async () => {
    await click('Remove');
    expect(fixture.componentInstance.control.value).toEqual({ kind: 'untouched' });

    root().querySelector<HTMLButtonElement>('.b-modal__actions .b-button--primary-critical')!.click();
    await fixture.whenStable();
    expect(fixture.componentInstance.control.value).toEqual({ kind: 'remove' });
    expect(root().querySelector('.b-secret-field__status')!.textContent).toContain('Will be removed on save');
    expect(button('Replace')).toBeUndefined();

    await click('Undo');
    expect(fixture.componentInstance.control.value).toEqual({ kind: 'untouched' });
    expect(button('Replace')).toBeDefined();
  });

  it('does not remove when the confirmation is declined', async () => {
    await click('Remove');
    await click('Keep it');
    expect(fixture.componentInstance.control.value).toEqual({ kind: 'untouched' });
  });

  it('goes back to rest, typed text gone, when the form resets the control', async () => {
    await click('Replace');
    await typeSecret('s3cret');
    fixture.componentInstance.control.reset();
    await fixture.whenStable();

    expect(input()).toBeNull();
    expect(root().outerHTML).not.toContain('s3cret');
  });

  it('disables every action when the control is disabled', async () => {
    fixture.componentInstance.control.disable();
    await fixture.whenStable();
    expect(button('Replace')!.disabled).toBe(true);
    expect(button('Remove')!.disabled).toBe(true);
  });

  it('keeps Show, Hide and Cancel disabled while the form is locked, so a typed secret survives a failed save', async () => {
    await click('Replace');
    await typeSecret('s3cret');
    await click('Show');
    expect(input()!.type).toBe('text');
    fixture.componentInstance.control.disable();
    await fixture.whenStable();

    expect(input()!.type).toBe('password');
    expect(button('Show')!.disabled).toBe(true);
    expect(button('Cancel')!.disabled).toBe(true);
    button('Cancel')!.click();
    await fixture.whenStable();
    expect(fixture.componentInstance.control.getRawValue()).toEqual({ kind: 'set', value: 's3cret' });
    expect(input()).not.toBeNull();
  });
});
