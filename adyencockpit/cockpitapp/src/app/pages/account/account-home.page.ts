import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { catchError, map, of } from 'rxjs';

import { BButton, BCard, BEmptyState, BPageHeader, BSkeleton, BTag } from '../../bento';
import { CockpitApiService, StoreSetup } from '../../core/cockpit-api.service';
import { toApiError } from '../../core/api-error-handling';
import { ApiError } from '../../core/api-error';
import { AccountError } from './account-error.component';

type Load = { state: 'loading' } | { state: 'ready'; stores: StoreSetup[] } | { state: 'failed'; error: ApiError };

/** Entry of the Adyen account section: pick the base store whose Adyen account to browse. */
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
    <b-page-header title="Adyen account"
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
            <b-empty-state title="No base stores" details="Create a base store in Backoffice first." />
          } @else {
            <ul>
              @for (store of stores(); track store.uid) {
                <li>
                  <span class="uid">{{ store.uid }}</span>
                  @if (store.configured) {
                    <a bButton variant="secondary" [condensed]="true" [routerLink]="['/account', store.uid, 'merchants']">Browse merchant accounts</a>
                  } @else {
                    <b-tag color="orange">No Management API key</b-tag>
                    <a bButton variant="tertiary" [condensed]="true" routerLink="/setup">Connect Adyen</a>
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
  protected readonly load = toSignal(
    inject(CockpitApiService).bootstrap$.pipe(
      map((data): Load => ({ state: 'ready', stores: data.stores })),
      catchError((err: unknown) => of<Load>({ state: 'failed', error: toApiError(err) })),
    ),
    { initialValue: { state: 'loading' } as Load },
  );

  protected readonly stores = computed(() => {
    const load = this.load();
    return load.state === 'ready' ? load.stores : [];
  });

  protected readonly failure = computed<ApiError | null>(() => {
    const load = this.load();
    return load.state === 'failed' ? load.error : null;
  });
}
