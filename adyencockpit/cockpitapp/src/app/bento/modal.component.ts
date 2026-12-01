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

/**
 * Built on the native dialog element, so Escape and the top layer come from the browser rather than
 * from code here. Tab is kept inside by wrapTabFocus: the browser's own trap lets focus leave for the
 * Backoffice page when the cockpit runs in its iframe. Actions go in an element marked [bModalActions]; a tag beside the title goes in one marked [bModalBadge].
 */
@Component({
  selector: 'b-modal',
  imports: [BButton],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <dialog #dialog
            [class]="'b-modal b-modal--' + size()"
            [attr.aria-labelledby]="titleId"
            (close)="onClosed()"
            (cancel)="onCancel($event)"
            (keydown.escape)="onEscape($event)"
            (keydown)="onKeydown($event)"
            (click)="onDialogClick($event)">
      <div class="b-modal__page">
        <div class="b-modal__header">
          <h2 class="b-typography b-typography--title-m" [id]="titleId">{{ title() }}</h2>
          <ng-content select="[bModalBadge]" />
        </div>
        <div class="b-modal__content b-typography b-typography--body"><ng-content /></div>
        <div class="b-modal__actions"><ng-content select="[bModalActions]" /></div>
        @if (dismissible()) {
          <button bButton type="button" variant="tertiary-with-background" [iconOnly]="true" icon="close"
                  class="b-modal__close-button" aria-label="Close" (click)="open.set(false)"></button>
        }
      </div>
    </dialog>
  `,
  styles: [':host .b-modal__actions:empty { display: none; }'],
})
export class BModal {
  readonly open = model(false);
  readonly title = input.required<string>();
  readonly size = input<'small' | 'medium' | 'large'>('medium');
  readonly closeOnBackdrop = input(true);
  /** False while something must finish first (a pending request): Escape, the backdrop and the X do nothing. */
  readonly dismissible = input(true);

  protected readonly titleId = uniqueId('b-modal-title');
  private readonly overlays = inject(BOverlayStack);
  private readonly dialog = viewChild.required<ElementRef<HTMLDialogElement>>('dialog');

  constructor() {
    effect(() => {
      const element = this.dialog().nativeElement;
      if (this.open() && !element.open) {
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

  /** A click whose target is the dialog itself landed on the backdrop, outside the page. */
  protected onDialogClick(event: MouseEvent): void {
    if (this.closeOnBackdrop() && this.dismissible() && event.target === this.dialog().nativeElement) {
      this.open.set(false);
    }
  }
}
