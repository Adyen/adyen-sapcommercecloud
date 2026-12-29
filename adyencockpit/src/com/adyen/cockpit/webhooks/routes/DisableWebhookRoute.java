package com.adyen.cockpit.webhooks.routes;

import com.adyen.cockpit.api.CockpitRequest;
import com.adyen.cockpit.api.CockpitResponse;

import de.hybris.platform.store.BaseStoreModel;

/** Deactivates a webhook. Dangerous: the servlet requires the reason and the confirmation. */
public class DisableWebhookRoute extends AbstractWebhookRoute
{
	public DisableWebhookRoute()
	{
		super(Method.POST, "/stores/{storeUid}/webhooks/{webhookId}/disable", true, true, "webhook.disable");
	}

	@Override
	public CockpitResponse handle(final CockpitRequest request)
	{
		final BaseStoreModel store = store(request);
		final String webhookId = request.pathVariable("webhookId");
		return CockpitResponse.ok(audited(request, store, webhookId, reasonOf(request),
				() -> webhooks().disable(store, webhookId), view -> webhookId));
	}
}
