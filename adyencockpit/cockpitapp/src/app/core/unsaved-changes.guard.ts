import { InjectionToken, inject } from '@angular/core';
import { CanDeactivateFn } from '@angular/router';

export interface HasUnsavedChanges {
  hasUnsavedChanges(): boolean;
}

export const UNSAVED_CHANGES_MESSAGE = 'You have unsaved changes. Leave this page and discard them?';

/** The question put to the user; tests replace it, so no real dialog opens. */
export const CONFIRM_LEAVE = new InjectionToken<(message: string) => boolean>('CONFIRM_LEAVE', {
  providedIn: 'root',
  factory: () => (message: string) => window.confirm(message),
});

/** Asks only while the page has unsaved changes; the answer decides whether the route changes. */
export const unsavedChangesGuard: CanDeactivateFn<HasUnsavedChanges> = (component) =>
  !component?.hasUnsavedChanges?.() || inject(CONFIRM_LEAVE)(UNSAVED_CHANGES_MESSAGE);
