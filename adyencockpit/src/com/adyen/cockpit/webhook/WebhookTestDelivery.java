package com.adyen.cockpit.webhook;

/**
 * One test notification as Adyen reports it. {@code status} is Adyen's view of the HTTP exchange only:
 * {@code success} means any 2xx answer, and SAP Commerce refuses a notification with a 200 whose body is
 * {@code [not-accepted]}. Whether the notification was accepted is therefore read from {@code output}, never
 * from {@code status}.
 */
public record WebhookTestDelivery(String status, String responseCode, String responseTime, String output)
{
}
