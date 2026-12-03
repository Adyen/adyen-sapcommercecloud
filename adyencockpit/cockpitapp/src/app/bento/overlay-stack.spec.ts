import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { BDrawer } from './drawer.component';
import { BModal } from './modal.component';
import { BToastService } from './toast.service';

@Component({
  imports: [BDrawer, BModal],
  template: `
    <b-drawer title="Details" [(open)]="drawerOpen" [dismissible]="drawerDismissible()">
      <p>Drawer body</p>
      <b-modal title="Confirm" [(open)]="modalOpen" [dismissible]="modalDismissible()"><p>Modal body</p></b-modal>
    </b-drawer>
  `,
})
class Host {
  readonly drawerOpen = signal(false);
  readonly modalOpen = signal(false);
  readonly drawerDismissible = signal(true);
  readonly modalDismissible = signal(true);
}

describe('stacked dialogs', () => {
  afterEach(() => document.querySelectorAll('b-toast-region').forEach((region) => region.remove()));

  async function setup() {
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    const toasts = TestBed.inject(BToastService);
    toasts.show({ message: 'Saved', variant: 'success', durationMs: 60_000 });
    await fixture.whenStable();
    const root = fixture.nativeElement as HTMLElement;
    const drawer = root.querySelector<HTMLDialogElement>('dialog.b-drawer')!;
    const modal = root.querySelector<HTMLDialogElement>('dialog.b-modal')!;
    const region = () => document.querySelector('b-toast-region')!;
    const escape = async (target: Element) => {
      target.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true }));
      await fixture.whenStable();
    };
    return { fixture, host: fixture.componentInstance, toasts, drawer, modal, region, escape };
  }

  it('keeps the toast region in the body while no dialog is open', async () => {
    const { region } = await setup();
    expect(region().parentElement).toBe(document.body);
  });

  it('moves the toast region into an open modal and back to the body when it closes', async () => {
    const { fixture, host, modal, region } = await setup();
    host.drawerOpen.set(true);
    host.modalOpen.set(true);
    await fixture.whenStable();
    expect(region().parentElement).toBe(modal);

    host.modalOpen.set(false);
    await fixture.whenStable();
    // the drawer is still open, so the region goes to it, not to the body
    expect(region().closest('dialog')).not.toBe(modal);
    host.drawerOpen.set(false);
    await fixture.whenStable();
    expect(region().parentElement).toBe(document.body);
  });

  it('puts the region in the topmost dialog when a modal opens inside a drawer', async () => {
    const { fixture, host, drawer, modal, region } = await setup();
    host.drawerOpen.set(true);
    await fixture.whenStable();
    expect(region().parentElement).toBe(drawer);

    host.modalOpen.set(true);
    await fixture.whenStable();
    expect(region().parentElement).toBe(modal);

    host.modalOpen.set(false);
    await fixture.whenStable();
    expect(region().parentElement).toBe(drawer);
  });

  it('keeps toasts that arrive while a modal is open inside that modal', async () => {
    const { fixture, host, toasts, modal, region } = await setup();
    host.drawerOpen.set(true);
    host.modalOpen.set(true);
    await fixture.whenStable();
    toasts.show({ message: 'Later', variant: 'info', durationMs: 60_000 });
    await fixture.whenStable();
    expect(modal.contains(region())).toBe(true);
    expect(region().textContent).toContain('Later');
  });

  it('closes only the inner modal when Escape is pressed inside it', async () => {
    const { fixture, host, modal, escape } = await setup();
    host.drawerOpen.set(true);
    host.modalOpen.set(true);
    await fixture.whenStable();

    await escape(modal.querySelector('p')!);
    expect(host.modalOpen()).toBe(false);
    expect(host.drawerOpen()).toBe(true);
  });

  it('closes the drawer when Escape is pressed in it, outside the modal', async () => {
    const { fixture, host, drawer, escape } = await setup();
    host.drawerOpen.set(true);
    await fixture.whenStable();
    await escape(drawer.querySelector('.b-drawer__content')!);
    expect(host.drawerOpen()).toBe(false);
  });

  it('ignores Escape, the backdrop and the close button while a modal is not dismissible', async () => {
    const { fixture, host, modal, escape } = await setup();
    host.modalDismissible.set(false);
    host.drawerOpen.set(true);
    host.modalOpen.set(true);
    await fixture.whenStable();

    await escape(modal.querySelector('p')!);
    modal.click();
    await fixture.whenStable();
    expect(modal.querySelector('.b-modal__close-button')).toBeNull();
    expect(host.modalOpen()).toBe(true);
    expect(host.drawerOpen()).toBe(true);
  });

  it('ignores Escape and the close button while a drawer is not dismissible', async () => {
    const { fixture, host, drawer, escape } = await setup();
    host.drawerDismissible.set(false);
    host.drawerOpen.set(true);
    await fixture.whenStable();

    await escape(drawer.querySelector('.b-drawer__content')!);
    drawer.click();
    await fixture.whenStable();
    expect(drawer.querySelector('.b-drawer__close-button')).toBeNull();
    expect(host.drawerOpen()).toBe(true);
  });
});
