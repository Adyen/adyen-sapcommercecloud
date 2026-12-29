package com.adyen.cockpit.webhooks.routes;

import com.adyen.cockpit.api.CockpitApiException;
import com.adyen.cockpit.api.CockpitRequest;
import com.adyen.cockpit.api.CockpitResponse;
import com.adyen.cockpit.api.ErrorCode;
import com.adyen.cockpit.webhooks.WebhookRequests.Update;

import de.hybris.platform.store.BaseStoreModel;

/** Saves a webhook's event codes and re-activates it. Deactivating is the disable route. */
public class UpdateWebhookRoute extends AbstractWebhookRoute
{
	public UpdateWebhookRoute()
	{
		super(Method.PATCH, "/stores/{storeUid}/webhooks/{webhookId}", true, false, "webhook.update");
	}

	@Override
	public CockpitResponse handle(final CockpitRequest request)
	{
		final BaseStoreModel store = store(request);
		final String webhookId = request.pathVariable("webhookId");
		final Update body = request.json() == null ? null : request.body(Update.class);
		if (body == null)
		{
			throw new CockpitApiException(ErrorCode.INVALID_REQUEST, "Send the event codes or active to change.");
		}
		return CockpitResponse.ok(audited(request, store, webhookId, null, () -> webhooks().update(store, webhookId, body),
				view -> webhookId));
	}
}
