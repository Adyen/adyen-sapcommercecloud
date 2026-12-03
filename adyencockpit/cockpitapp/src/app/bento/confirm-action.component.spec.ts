import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { ActionConfirmation, ApiError } from '../core/api-error';
import { toApiError } from '../core/api-error-handling';
import { withConfirmation } from '../core/confirmation';
import { dangerousRouteStub } from '../core/testing/servlet-stub';
import { BConfirmAction } from './confirm-action.component';

@Component({
  imports: [BConfirmAction],
  template: `
    <b-confirm-action [(open)]="open" title="Disconnect store" [consequences]="['Payments stop', 'Open orders keep their state']"
                      [live]="live()" retypeText="Apparel Store DE" [pending]="pending()" [error]="error()"
                      confirmLabel="Disconnect" (confirmed)="onConfirmed($event)" />
  `,
})
class Host {
  private readonly http = inject(HttpClient);
  readonly open = signal(false);
  readonly live = signal(false);
  readonly pending = signal(false);
  readonly error = signal<ApiError | null>(null);
  readonly emitted: ActionConfirmation[] = [];
  /** What the host sends when the modal confirms; replaced by the servlet tests. */
  send: (confirmation: ActionConfirmation) => object = (confirmation) => withConfirmation({}, confirmation);

  onConfirmed(confirmation: ActionConfirmation): void {
    this.emitted.push(confirmation);
    this.http.post('/api/dangerous', this.send(confirmation)).subscribe({
      next: () => this.open.set(false),
      error: (e: unknown) => this.error.set(toApiError(e)),
    });
  }
}

describe('BConfirmAction', () => {
  let fixture: ComponentFixture<Host>;
  const root = (): HTMLElement => fixture.nativeElement;
  const dialog = (): HTMLDialogElement => root().querySelector('dialog')!;
  const reason = (): HTMLTextAreaElement => root().querySelector('textarea')!;
  const retype = (): HTMLInputElement | null => root().querySelector('input[type=text]');
  const confirmButton = (): HTMLButtonElement => root().querySelector('.b-modal__actions .b-button--primary-critical')!;

  beforeEach(async () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(withInterceptors([dangerousRouteStub]))] });
    fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    await openModal();
  });

  async function openModal(): Promise<void> {
    fixture.componentInstance.open.set(true);
    await fixture.whenStable();
  }

  async function write(element: HTMLInputElement | HTMLTextAreaElement, text: string): Promise<void> {
    element.value = text;
    element.dispatchEvent(new Event('input'));
    await fixture.whenStable();
  }

  it('lists the consequences the caller passed', () => {
    expect(Array.from(root().querySelectorAll('.b-confirm-action__consequences li')).map((li) => li.textContent)).toEqual([
      'Payments stop',
      'Open orders keep their state',
    ]);
  });

  describe('on a test store', () => {
    it('needs only a reason, and shows no retype field or LIVE tag', () => {
      expect(retype()).toBeNull();
      expect(root().querySelector('b-tag')).toBeNull();
      expect(confirmButton().disabled).toBe(true);
    });

    it('keeps Confirm disabled for an empty or whitespace-only reason', async () => {
      await write(reason(), '   \n ');
      expect(confirmButton().disabled).toBe(true);
      await write(reason(), 'Rotating credentials');
      expect(confirmButton().disabled).toBe(false);
    });

    it('emits the trimmed reason and no store name', async () => {
      await write(reason(), '  Rotating credentials  ');
      confirmButton().click();
      expect(fixture.componentInstance.emitted).toEqual([{ reason: 'Rotating credentials' }]);
      expect('storeName' in fixture.componentInstance.emitted[0]).toBe(false);
    });
  });

  describe('on a live store', () => {
    beforeEach(async () => {
      fixture.componentInstance.live.set(true);
      await fixture.whenStable();
    });

    it('marks the modal header LIVE and asks for the store name', () => {
      expect(root().querySelector('.b-modal__header b-tag')?.textContent?.trim()).toBe('LIVE');
      expect(root().textContent).toContain('Type Apparel Store DE to confirm');
    });

    it('stays disabled until the reason and the exact name are given', async () => {
      await write(reason(), 'Rotating credentials');
      expect(confirmButton().disabled).toBe(true);

      await write(retype()!, 'apparel store de');
      expect(confirmButton().disabled).toBe(true);
      await write(retype()!, 'Apparel Store D');
      expect(confirmButton().disabled).toBe(true);

      await write(retype()!, 'Apparel Store DE');
      expect(confirmButton().disabled).toBe(false);

      await write(reason(), ' ');
      expect(confirmButton().disabled).toBe(true);
    });

    it('emits the reason and the typed store name', async () => {
      await write(reason(), 'Rotating credentials');
      await write(retype()!, 'Apparel Store DE');
      confirmButton().click();
      expect(fixture.componentInstance.emitted).toEqual([{ reason: 'Rotating credentials', storeName: 'Apparel Store DE' }]);
    });
  });

  it('stays disabled while a request is pending', async () => {
    await write(reason(), 'Rotating credentials');
    fixture.componentInstance.pending.set(true);
    await fixture.whenStable();
    expect(confirmButton().disabled).toBe(true);
  });

  it('closes on Escape', async () => {
    dialog().dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true }));
    await fixture.whenStable();
    expect(fixture.componentInstance.open()).toBe(false);
  });

  it('starts empty every time it opens', async () => {
    fixture.componentInstance.live.set(true);
    await write(reason(), 'Old reason');
    await write(retype()!, 'Apparel Store DE');

    fixture.componentInstance.open.set(false);
    await fixture.whenStable();
    await openModal();

    expect(reason().value).toBe('');
    expect(retype()!.value).toBe('');
    expect(confirmButton().disabled).toBe(true);
  });

  describe('against the servlet stub', () => {
    const errorText = (): string => root().querySelector('.b-confirm-action__body')!.textContent!;

    it('answers a request without the confirmation with CONFIRMATION_REQUIRED, shown as an alert with the reference', async () => {
      fixture.componentInstance.send = () => ({});
      await write(reason(), 'Rotating credentials');
      confirmButton().click();
      await fixture.whenStable();

      expect(fixture.componentInstance.error()).toMatchObject({ code: 'CONFIRMATION_REQUIRED', field: 'confirmation' });
      expect(root().querySelector('b-alert')?.textContent).toContain('Confirm this action to continue.');
      expect(root().querySelector('.b-reference-id')?.textContent).toBe('stub-correlation-1');
      expect(root().querySelector('.b-error-message')).toBeNull();
      expect(fixture.componentInstance.open()).toBe(true);
    });

    it('answers a blank reason with REASON_REQUIRED, shown on the reason field and not as an alert', async () => {
      fixture.componentInstance.send = (c) => withConfirmation({}, { ...c, reason: '   ' });
      await write(reason(), 'Rotating credentials');
      confirmButton().click();
      await fixture.whenStable();

      expect(fixture.componentInstance.error()).toMatchObject({ code: 'REASON_REQUIRED', field: 'confirmation.reason' });
      expect(root().querySelector('.b-error-message')?.textContent).toContain('Give a reason for this action.');
      expect(reason().getAttribute('aria-invalid')).toBe('true');
      expect(root().querySelector('b-alert')).toBeNull();
      expect(errorText()).toContain('Give a reason');
    });

    it('lets a correct request through and the host closes the modal', async () => {
      await write(reason(), 'Rotating credentials');
      confirmButton().click();
      await fixture.whenStable();

      expect(fixture.componentInstance.error()).toBeNull();
      expect(fixture.componentInstance.open()).toBe(false);
    });

    it('hides a field error once that field is edited, and shows a new error again', async () => {
      fixture.componentInstance.error.set({ code: 'REASON_REQUIRED', message: 'Give a reason.', field: 'confirmation.reason', correlationId: 'c-1' });
      await fixture.whenStable();
      expect(root().querySelector('.b-error-message')).not.toBeNull();

      await write(reason(), 'Because');
      expect(root().querySelector('.b-error-message')).toBeNull();
      expect(root().querySelector('b-alert')).toBeNull();

      fixture.componentInstance.error.set({ code: 'REASON_REQUIRED', message: 'Give a reason.', field: 'confirmation.reason', correlationId: 'c-2' });
      await fixture.whenStable();
      expect(root().querySelector('.b-error-message')).not.toBeNull();
    });

    it('shows STORE_NAME_MISMATCH on the retype field', async () => {
      fixture.componentInstance.live.set(true);
      fixture.componentInstance.error.set({
        code: 'STORE_NAME_MISMATCH',
        message: 'The name does not match this store.',
        field: 'confirmation.storeName',
        correlationId: 'c-9',
      });
      await fixture.whenStable();

      expect(retype()!.getAttribute('aria-invalid')).toBe('true');
      expect(root().querySelector('.b-error-message')?.textContent).toContain('does not match');
      expect(root().querySelector('b-alert')).toBeNull();
    });
  });
});

describe('withConfirmation', () => {
  it('adds the confirmation next to the fields of the body without touching them', () => {
    const body = { storeUid: 'apparel' };
    const result = withConfirmation(body, { reason: 'Because', storeName: 'Apparel Store DE' });
    expect(result).toEqual({ storeUid: 'apparel', confirmation: { reason: 'Because', storeName: 'Apparel Store DE' } });
    expect('confirmation' in body).toBe(false);
  });
});

describe('BConfirmAction while a request is pending', () => {
  it('stays open on Escape and on Cancel until the request has finished', async () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(withInterceptors([dangerousRouteStub]))] });
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    fixture.componentInstance.open.set(true);
    fixture.componentInstance.pending.set(true);
    await fixture.whenStable();
    const root = fixture.nativeElement as HTMLElement;
    const dialog = root.querySelector('dialog')!;

    dialog.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true }));
    const cancel = root.querySelector<HTMLButtonElement>('.b-modal__actions button')!;
    expect(cancel.disabled).toBe(true);
    cancel.click();
    await fixture.whenStable();
    expect(fixture.componentInstance.open()).toBe(true);
    expect(root.querySelector('.b-modal__close-button')).toBeNull();

    fixture.componentInstance.pending.set(false);
    await fixture.whenStable();
    dialog.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true }));
    expect(fixture.componentInstance.open()).toBe(false);
  });
});
