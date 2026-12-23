import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import {
  AdyenStore,
  MerchantDetails,
  MerchantPage,
  PaymentMethodSetting,
  PaymentMethodSettingsPage,
} from './account.types';
import { listParams } from './list-query';
import { Page } from './page.types';

export interface MerchantSearch {
  q?: string;
  status?: string;
}

export interface SettingFilters {
  storeId?: string;
  businessLineId?: string;
}

export interface Paging {
  pageNumber?: number;
  pageSize?: number;
}

/** The read-only account routes; `store` is the SAP Commerce base store whose Management API key is used. */
@Injectable({ providedIn: 'root' })
export class AccountApiService {
  private readonly http = inject(HttpClient);

  merchants(store: string, paging: Paging = {}, search: MerchantSearch = {}): Observable<MerchantPage> {
    return this.http.get<MerchantPage>('api/account/merchants', {
      params: { store, ...listParams({ ...paging, filters: filters(search) }) },
    });
  }

  merchant(store: string, merchantId: string): Observable<MerchantDetails> {
    return this.http.get<MerchantDetails>(`api/account/merchants/${segment(merchantId)}`, { params: { store } });
  }

  stores(store: string, merchantId: string, paging: Paging = {}): Observable<Page<AdyenStore>> {
    return this.http.get<Page<AdyenStore>>(`api/account/merchants/${segment(merchantId)}/stores`, {
      params: { store, ...listParams(paging) },
    });
  }

  paymentMethodSettings(
    store: string,
    merchantId: string,
    paging: Paging = {},
    narrowedBy: SettingFilters = {},
  ): Observable<PaymentMethodSettingsPage> {
    return this.http.get<PaymentMethodSettingsPage>(
      `api/account/merchants/${segment(merchantId)}/payment-method-settings`,
      { params: { store, ...listParams({ ...paging, filters: filters(narrowedBy) }) } },
    );
  }

  paymentMethodSetting(store: string, merchantId: string, paymentMethodId: string): Observable<PaymentMethodSetting> {
    return this.http.get<PaymentMethodSetting>(
      `api/account/merchants/${segment(merchantId)}/payment-method-settings/${segment(paymentMethodId)}`,
      { params: { store } },
    );
  }
}

/** Encodes separators; the server validates the id. */
function segment(id: string): string {
  return encodeURIComponent(id);
}

function filters(values: MerchantSearch | SettingFilters): Record<string, string[]> {
  const result: Record<string, string[]> = {};
  for (const [name, value] of Object.entries(values) as [string, string | undefined][]) {
    if (value !== undefined && value.trim() !== '') {
      result[name] = [value];
    }
  }
  return result;
}
