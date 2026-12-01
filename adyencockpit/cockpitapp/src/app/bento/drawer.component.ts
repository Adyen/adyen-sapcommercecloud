import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  effect,
  inject,
  input,
  model,
  viewChild,
} from '@angular/core';

import { BButton } from './button.component';
import { uniqueId } from './form-control';
import { wrapTabFocus } from './dialog-focus';
import { BOverlayStack } from './overlay-stack.service';

export type BDrawerWidth = 'medium' | 'large';

/**
 * A details drawer that slides in from the right. Like b-modal it is built on the native dialog
 * element, so Escape and the top layer come from the browser; Tab is kept inside by wrapTabFocus,
 * because the browser's own trap lets focus out of the Backoffice iframe. Actions go in an
 * element marked [bDrawerActions]. Focus goes back to the element that had it before opening.
 */
@Component({
  selector: 'b-drawer',
  imports: [BButton],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'b-drawer-host' },
  template: `
    <dialog #dialog
            [class]="'b-drawer b-drawer--' + width()"
            [attr.aria-labelledby]="titleId"
            (close)="onClosed()"
            (cancel)="onCancel($event)"
            (keydown.escape)="onEscape($event)"
            (keydown)="onKeydown($event)"
            (click)="onDialogClick($event)">
      <div class="b-drawer__page">
        <div class="b-drawer__header">
          <div class="b-drawer__heading">
            <h2 class="b-typography b-typography--title-m" [id]="titleId">{{ title() }}</h2>
            @if (subtitle()) {
              <p class="b-drawer__subtitle b-typography b-typography--caption">{{ subtitle() }}</p>
            }
          </div>
          @if (dismissible()) {
            <button bButton type="button" variant="tertiary-with-background" [iconOnly]="true" icon="close"
                    class="b-drawer__close-button" [attr.aria-label]="closeLabel()" (click)="open.set(false)"></button>
          }
        </div>
        <div class="b-drawer__content b-typography b-typography--body"><ng-content /></div>
        <div class="b-drawer__actions"><ng-content select="[bDrawerActions]" /></div>
      </div>
    </dialog>
  `,
  styles: [':host .b-drawer__actions:empty { display: none; }'],
})
export class BDrawer {
  readonly open = model(false);
  readonly title = input.required<string>();
  readonly subtitle = input<string | null>(null);
  readonly width = input<BDrawerWidth>('medium');
  readonly closeLabel = input('Close');
  readonly closeOnBackdrop = input(true);
  /** False while something must finish first: Escape, the scrim and the X do nothing. */
  readonly dismissible = input(true);

  protected readonly titleId = uniqueId('b-drawer-title');
  private readonly overlays = inject(BOverlayStack);
  private readonly dialog = viewChild.required<ElementRef<HTMLDialogElement>>('dialog');
  private opener: HTMLElement | null = null;

  constructor() {
    effect(() => {
      const element = this.dialog().nativeElement;
      if (this.open() && !element.open) {
        this.opener = document.activeElement instanceof HTMLElement ? document.activeElement : null;
        element.showModal();
        this.overlays.register(element);
      } else if (!this.open() && element.open) {
        this.overlays.unregister(element);
        element.close();
      }
    });
    inject(DestroyRef).onDestroy(() => this.overlays.unregister(this.dialog().nativeElement));
  }

  protected onClosed(): void {
    this.overlays.unregister(this.dialog().nativeElement);
    this.open.set(false);
    const opener = this.opener;
    this.opener = null;
    if (opener?.isConnected) {
      opener.focus();
    }
  }

  protected onCancel(event: Event): void {
    if (!this.dismissible()) {
      event.preventDefault();
    }
  }

  /** Tab stays inside the dialog, also when the cockpit runs in the Backoffice iframe. */
  protected onKeydown(event: KeyboardEvent): void {
    wrapTabFocus(this.dialog().nativeElement, event);
  }

  /** Only this dialog's own Escape counts: one pressed inside a nested dialog must not close this one too. */
  protected onEscape(event: Event): void {
    if ((event.target as Element).closest('dialog') !== this.dialog().nativeElement) {
      return;
    }
    event.preventDefault();
    event.stopPropagation();
    if (this.dismissible()) {
      this.open.set(false);
    }
  }

  /** A click whose target is the dialog itself landed on the scrim, outside the page. */
  protected onDialogClick(event: MouseEvent): void {
    if (this.closeOnBackdrop() && this.dismissible() && event.target === this.dialog().nativeElement) {
      this.open.set(false);
    }
  }
}
