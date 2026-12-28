package com.adyen.cockpit.webhook;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.adyen.cockpit.api.CockpitJson;
import com.adyen.cockpit.api.ErrorCode;
import com.adyen.cockpit.api.provider.Provider;
import com.adyen.cockpit.api.provider.ProviderError;
import com.adyen.cockpit.setup.ManagementApiClient;
import com.adyen.cockpit.setup.ManagementApiClient.Failure;
import com.adyen.cockpit.setup.ManagementApiClient.Response;
import com.adyen.cockpit.stubs.StubbedManagementApi;
import com.fasterxml.jackson.databind.JsonNode;

import de.hybris.bootstrap.annotations.UnitTest;
import de.hybris.platform.store.BaseStoreModel;

/** The webhook test call against the Management API stub. */
@UnitTest
public class WebhookTestSenderTest
{
	private static final UUID RUN = UUID.fromString("0b5c9a52-6f0e-4b8e-9f43-0d6f3f1c2a77");

	private final BaseStoreModel store = StubbedManagementApi.store("electronics", StubbedManagementApi.KEY);
	private StubbedManagementApi api;
	private WebhookTestSender sender;

	@Before
	public void setUp()
	{
		api = new StubbedManagementApi();
		sender = senderOn(api.client());
	}

	@After
	public void tearDown()
	{
		api.close();
	}

	private static WebhookTestSender senderOn(final ManagementApiClient client)
	{
		final WebhookTestSender created = new WebhookTestSender();
		created.setManagementApiClient(client);
		return created;
	}

	@Test
	public void sendsOneCustomNotificationWithTheStoresKeyAndTheRunReference() throws Exception
	{
		sender.send(store, "WH-STUB-1", RUN, List.of("CAPTURE"));

		assertEquals(1, api.stub().requests().size());
		assertEquals("POST", api.stub().requests().get(0).method());
		assertEquals("/v3/merchants/StubMerchantA/webhooks/WH-STUB-1/test", api.stub().requests().get(0).path());
		assertEquals(StubbedManagementApi.KEY, api.stub().requests().get(0).headers().get("x-api-key"));
		final JsonNode body = CockpitJson.mapper().readTree(api.stub().requests().get(0).body());
		assertEquals(CockpitJson.mapper().readTree("[\"CUSTOM\"]"), body.get("types"));
		final JsonNode notification = body.get("notification");
		assertEquals("CAPTURE", notification.get("eventCode").asText());
		assertEquals("ADYENCOCKPIT-TEST-" + RUN, notification.get("merchantReference").asText());
		assertTrue(notification.get("success").asBoolean());
		OffsetDateTime.parse(notification.get("eventDate").asText());
	}

	@Test
	public void sendsEachChosenEventCodeOnceInOrder() throws Exception
	{
		final List<WebhookTestCall> calls = sender.send(store, "WH-STUB-1", RUN, List.of("REFUND", "AUTHORISATION", "REFUND"));

		assertEquals(List.of("REFUND", "AUTHORISATION"), calls.stream().map(WebhookTestCall::eventCode).toList());
		assertEquals(2, api.stub().requests().size());
	}

	@Test
	public void returnsWhatAdyenReportsWithoutTheNotificationItSent()
	{
		final WebhookTestCall call = sender.send(store, "WH-STUB-1", RUN, List.of("AUTHORISATION")).get(0);

		assertTrue(call.sent());
		assertNull(call.error());
		assertEquals(List.of(new WebhookTestDelivery("success", "200", "532 ms", "[accepted]")), call.deliveries());
		assertFalse(call.toString().contains("notificationItems"));
	}

	@Test
	public void returnsEveryNotificationAdyenReportsAndCutsALongOutput()
	{
		final ManagementApiClient client = mock(ManagementApiClient.class);
		when(client.post(any(BaseStoreModel.class), anyString(), any())).thenReturn(new Response(
				Map.of("data", List.of(Map.of("status", "failed", "output", "x".repeat(2_000)), Map.of("status", "success"))),
				null, 200, null));

		final List<WebhookTestDelivery> deliveries = senderOn(client).send(store, "WH-1", RUN, List.of("REFUND")).get(0)
				.deliveries();

		assertEquals(2, deliveries.size());
		assertEquals(WebhookTestSender.MAX_OUTPUT_LENGTH, deliveries.get(0).output().length());
		assertNull(deliveries.get(1).output());
	}

	@Test
	public void aRefusedKeyEndsTheRunAtTheFirstCall()
	{
		api.stub().profile("403");

		final List<WebhookTestCall> calls = sender.send(store, "WH-STUB-1", RUN, List.of("AUTHORISATION", "CAPTURE"));

		assertEquals(1, calls.size());
		assertFalse(calls.get(0).sent());
		assertEquals(ErrorCode.PROVIDER_FORBIDDEN, calls.get(0).error().code());
		assertEquals(1, api.stub().requests().size());
	}

	@Test
	public void anEventCodeAdyenRejectsDoesNotStopTheOthers()
	{
		final ManagementApiClient client = mock(ManagementApiClient.class);
		when(client.post(any(BaseStoreModel.class), anyString(), any()))
				.thenReturn(new Response(Map.of(), Failure.REJECTED, 422,
						new ProviderError(ErrorCode.PROVIDER_VALIDATION, Provider.ADYEN, 422, null)))
				.thenReturn(new Response(Map.of("data", List.of(Map.of("status", "success"))), null, 200, null));

		final List<WebhookTestCall> calls = senderOn(client).send(store, "WH-1", RUN, List.of("CHARGEBACK", "CAPTURE"));

		assertEquals(List.of(false, true), calls.stream().map(WebhookTestCall::sent).toList());
	}

	@Test
	public void refusesUnusableInputBeforeCallingAdyen()
	{
		assertThrows(IllegalArgumentException.class, () -> sender.send(store, "../me", RUN, List.of("CAPTURE")));
		assertThrows(IllegalArgumentException.class, () -> sender.send(store, null, RUN, List.of("CAPTURE")));
		assertThrows(IllegalArgumentException.class, () -> sender.send(store, "WH-1", RUN, List.of()));
		assertThrows(IllegalArgumentException.class, () -> sender.send(store, "WH-1", RUN, List.of("CAPTURE", "NOPE")));
		assertTrue(api.stub().requests().isEmpty());
	}
}
