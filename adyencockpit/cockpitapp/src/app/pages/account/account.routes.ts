import { Routes } from '@angular/router';

import { AccountHomePage } from './account-home.page';
import { MerchantDetailsPage } from './merchant-details.page';
import { MerchantStoresPage } from './merchant-stores.page';
import { MerchantsPage } from './merchants.page';
import { PaymentMethodSettingPage } from './payment-method-setting.page';
import { PaymentMethodSettingsPage } from './payment-method-settings.page';

/** The Adyen account browser; the base store is the first path parameter of every page. */
export const accountRoutes: Routes = [
  { path: 'account', component: AccountHomePage, title: 'Adyen account', data: { breadcrumb: 'Adyen account' } },
  { path: 'account/:store/merchants', component: MerchantsPage, title: 'Merchant accounts', data: { breadcrumb: 'Merchant accounts' } },
  {
    path: 'account/:store/merchants/:merchantId',
    component: MerchantDetailsPage,
    title: 'Merchant account',
    data: { breadcrumb: 'Merchant account' },
  },
  {
    path: 'account/:store/merchants/:merchantId/stores',
    component: MerchantStoresPage,
    title: 'Adyen stores',
    data: { breadcrumb: 'Adyen stores' },
  },
  {
    path: 'account/:store/merchants/:merchantId/payment-method-settings',
    component: PaymentMethodSettingsPage,
    title: 'Payment method settings',
    data: { breadcrumb: 'Payment method settings' },
  },
  {
    path: 'account/:store/merchants/:merchantId/payment-method-settings/:paymentMethodId',
    component: PaymentMethodSettingPage,
    title: 'Payment method setting',
    data: { breadcrumb: 'Payment method setting' },
  },
];
