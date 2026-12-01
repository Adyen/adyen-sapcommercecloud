import { ChangeDetectionStrategy, Component, signal } from '@angular/core';

import { BButton, BEmptyState, BJsonViewer, BSkeleton } from '../../bento';

@Component({
  selector: 'adyen-json-viewer-section',
  imports: [BButton, BEmptyState, BJsonViewer, BSkeleton],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'b-section' },
  template: `
    <h2 class="b-typography b-typography--title-m">JSON viewer</h2>
    <p class="b-typography b-typography--caption muted">Pending UX review</p>
    <div class="row">
      <button bButton type="button" variant="secondary" (click)="state.set('ready')">Payload</button>
      <button bButton type="button" variant="secondary" (click)="state.set('loading')">Loading</button>
      <button bButton type="button" variant="secondary" (click)="state.set('empty')">Empty</button>
      <button bButton type="button" variant="secondary" (click)="state.set('error')">Error</button>
    </div>
    @switch (state()) {
      @case ('loading') { <b-skeleton variant="block" height="160px" label="Loading payload" /> }
      @case ('empty') { <b-empty-state title="No payload" details="This notification carried no data." /> }
      @case ('error') { <p class="b-typography b-typography--body">The payload could not be parsed. Correlation ID: stub-0002.</p> }
      @default { <b-json-viewer [value]="payload" [collapsedDepth]="2" /> }
    }
  `,
  styles: [`
    .row { display: flex; flex-wrap: wrap; align-items: center; gap: var(--b-spacer-060); }
    .muted { margin: 0; color: var(--b-color-label-secondary); }
  `],
})
export class JsonViewerSection {
  protected readonly state = signal<'ready' | 'loading' | 'empty' | 'error'>('ready');

  protected readonly payload = {
    live: false,
    notificationItems: [
      {
        NotificationRequestItem: {
          eventCode: 'AUTHORISATION',
          success: 'true',
          pspReference: '8816123456789012',
          amount: { currency: 'EUR', value: 4999 },
          additionalData: { apiKey: 'raw-value-never-shown', cardSummary: '1111', token: 'raw-token-never-shown' },
        },
      },
    ],
  };
}
