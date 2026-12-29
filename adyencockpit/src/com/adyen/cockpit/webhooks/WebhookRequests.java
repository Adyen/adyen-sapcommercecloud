package com.adyen.cockpit.webhooks;

import java.util.List;

/** Request bodies of the webhook endpoints. Unknown properties are ignored by the cockpit's mapper. */
public final class WebhookRequests
{
	private WebhookRequests()
	{
	}

	/**
	 * Creates a webhook. Without {@code advanced} it is the standard store webhook.
	 *
	 * @param eventCodes          optional; empty or absent means the default list for a standard webhook, and
	 *                            Adyen's own defaults for an advanced one
	 * @param notificationBaseUrl optional scheme and host Adyen reaches this installation on
	 * @param site                optional uid of the store's site whose notification path is used; needed only
	 *                            when the store has more than one site
	 */
	public record Create(List<String> eventCodes, String notificationBaseUrl, String site, Advanced advanced)
	{
	}

	/**
	 * A webhook of another type, or to a URL that is not the store's. SAP cannot verify its notifications, which
	 * the caller acknowledges.
	 */
	public record Advanced(String type, String url, String communicationFormat, Boolean acknowledgeUnverified)
	{
	}

	/** Both optional. {@code active} may only be true: a webhook is disabled through its own route. */
	public record Update(List<String> eventCodes, Boolean active)
	{
	}
}
