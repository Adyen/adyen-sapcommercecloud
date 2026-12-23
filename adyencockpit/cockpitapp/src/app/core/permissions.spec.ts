import { TestBed } from '@angular/core/testing';
import { Observable, of, throwError } from 'rxjs';

import { Bootstrap, CockpitApiService } from './cockpit-api.service';
import { CREDENTIALS_REQUIRED_MESSAGE, PERMISSION_REASONS, ORIGIN_ALLOWLIST_MESSAGE, PERMISSION, Permissions } from './permissions';

function permissionsFor(bootstrap$: Observable<Partial<Bootstrap>>): Permissions {
  TestBed.configureTestingModule({ providers: [{ provide: CockpitApiService, useValue: { bootstrap$ } }] });
  return TestBed.inject(Permissions);
}

describe('Permissions', () => {
  it('holds only what the server listed', () => {
    const permissions = permissionsFor(of({ admin: false, permissions: [PERMISSION.read] }));
    expect(permissions.can(PERMISSION.read)).toBe(true);
    expect(permissions.can(PERMISSION.credentials)).toBe(false);
  });

  it('treats a missing list as none', () => {
    const permissions = permissionsFor(of({ admin: false }));
    expect(permissions.can(PERMISSION.read)).toBe(false);
  });

  it('gives an admin everything, even without a list', () => {
    const permissions = permissionsFor(of({ admin: true }));
    expect(permissions.can(PERMISSION.credentials)).toBe(true);
  });

  it('holds nothing while loading or after a failed bootstrap', () => {
    const permissions = permissionsFor(throwError(() => new Error('down')));
    expect(permissions.can(PERMISSION.read)).toBe(false);
    expect(permissions.can(PERMISSION.credentials)).toBe(false);
  });

  it('reports the allowlist as missing only when the server says so', () => {
    expect(permissionsFor(of({ permissions: [], security: { originAllowlistConfigured: false } })).originAllowlistMissing()).toBe(true);
  });

  it('does not warn about the allowlist when the server says nothing', () => {
    expect(permissionsFor(of({ permissions: [] })).originAllowlistMissing()).toBe(false);
  });

  it('explains why a write is blocked, permission first, then the allowlist', () => {
    const viewer = permissionsFor(of({ permissions: [PERMISSION.read], security: { originAllowlistConfigured: false } }));
    expect(viewer.writeBlockedReason(PERMISSION.credentials)).toBe(CREDENTIALS_REQUIRED_MESSAGE);
    TestBed.resetTestingModule();
    const admin = permissionsFor(of({ permissions: [PERMISSION.credentials], security: { originAllowlistConfigured: false } }));
    expect(admin.writeBlockedReason(PERMISSION.credentials)).toBe(ORIGIN_ALLOWLIST_MESSAGE);
    TestBed.resetTestingModule();
    const free = permissionsFor(of({ permissions: [PERMISSION.credentials], security: { originAllowlistConfigured: true } }));
    expect(free.writeBlockedReason(PERMISSION.credentials)).toBeNull();
  });

  it('has a distinct reason for every permission and a neutral fallback for an unknown one', () => {
    const permissions = permissionsFor(of({ permissions: [] }));
    for (const permission of Object.values(PERMISSION)) {
      expect(permissions.writeBlockedReason(permission)).toBe(PERMISSION_REASONS[permission]);
    }
    expect(new Set(Object.values(PERMISSION).map((p) => PERMISSION_REASONS[p])).size).toBe(Object.values(PERMISSION).length);
    expect(PERMISSION_REASONS[PERMISSION.operations]).toContain('operator');
    expect(PERMISSION_REASONS[PERMISSION.settingsCheckout]).toContain('configurator');
    expect(permissions.writeBlockedReason('adyencockpit.unheard-of')).toBe('Your cockpit role does not allow this action.');
  });
});
