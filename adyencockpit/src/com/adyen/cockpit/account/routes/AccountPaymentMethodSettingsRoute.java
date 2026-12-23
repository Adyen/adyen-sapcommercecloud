package com.adyen.cockpit.account.routes;

import com.adyen.cockpit.api.CockpitRequest;
import com.adyen.cockpit.api.CockpitResponse;
import com.adyen.cockpit.api.page.ListQuery;

/** The payment method settings of a merchant account, optionally for one Adyen store or business line. */
public class AccountPaymentMethodSettingsRoute extends AbstractAccountRoute
{
	public AccountPaymentMethodSettingsRoute()
	{
		super("/account/merchants/{merchantId}/payment-method-settings");
	}

	@Override
	public CockpitResponse handle(final CockpitRequest request)
	{
		final ListQuery query = listQuery(request, "storeId", "businessLineId");
		return CockpitResponse.ok(account().paymentMethodSettings(store(request), request.pathVariable("merchantId"),
				query.page(), first(query, "storeId"), first(query, "businessLineId")));
	}
}
