package com.adyen.cockpit.account.routes;

import com.adyen.cockpit.api.CockpitRequest;
import com.adyen.cockpit.api.CockpitResponse;
import com.adyen.cockpit.api.page.ListQuery;

/** The Adyen stores of a merchant account. */
public class AccountStoresRoute extends AbstractAccountRoute
{
	public AccountStoresRoute()
	{
		super("/account/merchants/{merchantId}/stores");
	}

	@Override
	public CockpitResponse handle(final CockpitRequest request)
	{
		final ListQuery query = listQuery(request);
		return CockpitResponse.ok(account().stores(store(request), request.pathVariable("merchantId"), query.page()));
	}
}
