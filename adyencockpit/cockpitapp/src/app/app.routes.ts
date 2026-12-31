import { Routes } from '@angular/router';

import { unsavedChangesGuard } from './core/unsaved-changes.guard';
import { ComponentsPage } from './pages/components.page';
import { OverviewPage } from './pages/overview.page';
import { SetupPage } from './pages/setup/setup.page';
import { WebhooksPage } from './pages/webhooks/webhooks.page';

export const routes: Routes = [
  { path: '', component: OverviewPage, title: 'Overview', data: { breadcrumb: 'Overview' } },
  { path: 'setup', component: SetupPage, title: 'Connect Adyen', data: { breadcrumb: 'Connect Adyen' } },
  { path: 'webhooks', component: WebhooksPage, title: 'Webhooks', data: { breadcrumb: 'Webhooks' } },
  { path: 'components', component: ComponentsPage, canDeactivate: [unsavedChangesGuard], title: 'Components', data: { breadcrumb: 'Components' } },
  { path: '**', redirectTo: '' },
];
