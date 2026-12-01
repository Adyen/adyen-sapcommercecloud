import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

import { BButton } from './button.component';
import { BIcon } from './icon.component';

export type BToastVariant = 'success' | 'error' | 'warning' | 'info';

export interface BToastOptions {
  message: string;
  variant: BToastVariant;
  /** Auto-dismiss delay; default 6000 ms. Errors are never dismissed automatically. */
  durationMs?: number;
  actionLabel?: string;
  action?: () => void;
}

export interface BToastItem {
  id: number;
  message: string;
  variant: BToastVariant;
  actionLabel?: string;
  action?: () => void;
}

const ICONS: Record<BToastVariant, string> = {
  success: 'success',
  error: 'critical',
  warning: 'warning',
  info: 'info',
};

/**
 * One toast. It holds no state of its own: BToastService owns the list and the timers, and the
 * region wires the outputs below to it. Errors are announced as alerts, the rest politely.
 */
@Component({
  selector: 'b-toast',
  imports: [BButton, BIcon],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: {
    '[class]': 'hostClass()',
    '[attr.role]': 'toast().variant === "error" ? "alert" : "status"',
    '[attr.aria-live]': 'toast().variant === "error" ? null : "polite"',
    '(mouseenter)': 'paused.emit()',
    '(mouseleave)': 'resumed.emit()',
    '(focusin)': 'paused.emit()',
    '(focusout)': 'onFocusOut($event)',
  },
  template: `
    <span class="b-toast__icon"><b-icon [name]="icon()" /></span>
    <span class="b-toast__message b-typography b-typography--body">{{ toast().message }}</span>
    @if (toast().actionLabel) {
      <button bButton type="button" variant="tertiary" [condensed]="true" class="b-toast__action"
              (click)="onAction()">{{ toast().actionLabel }}</button>
    }
    <button bButton type="button" variant="tertiary" [iconOnly]="true" [condensed]="true" icon="close"
            class="b-toast__dismiss" [attr.aria-label]="dismissLabel()" (click)="dismissed.emit()"></button>
  `,
})
export class BToast {
  readonly toast = input.required<BToastItem>();
  readonly dismissLabel = input('Dismiss notification');

  readonly dismissed = output<void>();
  readonly paused = output<void>();
  readonly resumed = output<void>();

  protected readonly icon = computed(() => ICONS[this.toast().variant]);
  protected readonly hostClass = computed(() => `b-toast b-toast--${this.toast().variant}`);

  protected onAction(): void {
    this.toast().action?.();
    this.dismissed.emit();
  }

  protected onFocusOut(event: FocusEvent): void {
    const host = event.currentTarget as HTMLElement;
    if (!(event.relatedTarget instanceof Node) || !host.contains(event.relatedTarget)) {
      this.resumed.emit();
    }
  }
}
