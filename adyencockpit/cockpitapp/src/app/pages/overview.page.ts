import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { toSignal } from '@angular/core/rxjs-interop';
import { catchError, map, of } from 'rxjs';

import { BAlert, BButton, BCard, BCell, BDataGrid, BDataGridColumn, BPageHeader, BStructuredList, BTag } from '../bento';
import { AllowlistWarning } from './write-blocked.component';
import { Bootstrap, CockpitApiService, StoreSetup } from '../core/cockpit-api.service';
import { PERMISSION, Permissions, STORE_NOT_ASSIGNED_DETAILS, STORE_NOT_ASSIGNED_TITLE } from '../core/permissions';

type Load = { state: 'loading' } | { state: 'ready'; data: Bootstrap } | { state: 'failed'; message: string };

@Component({
  selector: 'adyen-overview-page',
  imports: [RouterLink, AllowlistWarning, BAlert, BButton, BCard, BCell, BDataGrid, BPageHeader, BStructuredList, BTag],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'b-page', style: 'display: block;' },
  template: `
    <b-page-header title="Overview"
                   description="Adyen for SAP Commerce, running inside Backoffice under the session you are signed in with." />

    @switch (load().state) {
      @case ('failed') {
        <b-alert variant="critical" title="The cockpit could not reach SAP Commerce">{{ failure() }}</b-alert>
      }
      @default {
        <adyen-allowlist-warning />
        @if (unconfigured() > 0) {
          <b-alert variant="warning" title="Adyen is not configured for every store">
            {{ unconfigured() }} of {{ stores().length }} base stores have no Management API key yet.
            @if (canConnect()) {
              <div bAlertActions><a bButton variant="secondary" [condensed]="true" routerLink="/setup">Connect Adyen</a></div>
            }
          </b-alert>
        }

        <div class="b-section" style="margin-top: var(--b-spacer-090);">
          <b-card title="Session" subtitle="Who the cockpit is acting as.">
            <b-structured-list [items]="sessionItems()" />
          </b-card>

          @if (canRead()) {
          <b-card title="Base stores" subtitle="Adyen credentials are held per store.">
            <b-data-grid [columns]="columns" [rows]="stores()" [loading]="load().state === 'loading'"
                         caption="Base stores and their Adyen configuration"
                         [emptyTitle]="emptyTitle()" [emptyDetails]="emptyDetails()">
              <ng-template bCell="configured" let-store>
                <b-tag [color]="store.configured ? 'green' : 'orange'">
                  {{ store.configured ? 'Configured' : 'Not configured' }}
                </b-tag>
              </ng-template>
            </b-data-grid>
          </b-card>
          }
        </div>
      }
    }
  `,
})
export class OverviewPage {
  protected readonly columns: BDataGridColumn[] = [
    { key: 'uid', label: 'Store', nowrap: true },
    { key: 'configured', label: 'Management API key' },
  ];

  protected readonly load = toSignal(
    inject(CockpitApiService).bootstrap$.pipe(
      map((data): Load => ({ state: 'ready', data })),
      catchError((err: unknown) => of<Load>({ state: 'failed', message: describe(err) })),
    ),
    { initialValue: { state: 'loading' } as Load },
  );

  protected readonly stores = computed<StoreSetup[]>(() => {
    const load = this.load();
    return load.state === 'ready' ? load.data.stores : [];
  });

  private readonly permissions = inject(Permissions);

  /** The button leads to the setup page, which the navigation shows to the same permission only. */
  protected readonly canConnect = computed(() => this.permissions.can(PERMISSION.credentials));

  /** The store list is empty for a user without the read permission, which would read as "no base stores". */
  protected readonly canRead = computed(() => this.permissions.can(PERMISSION.read));

  protected readonly emptyTitle = computed(() => (this.permissions.storeLimited() ? STORE_NOT_ASSIGNED_TITLE : 'No base stores'));
  protected readonly emptyDetails = computed(() =>
    this.permissions.storeLimited() ? STORE_NOT_ASSIGNED_DETAILS : 'Create a base store in Backoffice to configure Adyen for it.',
  );

  protected readonly unconfigured = computed(() => this.stores().filter((s) => !s.configured).length);

  protected readonly failure = computed(() => {
    const load = this.load();
    return load.state === 'failed' ? load.message : '';
  });

  protected readonly sessionItems = computed(() => {
    const load = this.load();
    const user = load.state === 'ready' ? load.data.user : null;
    return [
      { label: 'Signed in as', value: user },
      { label: 'Authenticated by', value: 'SAP Commerce Backoffice' },
    ];
  });
}

function describe(err: unknown): string {
  if (err && typeof err === 'object' && 'status' in err) {
    const status = (err as { status: number }).status;
    return status === 0
      ? 'The request did not reach the server.'
      : `The server answered ${status}. Reload the page; if it persists, check the Backoffice session.`;
  }
  return 'An unexpected error occurred.';
}
