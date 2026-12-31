import { Page } from './page.types';

/** Mirrors com.adyen.cockpit.account.dto. The backend leaves out what Adyen did not send, so fields are optional. */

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
  status?: string;
}

export const CAPTURE_DELAY_MISMATCH = 'CAPTURE_DELAY_MISMATCH';
export const LIVE_PREFIX_MISMATCH = 'LIVE_PREFIX_MISMATCH';

export interface MerchantHint {
  code: string;
  message: string;
}

/** `hints` is empty unless the merchant is the store's own. */
export interface MerchantDetails {
  merchant: Merchant;
  hints: MerchantHint[];
}

export type TruncatedReason = 'LIMIT' | 'TIME' | 'PROVIDER';

/** `truncated` is only true for a search or status filter that stopped early. */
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

/** A store in Adyen, not a SAP Commerce base store. */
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

export interface PaymentMethodSettingsPage {
  page: Page<PaymentMethodSetting>;
  /** Payment method types Adyen failed to load. */
  typesWithErrors: string[];
}

export interface PaymentMethodSetting {
  id?: string;
  type?: string;
  enabled?: boolean;
  allowed?: boolean;
  verificationStatus?: string;
  currencies?: string[];
  countries?: string[];
  storeIds?: string[];
  businessLineId?: string;
  customRoutingFlags?: string[];
  shopperInteraction?: string;
  reference?: string;
  /** The complete Adyen JSON; details only. */
  raw?: Record<string, unknown>;
}
