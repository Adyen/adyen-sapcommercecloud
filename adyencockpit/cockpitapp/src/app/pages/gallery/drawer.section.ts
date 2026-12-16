import { ChangeDetectionStrategy, Component, signal } from '@angular/core';

import { BButton, BDrawer, DEFAULT_SECRET_KEYS, BJsonViewer, BSkeleton, BStructuredList, BTag } from '../../bento';

@Component({
  selector: 'adyen-drawer-section',
  imports: [BButton, BDrawer, BJsonViewer, BSkeleton, BStructuredList, BTag],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'b-section' },
  template: `
    <h2 class="b-typography b-typography--title-m">Details drawer</h2>
    <p class="b-typography b-typography--caption muted">Pending UX review</p>
    <div class="row">
      <button bButton type="button" variant="secondary" (click)="state.set('ready'); open.set(true)">Open drawer</button>
      <button bButton type="button" variant="secondary" (click)="state.set('loading'); open.set(true)">Open while loading</button>
      <button bButton type="button" variant="secondary" (click)="state.set('error'); open.set(true)">Open with an error</button>
      <button bButton type="button" variant="secondary" [disabled]="true">Disabled</button>
    </div>

    <b-drawer title="Notification" subtitle="PSP reference 8816123456789012" width="medium" [(open)]="open">
      @switch (state()) {
        @case ('loading') { <b-skeleton variant="text" [lines]="5" /> }
        @case ('error') { <p class="b-typography b-typography--body">The notification could not be loaded. Correlation ID: stub-0001.</p> }
        @default {
          <p><b-tag color="green">Processed</b-tag></p>
          <b-structured-list [items]="facts" />
          <b-json-viewer [value]="payload" [secretKeys]="secretKeys" />
        }
      }
      <div bDrawerActions>
        <button bButton type="button" variant="secondary" [disabled]="state() !== 'ready'">Reprocess</button>
        <button bButton type="button" (click)="open.set(false)">Done</button>
      </div>
    </b-drawer>
  `,
  styles: [`
    .row { display: flex; flex-wrap: wrap; align-items: center; gap: var(--b-spacer-060); }
    .muted { margin: 0; color: var(--b-color-label-secondary); }
  `],
})
export class DrawerSection {
  protected readonly open = signal(false);
  protected readonly state = signal<'ready' | 'loading' | 'error'>('ready');

  protected readonly secretKeys = [...DEFAULT_SECRET_KEYS, 'hmacSignature'];

  protected readonly facts = [
    { label: 'Event code', value: 'AUTHORISATION' },
    { label: 'Received', value: '2026-11-24 14:02' },
    { label: 'Order', value: '00012345' },
  ];

  protected readonly payload = {
    eventCode: 'AUTHORISATION',
    success: 'true',
    pspReference: '8816123456789012',
    additionalData: { hmacSignature: 'stub-signature', cardSummary: '1111' },
  };
}
