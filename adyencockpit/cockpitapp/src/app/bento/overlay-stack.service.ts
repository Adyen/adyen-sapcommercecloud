import { Injectable, signal } from '@angular/core';

/**
 * The native dialogs that are open, in the order they opened. While a modal dialog is open the rest
 * of the page is inert, and so is anything in the top layer that is not inside the dialog, so
 * content that must stay usable (the toast region) lives inside the topmost open dialog and goes
 * back to the body when none is open.
 */
@Injectable({ providedIn: 'root' })
export class BOverlayStack {
  private readonly dialogs: HTMLDialogElement[] = [];
  private floating: HTMLElement | null = null;
  private readonly topDialog = signal<HTMLDialogElement | null>(null);

  /** The topmost open dialog, if any. */
  readonly top = this.topDialog.asReadonly();

  register(dialog: HTMLDialogElement): void {
    this.remove(dialog);
    this.dialogs.push(dialog);
    this.sync();
  }

  unregister(dialog: HTMLDialogElement): void {
    this.remove(dialog);
    this.sync();
  }

  /** The element that follows the topmost dialog (or the body). */
  setFloating(element: HTMLElement): void {
    this.floating = element;
    this.sync();
  }

  private remove(dialog: HTMLDialogElement): void {
    const index = this.dialogs.indexOf(dialog);
    if (index >= 0) {
      this.dialogs.splice(index, 1);
    }
  }

  private sync(): void {
    const top = this.dialogs.at(-1) ?? null;
    this.topDialog.set(top);
    const target = top ?? document.body;
    if (this.floating && this.floating.parentElement !== target) {
      target.appendChild(this.floating);
    }
  }
}
