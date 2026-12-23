package com.adyen.cockpit.account.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

/** Field names as in Management API v3. */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Merchant(String id, String name, String companyId, String captureDelay, String defaultShopperInteraction,
		List<DataCenter> dataCenters, String merchantCity, String primarySettlementCurrency, String pricingPlan,
		String reference, String shopWebAddress, String status)
{
}
