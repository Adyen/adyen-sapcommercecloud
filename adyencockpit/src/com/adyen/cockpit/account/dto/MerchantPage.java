package com.adyen.cockpit.account.dto;

import com.adyen.cockpit.api.page.Page;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * {@code truncated}: a search stopped early, at {@code scanLimit} merchants (LIMIT), or because time ran out or
 * Adyen stopped answering (TIME).
 * {@code totalItems} then counts only the matches found so far.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record MerchantPage(Page<Merchant> page, boolean truncated, String truncatedReason, int scanLimit)
{
	public static final String LIMIT = "LIMIT";
	public static final String TIME = "TIME";
}
