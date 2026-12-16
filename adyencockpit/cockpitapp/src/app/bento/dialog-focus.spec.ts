import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { tabStopsIn, wrapTabFocus } from './dialog-focus';
import { BDrawer } from './drawer.component';
import { BModal } from './modal.component';

function tab(target: Element, shiftKey = false): KeyboardEvent {
  const event = new KeyboardEvent('keydown', { key: 'Tab', shiftKey, bubbles: true, cancelable: true });
  target.dispatchEvent(event);
  return event;
}

describe('wrapTabFocus', () => {
  let dialog: HTMLDialogElement;

  beforeEach(() => {
    document.body.innerHTML = `
      <dialog open>
        <button id="first" type="button">First</button>
        <button type="button" disabled>Disabled</button>
        <input type="hidden" />
        <span tabindex="-1">Not a stop</span>
        <div hidden><button type="button">Hidden</button></div>
        <input id="middle" />
        <dialog open><button id="nested" type="button">Nested</button></dialog>
        <button id="last" type="button">Last</button>
      </dialog>`;
    dialog = document.body.querySelector('dialog') as HTMLDialogElement;
    dialog.addEventListener('keydown', (event) => wrapTabFocus(dialog, event));
  });

  afterEach(() => (document.body.innerHTML = ''));

  const byId = (id: string) => document.getElementById(id) as HTMLElement;

  it('counts only enabled, shown stops that belong to this dialog', () => {
    expect(tabStopsIn(dialog).map((element) => element.id)).toEqual(['first', 'middle', 'last']);
  });

  it('moves Tab on the last stop to the first one', () => {
    byId('last').focus();
    const event = tab(byId('last'));
    expect(event.defaultPrevented).toBe(true);
    expect(document.activeElement).toBe(byId('first'));
  });

  it('moves Shift+Tab on the first stop to the last one', () => {
    byId('first').focus();
    const event = tab(byId('first'), true);
    expect(event.defaultPrevented).toBe(true);
    expect(document.activeElement).toBe(byId('last'));
  });

  it('leaves every other Tab to the browser', () => {
    byId('middle').focus();
    expect(tab(byId('middle')).defaultPrevented).toBe(false);
    expect(tab(byId('middle'), true).defaultPrevented).toBe(false);
    expect(document.activeElement).toBe(byId('middle'));
  });

  it('ignores a Tab pressed inside a nested dialog', () => {
    byId('nested').focus();
    expect(tab(byId('nested')).defaultPrevented).toBe(false);
    expect(document.activeElement).toBe(byId('nested'));
  });

  it('skips controls of a disabled fieldset', () => {
    document.body.innerHTML = `
      <dialog open>
        <button id="only" type="button">Only</button>
        <fieldset disabled><button type="button">Off</button></fieldset>
      </dialog>`;
    const withFieldset = document.body.querySelector('dialog') as HTMLDialogElement;
    expect(tabStopsIn(withFieldset).map((element) => element.id)).toEqual(['only']);
  });

  it('stops once per radio group, on the checked radio, and wraps from any radio of the last group', () => {
    document.body.innerHTML = `
      <dialog open>
        <button id="first" type="button">First</button>
        <input type="radio" name="mode" id="auto" />
        <input type="radio" name="mode" id="manual" checked />
        <input type="radio" name="mode" id="delayed" />
      </dialog>`;
    const withRadios = document.body.querySelector('dialog') as HTMLDialogElement;
    withRadios.addEventListener('keydown', (event) => wrapTabFocus(withRadios, event));
    expect(tabStopsIn(withRadios).map((element) => element.id)).toEqual(['first', 'manual']);
    byId('manual').focus();
    expect(tab(byId('manual')).defaultPrevented).toBe(true);
    expect(document.activeElement).toBe(byId('first'));
  });

  it('keeps focus in a dialog without stops', () => {
    document.body.innerHTML = '<dialog open tabindex="-1"><p>Nothing to focus</p></dialog>';
    const empty = document.body.querySelector('dialog') as HTMLDialogElement;
    empty.addEventListener('keydown', (event) => wrapTabFocus(empty, event));
    expect(tab(empty).defaultPrevented).toBe(true);
  });
});

@Component({
  imports: [BDrawer, BModal],
  template: `
    <b-drawer title="Notification" [(open)]="drawerOpen">
      <div bDrawerActions><button id="drawer-last" type="button">Reprocess</button></div>
    </b-drawer>
    <b-modal title="Create new webhook" [(open)]="modalOpen">
      <input id="modal-first" />
      <div bModalActions><button type="button">Save</button></div>
    </b-modal>
  `,
})
class Host {
  readonly drawerOpen = signal(false);
  readonly modalOpen = signal(false);
}

describe('b-drawer and b-modal keep Tab inside', () => {
  async function open(which: 'drawer' | 'modal') {
    const fixture = TestBed.createComponent(Host);
    document.body.appendChild(fixture.nativeElement);
    (which === 'drawer' ? fixture.componentInstance.drawerOpen : fixture.componentInstance.modalOpen).set(true);
    await fixture.whenStable();
    const root = fixture.nativeElement as HTMLElement;
    const dialog = root.querySelector(which === 'drawer' ? '.b-drawer' : '.b-modal') as HTMLDialogElement;
    return { root, dialog, fixture };
  }

  it('wraps from the drawer action back to its close button', async () => {
    const { root, dialog, fixture } = await open('drawer');
    const last = root.querySelector('#drawer-last') as HTMLButtonElement;
    last.focus();
    expect(tab(last).defaultPrevented).toBe(true);
    expect(document.activeElement).toBe(dialog.querySelector('.b-drawer__close-button'));
    fixture.destroy();
  });

  it('wraps from the first modal field back to its close button with Shift+Tab', async () => {
    const { root, dialog, fixture } = await open('modal');
    const first = root.querySelector('#modal-first') as HTMLInputElement;
    first.focus();
    expect(tab(first, true).defaultPrevented).toBe(true);
    expect(document.activeElement).toBe(dialog.querySelector('.b-modal__close-button'));
    fixture.destroy();
  });
});
