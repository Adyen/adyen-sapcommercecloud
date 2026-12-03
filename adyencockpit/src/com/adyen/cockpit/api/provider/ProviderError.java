package com.adyen.cockpit.api.provider;

import java.util.LinkedHashMap;
import java.util.Map;

import com.adyen.cockpit.api.CockpitApiException;
import com.adyen.cockpit.api.ErrorCode;

/**
 * A classified provider failure. It carries no provider message and no body: both can echo a key or a
 * submitted value, so only the domain code, the provider, the HTTP status and Retry-After survive.
 *
 * @param status     the provider's HTTP status, null when there was no response
 * @param retryAfter the provider's Retry-After header as sent, null when absent
 */
public record ProviderError(ErrorCode code, Provider provider, Integer status, String retryAfter)
{
	private static String defaultMessage(final ErrorCode code)
	{
		return switch (code)
		{
			case PROVIDER_TIMEOUT -> "The payment provider did not answer in time.";
			case PROVIDER_RATE_LIMITED -> "The payment provider is busy. Try again later.";
			case PROVIDER_UNREACHABLE -> "The payment provider could not be reached.";
			case PROVIDER_MISCONFIGURED -> "The payment provider endpoint is not configured correctly.";
			case PROVIDER_UNAUTHORISED, PROVIDER_FORBIDDEN -> "The payment provider refused the stored credentials.";
			case PROVIDER_NOT_FOUND -> "The payment provider does not know this object.";
			case PROVIDER_VALIDATION -> "The payment provider refused the request content.";
			default -> "The payment provider refused the request.";
		};
	}

	/** The API exception for this failure; {@code message} is shown to a merchant and must be free of provider text. */
	public CockpitApiException toException(final String message)
	{
		final Map<String, Object> details = new LinkedHashMap<>();
		details.put("provider", provider.wireName());
		if (status != null)
		{
			details.put("status", status);
		}
		if (retryAfter != null)
		{
			details.put("retryAfter", retryAfter);
		}
		return new CockpitApiException(code, message == null ? defaultMessage(code) : message, null, details);
	}
}
