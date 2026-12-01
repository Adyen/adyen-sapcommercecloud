import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';

import { BButton, BToastService } from '../../bento';

@Component({
  selector: 'adyen-toast-section',
  imports: [BButton],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'b-section' },
  template: `
    <h2 class="b-typography b-typography--title-m">Toast</h2>
    <p class="b-typography b-typography--caption muted">Pending UX review</p>
    <div class="row">
      <button bButton type="button" variant="secondary" (click)="success()">Success</button>
      <button bButton type="button" variant="secondary" (click)="info()">Info</button>
      <button bButton type="button" variant="secondary" (click)="warning()">Warning</button>
      <button bButton type="button" variant="secondary-critical" (click)="error()">Error (stays until dismissed)</button>
      <button bButton type="button" variant="secondary" (click)="withAction()">With an action (stays until dismissed)</button>
      <button bButton type="button" variant="secondary" [disabled]="true">Disabled</button>
    </div>
    <p class="b-typography b-typography--caption muted">
      Success, info and warning close after 6 seconds; an error or a toast with an action stays until
      dismissed. Hovering or focusing a toast pauses the timer. Up to three are shown; the oldest one that
      would close by itself is dropped first.
    </p>
    @if (undone()) {
      <p class="b-typography b-typography--body">Undo was pressed.</p>
    }
  `,
  styles: [`
    .row { display: flex; flex-wrap: wrap; align-items: center; gap: var(--b-spacer-060); }
    .muted { margin: 0; color: var(--b-color-label-secondary); }
  `],
})
export class ToastSection {
  private readonly toasts = inject(BToastService);
  protected readonly undone = signal(false);

  protected success(): void {
    this.toasts.show({ message: 'Capture and saved cards saved.', variant: 'success' });
  }

  protected info(): void {
    this.toasts.show({ message: 'Settings reloaded from the server.', variant: 'info' });
  }

  protected warning(): void {
    this.toasts.show({ message: 'Manual capture needs a capture step in your order process.', variant: 'warning' });
  }

  protected error(): void {
    this.toasts.show({ message: 'Saving failed. Correlation ID: stub-0001.', variant: 'error' });
  }

  protected withAction(): void {
    this.undone.set(false);
    this.toasts.show({
      message: 'Webhook deleted.',
      variant: 'info',
      actionLabel: 'Undo',
      action: () => this.undone.set(true),
    });
  }
}
