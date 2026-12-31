package com.adyen.cockpit.webhooks;

import java.util.List;

/**
 * The answer of the list route.
 *
 * @param storeWebhookPath the path of the store's notification URL (the first site's), null when it has no site
 * @param truncated        true when the merchant account has more webhooks than the cockpit reads; the list is partial
 */
public record WebhookList(String storeUid, String merchantAccount, String storeWebhookPath,
		List<String> defaultEventCodes, List<WebhookView> webhooks, boolean truncated)
{
}
