import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

export interface BDiffChange {
  label: string;
  /** The technical field name, shown in a monospace face next to the label. */
  field?: string;
  before: string | null;
  after: string | null;
  /** A secret is never rendered, whatever before and after hold; only its fingerprints are. */
  secret?: boolean;
  fingerprintBefore?: string;
  fingerprintAfter?: string;
}

type DiffKind = 'added' | 'removed' | 'changed' | 'unchanged';

interface DiffRow {
  change: BDiffChange;
  kind: DiffKind;
  kindLabel: string;
  before: string | null;
  after: string | null;
  fingerprints: string | null;
}

/** Before and after for configuration changes. What changed is said in words, not only in colour. */
@Component({
  selector: 'b-diff-view',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'b-diff-view' },
  template: `
    @if (rows().length === 0) {
      <p class="b-diff-view__empty b-typography b-typography--body">{{ emptyLabel() }}</p>
    } @else {
      <ul class="b-diff-view__list">
        @for (row of rows(); track $index) {
          <li class="b-diff-view__row" [class]="'b-diff-view__row b-diff-view__row--' + row.kind">
            <div class="b-diff-view__name">
              <span class="b-typography b-typography--body b-typography--body-stronger">{{ row.change.label }}</span>
              @if (row.change.field) {
                <code class="b-diff-view__field b-typography b-typography--caption">{{ row.change.field }}</code>
              }
            </div>
            <div class="b-diff-view__values b-typography b-typography--body">
              @if (row.change.secret) {
                <span class="b-diff-view__value b-diff-view__value--secret">
                  <span class="b-diff-view__kind">{{ row.kindLabel }}</span>
                  @if (row.fingerprints) {
                    <code class="b-diff-view__fingerprints">{{ row.fingerprints }}</code>
                  }
                </span>
              } @else if (row.change.before === null && row.change.after === null) {
                <span class="b-diff-view__value b-diff-view__value--muted">{{ notSetLabel() }}</span>
              } @else {
                <span class="b-diff-view__value b-diff-view__value--before"
                      [class.b-diff-view__value--muted]="row.before === notSetLabel()">
                  <span class="b-diff-view__side">{{ beforeLabel() }}</span>{{ row.before }}
                </span>
                <span class="b-diff-view__arrow" aria-hidden="true">&rarr;</span>
                <span class="b-diff-view__value b-diff-view__value--after"
                      [class.b-diff-view__value--muted]="row.after === removedLabel()">
                  <span class="b-diff-view__side">{{ afterLabel() }}</span>{{ row.after }}
                </span>
                <span class="b-diff-view__kind">{{ row.kindLabel }}</span>
              }
            </div>
          </li>
        }
      </ul>
    }
  `,
})
export class BDiffView {
  readonly changes = input<BDiffChange[]>([]);
  readonly emptyLabel = input('No changes');
  readonly notSetLabel = input('Not set');
  readonly removedLabel = input('Removed');
  readonly addedKindLabel = input('Added');
  readonly changedKindLabel = input('Changed');
  readonly unchangedKindLabel = input('Unchanged');
  readonly beforeLabel = input('Before: ');
  readonly afterLabel = input('After: ');

  protected readonly rows = computed<DiffRow[]>(() =>
    this.changes().map((change) => this.toRow(change)),
  );

  protected toRow(change: BDiffChange): DiffRow {
    if (change.secret) {
      const parts = [change.fingerprintBefore, change.fingerprintAfter]
        .filter((fingerprint): fingerprint is string => !!fingerprint)
        .map((fingerprint) => `…${fingerprint}`);
      const kind: DiffKind = !change.fingerprintBefore && change.fingerprintAfter ? 'added'
        : change.fingerprintBefore && !change.fingerprintAfter ? 'removed' : 'changed';
      return {
        change,
        kind,
        kindLabel: kind === 'added' ? this.addedKindLabel() : kind === 'removed' ? this.removedLabel() : this.changedKindLabel(),
        before: null,
        after: null,
        fingerprints: parts.length ? parts.join(' → ') : null,
      };
    }
    const kind: DiffKind =
      change.before === null && change.after !== null ? 'added'
        : change.after === null && change.before !== null ? 'removed'
          : change.before === change.after ? 'unchanged' : 'changed';
    const kindLabel = {
      added: this.addedKindLabel(),
      removed: this.removedLabel(),
      changed: this.changedKindLabel(),
      unchanged: this.unchangedKindLabel(),
    }[kind];
    return {
      change,
      kind,
      kindLabel,
      before: change.before === null ? this.notSetLabel() : change.before,
      after: change.after === null ? this.removedLabel() : change.after,
      fingerprints: null,
    };
  }
}
