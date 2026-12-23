package com.adyen.cockpit.account.routes;

import com.adyen.cockpit.api.CockpitRequest;
import com.adyen.cockpit.api.CockpitResponse;

/** One payment method setting with the complete Adyen JSON in raw. */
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
