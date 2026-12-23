package com.adyen.cockpit.account.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * A merchant account as the Management API v3 names its fields (GET /merchants and GET /merchants/{id}).
 * A field Adyen does not send stays null and is left out of the JSON, so a page never shows an empty section.
 * {@code status} is whatever Adyen sent; nothing is invented.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Merchant(String id, String name, String companyId, String captureDelay, String defaultShopperInteraction,
		List<DataCenter> dataCenters, String merchantCity, String primarySettlementCurrency, String pricingPlan,
		String reference, String shopWebAddress, String status)
{
}
