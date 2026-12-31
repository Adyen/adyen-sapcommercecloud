package com.adyen.cockpit.webhooks;

import java.util.List;

/**
 * The event codes a standard store webhook asks Adyen to send when the merchant does not choose. The base is
 * the list the Adyen plugin for Adobe Commerce sets up, plus the dispute codes. The one place the list lives:
 * provisioning and the webhook management page both read it.
 */
public final class WebhookEventCodes
{
	public static final List<String> DEFAULTS = List.of("AUTHORISATION", "PENDING", "REFUND", "REFUND_FAILED",
			"CANCEL_OR_REFUND", "CAPTURE", "CAPTURE_FAILED", "CANCELLATION", "HANDLED_EXTERNALLY", "MANUAL_REVIEW_ACCEPT",
			"MANUAL_REVIEW_REJECT", "RECURRING_CONTRACT", "REPORT_AVAILABLE", "ORDER_OPENED", "ORDER_CLOSED",
			"OFFER_CLOSED", "EXPIRE", "CHARGEBACK", "NOTIFICATION_OF_CHARGEBACK", "CHARGEBACK_REVERSED",
			"SECOND_CHARGEBACK", "REQUEST_FOR_INFORMATION", "PREARBITRATION_WON", "PREARBITRATION_LOST");

	private WebhookEventCodes()
	{
	}
}
