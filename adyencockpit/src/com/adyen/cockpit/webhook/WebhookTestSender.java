package com.adyen.cockpit.webhook;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;

import com.adyen.cockpit.setup.ManagementApiClient;
import com.adyen.cockpit.setup.ManagementApiClient.Failure;
import com.adyen.cockpit.setup.ManagementApiClient.Response;

import de.hybris.platform.store.BaseStoreModel;

/**
 * Asks Adyen to send test notifications to a webhook ({@code POST /merchants/{m}/webhooks/{w}/test}).
 *
 * <p>The type is always {@code CUSTOM}, the only one that lets the caller set the merchant reference, by which
 * SAP Commerce recognises a test. A custom request carries a single notification, so each event code is a call
 * of its own.</p>
 */
public class WebhookTestSender
{
	/**
	 * Starts the merchant reference of every test notification. adyenv6notificationv2 recognises tests by the
	 * same value, so it must not be changed on one side only.
	 */
	public static final String REFERENCE_PREFIX = "ADYENCOCKPIT-TEST-";

	/** The event codes that both Adyen's custom test and the SAP Commerce notification module support. */
	public static final List<String> EVENT_CODES = List.of("AUTHORISATION", "CANCELLATION", "CAPTURE", "REFUND",
			"CHARGEBACK");

	/** Adyen's output echoes what the endpoint answered, which can be a whole error page. */
	static final int MAX_OUTPUT_LENGTH = 500;

	/** Checked because both ids become part of a request path. */
	private static final Pattern PATH_ID = Pattern.compile("^[A-Za-z0-9_.-]{1,80}$");

	private ManagementApiClient managementApiClient;

	/** The merchant reference of the test notifications of a run. */
	public static String referenceOf(final UUID runId)
	{
		return REFERENCE_PREFIX + runId;
	}

	/**
	 * Sends one test notification per event code, in the given order and without repeats. An event code Adyen
	 * rejects does not stop the others; a refused key or an unreachable Adyen does, because the remaining calls
	 * would fail the same way.
	 *
	 * @throws IllegalArgumentException for an unusable merchant account or webhook id, or when an event code is
	 *            missing or not one of {@link #EVENT_CODES}
	 */
	public List<WebhookTestCall> send(final BaseStoreModel store, final String webhookId, final UUID runId,
			final Collection<String> eventCodes)
	{
		final String merchantAccount = store.getAdyenMerchantAccount();
		if (!isPathId(merchantAccount) || !isPathId(webhookId))
		{
			throw new IllegalArgumentException("A merchant account and a webhook id are required.");
		}
		if (eventCodes.isEmpty() || !EVENT_CODES.containsAll(eventCodes))
		{
			throw new IllegalArgumentException("Choose event codes from " + EVENT_CODES + ".");
		}

		final String path = "/merchants/" + merchantAccount + "/webhooks/" + webhookId + "/test";
		final List<WebhookTestCall> calls = new ArrayList<>();
		for (final String eventCode : new LinkedHashSet<>(eventCodes))
		{
			final Response response = managementApiClient.post(store, path, body(eventCode, referenceOf(runId)));
			calls.add(new WebhookTestCall(eventCode, deliveries(response), response.error()));
			if (!response.ok() && response.failure() != Failure.REJECTED)
			{
				break;
			}
		}
		return calls;
	}

	private static boolean isPathId(final String value)
	{
		return value != null && PATH_ID.matcher(value).matches();
	}

	private static Map<String, Object> body(final String eventCode, final String merchantReference)
	{
		return Map.of("types", List.of("CUSTOM"),
				"notification", Map.of(
						"eventCode", eventCode,
						"eventDate", DateTimeFormatter.ISO_OFFSET_DATE_TIME
								.format(OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.SECONDS)),
						"merchantReference", merchantReference,
						"paymentMethod", "visa",
						"amount", Map.of("currency", "EUR", "value", 1000),
						"reason", "SAP Commerce webhook test",
						"success", true));
	}

	/** Adyen's {@code requestSent} is left out on purpose: it holds the signed notification. */
	private static List<WebhookTestDelivery> deliveries(final Response response)
	{
		if (!(response.body().get("data") instanceof List<?> items))
		{
			return List.of();
		}
		return items.stream()
				.filter(Map.class::isInstance)
				.map(item -> (Map<?, ?>) item)
				.map(item -> new WebhookTestDelivery(text(item, "status"), text(item, "responseCode"),
						text(item, "responseTime"), StringUtils.truncate(text(item, "output"), MAX_OUTPUT_LENGTH)))
				.toList();
	}

	private static String text(final Map<?, ?> item, final String name)
	{
		final Object value = item.get(name);
		return value == null ? null : value.toString();
	}

	public void setManagementApiClient(final ManagementApiClient managementApiClient)
	{
		this.managementApiClient = managementApiClient;
	}
}
