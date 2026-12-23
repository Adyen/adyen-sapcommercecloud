package com.adyen.cockpit.account.dto;

/** A finding about a merchant account next to its store's configuration; {@code code} is stable, {@code message} is English. */
public record MerchantHint(String code, String message)
{
	/** The merchant's capture delay and the store's {@code adyenImmediateCapture} disagree. */
	public static final String CAPTURE_DELAY_MISMATCH = "CAPTURE_DELAY_MISMATCH";
	/** The merchant's live URL prefix and the store's {@code adyenAPIEndpointPrefix} disagree. */
	public static final String LIVE_PREFIX_MISMATCH = "LIVE_PREFIX_MISMATCH";
}
