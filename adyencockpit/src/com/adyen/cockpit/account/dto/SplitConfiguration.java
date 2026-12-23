package com.adyen.cockpit.account.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

/** The {@code splitConfiguration} of a Management API v3 store. */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SplitConfiguration(String balanceAccountId, String splitConfigurationId)
{
}
