import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { BJsonViewer, DEFAULT_SECRET_KEYS } from './json-viewer.component';

const RAW_KEY = 'AQE-raw-api-key-value';
const RAW_PASSWORD = 'hunter2-raw-password';

@Component({
  imports: [BJsonViewer],
  template: `<b-json-viewer [value]="value()" [secretKeys]="secretKeys()" [collapsedDepth]="depth()" />`,
})
class Host {
  readonly value = signal<unknown>({
    merchant: 'Acme',
    credentials: { apiKey: RAW_KEY, nested: { Password: RAW_PASSWORD, ok: true } },
    items: [1, 2, 3],
  });
  readonly secretKeys = signal<readonly string[]>(['password', 'apiKey']);
  readonly depth = signal(2);
}

describe('BJsonViewer', () => {
  let writeText: ReturnType<typeof vi.fn>;

  beforeEach(() => {
    writeText = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, 'clipboard', { configurable: true, value: { writeText } });
  });

  function setup() {
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    return { fixture, root: fixture.nativeElement as HTMLElement, host: fixture.componentInstance };
  }
  const toggles = (root: HTMLElement) => Array.from(root.querySelectorAll<HTMLButtonElement>('.b-json-viewer__toggle'));
  const button = (root: HTMLElement, text: string) =>
    Array.from(root.querySelectorAll<HTMLButtonElement>('button')).find((b) => b.textContent?.includes(text))!;

  it('masks values of secret keys in the DOM, case-insensitively, and says so', () => {
    const { fixture, root } = setup();
    // Expand everything so the nested key is rendered at all.
    button(root, 'Expand all').click();
    fixture.detectChanges();
    expect(root.innerHTML).not.toContain(RAW_KEY);
    expect(root.innerHTML).not.toContain(RAW_PASSWORD);
    expect(root.textContent).toContain('•••• hidden');
    expect(root.textContent).toContain('Secret values hidden');
    expect(root.textContent).toContain('"merchant"');
    expect(root.textContent).toContain('"Acme"');
  });

  it('writes the masked JSON, not the raw one, to the clipboard', async () => {
    const { root } = setup();
    button(root, 'Copy').click();
    await Promise.resolve();
    expect(writeText).toHaveBeenCalledTimes(1);
    const written = writeText.mock.calls[0][0] as string;
    expect(written).not.toContain(RAW_KEY);
    expect(written).not.toContain(RAW_PASSWORD);
    const parsed = JSON.parse(written);
    expect(parsed.credentials.apiKey).toBe('•••• hidden');
    expect(parsed.credentials.nested.Password).toBe('•••• hidden');
    expect(parsed.merchant).toBe('Acme');
  });

  it('masks keys written with other separators and cases, and leaves the public client key visible', () => {
    const { fixture, root, host } = setup();
    const secrets = {
      api_key: 'v1', 'x-api-key': 'v2', hmac_key: 'v3', private_key: 'v4', encryptedSecurityCode: 'v5',
      cvv: 'v6', clientSecret: 'v7', Cookie: 'v8',
    };
    host.secretKeys.set(DEFAULT_SECRET_KEYS);
    host.value.set({ ...secrets, clientKey: 'test_PUBLIC_CLIENT_KEY' });
    fixture.detectChanges();
    for (const value of Object.values(secrets)) {
      expect(root.textContent).not.toContain(`"${value}"`);
    }
    expect(root.textContent!.match(/•••• hidden/g)).toHaveLength(Object.keys(secrets).length);
    expect(root.textContent).toContain('test_PUBLIC_CLIENT_KEY');
  });

  it('does not collide the paths of a key containing a slash and a nested key', () => {
    const { fixture, root, host } = setup();
    host.secretKeys.set([]);
    host.value.set({ a: { b: { x: 1 } }, 'a/b': { y: 2 } });
    fixture.detectChanges();
    button(root, 'Expand all').click();
    fixture.detectChanges();
    const labels = toggles(root).map((t) => t.getAttribute('aria-label'));
    expect(labels).toContain('Collapse a/b');
    // Collapsing the key with the slash leaves the nested a.b open.
    toggles(root).find((t) => t.getAttribute('aria-label') === 'Collapse a/b')!.click();
    fixture.detectChanges();
    expect(root.textContent).toContain('"x"');
    expect(root.textContent).not.toContain('"y"');
  });

  it('is not fooled by data that equals the mask text', () => {
    const { fixture, root, host } = setup();
    host.value.set({ note: '•••• hidden' });
    fixture.detectChanges();
    expect(root.querySelector('.b-json-viewer__value--masked')).toBeNull();
    expect(root.textContent).not.toContain('Secret values hidden');
  });

  it('says "Copy failed" for two seconds when the clipboard refuses', async () => {
    vi.useFakeTimers();
    try {
      writeText.mockRejectedValue(new Error('denied'));
      const { fixture, root } = setup();
      button(root, 'Copy').click();
      await vi.advanceTimersByTimeAsync(0);
      fixture.detectChanges();
      expect(root.textContent).toContain('Copy failed');
      await vi.advanceTimersByTimeAsync(2100);
      fixture.detectChanges();
      expect(root.textContent).not.toContain('Copy failed');
    } finally {
      vi.useRealTimers();
    }
  });

  it('shows no notice when nothing is masked', () => {
    const { fixture, root, host } = setup();
    host.value.set({ a: 1 });
    fixture.detectChanges();
    expect(root.textContent).not.toContain('Secret values hidden');
  });

  it('lets secretKeys override the defaults', () => {
    const { fixture, root, host } = setup();
    host.secretKeys.set(['merchant']);
    fixture.detectChanges();
    expect(root.textContent).not.toContain('Acme');
    expect(root.textContent).toContain(RAW_KEY);
  });

  it('folds containers deeper than collapsedDepth and summarises them', () => {
    const { root } = setup();
    // depth 0 root and depth 1 credentials/items open; depth 2 nested is collapsed.
    expect(root.textContent).toContain('{\u2026}2 keys');
    expect(root.textContent).toContain('"items"');
    const nested = toggles(root).find((t) => t.getAttribute('aria-label') === 'Expand nested')!;
    expect(nested.getAttribute('aria-expanded')).toBe('false');
  });

  it('summarises arrays as items', () => {
    const { fixture, root, host } = setup();
    host.depth.set(0);
    fixture.detectChanges();
    expect(root.textContent).toContain('{…}3 keys');
    button(root, 'Collapse all').click();
    fixture.detectChanges();
    host.value.set([1, 2, 3]);
    fixture.detectChanges();
    expect(root.textContent).toContain('[…]3 items');
  });

  it('toggles a node through a native button (the keyboard activation comes from the browser, not from this component)', () => {
    const { fixture, root } = setup();
    const toggle = () => toggles(root).find((t) => t.getAttribute('aria-label')?.endsWith(' nested'))!;
    expect(toggle().tagName).toBe('BUTTON');
    expect(toggle().getAttribute('aria-expanded')).toBe('false');
    toggle().click();
    fixture.detectChanges();
    expect(toggle().getAttribute('aria-expanded')).toBe('true');
    expect(root.textContent).toContain('"ok"');
    toggle().click();
    fixture.detectChanges();
    expect(toggle().getAttribute('aria-expanded')).toBe('false');
    expect(root.textContent).not.toContain('"ok"');
  });

  it('expands and collapses everything', () => {
    const { fixture, root } = setup();
    button(root, 'Collapse all').click();
    fixture.detectChanges();
    expect(toggles(root).length).toBe(1);
    expect(toggles(root)[0].getAttribute('aria-expanded')).toBe('false');
    button(root, 'Expand all').click();
    fixture.detectChanges();
    expect(toggles(root).every((t) => t.getAttribute('aria-expanded') === 'true')).toBe(true);
    expect(root.textContent).toContain('"ok"');
  });
});
