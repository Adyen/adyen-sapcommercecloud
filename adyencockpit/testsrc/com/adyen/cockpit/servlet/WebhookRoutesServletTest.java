package com.adyen.cockpit.servlet;

import static com.adyen.cockpit.servlet.ServletTestSupport.call;
import static com.adyen.cockpit.servlet.ServletTestSupport.get;
import static com.adyen.cockpit.servlet.ServletTestSupport.json;
import static com.adyen.cockpit.servlet.ServletTestSupport.signIn;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

import com.adyen.cockpit.api.CockpitPermissions;
import com.adyen.cockpit.audit.CockpitAuditEvent;
import com.adyen.cockpit.lock.CockpitLockHeldException;
import com.adyen.cockpit.lock.CockpitLockService;
import com.adyen.cockpit.setup.ManagementApiClient;
import com.adyen.cockpit.stubs.LoopbackGuard;
import com.adyen.cockpit.stubs.StubServer;
import com.adyen.cockpit.webhooks.DefaultCockpitWebhookService;
import com.adyen.cockpit.webhooks.WebhookTestKit;
import com.adyen.cockpit.webhooks.routes.AbstractWebhookRoute;
import com.adyen.cockpit.webhooks.routes.CreateWebhookRoute;
import com.adyen.cockpit.webhooks.routes.DeleteWebhookRoute;
import com.adyen.cockpit.webhooks.routes.DisableWebhookRoute;
import com.adyen.cockpit.webhooks.routes.ListWebhooksRoute;
import com.adyen.cockpit.webhooks.routes.UpdateWebhookRoute;

import de.hybris.bootstrap.annotations.UnitTest;
import de.hybris.platform.core.model.user.UserModel;
import de.hybris.platform.servicelayer.user.UserService;
import de.hybris.platform.store.BaseStoreModel;
import de.hybris.platform.store.services.BaseStoreService;

/** The webhook routes through the servlet, over the Management API stub: permissions, the dangerous-route rules, the audit. */
@UnitTest
public class WebhookRoutesServletTest
{
	private static final String ADMIN = CockpitPermissions.ADMIN_AUTHORITY;
	private static final String CONFIG = CockpitPermissions.CONFIG_AUTHORITY;
	private static final String OPERATOR = CockpitPermissions.OPERATOR_AUTHORITY;
	private static final String VIEWER = CockpitPermissions.VIEWER_AUTHORITY;

	private final List<CockpitAuditEvent> audit = new ArrayList<>();
	private StubServer stub;
	private ManagementApiClient client;
	private CockpitLockService locks;
	private BaseStoreModel store;
	private AdyenCockpitApiServlet servlet;

	@Before
	public void setUp()
	{
		LoopbackGuard.reset();
		stub = StubServer.start("management");
		client = WebhookTestKit.clientFor(stub, line ->
		{
		});
		locks = WebhookTestKit.lockService();
		store = WebhookTestKit.store(false, "sapcc-electronics", "AABBCC");
		final DefaultCockpitWebhookService service = WebhookTestKit.service(client, WebhookTestKit.setup(client, locks), locks);

		final BaseStoreService stores = mock(BaseStoreService.class);
		when(stores.getBaseStoreForUid("electronics")).thenReturn(store);
		final UserModel user = mock(UserModel.class);
		when(user.getUid()).thenReturn("admin");
		when(user.getAdyenCockpitStores()).thenReturn(new java.util.HashSet<>(List.of(store)));
		final UserService users = mock(UserService.class);
		when(users.getCurrentUser()).thenReturn(user);

		final List<AbstractWebhookRoute> routes = List.of(new ListWebhooksRoute(), new CreateWebhookRoute(),
				new UpdateWebhookRoute(), new DisableWebhookRoute(), new DeleteWebhookRoute());
		for (final AbstractWebhookRoute route : routes)
		{
			route.setWebhookService(service);
			route.setBaseStoreService(stores);
			route.setUserService(users);
			route.setAuditService(audit::add);
		}
		servlet = ServletTestSupport.servlet(new com.adyen.cockpit.api.DefaultCockpitRouteRegistry(routes),
				ServletTestSupport.policy(ServletTestSupport.ALLOWED_ORIGIN), stores, user);
	}

	@After
	public void tearDown()
	{
		SecurityContextHolder.clearContext();
		client.destroy();
		stub.close();
		assertTrue(LoopbackGuard.violations().isEmpty());
	}

	private static MockHttpServletRequest write(final String method, final String path, final String json)
	{
		final MockHttpServletRequest request = new MockHttpServletRequest(method, "/adyencockpit/api" + path);
		request.setPathInfo(path);
		request.setContentType("application/json");
		request.setContent(json.getBytes(StandardCharsets.UTF_8));
		return request;
	}

	private static final String BASE = "/stores/electronics/webhooks";
	private static final String REASON = "{\"confirmation\":{\"reason\":\"Replaced by a new webhook\"}}";

	// ---- permissions

	@Test
	public void everyCockpitGroupCanListTheWebhooks() throws IOException
	{
		for (final String authority : new String[] { VIEWER, OPERATOR, CONFIG, ADMIN })
		{
			signIn(authority);
			final MockHttpServletResponse response = call(servlet, get(BASE));

			assertEquals(authority, 200, response.getStatus());
			assertEquals("WH-STUB-1", json(response).get("webhooks").get(0).get("id").asText());
			assertEquals("electronics", json(response).get("storeUid").asText());
		}
	}

	@Test
	public void theListAnswersEveryFieldOfTheContract() throws IOException
	{
		signIn(ADMIN);
		final var body = json(call(servlet, get(BASE)));

		assertEquals("StubMerchantA", body.get("merchantAccount").asText());
		assertEquals("/adyenv6notificationv2/adyen/v6/notification/electronics/json", body.get("storeWebhookPath").asText());
		assertEquals("AUTHORISATION", body.get("defaultEventCodes").get(0).asText());
		final var first = body.get("webhooks").get(0);
		for (final String field : new String[] { "id", "type", "url", "description", "active", "hasError",
				"communicationFormat", "sslVersion", "username", "hasPassword", "eventCodes", "linkedToStore",
				"billingPlatform", "hmacCheck" })
		{
			assertTrue("missing " + field, first.has(field));
		}
		assertEquals("RECURLY", body.get("webhooks").get(1).get("billingPlatform").asText());
	}

	@Test
	public void configuratorAndOperatorCannotWriteWebhooks() throws IOException
	{
		for (final String authority : new String[] { VIEWER, OPERATOR, CONFIG })
		{
			signIn(authority);
			for (final MockHttpServletRequest request : List.of(write("POST", BASE, "{}"),
					write("PATCH", BASE + "/WH-STUB-1", "{\"eventCodes\":[\"CAPTURE\"]}"),
					write("POST", BASE + "/WH-STUB-1/disable", REASON), write("DELETE", BASE + "/WH-STUB-1", REASON)))
			{
				final MockHttpServletResponse response = call(servlet, request);
				assertEquals(authority + " " + request.getMethod() + " " + request.getRequestURI(), 403, response.getStatus());
				assertEquals("PERMISSION_DENIED", json(response).get("code").asText());
			}
		}
		assertEquals("nothing reached Adyen", 0, stub.requests().size());
		assertTrue(audit.isEmpty());
	}

	// ---- dangerous routes

	@Test
	public void disableWithoutAReasonIsRefusedAndNothingReachesAdyen() throws IOException
	{
		signIn(ADMIN);
		for (final String body : new String[] { "{}", "{\"confirmation\":{}}", "{\"confirmation\":{\"reason\":\"  \"}}" })
		{
			final MockHttpServletResponse response = call(servlet, write("POST", BASE + "/WH-STUB-1/disable", body));

			assertEquals(400, response.getStatus());
		}
		assertEquals(0, stub.requests().size());
	}

	@Test
	public void deletingTheStoresWebhookOnALiveStoreWithoutTheStoreNameIsRefusedAndNoDeleteReachesAdyen() throws IOException
	{
		signIn(ADMIN);
		for (final String body : new String[] { REASON, "{\"confirmation\":{\"reason\":\"x\",\"storeName\":\"wrong\"}}" })
		{
			final MockHttpServletResponse response = call(servlet, write("DELETE", BASE + "/WH-STUB-1", body));

			assertEquals(400, response.getStatus());
			assertEquals("STORE_NAME_MISMATCH", json(response).get("code").asText());
			assertEquals("confirmation.storeName", json(response).get("field").asText());
		}
		assertEquals("no DELETE reached the stub", 0, stub.count("DELETE"));
		assertEquals("both refusals were audited as failures", 2, audit.size());
		assertEquals("FAILURE:STORE_NAME_MISMATCH", audit.get(0).result());
	}

	@Test
	public void deletingWithTheStoreNameDeletesAndRecordsTheAuditEvent() throws IOException
	{
		signIn(ADMIN);

		final MockHttpServletResponse response = call(servlet, write("DELETE", BASE + "/WH-STUB-1",
				"{\"confirmation\":{\"reason\":\"Replaced by a new webhook\",\"storeName\":\"electronics\"}}"));

		assertEquals(200, response.getStatus());
		assertEquals("WH-STUB-1", json(response).get("deleted").asText());
		assertEquals(1, stub.count("DELETE"));
		assertEquals(1, audit.size());
		final CockpitAuditEvent event = audit.get(0);
		assertEquals("webhook.delete", event.action());
		assertEquals("electronics", event.storeUid());
		assertEquals("webhook", event.targetType());
		assertEquals("WH-STUB-1", event.targetId());
		assertEquals("admin", event.userUid());
		assertEquals("Replaced by a new webhook", event.reason());
		assertEquals("SUCCESS", event.result());
		assertFalse(event.correlationId() == null);
	}

	@Test
	public void disableIsAuditedWithTheReasonAndSendsActiveFalse() throws IOException
	{
		signIn(ADMIN);

		final MockHttpServletResponse response = call(servlet, write("POST", BASE + "/WH-STUB-1/disable", REASON));

		assertEquals(200, response.getStatus());
		assertEquals(1, stub.count("PATCH"));
		assertTrue(stub.requests().stream().filter(r -> r.method().equals("PATCH")).findFirst().orElseThrow().body()
				.contains("\"active\":false"));
		assertEquals("webhook.disable", audit.get(0).action());
		assertEquals("Replaced by a new webhook", audit.get(0).reason());
	}

	// ---- create, edit

	@Test
	public void editingToInactiveAnswers400() throws IOException
	{
		signIn(ADMIN);

		final MockHttpServletResponse response = call(servlet, write("PATCH", BASE + "/WH-STUB-1", "{\"active\":false}"));

		assertEquals(400, response.getStatus());
		assertEquals("active", json(response).get("field").asText());
		assertEquals(0, stub.requests().size());
	}

	@Test
	public void anAdvancedCreateWithoutTheAcknowledgementAnswers400() throws IOException
	{
		signIn(ADMIN);

		final MockHttpServletResponse response = call(servlet, write("POST", BASE,
				"{\"advanced\":{\"type\":\"report-notification\",\"url\":\"https://reports.example.com/x\"}}"));

		assertEquals(400, response.getStatus());
		assertEquals("advanced.acknowledgeUnverified", json(response).get("field").asText());
		assertEquals(0, stub.requests().size());
		assertEquals("webhook.create", audit.get(0).action());
	}

	@Test
	public void anAdvancedCreateAnswers201WithTheWebhook() throws IOException
	{
		signIn(ADMIN);

		final MockHttpServletResponse response = call(servlet, write("POST", BASE,
				"{\"advanced\":{\"type\":\"report-notification\",\"url\":\"https://reports.example.com/x\","
						+ "\"acknowledgeUnverified\":true},\"eventCodes\":[\"REPORT_AVAILABLE\"]}"));

		assertEquals(201, response.getStatus());
		assertEquals("WH-STUB-1", json(response).get("id").asText());
		assertEquals("SUCCESS", audit.get(0).result());
		assertEquals("WH-STUB-1", audit.get(0).targetId());
	}

	/** A refused create names the existing webhook, and the audit keeps it as the target. */
	@Test
	public void aRefusedStandardCreateIsAuditedWithTheExistingWebhookAsTarget() throws IOException
	{
		signIn(ADMIN);

		final MockHttpServletResponse response = call(servlet,
				write("POST", BASE, "{\"notificationBaseUrl\":\"https://shop.example.com\"}"));

		assertEquals(409, response.getStatus());
		assertEquals("WH-STUB-1", json(response).get("details").get("webhookId").asText());
		assertEquals("FAILURE:CONCURRENT_MODIFICATION", audit.get(0).result());
		assertEquals("WH-STUB-1", audit.get(0).targetId());
	}

	@Test
	public void aHeldLockAnswers409WithTheHolder() throws IOException
	{
		when(locks.acquire(store, CockpitLockService.Operations.WEBHOOKS)).thenThrow(new CockpitLockHeldException(
				"electronics|webhooks", "someone", 2, java.time.Instant.parse("2026-12-04T10:30:00Z")));
		signIn(ADMIN);

		final MockHttpServletResponse response = call(servlet, write("POST", BASE + "/WH-STUB-1/disable", REASON));

		assertEquals(409, response.getStatus());
		assertEquals("OPERATION_IN_PROGRESS", json(response).get("code").asText());
		assertEquals("someone", json(response).get("details").get("holderUser").asText());
		assertEquals(0, stub.count("PATCH"));
		assertEquals("FAILURE:OPERATION_IN_PROGRESS", audit.get(0).result());
	}
}
