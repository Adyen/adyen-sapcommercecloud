package com.adyen.cockpit.account.dto;

import com.adyen.cockpit.api.page.Page;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The answer of {@code GET /account/merchants}: {@code {"page": Page<Merchant>, "truncated": boolean,
 * "truncatedReason": "LIMIT"|"TIME", "scanLimit": int}}. {@code page} is the usual page shape. {@code truncated}
 * is true only for a search or status filter that stopped reading Adyen's merchants before the end, and
 * {@code truncatedReason} says why: {@code LIMIT} (it read {@code scanLimit} merchants) or {@code TIME} (the scan
 * ran out of its time budget). The result may then miss matches, and the page should say so. Without a search the
 * page is Adyen's own page, {@code truncated} is false and {@code truncatedReason} is left out.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record MerchantPage(Page<Merchant> page, boolean truncated, String truncatedReason, int scanLimit)
{
	public static final String LIMIT = "LIMIT";
	public static final String TIME = "TIME";
}
