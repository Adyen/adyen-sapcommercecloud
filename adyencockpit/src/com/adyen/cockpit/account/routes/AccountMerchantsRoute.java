package com.adyen.cockpit.account.routes;

import java.util.List;

import com.adyen.cockpit.api.CockpitRequest;
import com.adyen.cockpit.api.CockpitResponse;
import com.adyen.cockpit.api.page.ListQuery;

/** The merchant accounts of the store's Adyen account; {@code q} and {@code status} search the whole set. */
public class AccountMerchantsRoute extends AbstractAccountRoute
{
	public AccountMerchantsRoute()
	{
		super("/account/merchants");
	}

	@Override
	public CockpitResponse handle(final CockpitRequest request)
	{
		final ListQuery query = listQuery(request, "q", "status");
		return CockpitResponse.ok(account().merchants(store(request), query.page(), first(query, "q"),
				query.filters().getOrDefault("status", List.of())));
	}
}
