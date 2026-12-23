import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { AdyenStore, MerchantDetails, MerchantPage, PaymentMethodSetting } from './account.types';
import { listParams } from './list-query';
import { Page } from './page.types';

/** What a merchant list may be narrowed by; both are applied by the backend to the whole account. */
export interface MerchantSearch {
  q?: string;
  status?: string;
}

/** What the payment method settings may be narrowed by; both are forwarded to Adyen. */
export interface SettingFilters {
  storeId?: string;
  businessLineId?: string;
}

/** Paging of a list route: `pageNumber` is 1-based. */
export interface Paging {
  pageNumber?: number;
  pageSize?: number;
}

/**
 * One method per account route. Every call names the SAP Commerce base store (`store`), whose Management API
 * key and environment the backend uses. A failure is left as the HttpErrorResponse; `toApiError` turns it into
 * the envelope with the message and the correlation id.
 */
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
  ): Observable<Page<PaymentMethodSetting>> {
    return this.http.get<Page<PaymentMethodSetting>>(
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

/** An id taken from the page or the address bar must not be able to change the path. */
function segment(id: string): string {
  return encodeURIComponent(id);
}

/** The set values as one-element filter lists; a blank value is no filter. */
function filters(values: MerchantSearch | SettingFilters): Record<string, string[]> {
  const result: Record<string, string[]> = {};
  for (const [name, value] of Object.entries(values) as [string, string | undefined][]) {
    if (value !== undefined && value.trim() !== '') {
      result[name] = [value];
    }
  }
  return result;
}
