package com.adyen.cockpit.webhooks;

import java.util.List;

/**
 * One webhook of the merchant account as the page shows it. It never carries the password, the HMAC key or the
 * key's check value: only {@code hasPassword} and the outcome of the comparison.
 *
 * @param eventCodes      from {@code additionalSettings.includeEventCodes}; empty when Adyen's defaults apply
 * @param linkedToStore   true for the webhook that delivers this store's notifications
 * @param deleteRequiresStoreUid true when deleting the webhook needs the store's uid typed back: it delivers the
 *                        store's notifications (by path) and the store is live
 * @param billingPlatform {@code RECURLY}, {@code CHARGEBEE} or null
 * @param hmacCheck       {@code MATCHES}, {@code DOES_NOT_MATCH} or {@code CANNOT_BE_CHECKED} for the store's own
 *                        webhook, null for any other
 */
public record WebhookView(String id, String type, String url, String description, boolean active, boolean hasError,
		String communicationFormat, String sslVersion, String username, boolean hasPassword, List<String> eventCodes,
		boolean linkedToStore, boolean deleteRequiresStoreUid, String billingPlatform, String hmacCheck)
{
	public static final String HMAC_MATCHES = "MATCHES";
	public static final String HMAC_DOES_NOT_MATCH = "DOES_NOT_MATCH";
	public static final String HMAC_CANNOT_BE_CHECKED = "CANNOT_BE_CHECKED";
	public static final String RECURLY = "RECURLY";
	public static final String CHARGEBEE = "CHARGEBEE";
}
