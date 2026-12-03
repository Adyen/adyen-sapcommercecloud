import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import type { BToastService } from './toast.service';
import { BToast } from './toast.component';

/**
 * The live region every toast is rendered in. BToastService mounts exactly one of these on first
 * use, so no template has to include it. It takes the service as an input rather than injecting it
 * to keep the two files free of an import cycle. Where it sits in the page is BOverlayStack's business.
 */
@Component({
  selector: 'b-toast-region',
  imports: [BToast],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'b-toast-region', role: 'region', '[attr.aria-label]': 'label()' },
  template: `
    @for (toast of host().toasts(); track toast.id) {
      <b-toast [toast]="toast"
               (dismissed)="host().dismiss(toast.id)"
               (paused)="host().pause(toast.id)"
               (resumed)="host().resume(toast.id)" />
    }
  `,
})
export class BToastRegion {
  readonly host = input.required<BToastService>();
  readonly label = input('Notifications');
}
