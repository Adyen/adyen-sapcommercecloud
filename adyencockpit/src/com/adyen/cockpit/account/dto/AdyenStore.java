package com.adyen.cockpit.account.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * A store of an Adyen merchant account (GET /merchants/{id}/stores) with the Management API v3 field names.
 * Named {@code AdyenStore} so it is never mistaken for a SAP Commerce base store.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AdyenStore(String id, String reference, String description, String merchantId, String shopperStatement,
		String phoneNumber, String status, StoreAddress address, List<String> businessLineIds,
		SplitConfiguration splitConfiguration, String externalReferenceId)
{
}
