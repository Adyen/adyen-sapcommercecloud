import { ChangeDetectionStrategy, Component, computed, input, signal } from '@angular/core';

import { BButton } from './button.component';
import { BIcon } from './icon.component';

export const DEFAULT_SECRET_KEYS: readonly string[] = [
  'password', 'secret', 'apiKey', 'hmacKey', 'token', 'authorization', 'cardNumber', 'cvc',
  'privateKey', 'securityCode', 'encryptedSecurityCode', 'cvv', 'clientSecret', 'cookie',
];

/** Case, separators and punctuation do not matter: `api_key`, `x-api-key` and `apiKey` are one name. */
const normalise = (name: string): string => name.toLowerCase().replace(/[^a-z0-9]/g, '');

export const JSON_MASK = '•••• hidden';

interface JsonLine {
  path: string;
  depth: number;
  key: string | null;
  comma: boolean;
  kind: 'leaf' | 'open' | 'close' | 'collapsed';
  /** The literal for a leaf, the opening bracket for open and collapsed, the closing one for close. */
  text: string;
  summary: string;
  masked: boolean;
  type: string;
}

type Container = Record<string, unknown> | unknown[];

/** Stands where a secret was in the safe copy; serialises as the mask, and is never mistaken for data. */
class MaskedValue {
  toJSON(): string {
    return JSON_MASK;
  }
}

function isContainer(value: unknown): value is Container {
  return typeof value === 'object' && value !== null && !(value instanceof MaskedValue);
}

/**
 * Renders already-parsed JSON as a foldable tree. Values under keys named like secrets are replaced
 * by a mask before anything is rendered or copied: the raw value never reaches the DOM or the clipboard.
 */
@Component({
  selector: 'b-json-viewer',
  imports: [BButton, BIcon],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'b-code-snippet b-json-viewer' },
  template: `
    <div class="b-code-snippet__action-bar b-typography b-typography--caption">
      <span>{{ language() }}</span>
      <span class="b-json-viewer__tools">
        <button bButton type="button" variant="tertiary" [condensed]="true" (click)="expandAll()">Expand all</button>
        <button bButton type="button" variant="tertiary" [condensed]="true" (click)="collapseAll()">Collapse all</button>
        <button bButton type="button" variant="tertiary" [condensed]="true" [icon]="copied() ? 'check' : 'copy'"
                (click)="copy()">{{ copyFailed() ? 'Copy failed' : copied() ? 'Copied' : 'Copy' }}</button>
      </span>
    </div>
    @if (hasMasked()) {
      <p class="b-json-viewer__notice b-typography b-typography--caption">{{ maskedNotice() }}</p>
    }
    <div class="b-json-viewer__tree b-code-snippet__code-area">
      @for (line of lines(); track line.path + line.kind) {
        <div class="b-json-viewer__line" [style.--b-json-depth]="line.depth">
          @if (line.kind === 'open' || line.kind === 'collapsed') {
            <button type="button" class="b-json-viewer__toggle"
                    [attr.aria-expanded]="line.kind === 'open'"
                    [attr.aria-label]="(line.kind === 'open' ? 'Collapse ' : 'Expand ') + (line.key ?? 'root')"
                    (click)="toggle(line.path, line.kind === 'collapsed')">
              <b-icon [name]="line.kind === 'open' ? 'chevron-down' : 'chevron-right'" [size]="12" />
            </button>
          } @else {
            <span class="b-json-viewer__spacer"></span>
          }
          @if (line.key !== null) {
            <span class="b-json-viewer__key">"{{ line.key }}"</span><span class="b-json-viewer__punct">: </span>
          }
          @if (line.kind === 'collapsed') {
            <span class="b-json-viewer__punct">{{ line.text }}</span>
            <span class="b-json-viewer__summary">{{ line.summary }}</span>
          } @else {
            <span [class]="'b-json-viewer__value b-json-viewer__value--' + line.type"
                  [class.b-json-viewer__value--masked]="line.masked">{{ line.text }}</span>
          }<span class="b-json-viewer__punct">{{ line.comma ? ',' : '' }}</span>
        </div>
      }
    </div>
  `,
})
export class BJsonViewer {
  readonly value = input<unknown>(null);
  readonly secretKeys = input<readonly string[]>(DEFAULT_SECRET_KEYS);
  readonly collapsedDepth = input(2);
  readonly language = input('json');
  readonly maskedNotice = input('Secret values hidden');

  protected readonly copied = signal(false);
  protected readonly copyFailed = signal(false);

  /** Explicit open/closed choices by path; anything absent follows collapsedDepth. */
  private readonly overrides = signal<ReadonlyMap<string, boolean>>(new Map());

  private readonly masking = computed(() => {
    let masked = false;
    const needles = this.secretKeys().map(normalise).filter((needle) => needle !== '');
    const walk = (value: unknown): unknown => {
      if (Array.isArray(value)) {
        return value.map(walk);
      }
      if (isContainer(value)) {
        const copy: Record<string, unknown> = {};
        for (const [key, child] of Object.entries(value)) {
          const name = normalise(key);
          if (needles.some((needle) => name.includes(needle))) {
            masked = true;
            copy[key] = new MaskedValue();
          } else {
            copy[key] = walk(child);
          }
        }
        return copy;
      }
      return value;
    };
    const safe = walk(this.value());
    return { safe, masked };
  });

  protected readonly hasMasked = computed(() => this.masking().masked);

  protected readonly lines = computed<JsonLine[]>(() => {
    const out: JsonLine[] = [];
    const overrides = this.overrides();
    const limit = this.collapsedDepth();
    const emit = (value: unknown, key: string | null, segments: string[], depth: number, comma: boolean): void => {
      // Paths are the JSON of the key segments, so a key that contains "/" cannot collide with a nested one.
      const path = JSON.stringify(segments);
      if (!isContainer(value)) {
        const masked = value instanceof MaskedValue;
        const type = masked ? 'string' : value === null ? 'null' : typeof value;
        out.push({ path, depth, key, comma, kind: 'leaf', text: JSON.stringify(value) ?? 'null', summary: '', masked, type });
        return;
      }
      const array = Array.isArray(value);
      const entries: [string, unknown][] = array
        ? value.map((child, index) => [String(index), child])
        : Object.entries(value);
      const open = array ? '[' : '{';
      const close = array ? ']' : '}';
      const expanded = entries.length > 0 && (overrides.get(path) ?? depth < limit);
      if (entries.length === 0) {
        out.push({ path, depth, key, comma, kind: 'leaf', text: open + close, summary: '', masked: false, type: 'empty' });
      } else if (!expanded) {
        const count = entries.length;
        const noun = array ? (count === 1 ? 'item' : 'items') : (count === 1 ? 'key' : 'keys');
        out.push({ path, depth, key, comma, kind: 'collapsed', text: `${open}…${close}`, summary: `${count} ${noun}`, masked: false, type: 'summary' });
      } else {
        out.push({ path, depth, key, comma: false, kind: 'open', text: open, summary: '', masked: false, type: 'punct' });
        entries.forEach(([childKey, child], index) => {
          emit(child, array ? null : childKey, [...segments, childKey], depth + 1, index < entries.length - 1);
        });
        out.push({ path, depth, key: null, comma, kind: 'close', text: close, summary: '', masked: false, type: 'punct' });
      }
    };
    emit(this.masking().safe, null, [], 0, false);
    return out;
  });

  protected toggle(path: string, expand: boolean): void {
    this.overrides.update((current) => new Map(current).set(path, expand));
  }

  protected expandAll(): void {
    this.setAll(true);
  }

  protected collapseAll(): void {
    this.setAll(false);
  }

  private setAll(open: boolean): void {
    const paths = new Map<string, boolean>();
    const walk = (value: unknown, segments: string[]): void => {
      if (isContainer(value)) {
        paths.set(JSON.stringify(segments), open);
        for (const [key, child] of Object.entries(value)) {
          walk(child, [...segments, key]);
        }
      }
    };
    walk(this.masking().safe, []);
    this.overrides.set(paths);
  }

  protected async copy(): Promise<void> {
    try {
      await navigator.clipboard.writeText(JSON.stringify(this.masking().safe, null, 2) ?? '');
      this.copied.set(true);
      setTimeout(() => this.copied.set(false), 2000);
    } catch {
      this.copyFailed.set(true);
      setTimeout(() => this.copyFailed.set(false), 2000);
    }
  }
}
