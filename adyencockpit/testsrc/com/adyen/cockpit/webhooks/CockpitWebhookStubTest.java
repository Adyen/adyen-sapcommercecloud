package com.adyen.cockpit.webhooks;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.adyen.cockpit.api.CockpitJson;
import com.adyen.cockpit.lock.CockpitLockService;
import com.adyen.cockpit.setup.DefaultCockpitSetupService;
import com.adyen.cockpit.setup.ManagementApiClient;
import com.adyen.cockpit.stubs.LoopbackGuard;
import com.adyen.cockpit.stubs.StubServer;
import com.adyen.cockpit.webhooks.WebhookRequests.Create;
import com.adyen.cockpit.webhooks.WebhookRequests.Update;

import de.hybris.bootstrap.annotations.UnitTest;
import de.hybris.platform.store.BaseStoreModel;

/** The webhook service against the Management v3 stub: list, create, edit and the secrets that must stay out. */
@UnitTest
public class CockpitWebhookStubTest
{
	private final List<String> clientLines = new CopyOnWriteArrayList<>();
	private StubServer stub;
	private ManagementApiClient client;
	private DefaultCockpitWebhookService service;
	private BaseStoreModel store;

	@Before
	public void setUp()
	{
		LoopbackGuard.reset();
		stub = StubServer.start("management");
		client = WebhookTestKit.clientFor(stub, clientLines::add);
		final CockpitLockService locks = WebhookTestKit.lockService();
		final DefaultCockpitSetupService setup = WebhookTestKit.setup(client, locks);
		service = WebhookTestKit.service(client, setup, locks);
		store = WebhookTestKit.store(true, "sapcc-electronics", WebhookTestKit.HMAC_KEY);
	}

	@After
	public void tearDown()
	{
		client.destroy();
		stub.close();
		assertTrue("Non-loopback call attempted: " + LoopbackGuard.violations(), LoopbackGuard.violations().isEmpty());
	}

	@Test
	public void theStubbedListShowsIncludedEventCodesAndTheMarkers()
	{
		final WebhookList list = service.list(store);

		assertEquals(3, list.webhooks().size());
		final WebhookView own = list.webhooks().get(0);
		assertEquals("WH-STUB-1", own.id());
		assertEquals(List.of("AUTHORISATION", "CAPTURE", "RECURRING_CONTRACT"), own.eventCodes());
		assertTrue(own.linkedToStore());
		assertTrue(own.active());
		assertFalse(own.hasError());
		assertEquals("json", own.communicationFormat());
		assertEquals("TLSv1.3", own.sslVersion());
		assertTrue(own.hasPassword());
		assertEquals("CANNOT_BE_CHECKED", own.hmacCheck());

		final WebhookView recurly = list.webhooks().get(1);
		assertEquals("RECURLY", recurly.billingPlatform());
		assertTrue(recurly.hasError());
		assertFalse(recurly.linkedToStore());
		assertNull(recurly.hmacCheck());

		final WebhookView report = list.webhooks().get(2);
		assertEquals("report-notification", report.type());
		assertFalse(report.active());
		assertEquals(List.of("REPORT_AVAILABLE"), report.eventCodes());
		assertEquals("GET", stub.requests().get(0).method());
		assertEquals("pageNumber=1&pageSize=100", stub.requests().get(0).query());
	}

	@Test
	public void anEditSendsTheCodesAndReadsTheWebhookAgain()
	{
		final WebhookView updated = service.update(store, "WH-STUB-1", new Update(List.of("AUTHORISATION", "CAPTURE"), true));

		final List<StubServer.Received> calls = stub.requests();
		assertEquals(List.of("GET", "PATCH", "GET"), calls.stream().map(StubServer.Received::method).toList());
		assertTrue(calls.get(1).body(), calls.get(1).body().contains("\"includeEventCodes\":[\"AUTHORISATION\",\"CAPTURE\"]"));
		assertTrue(calls.get(1).body(), calls.get(1).body().contains("\"active\":true"));
		assertEquals("WH-STUB-1", updated.id());
	}

	@Test
	public void aStubbedDeleteIsSentOnceAndAnswersWithoutABody()
	{
		service.delete(store, "WH-STUB-1", null);

		assertEquals(1, stub.count("DELETE"));
	}

	/**
	 * The password and the HMAC key the standard creation generates, and the key's check value, are in no
	 * response body and no log line (including the DEBUG lines of the HTTP client and the audit line).
	 */
	@Test
	public void theGeneratedPasswordAndHmacKeyAppearInNoResponseAndNoLogLine() throws Exception
	{
		when(store.getAdyenNotificationUsername()).thenReturn("sapcc-fresh");
		final List<String> responses = new ArrayList<>();
		final List<String> logs;
		try (WebhookTestKit.LogCapture capture = new WebhookTestKit.LogCapture())
		{
			final WebhookView created = service.create(store, new Create(null, "https://shop.example.com", null, null));
			responses.add(CockpitJson.mapper().writeValueAsString(created));
			when(store.getAdyenNotificationUsername()).thenReturn("sapcc-electronics");
			responses.add(CockpitJson.mapper().writeValueAsString(service.list(store)));
			logs = new ArrayList<>(capture.lines);
		}
		logs.addAll(clientLines);

		assertTrue("the generated password did reach Adyen, or the test proves nothing",
				stub.requests().stream().anyMatch(r -> r.body().contains(WebhookTestKit.PASSWORD)));
		assertTrue("the HMAC key was generated through the stub",
				stub.requests().stream().anyMatch(r -> r.path().endsWith("/generateHmac")));
		assertTrue("under the platform the capture sees the HTTP client's own lines",
				!WebhookTestKit.LogCapture.available() || !logs.isEmpty());
		for (final String secret : List.of(WebhookTestKit.PASSWORD, WebhookTestKit.HMAC_KEY, "stub-check-value",
				"management-key-placeholder"))
		{
			for (final String response : responses)
			{
				assertFalse("response leaks a secret: " + response, response.contains(secret));
			}
			for (final String line : logs)
			{
				assertFalse("log line leaks a secret: " + line, line.contains(secret));
			}
		}
	}
}
