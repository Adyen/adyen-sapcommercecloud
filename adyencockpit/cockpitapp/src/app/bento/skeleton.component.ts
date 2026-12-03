import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

export type BSkeletonVariant = 'text' | 'block' | 'circle';

/** A loading placeholder. The shapes are hidden from assistive technology; the label is announced once. */
@Component({
  selector: 'b-skeleton',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '[class]': 'hostClass()', role: 'status' },
  template: `
    <span class="b-skeleton__label">{{ label() }}</span>
    @for (line of lineList(); track line) {
      <span class="b-skeleton__shape" aria-hidden="true"
            [style.width]="shapeWidth(line)" [style.height]="height()"></span>
    }
  `,
})
export class BSkeleton {
  readonly variant = input<BSkeletonVariant>('text');
  /** Number of text lines; applies to the text variant only. */
  readonly lines = input(1);
  /** Any CSS length. Defaults to the full width for text and block, and to the height for a circle. */
  readonly width = input<string | null>(null);
  readonly height = input<string | null>(null);
  readonly label = input('Loading');

  protected readonly hostClass = computed(() => `b-skeleton b-skeleton--${this.variant()}`);
  protected readonly lineList = computed(() => {
    const count = this.variant() === 'text' ? Math.max(1, Math.floor(this.lines())) : 1;
    return Array.from({ length: count }, (_, index) => index);
  });

  /** The last of several text lines is shorter, like the end of a paragraph. */
  protected shapeWidth(line: number): string | null {
    const explicit = this.width();
    if (explicit) {
      return explicit;
    }
    if (this.variant() === 'circle') {
      return this.height();
    }
    return this.variant() === 'text' && line > 0 && line === this.lineList().length - 1 ? '60%' : null;
  }
}
