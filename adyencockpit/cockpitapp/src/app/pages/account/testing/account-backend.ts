import { HttpErrorResponse, HttpHeaders, HttpInterceptorFn, HttpRequest, HttpResponse } from '@angular/common/http';
import { Observable, Subject, of, switchMap, take, throwError } from 'rxjs';

import { AdyenStore, DataCenter, Merchant, MerchantHint, PaymentMethodSetting, TruncatedReason } from '../../../core/account.types';
import { ApiError } from '../../../core/api-error';

const pad = (n: number): string => String(n).padStart(2, '0');

/**
 * A stand-in for the account routes of the cockpit servlet. It answers like the backend: paging by
 * `pageNumber`/`pageSize`, a merchant search over the whole set, the store and business line filters, and the
 * error envelope. Everything it was asked is kept in `requests`.
 */
export class AccountBackend {
  readonly requests: HttpRequest<unknown>[] = [];
  /** 45 merchants: three pages of 20. */
  merchants: Merchant[] = Array.from({ length: 45 }, (_, i) => ({
    id: `StubMerchant${pad(i + 1)}`,
    name: `Stub merchant ${i + 1}`,
    status: (i + 1) % 10 === 0 ? 'Closed' : 'Active',
    merchantCity: i === 40 ? 'Needleville' : 'Stub City',
    primarySettlementCurrency: 'EUR',
    shopWebAddress: `https://shop${i + 1}.stub.example`,
  }));
  /** 25 Adyen stores: three pages of 10. */
  adyenStores: AdyenStore[] = Array.from({ length: 25 }, (_, i) => ({
    id: `ST00${pad(i + 1)}`,
    reference: `StubStore${pad(i + 1)}`,
    description: `Stub store ${i + 1}`,
    status: 'active',
    address: { city: 'Stub City', country: 'NL' },
    businessLineIds: ['BL01'],
  }));
  settings: PaymentMethodSetting[] = [
    setting('PM01', 'visa', true, true, 'valid', ['EUR', 'USD'], ['NL', 'DE'], ['ST0001', 'ST0002'], 'BL01'),
    setting('PM02', 'ideal', true, true, 'valid', ['EUR'], ['NL'], ['ST0001'], 'BL01'),
    setting('PM03', 'paypal', false, true, 'pending', ['EUR', 'GBP'], ['NL', 'GB'], ['ST0003'], 'BL02'),
  ];
  hints: MerchantHint[] = [];
  detailsStatus = 'active';
  detailsDataCenters: DataCenter[] | undefined = [{ name: 'default', livePrefix: 'stub1a2b3c4d5e-StubCompany' }];
  /** Answered for every payment method setting details request when set. */
  settingDetails: PaymentMethodSetting | null = null;
  /** The merchant details answer leaves these fields out, as the backend leaves out a field Adyen did not send. */
  omitFromDetails: (keyof Merchant)[] = [];
  truncated: { reason?: TruncatedReason; scanLimit: number } | null = null;
  /** While set, every answer waits for it to emit: a test can look at the page while it loads. */
  gate: Subject<void> | null = null;
  failure: { status: number; body: unknown; correlationId?: string } | null = null;

  readonly interceptor: HttpInterceptorFn = (request) => {
    this.requests.push(request);
    if (this.failure) {
      const { status, body, correlationId } = this.failure;
      return throwError(
        () =>
          new HttpErrorResponse({
            status,
            error: body,
            headers: new HttpHeaders(correlationId ? { 'X-Correlation-Id': correlationId } : {}),
          }),
      );
    }
    const answer = this.answer(request);
    return this.gate ? this.gate.pipe(take(1), switchMap(() => answer)) : answer;
  };

  /** The requests for one path, in order. */
  to(pathPattern: RegExp): HttpRequest<unknown>[] {
    return this.requests.filter((r) => pathPattern.test(r.url));
  }

  private answer(request: HttpRequest<unknown>): Observable<HttpResponse<unknown>> {
    const url = request.url;
    const params = request.params;
    const ok = (body: unknown) => of(new HttpResponse({ status: 200, body }));
    const paged = <T>(all: T[]) => {
      const size = Number(params.get('pageSize') ?? 20);
      const number = Number(params.get('pageNumber') ?? 1);
      const items = all.slice((number - 1) * size, number * size);
      return {
        items,
        pageNumber: number,
        pageSize: size,
        totalItems: all.length,
        ...(number * size < all.length ? { next: String(number + 1) } : {}),
      };
    };
    let match: RegExpExecArray | null;
    if (url === 'api/bootstrap') {
      return ok({ user: 'viewer', admin: false, stores: [{ uid: 'us', configured: true }, { uid: 'bare', configured: false }] });
    }
    if (url === 'api/account/merchants') {
      const q = params.get('q')?.toLowerCase();
      const status = params.get('status')?.toLowerCase();
      const found = this.merchants.filter(
        (m) =>
          (!status || m.status?.toLowerCase() === status) &&
          (!q || [m.id, m.name, m.merchantCity].some((v) => v?.toLowerCase().includes(q))),
      );
      return ok({
        page: paged(found),
        truncated: this.truncated !== null,
        ...(this.truncated?.reason ? { truncatedReason: this.truncated.reason } : {}),
        scanLimit: this.truncated?.scanLimit ?? 1000,
      });
    }
    if ((match = /^api\/account\/merchants\/([^/]+)$/.exec(url))) {
      const id = decodeURIComponent(match[1]);
      const merchant: Merchant = {
        id,
        name: 'Stub merchant A',
        status: this.detailsStatus,
        companyId: 'StubCompany',
        captureDelay: 'immediate',
        defaultShopperInteraction: 'Ecommerce',
        dataCenters: this.detailsDataCenters,
        reference: 'stub-reference-a',
        pricingPlan: 'stubPlan',
        merchantCity: 'Stub City',
        primarySettlementCurrency: 'EUR',
        shopWebAddress: 'https://shop.stub.example',
      };
      for (const field of this.omitFromDetails) {
        delete merchant[field];
      }
      return ok({ merchant, hints: this.hints });
    }
    if (/^api\/account\/merchants\/[^/]+\/stores$/.test(url)) {
      return ok(paged(this.adyenStores));
    }
    if (/^api\/account\/merchants\/[^/]+\/payment-method-settings$/.test(url)) {
      const storeId = params.get('storeId');
      const businessLineId = params.get('businessLineId');
      return ok(
        paged(
          this.settings.filter(
            (s) => (!storeId || s.storeIds?.includes(storeId)) && (!businessLineId || s.businessLineId === businessLineId),
          ),
        ),
      );
    }
    if ((match = /^api\/account\/merchants\/[^/]+\/payment-method-settings\/([^/]+)$/.exec(url))) {
      const id = decodeURIComponent(match[1]);
      if (this.settingDetails) {
        return ok(this.settingDetails);
      }
      const found = this.settings.find((s) => s.id === id);
      return found ? ok({ ...found, raw: { ...found, visa: { transactionDescription: { type: 'dynamic' } } } }) : of(new HttpResponse({ status: 404, body: null }));
    }
    return throwError(() => new HttpErrorResponse({ status: 404, error: { code: 'UNKNOWN_ENDPOINT', message: 'Unknown endpoint.', correlationId: 'c' } }));
  }
}

function setting(
  id: string,
  type: string,
  enabled: boolean,
  allowed: boolean,
  verificationStatus: string,
  currencies: string[],
  countries: string[],
  storeIds: string[],
  businessLineId: string,
): PaymentMethodSetting {
  return { id, type, enabled, allowed, verificationStatus, currencies, countries, storeIds, businessLineId };
}

/** The envelope the servlet answers a refused request with. */
export function envelope(code: string, message: string, correlationId: string): ApiError {
  return { code, message, correlationId };
}
