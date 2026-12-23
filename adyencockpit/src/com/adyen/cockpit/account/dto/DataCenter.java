package com.adyen.cockpit.account.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

/** One entry of {@code dataCenters} in the Management API v3 merchant: the live URL prefix of a data centre. */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public record DataCenter(String name, String livePrefix)
{
}
