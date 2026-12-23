package com.adyen.cockpit.account.routes;

import com.adyen.cockpit.api.CockpitRequest;
import com.adyen.cockpit.api.CockpitResponse;

/** One merchant account, with the hints against the store's configuration. */
public class AccountMerchantRoute extends AbstractAccountRoute
{
	public AccountMerchantRoute()
	{
		super("/account/merchants/{merchantId}");
	}

	@Override
	public CockpitResponse handle(final CockpitRequest request)
	{
		return CockpitResponse.ok(account().merchant(store(request), request.pathVariable("merchantId")));
	}
}
