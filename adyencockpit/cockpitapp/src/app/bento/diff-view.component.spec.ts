import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { BDiffChange, BDiffView } from './diff-view.component';

@Component({
  imports: [BDiffView],
  template: `<b-diff-view [changes]="changes()" />`,
})
class Host {
  readonly changes = signal<BDiffChange[]>([]);
}

describe('BDiffView', () => {
  function render(changes: BDiffChange[]) {
    const fixture = TestBed.createComponent(Host);
    fixture.componentInstance.changes.set(changes);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('shows an empty state when there are no changes', () => {
    const root = render([]);
    expect(root.textContent).toContain('No changes');
    expect(root.querySelector('li')).toBeNull();
  });

  it('states added, removed and changed in words, with label and technical field', () => {
    const root = render([
      { label: 'Capture mode', field: 'captureMode', before: 'Immediate', after: 'Manual' },
      { label: 'Allowed cards', before: null, after: 'amex' },
      { label: 'Installments', before: 'BR rule', after: null },
    ]);
    const rows = root.querySelectorAll('li');
    expect(rows.length).toBe(3);
    expect(rows[0].textContent).toContain('Capture mode');
    expect(rows[0].querySelector('code')?.textContent).toBe('captureMode');
    expect(rows[0].textContent).toContain('Immediate');
    expect(rows[0].textContent).toContain('Manual');
    expect(rows[0].textContent).toContain('Changed');
    expect(rows[1].textContent).toContain('Not set');
    expect(rows[1].textContent).toContain('Added');
    expect(rows[2].textContent).toContain('Removed');
  });

  it('never renders the before or after of a secret, only "Changed" and the fingerprints', () => {
    const root = render([
      {
        label: 'API key',
        field: 'apiKey',
        before: 'AQE-old-secret-value',
        after: 'AQE-new-secret-value',
        secret: true,
        fingerprintBefore: 'a91f',
        fingerprintAfter: '07c3',
      },
    ]);
    const html = root.innerHTML;
    expect(html).not.toContain('AQE-old-secret-value');
    expect(html).not.toContain('AQE-new-secret-value');
    expect(root.textContent).toContain('Changed');
    expect(root.textContent).toContain('…a91f → …07c3');
  });

  it('words a secret row as Added, Removed or Changed from which fingerprints exist', () => {
    const root = render([
      { label: 'New', before: null, after: null, secret: true, fingerprintAfter: 'ab12' },
      { label: 'Gone', before: null, after: null, secret: true, fingerprintBefore: 'cd34' },
      { label: 'Both', before: null, after: null, secret: true, fingerprintBefore: 'cd34', fingerprintAfter: 'ab12' },
    ]);
    const rows = root.querySelectorAll('li');
    expect(rows[0].querySelector('.b-diff-view__kind')?.textContent).toBe('Added');
    expect(rows[1].querySelector('.b-diff-view__kind')?.textContent).toBe('Removed');
    expect(rows[2].querySelector('.b-diff-view__kind')?.textContent).toBe('Changed');
  });

  it('shows a row with nothing on either side as "Not set" without an arrow', () => {
    const root = render([{ label: 'Empty', before: null, after: null }]);
    expect(root.querySelector('li')!.textContent).toContain('Not set');
    expect(root.querySelector('.b-diff-view__arrow')).toBeNull();
  });

  it('still shows "Changed" for a secret without fingerprints', () => {
    const root = render([{ label: 'Password', before: 'x', after: 'y', secret: true }]);
    expect(root.textContent).toContain('Changed');
    expect(root.querySelector('.b-diff-view__fingerprints')).toBeNull();
    expect(root.innerHTML).not.toMatch(/>\s*[xy]\s*</);
  });
});
