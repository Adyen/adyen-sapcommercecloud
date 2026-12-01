import { ChangeDetectionStrategy, Component } from '@angular/core';

import { BCard, BSkeleton } from '../../bento';

@Component({
  selector: 'adyen-skeleton-section',
  imports: [BCard, BSkeleton],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'b-section' },
  template: `
    <h2 class="b-typography b-typography--title-m">Skeleton</h2>
    <p class="b-typography b-typography--caption muted">Pending UX review</p>
    <div class="grid-3">
      <b-card>
        <div class="stack">
          <b-skeleton variant="circle" height="40px" label="Loading profile" />
          <b-skeleton variant="text" [lines]="3" label="Loading description" />
        </div>
      </b-card>
      <b-card>
        <div class="stack">
          <b-skeleton variant="block" height="120px" label="Loading chart" />
        </div>
      </b-card>
      <b-card>
        <div class="stack">
          <b-skeleton variant="text" width="40%" label="Loading form label" />
          <b-skeleton variant="block" height="40px" label="Loading form field" />
        </div>
      </b-card>
    </div>
  `,
  styles: [`
    .grid-3 { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: var(--b-spacer-060); }
    .stack { display: flex; flex-direction: column; gap: var(--b-spacer-060); }
    .muted { margin: 0; color: var(--b-color-label-secondary); }
  `],
})
export class SkeletonSection {}
