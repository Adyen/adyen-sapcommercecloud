package com.adyen.cockpit.account.dto;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * A payment method setting of a merchant account (GET /merchants/{id}/paymentMethodSettings) with the
 * Management API v3 field names; the stores are {@code storeIds}, a list. {@code raw} is the complete JSON
 * Adyen sent, kept for the details view and set on a details answer only (the list leaves it out).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public record PaymentMethodSetting(String id, String type, Boolean enabled, Boolean allowed, String verificationStatus,
		List<String> currencies, List<String> countries, List<String> storeIds, String businessLineId,
		List<String> customRoutingFlags, String shopperInteraction, String reference, Map<String, Object> raw)
{
	/** The same setting carrying the raw Adyen JSON. */
	public PaymentMethodSetting withRaw(final Map<String, Object> rawJson)
	{
		return new PaymentMethodSetting(id, type, enabled, allowed, verificationStatus, currencies, countries, storeIds,
				businessLineId, customRoutingFlags, shopperInteraction, reference, rawJson);
	}
}
