import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { Type } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';

import { accountRoutes } from '../account.routes';
import { SEARCH_DEBOUNCE_MS } from '../merchants.page';
import { AccountBackend } from './account-backend';

export interface Opened<T> {
  harness: RouterTestingHarness;
  page: T;
  root: HTMLElement;
}

export async function openPage<T>(backend: AccountBackend, url: string, component: Type<T>): Promise<Opened<T>> {
  const gated = backend.gate !== null;
  TestBed.configureTestingModule({
    providers: [provideRouter(accountRoutes), provideHttpClient(withInterceptors([backend.interceptor]))],
  });
  const harness = await RouterTestingHarness.create();
  const page = await harness.navigateByUrl(url, component);
  if (gated) {
    // A held request is a pending task, so whenStable would never return.
    for (let i = 0; i < 4; i++) {
      harness.detectChanges();
      await new Promise((resolve) => setTimeout(resolve, 0));
    }
  } else {
    await settle(harness);
  }
  return { harness, page, root: harness.routeNativeElement as HTMLElement };
}

/** A load takes a few turns: route params, then the request. */
export async function settle(harness: RouterTestingHarness): Promise<void> {
  for (let i = 0; i < 4; i++) {
    harness.detectChanges();
    await harness.fixture.whenStable();
  }
  harness.detectChanges();
}

export async function typeInto(opened: Opened<unknown>, label: string, value: string): Promise<void> {
  type(opened.root, label, value);
  await new Promise((resolve) => setTimeout(resolve, SEARCH_DEBOUNCE_MS + 60));
  await settle(opened.harness);
}

export async function enterInto(opened: Opened<unknown>, label: string, value: string): Promise<void> {
  type(opened.root, label, value).dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
  await settle(opened.harness);
}

export async function choose(opened: Opened<unknown>, label: string, value: string): Promise<void> {
  const select = control(opened.root, 'b-select', label, 'select') as HTMLSelectElement;
  select.value = value;
  select.dispatchEvent(new Event('change'));
  await settle(opened.harness);
}

export function type(root: HTMLElement, label: string, value: string): HTMLInputElement {
  const input = control(root, 'b-input-field', label, 'input') as HTMLInputElement;
  input.value = value;
  input.dispatchEvent(new Event('input'));
  return input;
}

function control(root: HTMLElement, host: string, label: string, tag: string): Element {
  const field = Array.from(root.querySelectorAll(host)).find(
    (f) => f.querySelector('label')?.textContent?.trim().startsWith(label),
  );
  const found = field?.querySelector(tag);
  if (!found) {
    throw new Error(`No field labelled ${label}`);
  }
  return found;
}

export function button(root: HTMLElement, text: string): HTMLButtonElement {
  const found = Array.from(root.querySelectorAll('button')).find((b) => b.textContent?.trim() === text);
  if (!found) {
    throw new Error(`No button "${text}"`);
  }
  return found as HTMLButtonElement;
}

export function firstColumn(root: HTMLElement): string[] {
  return Array.from(root.querySelectorAll('tbody tr.b-data-grid__row')).map(
    (row) => row.querySelector('td')?.textContent?.trim() ?? '',
  );
}

export function rows(root: HTMLElement): HTMLElement[] {
  return Array.from(root.querySelectorAll<HTMLElement>('tbody tr.b-data-grid__row'));
}
