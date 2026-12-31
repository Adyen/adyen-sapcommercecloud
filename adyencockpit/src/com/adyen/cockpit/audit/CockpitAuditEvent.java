package com.adyen.cockpit.audit;

/**
 * What the cockpit records about one change: who did what to which object of which store, why, and how it
 * ended. Every field is plain text and none may carry a secret (a key, a password, an HMAC key).
 *
 * @param action        the audit action the route declares, for example {@code webhook.delete}
 * @param storeUid      the base store the action ran against
 * @param targetType    the kind of object, for example {@code webhook}
 * @param targetId      the object's id at the provider; null when the action failed before it had one
 * @param userUid       the Backoffice user who did it
 * @param reason        the reason the user gave; null where the action does not require one
 * @param result        {@code SUCCESS}, or {@code FAILURE:} followed by the error code
 * @param correlationId the correlation id of the request, to find its log lines
 */
public record CockpitAuditEvent(String action, String storeUid, String targetType, String targetId, String userUid,
		String reason, String result, String correlationId)
{
	public static final String SUCCESS = "SUCCESS";
	public static final String FAILURE = "FAILURE";
}
