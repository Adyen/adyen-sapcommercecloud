import { TestBed } from '@angular/core/testing';
import { Observable, Subject, of, throwError } from 'rxjs';

import { Bootstrap, CockpitApiService } from './cockpit-api.service';
import {
  CREDENTIALS_REQUIRED_MESSAGE,
  FAILED_MESSAGE,
  LOADING_MESSAGE,
  PERMISSION_REASONS,
  ORIGIN_ALLOWLIST_MESSAGE,
  PERMISSION,
  Permissions,
} from './permissions';

function permissionsFor(bootstrap$: Observable<Partial<Bootstrap>>): Permissions {
  TestBed.configureTestingModule({ providers: [{ provide: CockpitApiService, useValue: { bootstrap$ } }] });
  return TestBed.inject(Permissions);
}

describe('Permissions', () => {
  it('reads the aggregate connected flag, null while it is unknown', () => {
    expect(permissionsFor(of({ admin: false, permissions: [], connected: true })).connected()).toBe(true);
    TestBed.resetTestingModule();
    expect(permissionsFor(of({ admin: false, permissions: [], connected: false })).connected()).toBe(false);
    TestBed.resetTestingModule();
    expect(permissionsFor(of({ admin: false })).connected()).toBeNull();
  });

  it('reports no cockpit role only for an empty list of a non-administrator', () => {
    const noRole = (state: Partial<Bootstrap>): boolean => {
      TestBed.resetTestingModule();
      return permissionsFor(of(state)).noCockpitRole();
    };
    expect(noRole({ admin: false, permissions: [] })).toBe(true);
    expect(noRole({ admin: false, permissions: [PERMISSION.read] })).toBe(false);
    expect(noRole({ admin: true, permissions: [] })).toBe(false);
    expect(noRole({ admin: false })).toBe(false);
  });

  it('does not report no cockpit role while loading or after a failure', () => {
    expect(permissionsFor(new Subject<Partial<Bootstrap>>()).noCockpitRole()).toBe(false);
    TestBed.resetTestingModule();
    expect(permissionsFor(throwError(() => new Error('down'))).noCockpitRole()).toBe(false);
  });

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

  it('tells a loading bootstrap from a failed one, and neither from a missing role', () => {
    const answer$ = new Subject<Partial<Bootstrap>>();
    const permissions = permissionsFor(answer$);
    expect(permissions.status()).toBe('loading');
    expect(permissions.writeBlockedReason(PERMISSION.credentials)).toBe(LOADING_MESSAGE);
    answer$.error(new Error('down'));
    expect(permissions.status()).toBe('failed');
    expect(permissions.writeBlockedReason(PERMISSION.credentials)).toBe(FAILED_MESSAGE);
    expect(permissions.writeBlockedReason(PERMISSION.credentials)).not.toBe(CREDENTIALS_REQUIRED_MESSAGE);
    expect(LOADING_MESSAGE).not.toContain('administrator');
    expect(FAILED_MESSAGE).not.toContain('administrator');
  });

  it('reloads the bootstrap and recovers after a failed one', () => {
    const answers: Observable<Partial<Bootstrap>>[] = [throwError(() => new Error('down')), of({ admin: true, user: 'jane' })];
    const api = { reload: vi.fn(), bootstrap$: answers.shift()! };
    api.reload.mockImplementation(() => {
      api.bootstrap$ = answers.shift()!;
    });
    TestBed.configureTestingModule({ providers: [{ provide: CockpitApiService, useValue: api }] });
    const permissions = TestBed.inject(Permissions);
    expect(permissions.status()).toBe('failed');
    expect(permissions.can(PERMISSION.credentials)).toBe(false);

    permissions.reload();

    expect(api.reload).toHaveBeenCalledTimes(1);
    expect(permissions.status()).toBe('ready');
    expect(permissions.can(PERMISSION.credentials)).toBe(true);
    expect(permissions.user()).toBe('jane');
  });

  it('exposes the store limit of the bootstrap', () => {
    expect(permissionsFor(of({ storeLimited: true })).storeLimited()).toBe(true);
    TestBed.resetTestingModule();
    expect(permissionsFor(of({})).storeLimited()).toBe(false);
  });
});
