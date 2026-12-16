import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, RouterStateSnapshot } from '@angular/router';

import { CONFIRM_LEAVE, HasUnsavedChanges, UNSAVED_CHANGES_MESSAGE, unsavedChangesGuard } from './unsaved-changes.guard';

describe('unsavedChangesGuard', () => {
  function run(dirty: boolean, answer: boolean) {
    const asked: string[] = [];
    TestBed.configureTestingModule({
      providers: [{ provide: CONFIRM_LEAVE, useValue: (message: string) => (asked.push(message), answer) }],
    });
    const page: HasUnsavedChanges = { hasUnsavedChanges: () => dirty };
    const result = TestBed.runInInjectionContext(() =>
      unsavedChangesGuard(page, {} as ActivatedRouteSnapshot, {} as RouterStateSnapshot, {} as RouterStateSnapshot),
    );
    return { result, asked };
  }

  it('lets the route change without asking when nothing is unsaved', () => {
    const { result, asked } = run(false, false);
    expect(result).toBe(true);
    expect(asked).toEqual([]);
  });

  it('asks when there are unsaved changes and lets the route change if the user agrees', () => {
    const { result, asked } = run(true, true);
    expect(result).toBe(true);
    expect(asked).toEqual([UNSAVED_CHANGES_MESSAGE]);
  });

  it('allows leaving a component that does not implement the interface', () => {
    TestBed.configureTestingModule({ providers: [{ provide: CONFIRM_LEAVE, useValue: () => false }] });
    const result = TestBed.runInInjectionContext(() =>
      unsavedChangesGuard(null as unknown as HasUnsavedChanges, {} as ActivatedRouteSnapshot, {} as RouterStateSnapshot, {} as RouterStateSnapshot),
    );
    expect(result).toBe(true);
  });

  it('keeps the route when the user refuses', () => {
    const { result, asked } = run(true, false);
    expect(result).toBe(false);
    expect(asked).toEqual([UNSAVED_CHANGES_MESSAGE]);
  });
});
