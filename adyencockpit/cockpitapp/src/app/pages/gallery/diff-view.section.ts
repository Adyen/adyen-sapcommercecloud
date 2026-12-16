import { ChangeDetectionStrategy, Component, signal } from '@angular/core';

import { BButton, BDiffChange, BDiffView } from '../../bento';

@Component({
  selector: 'adyen-diff-view-section',
  imports: [BButton, BDiffView],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'b-section' },
  template: `
    <h2 class="b-typography b-typography--title-m">Diff view</h2>
    <p class="b-typography b-typography--caption muted">Pending UX review</p>
    <div class="row">
      <button bButton type="button" variant="secondary" (click)="empty.set(!empty())">
        {{ empty() ? 'Show changes' : 'Show empty state' }}
      </button>
    </div>
    <b-diff-view [changes]="empty() ? [] : changes" />
  `,
  styles: [`
    .row { display: flex; flex-wrap: wrap; align-items: center; gap: var(--b-spacer-060); }
    .muted { margin: 0; color: var(--b-color-label-secondary); }
  `],
})
export class DiffViewSection {
  protected readonly empty = signal(false);

  protected readonly changes: BDiffChange[] = [
    { label: 'Capture mode', field: 'captureMode', before: 'Immediate', after: 'Manual' },
    { label: 'Allowed cards', field: 'allowedCards', before: null, after: 'amex' },
    { label: 'Installments', field: 'installments', before: 'BR rule', after: null },
    {
      label: 'Checkout API key',
      field: 'apiKey',
      before: 'never-shown-before',
      after: 'never-shown-after',
      secret: true,
      fingerprintBefore: 'a91f',
      fingerprintAfter: '07c3',
    },
  ];
}
