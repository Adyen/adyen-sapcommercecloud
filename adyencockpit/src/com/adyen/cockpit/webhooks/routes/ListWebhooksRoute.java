package com.adyen.cockpit.webhooks.routes;

import com.adyen.cockpit.api.CockpitRequest;
import com.adyen.cockpit.api.CockpitResponse;

/** Every webhook of the store's merchant account, with the store's own and the billing platforms' marked. */
public class ListWebhooksRoute extends AbstractWebhookRoute
{
	public ListWebhooksRoute()
	{
		super(Method.GET, "/stores/{storeUid}/webhooks", false, false, null);
	}

	@Override
	public CockpitResponse handle(final CockpitRequest request)
	{
		return CockpitResponse.ok(webhooks().list(store(request)));
	}
}
