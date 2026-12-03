import { TestBed } from '@angular/core/testing';

import { ComponentsPage } from '../components.page';

describe('gallery: settings form, secret field and confirmation sections', () => {
  async function render() {
    const fixture = TestBed.createComponent(ComponentsPage);
    fixture.detectChanges();
    await fixture.whenStable();
    return fixture;
  }

  it('renders the three sections, each marked as pending UX review', async () => {
    const fixture = await render();
    const root = fixture.nativeElement as HTMLElement;
    for (const tag of ['adyen-settings-form-section', 'adyen-secret-field-section', 'adyen-confirm-action-section']) {
      expect(root.querySelector(`${tag} .muted`)?.textContent).toContain('Pending UX review');
    }
  });

  it('reports unsaved changes of the demo form to the route guard, and not otherwise', async () => {
    const fixture = await render();
    const root = fixture.nativeElement as HTMLElement;
    // The demo's stub server answers its load after 300 ms.
    await new Promise((resolve) => setTimeout(resolve, 400));
    await fixture.whenStable();
    expect(fixture.componentInstance.hasUnsavedChanges()).toBe(false);

    const input = root.querySelector<HTMLInputElement>('adyen-settings-form-section b-input-field input')!;
    input.value = 'Another_Account';
    input.dispatchEvent(new Event('input'));
    await fixture.whenStable();
    expect(fixture.componentInstance.hasUnsavedChanges()).toBe(true);
  });
});
