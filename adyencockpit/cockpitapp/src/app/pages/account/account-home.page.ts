import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { Observable, catchError, map, of, tap } from 'rxjs';

import { BButton, BCard, BEmptyState, BPageHeader, BSkeleton, BTag } from '../../bento';
import { Bootstrap, CockpitApiService, StoreSetup } from '../../core/cockpit-api.service';
import { PERMISSION, Permissions, STORE_NOT_ASSIGNED_DETAILS, STORE_NOT_ASSIGNED_TITLE } from '../../core/permissions';
import { toApiError } from '../../core/api-error-handling';
import { ApiError } from '../../core/api-error';
import { AccountError } from './account-error.component';

type Load = { state: 'loading' } | { state: 'ready'; stores: StoreSetup[] } | { state: 'failed'; error: ApiError };

@Component({
  selector: 'adyen-account-home-page',
  imports: [RouterLink, AccountError, BButton, BCard, BEmptyState, BPageHeader, BSkeleton, BTag],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'b-page', style: 'display: block;' },
  styles: [`
    ul { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: var(--b-spacer-050); }
    li { display: flex; align-items: center; gap: var(--b-spacer-060); }
    .uid { min-width: 240px; font-weight: 600; }
  `],
  template: `
    <b-page-header title="Merchants"
                   description="Choose a base store. Its Management API key decides which merchant accounts you can see." />
    @switch (load().state) {
      @case ('failed') {
        <adyen-account-error [error]="failure()!" title="The base stores could not be loaded" [retryable]="false" />
      }
      @case ('loading') {
        <b-skeleton variant="text" [lines]="3" label="Loading the base stores" />
      }
      @default {
        <b-card title="Base stores">
          @if (stores().length === 0) {
            <b-empty-state [title]="emptyTitle()" [details]="emptyDetails()" />
          } @else {
            <ul>
              @for (store of stores(); track store.uid) {
                <li>
                  <span class="uid">{{ store.uid }}</span>
                  @if (store.configured) {
                    <a bButton variant="secondary" [condensed]="true" [routerLink]="['/account', store.uid, 'merchants']">Browse merchant accounts</a>
                  } @else {
                    <b-tag color="orange">No Management API key</b-tag>
                    @if (canConnect()) {
                      <a bButton variant="tertiary" [condensed]="true" routerLink="/setup">Connect Adyen</a>
                    } @else {
                      <span>Ask an administrator to connect this store.</span>
                    }
                  }
                </li>
              }
            </ul>
          }
        </b-card>
      }
    }
  `,
})
export class AccountHomePage {
  private readonly api = inject(CockpitApiService);
  private readonly permissions = inject(Permissions);

  protected readonly load = toSignal(
    this.freshBootstrap().pipe(
      map((data): Load => ({ state: 'ready', stores: data.stores })),
      catchError((err: unknown) => of<Load>({ state: 'failed', error: toApiError(err) })),
    ),
    { initialValue: { state: 'loading' } as Load },
  );

  protected readonly stores = computed(() => {
    const load = this.load();
    return load.state === 'ready' ? load.stores : [];
  });

  protected readonly canConnect = computed(() => this.permissions.can(PERMISSION.credentials));

  protected readonly emptyTitle = computed(() => (this.permissions.storeLimited() ? STORE_NOT_ASSIGNED_TITLE : 'No base stores'));
  protected readonly emptyDetails = computed(() =>
    this.permissions.storeLimited() ? STORE_NOT_ASSIGNED_DETAILS : 'Create a base store in Backoffice first.',
  );

  protected readonly failure = computed<ApiError | null>(() => {
    const load = this.load();
    return load.state === 'failed' ? load.error : null;
  });

  /** Asked again on every visit: a store may have been connected since the app started. */
  private freshBootstrap(): Observable<Bootstrap> {
    this.api.reload();
    return this.api.bootstrap$.pipe(
      tap(() => {
        // Only after a good answer: reloading rebuilds this page, so doing it on a failure would loop.
        if (this.permissions.status() === 'failed') {
          this.permissions.reload();
        }
      }),
    );
  }
}
