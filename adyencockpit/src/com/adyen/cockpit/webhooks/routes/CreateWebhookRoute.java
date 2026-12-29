package com.adyen.cockpit.webhooks.routes;

import com.adyen.cockpit.api.CockpitApiException;
import com.adyen.cockpit.api.CockpitRequest;
import com.adyen.cockpit.api.CockpitResponse;
import com.adyen.cockpit.api.ErrorCode;
import com.adyen.cockpit.webhooks.WebhookRequests.Create;
import com.adyen.cockpit.webhooks.WebhookView;

import de.hybris.platform.store.BaseStoreModel;

/** Creates the standard store webhook, or an advanced one when the body says so and acknowledges it. */
public class CreateWebhookRoute extends AbstractWebhookRoute
{
	public CreateWebhookRoute()
	{
		super(Method.POST, "/stores/{storeUid}/webhooks", true, false, "webhook.create");
	}

	@Override
	public CockpitResponse handle(final CockpitRequest request)
	{
		final BaseStoreModel store = store(request);
		final Create body = request.json() == null ? null : request.body(Create.class);
		if (body == null)
		{
			throw new CockpitApiException(ErrorCode.INVALID_REQUEST,
					"Send a JSON object; an empty one creates the standard store webhook.");
		}
		final WebhookView created = audited(request, store, null, null, () -> webhooks().create(store, body),
				WebhookView::id);
		return CockpitResponse.of(201, created);
	}
}
