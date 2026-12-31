import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, shareReplay } from 'rxjs';

export interface StoreSetup {
  uid: string;
  configured: boolean;
}

export interface Bootstrap {
  user: string | null;
  /** Whether the user may connect stores; the setup endpoints refuse anyone else. */
  admin: boolean;
  stores: StoreSetup[];
  /** Cockpit permissions the user holds; absent from an older server, which means none. */
  permissions?: string[];
  /** May run dangerous actions on live stores. */
  cockpitAdmin?: boolean;
  /** Limited to the stores assigned to the user; an empty store list then means none is assigned. */
  storeLimited?: boolean;
  /** At least one base store has a Management API key. Reported to every user; absent from an older server. */
  connected?: boolean;
  security?: {
    /** False means the server refuses every write. */
    originAllowlistConfigured: boolean;
  };
}

@Injectable({ providedIn: 'root' })
export class CockpitApiService {
  private readonly http = inject(HttpClient);

  /**
   * Relative to the document base, so the calls follow the app wherever it is mounted. The session
   * is the one the user already holds in Backoffice; nothing here logs in. Shared, because the shell
   * and the page both need it and one round trip serves both.
   */
  private current$: Observable<Bootstrap> = this.fetch();

  /** The current bootstrap request. After {@link reload} this is a new request: read it again to get it. */
  get bootstrap$(): Observable<Bootstrap> {
    return this.current$;
  }

  /** Forgets the shared answer (a failed one included) so that the next read of {@link bootstrap$} asks the server again. */
  reload(): void {
    this.current$ = this.fetch();
  }

  private fetch(): Observable<Bootstrap> {
    return this.http.get<Bootstrap>('api/bootstrap').pipe(shareReplay({ bufferSize: 1, refCount: false }));
  }
}
