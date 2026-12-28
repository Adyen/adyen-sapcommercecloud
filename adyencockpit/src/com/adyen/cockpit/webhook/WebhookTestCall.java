package com.adyen.cockpit.webhook;

import java.util.List;

import com.adyen.cockpit.api.provider.ProviderError;

/**
 * The test of one event code: what Adyen reported for every notification it sent, or why it refused to send
 * any. {@code error} is null when Adyen ran the test.
 */
public record WebhookTestCall(String eventCode, List<WebhookTestDelivery> deliveries, ProviderError error)
{
	public WebhookTestCall
	{
		deliveries = List.copyOf(deliveries);
	}

	public boolean sent()
	{
		return error == null;
	}
}
