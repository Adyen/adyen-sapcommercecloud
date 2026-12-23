package com.adyen.cockpit.account.dto;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

/** Field names as in Management API v3; {@code raw} is Adyen's complete JSON, set on details only. */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public record PaymentMethodSetting(String id, String type, Boolean enabled, Boolean allowed, String verificationStatus,
		List<String> currencies, List<String> countries, List<String> storeIds, String businessLineId,
		List<String> customRoutingFlags, String shopperInteraction, String reference, Map<String, Object> raw)
{
	public PaymentMethodSetting withRaw(final Map<String, Object> rawJson)
	{
		return new PaymentMethodSetting(id, type, enabled, allowed, verificationStatus, currencies, countries, storeIds,
				businessLineId, customRoutingFlags, shopperInteraction, reference, rawJson);
	}
}
