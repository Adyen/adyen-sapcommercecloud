package com.adyen.cockpit.account.dto;

import java.util.List;

/**
 * The answer of {@code GET /account/merchants/{merchantId}}: {@code {"merchant": {...}, "hints": [...]}}.
 * The merchant is Adyen's, unchanged; the hints are computed against the store named in the request and are
 * an empty list when everything agrees.
 */
public record MerchantDetails(Merchant merchant, List<MerchantHint> hints)
{
	public MerchantDetails
	{
		hints = hints == null ? List.of() : List.copyOf(hints);
	}
}
