package com.adyen.cockpit.api;

/**
 * Every error code of the cockpit API with the HTTP status it answers (the API error envelope). Provider failures never
 * answer 401 or 403: the SPA reads 401 as an ended Backoffice session and 403 as the user's own missing
 * permission.
 */
public enum ErrorCode
{
	INVALID_REQUEST(400),
	REASON_REQUIRED(400),
	CONFIRMATION_REQUIRED(400),
	/** The retyped {@code confirmation.storeName} does not match the store (deleting the webhook of a live store). */
	STORE_NAME_MISMATCH(400),
	/** No Backoffice session, or an anonymous one; the SPA reads it as an ended session. */
	UNAUTHENTICATED(401),
	PERMISSION_DENIED(403),
	/** A read or write that the browser reports as coming from another site ({@code Sec-Fetch-Site}). */
	CROSS_SITE_REQUEST(403),
	/** A write whose {@code Origin} is missing or not on {@code adyencockpit.security.allowedOrigins}. */
	ORIGIN_NOT_ALLOWED(403),
	/** {@code adyencockpit.security.allowedOrigins} is empty, so every write is refused. */
	ORIGIN_ALLOWLIST_EMPTY(403),
	/** A store-scoped route called for a store that is not assigned to the configurator. */
	STORE_NOT_ASSIGNED(403),
	/** A dangerous action on a live store is for cockpit administrators only. */
	LIVE_STORE_ADMIN_ONLY(403),
	UNKNOWN_ENDPOINT(404),
	UNKNOWN_STORE(404),
	OPERATION_IN_PROGRESS(409),
	/**
	 * A write that collides with an earlier one. Two shapes: a write based on a stale version of a setting, with
	 * {@code details.modifiedBy} (the uid of the Backoffice user who saved last) and {@code details.modifiedAt}
	 * (an ISO-8601 instant); and the standard webhook create for a store that already has its webhook, with
	 * {@code details.webhookId} naming it.
	 */
	CONCURRENT_MODIFICATION(409),
	PAYLOAD_TOO_LARGE(413),
	UNTRUSTED_WRITE(415),
	REQUEST_REJECTED(422),
	INTERNAL_ERROR(500),
	PROVIDER_UNAUTHORISED(502),
	PROVIDER_FORBIDDEN(502),
	PROVIDER_NOT_FOUND(502),
	PROVIDER_VALIDATION(502),
	PROVIDER_REJECTED(502),
	PROVIDER_UNREACHABLE(502),
	PROVIDER_MISCONFIGURED(500),
	PROVIDER_RATE_LIMITED(503),
	PROVIDER_TIMEOUT(504);

	private final int status;

	ErrorCode(final int status)
	{
		this.status = status;
	}

	public int status()
	{
		return status;
	}
}
