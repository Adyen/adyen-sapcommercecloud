import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { BModal } from './modal.component';

@Component({
  imports: [BModal],
  template: `<b-modal title="Create webhook" [(open)]="open"><p>Body</p></b-modal>`,
})
class Host {
  readonly open = signal(false);
}

describe('BModal', () => {
  function setup() {
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    const dialog = fixture.nativeElement.querySelector('dialog') as HTMLDialogElement;
    return { fixture, dialog };
  }

  it('opens the native dialog when open becomes true and closes it when false', async () => {
    const { fixture, dialog } = setup();
    expect(dialog.open).toBe(false);

    fixture.componentInstance.open.set(true);
    await fixture.whenStable();
    expect(dialog.open).toBe(true);

    fixture.componentInstance.open.set(false);
    await fixture.whenStable();
    expect(dialog.open).toBe(false);
  });

  it('sets open back to false when the dialog fires close (Escape)', async () => {
    const { fixture, dialog } = setup();
    fixture.componentInstance.open.set(true);
    await fixture.whenStable();

    dialog.dispatchEvent(new Event('close'));
    expect(fixture.componentInstance.open()).toBe(false);
  });

  it('closes through the close button', async () => {
    const { fixture, dialog } = setup();
    fixture.componentInstance.open.set(true);
    await fixture.whenStable();

    (fixture.nativeElement.querySelector('.b-modal__close-button') as HTMLButtonElement).click();
    expect(fixture.componentInstance.open()).toBe(false);
    await fixture.whenStable();
    expect(dialog.open).toBe(false);
  });

  it('closes on Escape', async () => {
    const { fixture, dialog } = setup();
    fixture.componentInstance.open.set(true);
    await fixture.whenStable();

    dialog.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true }));
    await fixture.whenStable();
    expect(fixture.componentInstance.open()).toBe(false);
    expect(dialog.open).toBe(false);
  });
});
