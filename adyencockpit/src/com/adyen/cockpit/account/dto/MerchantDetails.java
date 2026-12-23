package com.adyen.cockpit.account.dto;

import java.util.List;

public record MerchantDetails(Merchant merchant, List<MerchantHint> hints)
{
	public MerchantDetails
	{
		hints = hints == null ? List.of() : List.copyOf(hints);
	}
}
