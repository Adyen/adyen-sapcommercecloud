package com.adyen.cockpit.account.routes;

import com.adyen.cockpit.api.CockpitRequest;
import com.adyen.cockpit.api.CockpitResponse;

public class AccountPaymentMethodSettingRoute extends AbstractAccountRoute
{
	public AccountPaymentMethodSettingRoute()
	{
		super("/account/merchants/{merchantId}/payment-method-settings/{paymentMethodId}");
	}

	@Override
	public CockpitResponse handle(final CockpitRequest request)
	{
		return CockpitResponse.ok(account().paymentMethodSetting(store(request), request.pathVariable("merchantId"),
				request.pathVariable("paymentMethodId")));
	}
}
