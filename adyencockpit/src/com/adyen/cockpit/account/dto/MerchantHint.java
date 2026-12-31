package com.adyen.cockpit.account.dto;

public record MerchantHint(String code, String message)
{
	public static final String CAPTURE_DELAY_MISMATCH = "CAPTURE_DELAY_MISMATCH";
	public static final String LIVE_PREFIX_MISMATCH = "LIVE_PREFIX_MISMATCH";
}
