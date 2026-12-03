import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { BDrawer } from './drawer.component';

@Component({
  imports: [BDrawer],
  template: `
    <button id="opener" type="button" (click)="open.set(true)">Open</button>
    <b-drawer title="Notification" subtitle="PSP 1234" [(open)]="open">
      <p>Facts</p>
      <button id="inside" type="button">In the content</button>
      <div bDrawerActions><button id="reprocess" type="button">Reprocess</button></div>
    </b-drawer>
  `,
})
class Host {
  readonly open = signal(false);
}

describe('BDrawer', () => {
  async function setup() {
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    const dialog = root.querySelector('dialog') as HTMLDialogElement;
    const opener = root.querySelector('#opener') as HTMLButtonElement;
    document.body.appendChild(root);
    return { fixture, root, dialog, opener, host: fixture.componentInstance };
  }

  it('shows the title and subtitle and opens the native dialog through the open model', async () => {
    const { fixture, root, dialog, host } = await setup();
    expect(dialog.open).toBe(false);
    host.open.set(true);
    await fixture.whenStable();
    expect(dialog.open).toBe(true);
    expect(root.querySelector('h2')?.textContent).toContain('Notification');
    expect(root.textContent).toContain('PSP 1234');
    expect(dialog.getAttribute('aria-labelledby')).toBe(root.querySelector('h2')?.id);
  });

  it('closes with the close button, which has an accessible name', async () => {
    const { fixture, root, dialog, host } = await setup();
    host.open.set(true);
    await fixture.whenStable();
    const close = root.querySelector('.b-drawer__close-button') as HTMLButtonElement;
    expect(close.getAttribute('aria-label')).toBe('Close');
    close.click();
    await fixture.whenStable();
    expect(host.open()).toBe(false);
    expect(dialog.open).toBe(false);
  });

  it('closes on Escape', async () => {
    const { fixture, dialog, host } = await setup();
    host.open.set(true);
    await fixture.whenStable();
    dialog.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true }));
    await fixture.whenStable();
    expect(host.open()).toBe(false);
    expect(dialog.open).toBe(false);
  });

  it('orders the tabbable elements as the close button, then the content, then the actions', async () => {
    const { fixture, dialog, host } = await setup();
    host.open.set(true);
    await fixture.whenStable();
    const tabbable = Array.from(dialog.querySelectorAll<HTMLElement>('button, [href], input, select, textarea, [tabindex]:not([tabindex="-1"])'));
    const names = tabbable.map((el) => el.id || el.className.split(' ').find((c) => c.startsWith('b-drawer__')) || el.tagName);
    expect(names).toEqual(['b-drawer__close-button', 'inside', 'reprocess']);
  });

  it('returns focus to the element that had it before opening', async () => {
    const { fixture, opener, host } = await setup();
    opener.focus();
    host.open.set(true);
    await fixture.whenStable();
    (document.querySelector('.b-drawer__close-button') as HTMLButtonElement).focus();
    host.open.set(false);
    await fixture.whenStable();
    expect(document.activeElement).toBe(opener);
  });
});
