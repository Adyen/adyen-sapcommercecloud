package com.adyen.cockpit.webhooks.routes;

import java.util.Map;

import com.adyen.cockpit.api.CockpitRequest;
import com.adyen.cockpit.api.CockpitResponse;

import de.hybris.platform.store.BaseStoreModel;

/**
 * Deletes a webhook. Dangerous: the servlet requires the reason and the confirmation; the service also requires
 * the retyped store uid for the store's own webhook on a live store.
 */
public class DeleteWebhookRoute extends AbstractWebhookRoute
{
	public DeleteWebhookRoute()
	{
		super(Method.DELETE, "/stores/{storeUid}/webhooks/{webhookId}", true, true, "webhook.delete");
	}

	@Override
	public CockpitResponse handle(final CockpitRequest request)
	{
		final BaseStoreModel store = store(request);
		final String webhookId = request.pathVariable("webhookId");
		final String storeName = storeNameOf(request);
		audited(request, store, webhookId, reasonOf(request), () ->
		{
			webhooks().delete(store, webhookId, storeName);
			return webhookId;
		}, id -> id);
		return CockpitResponse.ok(Map.of("deleted", webhookId));
	}
}
