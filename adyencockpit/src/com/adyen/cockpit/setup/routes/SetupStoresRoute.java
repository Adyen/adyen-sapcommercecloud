package com.adyen.cockpit.setup.routes;

import java.util.LinkedHashMap;
import java.util.Map;

import com.adyen.cockpit.api.CockpitRequest;
import com.adyen.cockpit.api.CockpitResponse;
import de.hybris.platform.store.BaseStoreModel;

/** The stores and the path Adyen posts notifications to. */
public class SetupStoresRoute extends AbstractSetupRoute
{
	public SetupStoresRoute()
	{
		super(Method.GET, "/setup/stores", false, null);
	}

	@Override
	public CockpitResponse handle(final CockpitRequest request)
	{
		final Map<String, Object> body = new LinkedHashMap<>();
		body.put("notificationPath", setup().notificationPath("{site}"));
		// A configurator is listed only the stores assigned to them, as in the bootstrap. The stores are filtered
		// before they are described: describing reads secrets, and a store the user cannot see must not fail the list.
		body.put("stores", setup().stores(visibleStores(allStores(), BaseStoreModel::getUid)));
		return CockpitResponse.ok(body);
	}
}
