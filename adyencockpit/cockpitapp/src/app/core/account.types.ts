import { Page } from './page.types';

/**
 * Mirrors the records the account routes answer with (com.adyen.cockpit.account.dto). The field names are the
 * Adyen Management API v3 names. The backend leaves out a field Adyen did not send, so every field is optional
 * and a page must render nothing for a missing one.
 */

export interface DataCenter {
  name?: string;
  livePrefix?: string;
}

export interface Merchant {
  id?: string;
  name?: string;
  companyId?: string;
  captureDelay?: string;
  defaultShopperInteraction?: string;
  dataCenters?: DataCenter[];
  merchantCity?: string;
  primarySettlementCurrency?: string;
  pricingPlan?: string;
  reference?: string;
  shopWebAddress?: string;
  /** Adyen's own value, for example `Active`; nothing is invented. */
  status?: string;
}

export const CAPTURE_DELAY_MISMATCH = 'CAPTURE_DELAY_MISMATCH';
export const LIVE_PREFIX_MISMATCH = 'LIVE_PREFIX_MISMATCH';

export interface MerchantHint {
  code: string;
  message: string;
}

/** `GET /account/merchants/{merchantId}`. `hints` is empty unless the merchant is the store's own. */
export interface MerchantDetails {
  merchant: Merchant;
  hints: MerchantHint[];
}

/** Why a search stopped before the end of the account: it read `scanLimit` merchants, or ran out of time. */
export type TruncatedReason = 'LIMIT' | 'TIME';

/** `GET /account/merchants`. `truncated` is only ever true for a search or status filter. */
export interface MerchantPage {
  page: Page<Merchant>;
  truncated: boolean;
  truncatedReason?: TruncatedReason;
  scanLimit: number;
}

export interface StoreAddress {
  city?: string;
  country?: string;
  line1?: string;
  line2?: string;
  line3?: string;
  postalCode?: string;
  stateOrProvince?: string;
}

export interface SplitConfiguration {
  balanceAccountId?: string;
  splitConfigurationId?: string;
}

/** A store of an Adyen merchant account; not a SAP Commerce base store. */
export interface AdyenStore {
  id?: string;
  reference?: string;
  description?: string;
  merchantId?: string;
  shopperStatement?: string;
  phoneNumber?: string;
  status?: string;
  address?: StoreAddress;
  businessLineIds?: string[];
  splitConfiguration?: SplitConfiguration;
  externalReferenceId?: string;
}

export interface PaymentMethodSetting {
  id?: string;
  type?: string;
  enabled?: boolean;
  allowed?: boolean;
  verificationStatus?: string;
  currencies?: string[];
  countries?: string[];
  /** Plural: the Adyen stores the setting applies to. */
  storeIds?: string[];
  businessLineId?: string;
  customRoutingFlags?: string[];
  shopperInteraction?: string;
  reference?: string;
  /** The complete Adyen JSON; set on a details answer only. */
  raw?: Record<string, unknown>;
}
