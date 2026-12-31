package com.adyen.cockpit.account.dto;

import com.adyen.cockpit.api.page.Page;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * {@code truncated}: a search stopped early, at {@code scanLimit} merchants (LIMIT), because time ran out (TIME),
 * or because Adyen failed or limited the requests (PROVIDER).
 * {@code totalItems} then counts only the matches found so far.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record MerchantPage(Page<Merchant> page, boolean truncated, String truncatedReason, int scanLimit)
{
	public static final String LIMIT = "LIMIT";
	public static final String TIME = "TIME";
	public static final String PROVIDER = "PROVIDER";
}
