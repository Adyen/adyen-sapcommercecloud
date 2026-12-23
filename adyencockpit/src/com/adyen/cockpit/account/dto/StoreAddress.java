package com.adyen.cockpit.account.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

/** The {@code address} of a Management API v3 store. */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public record StoreAddress(String city, String country, String line1, String line2, String line3, String postalCode,
		String stateOrProvince)
{
}
