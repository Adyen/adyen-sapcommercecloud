/** Mirrors the records the cockpit webhook routes answer with. */

export type BillingPlatform = 'RECURLY' | 'CHARGEBEE';
export type HmacCheck = 'MATCHES' | 'DOES_NOT_MATCH' | 'CANNOT_BE_CHECKED';

export interface WebhookView {
  id: string;
  type: string;
  url: string;
  description: string | null;
  active: boolean;
  hasError: boolean;
  communicationFormat: string | null;
  sslVersion: string | null;
  username: string | null;
  hasPassword: boolean;
  /** Empty means Adyen's own defaults apply. */
  eventCodes: string[];
  /** The store's own webhook: its URL is the store's notification URL. */
  linkedToStore: boolean;
  /** Deleting it needs the store's uid typed back: its URL path is the store's notification path and the store is live. */
  deleteRequiresStoreUid: boolean;
  billingPlatform: BillingPlatform | null;
  /** Only set for the store's webhook. */
  hmacCheck: HmacCheck | null;
}

export interface WebhookList {
  storeUid: string;
  merchantAccount: string;
  storeWebhookPath: string | null;
  defaultEventCodes: string[];
  webhooks: WebhookView[];
  /** The merchant account has more webhooks than the cockpit reads: the list is partial and a standard create is refused. */
  truncated?: boolean;
}

export interface AdvancedWebhookRequest {
  type: string;
  url: string;
  communicationFormat: string;
  acknowledgeUnverified: boolean;
}

export interface CreateWebhookRequest {
  eventCodes?: string[];
  notificationBaseUrl?: string;
  /** Only when the store has more than one site. */
  site?: string;
  advanced?: AdvancedWebhookRequest;
}

export interface UpdateWebhookRequest {
  eventCodes?: string[];
  active?: boolean;
}

export const WEBHOOK_TYPES = ['standard', 'report-notification'] as const;
export const COMMUNICATION_FORMATS = ['json', 'soap', 'http'] as const;
