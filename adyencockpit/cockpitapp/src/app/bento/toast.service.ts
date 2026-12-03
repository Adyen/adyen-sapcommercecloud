import { ApplicationRef, EnvironmentInjector, Injectable, createComponent, inject, signal } from '@angular/core';

import { BToastItem, BToastOptions } from './toast.component';
import { BOverlayStack } from './overlay-stack.service';
import { BToastRegion } from './toast-region.component';

export const TOAST_DEFAULT_DURATION_MS = 6000;
export const TOAST_MAX_VISIBLE = 3;

/**
 * Errors and toasts with an action wait for the user. A keyboard user reaches the toast region only
 * after every other stop on the page, which takes longer than any timeout (WCAG 2.2.1).
 */
function staysOpen(toast: BToastItem): boolean {
  // The action button is drawn when there is a label (toast.component.ts), so the label decides.
  return toast.variant === 'error' || !!toast.actionLabel;
}

interface Timer {
  handle: ReturnType<typeof setTimeout> | null;
  remainingMs: number;
  startedAt: number;
}

@Injectable({ providedIn: 'root' })
export class BToastService {
  private readonly appRef = inject(ApplicationRef);
  private readonly injector = inject(EnvironmentInjector);
  private readonly overlays = inject(BOverlayStack);

  private readonly items = signal<BToastItem[]>([]);
  private readonly timers = new Map<number, Timer>();
  private nextId = 1;
  private mounted = false;

  /** The visible toasts, oldest first. */
  readonly toasts = this.items.asReadonly();

  show(options: BToastOptions): number {
    this.mountRegion();
    const id = this.nextId++;
    const item: BToastItem = {
      id,
      message: options.message,
      variant: options.variant,
      actionLabel: options.actionLabel,
      action: options.action,
    };
    const kept = [...this.items(), item];
    // Over the limit: the oldest toast that would close by itself goes first, so a failure or an action
    // the user has not dealt with is not pushed out by routine ones. The new toast itself is never the
    // one dropped: when every older toast stays, the oldest of them goes.
    while (kept.length > TOAST_MAX_VISIBLE) {
      const index = kept.slice(0, -1).findIndex((toast) => !staysOpen(toast));
      const [dropped] = kept.splice(index === -1 ? 0 : index, 1);
      this.clearTimer(dropped.id);
    }
    this.items.set(kept);

    if (!staysOpen(item)) {
      const remainingMs = options.durationMs ?? TOAST_DEFAULT_DURATION_MS;
      this.timers.set(id, { handle: null, remainingMs, startedAt: 0 });
      this.resume(id);
    }
    return id;
  }

  dismiss(id: number): void {
    this.clearTimer(id);
    this.items.update((list) => list.filter((toast) => toast.id !== id));
  }

  /** Hovering or focusing a toast stops its countdown, keeping what is left. */
  pause(id: number): void {
    const timer = this.timers.get(id);
    if (timer?.handle != null) {
      clearTimeout(timer.handle);
      timer.handle = null;
      timer.remainingMs = Math.max(0, timer.remainingMs - (Date.now() - timer.startedAt));
    }
  }

  resume(id: number): void {
    const timer = this.timers.get(id);
    if (timer && timer.handle == null) {
      timer.startedAt = Date.now();
      timer.handle = setTimeout(() => this.dismiss(id), timer.remainingMs);
    }
  }

  private clearTimer(id: number): void {
    const timer = this.timers.get(id);
    if (timer?.handle != null) {
      clearTimeout(timer.handle);
    }
    this.timers.delete(id);
  }

  private mountRegion(): void {
    if (this.mounted) {
      return;
    }
    this.mounted = true;
    const region = createComponent(BToastRegion, { environmentInjector: this.injector });
    region.setInput('host', this);
    this.appRef.attachView(region.hostView);
    this.overlays.setFloating(region.location.nativeElement);
  }
}
