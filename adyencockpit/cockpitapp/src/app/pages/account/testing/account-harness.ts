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

/** Opens one account page on the real routes, against the stub backend, and lets its first load finish. */
export async function openPage<T>(backend: AccountBackend, url: string, component: Type<T>): Promise<Opened<T>> {
  const gated = backend.gate !== null;
  TestBed.configureTestingModule({
    providers: [provideRouter(accountRoutes), provideHttpClient(withInterceptors([backend.interceptor]))],
  });
  const harness = await RouterTestingHarness.create();
  const page = await harness.navigateByUrl(url, component);
  if (gated) {
    // A held request is a pending task, so whenStable would never return: let the turns pass instead.
    for (let i = 0; i < 4; i++) {
      harness.detectChanges();
      await new Promise((resolve) => setTimeout(resolve, 0));
    }
  } else {
    await settle(harness);
  }
  return { harness, page, root: harness.routeNativeElement as HTMLElement };
}

/** Lets pending loads and change detection finish; a load takes a few turns (route params, then the request). */
export async function settle(harness: RouterTestingHarness): Promise<void> {
  for (let i = 0; i < 4; i++) {
    harness.detectChanges();
    await harness.fixture.whenStable();
  }
  harness.detectChanges();
}

/** Types into the field with that label and waits for the debounce and the load that follows. */
export async function typeInto(opened: Opened<unknown>, label: string, value: string): Promise<void> {
  const field = Array.from(opened.root.querySelectorAll('b-input-field')).find(
    (f) => f.querySelector('label')?.textContent?.trim().startsWith(label),
  );
  const input = field?.querySelector('input');
  if (!input) {
    throw new Error(`No field labelled ${label}`);
  }
  input.value = value;
  input.dispatchEvent(new Event('input'));
  await new Promise((resolve) => setTimeout(resolve, SEARCH_DEBOUNCE_MS + 60));
  await settle(opened.harness);
}

export function button(root: HTMLElement, text: string): HTMLButtonElement {
  const found = Array.from(root.querySelectorAll('button')).find((b) => b.textContent?.trim() === text);
  if (!found) {
    throw new Error(`No button "${text}"`);
  }
  return found as HTMLButtonElement;
}

/** The text of every cell of the first column, in order. */
export function firstColumn(root: HTMLElement): string[] {
  return Array.from(root.querySelectorAll('tbody tr.b-data-grid__row')).map(
    (row) => row.querySelector('td')?.textContent?.trim() ?? '',
  );
}

export function rows(root: HTMLElement): HTMLElement[] {
  return Array.from(root.querySelectorAll<HTMLElement>('tbody tr.b-data-grid__row'));
}
