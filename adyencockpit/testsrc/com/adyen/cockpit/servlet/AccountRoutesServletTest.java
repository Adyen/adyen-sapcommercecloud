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
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

import com.adyen.cockpit.account.DefaultAccountService;
import com.adyen.cockpit.account.routes.AbstractAccountRoute;
import com.adyen.cockpit.account.routes.AccountMerchantRoute;
import com.adyen.cockpit.account.routes.AccountMerchantsRoute;
import com.adyen.cockpit.account.routes.AccountPaymentMethodSettingRoute;
import com.adyen.cockpit.account.routes.AccountPaymentMethodSettingsRoute;
import com.adyen.cockpit.account.routes.AccountStoresRoute;
import com.adyen.cockpit.api.CockpitPermissions;
import com.adyen.cockpit.setup.ManagementApiClient;
import com.adyen.cockpit.stubs.LoopbackGuard;
import com.adyen.cockpit.stubs.StubServer;
import com.fasterxml.jackson.databind.JsonNode;

import de.hybris.bootstrap.annotations.UnitTest;
import de.hybris.platform.core.model.user.UserModel;
import de.hybris.platform.servicelayer.exceptions.AmbiguousIdentifierException;
import de.hybris.platform.servicelayer.exceptions.UnknownIdentifierException;
import de.hybris.platform.servicelayer.user.UserService;
import de.hybris.platform.store.BaseStoreModel;
import de.hybris.platform.store.services.BaseStoreService;

@UnitTest
public class AccountRoutesServletTest
{
	private static final String VIEWER = CockpitPermissions.VIEWER_AUTHORITY;
	private static final String[] ROUTES = { "/account/merchants?store=us", "/account/merchants/StubMerchantA?store=us",
			"/account/merchants/StubMerchantA/stores?store=us", "/account/merchants/StubMerchantA/payment-method-settings?store=us",
			"/account/merchants/StubMerchantA/payment-method-settings/PM000000000000000000000001?store=us" };

	private StubServer stub;
	private ManagementApiClient client;
	private BaseStoreService stores;
	private UserService users;
	private AdyenCockpitApiServlet servlet;

	@Before
	public void setUp()
	{
		LoopbackGuard.reset();
		stub = StubServer.start("management");
		client = new ManagementApiClient(1_000, 2_000, LoopbackGuard::wrap)
		{
			@Override
			public String endpointFor(final BaseStoreModel any)
			{
				return stub.baseUrl() + "/v3";
			}
		};
		client.setMaxAttempts(1);
		final DefaultAccountService service = new DefaultAccountService();
		service.setManagementApiClient(client);
		stores = mock(BaseStoreService.class);
		users = mock(UserService.class);
		when(stores.getBaseStoreForUid("nowhere")).thenThrow(new UnknownIdentifierException("no such store"));
		register("us", "key-of-us");
		register("eu", "key-of-eu");
		register("bare", null);
		servlet = ServletTestSupport.servlet(List.of(wire(new AccountMerchantsRoute(), service),
				wire(new AccountMerchantRoute(), service), wire(new AccountStoresRoute(), service),
				wire(new AccountPaymentMethodSettingsRoute(), service),
				wire(new AccountPaymentMethodSettingRoute(), service)));
		signIn(VIEWER);
	}

	private void register(final String uid, final String key)
	{
		final BaseStoreModel store = mock(BaseStoreModel.class);
		when(store.getUid()).thenReturn(uid);
		when(store.getAdyenManagementApiKey()).thenReturn(key);
		when(store.getAdyenTestMode()).thenReturn(Boolean.TRUE);
		when(store.getAdyenMerchantAccount()).thenReturn("StubMerchantA");
		when(store.getAdyenImmediateCapture()).thenReturn(Boolean.TRUE);
		when(stores.getBaseStoreForUid(uid)).thenReturn(store);
	}

	private <T extends AbstractAccountRoute> T wire(final T route, final DefaultAccountService service)
	{
		route.setAccountService(service);
		route.setBaseStoreService(stores);
		route.setAssignmentService(ServletTestSupport.assignments());
		route.setUserService(users);
		return route;
	}

	@After
	public void tearDown()
	{
		SecurityContextHolder.clearContext();
		client.destroy();
		stub.close();
		assertTrue(LoopbackGuard.violations().toString(), LoopbackGuard.violations().isEmpty());
	}

	private MockHttpServletResponse request(final String pathAndQuery) throws IOException
	{
		final int at = pathAndQuery.indexOf('?');
		final MockHttpServletRequest request = get(at < 0 ? pathAndQuery : pathAndQuery.substring(0, at));
		if (at >= 0)
		{
			for (final String pair : pathAndQuery.substring(at + 1).split("&"))
			{
				final String[] kv = pair.split("=", 2);
				request.addParameter(kv[0], kv[1]);
			}
		}
		return call(servlet, request);
	}

	// ---- viewers

	@Test
	public void aViewerReadsEveryAccountRoute() throws IOException
	{
		for (final String route : ROUTES)
		{
			final MockHttpServletResponse response = request(route);

			assertEquals(route + " -> " + response.getContentAsString(), 200, response.getStatus());
		}
	}

	@Test
	public void anAnonymousCallerIsRefused() throws IOException
	{
		SecurityContextHolder.clearContext();

		assertEquals(401, request(ROUTES[0]).getStatus());
		assertTrue(stub.requests().isEmpty());
	}

	@Test
	public void aBackofficeUserWithoutACockpitRoleIsRefusedOnEveryRoute() throws IOException
	{
		signIn("ROLE_CUSTOMERMANAGERGROUP");

		for (final String route : ROUTES)
		{
			assertRefused(route, "PERMISSION_DENIED");
		}
		assertTrue(stub.requests().isEmpty());
	}

	@Test
	public void aConfiguratorReadsOnlyAssignedStoresAndCannotTellUnknownOnesApart() throws IOException
	{
		signIn(CockpitPermissions.CONFIG_AUTHORITY);
		final BaseStoreModel assigned = stores.getBaseStoreForUid("us");
		final UserModel configurator = ServletTestSupport.userWithStores(assigned);
		when(users.getCurrentUser()).thenReturn(configurator);

		for (final String route : ROUTES)
		{
			assertRefused(route.replace("store=us", "store=eu"), "STORE_NOT_ASSIGNED");
			assertRefused(route.replace("store=us", "store=nowhere"), "STORE_NOT_ASSIGNED");
			assertRefused(route.replace("store=us", "store=bare"), "STORE_NOT_ASSIGNED");
		}
		assertTrue(stub.requests().isEmpty());
		for (final String route : ROUTES)
		{
			assertEquals(route, 200, request(route).getStatus());
		}
	}

	@Test
	public void anAmbiguousStoreIsAServerErrorNotAnUnknownStore() throws IOException
	{
		when(stores.getBaseStoreForUid("twice")).thenThrow(new AmbiguousIdentifierException("two stores"));

		assertEquals(500, request("/account/merchants?store=twice").getStatus());
	}

	private void assertRefused(final String route, final String code) throws IOException
	{
		final MockHttpServletResponse response = request(route);

		assertEquals(route, 403, response.getStatus());
		assertEquals(route, code, json(response).get("code").asText());
	}

	// ---- the store the request names

	@Test
	public void eachStoreSendsItsOwnKey() throws IOException
	{
		request("/account/merchants?store=us");
		request("/account/merchants?store=eu");

		assertEquals("key-of-us", stub.requests().get(0).headers().get("x-api-key"));
		assertEquals("key-of-eu", stub.requests().get(1).headers().get("x-api-key"));
	}

	@Test
	public void aStoreWithoutAKeyGets422AndNoRequestIsSent() throws IOException
	{
		for (final String route : ROUTES)
		{
			final MockHttpServletResponse response = request(route.replace("store=us", "store=bare"));

			assertEquals(route, 422, response.getStatus());
			assertEquals("STORE_NOT_CONNECTED", json(response).get("code").asText());
			assertEquals("store", json(response).get("field").asText());
		}
		assertTrue("no request, so no other store's data", stub.requests().isEmpty());
	}

	@Test
	public void anUnknownOrMissingStoreIsUnknownStore() throws IOException
	{
		for (final String route : new String[] { "/account/merchants?store=nowhere", "/account/merchants/StubMerchantA/stores" })
		{
			final MockHttpServletResponse response = request(route);

			assertEquals(route, 404, response.getStatus());
			assertEquals("UNKNOWN_STORE", json(response).get("code").asText());
		}
		assertTrue(stub.requests().isEmpty());
	}

	// ---- Adyen refusals

	@Test
	public void adyenRefusalsAreProviderErrorsWithTheCorrelationIdNeverA500() throws IOException
	{
		final String[][] cases = { { "401", "PROVIDER_UNAUTHORISED" }, { "403", "PROVIDER_FORBIDDEN" },
				{ "404", "PROVIDER_NOT_FOUND" } };
		for (final String[] profile : cases)
		{
			stub.profile(profile[0]);
			for (final String route : ROUTES)
			{
				final MockHttpServletResponse response = request(route);

				assertEquals(profile[0] + " " + route, 502, response.getStatus());
				final JsonNode body = json(response);
				assertEquals(profile[0] + " " + route, profile[1], body.get("code").asText());
				assertFalse(body.get("message").asText().isBlank());
				assertFalse("the envelope carries a correlation id", body.path("correlationId").asText().isBlank());
				assertFalse(response.getContentAsString().contains("Stub "));
			}
		}
	}

	@Test
	public void anUnusableStoredEndpointIs422NotA500() throws IOException
	{
		final ManagementApiClient broken = new ManagementApiClient(new org.springframework.web.client.RestTemplate())
		{
			@Override
			protected Response exchange(final String url, final org.springframework.http.HttpMethod method,
					final Object body, final String apiKey)
			{
				return new Response(java.util.Map.of(), Failure.MISCONFIGURED, 0,
						new com.adyen.cockpit.api.provider.ProviderError(com.adyen.cockpit.api.ErrorCode.PROVIDER_MISCONFIGURED,
								com.adyen.cockpit.api.provider.Provider.ADYEN, null, null));
			}
		};
		final DefaultAccountService service = new DefaultAccountService();
		service.setManagementApiClient(broken);
		servlet = ServletTestSupport.servlet(List.of(wire(new AccountMerchantsRoute(), service),
				wire(new AccountMerchantRoute(), service)));

		for (final String route : new String[] { "/account/merchants?store=us", "/account/merchants/StubMerchantA?store=us" })
		{
			final MockHttpServletResponse response = request(route);

			assertEquals(route, 422, response.getStatus());
			assertEquals("STORE_NOT_CONNECTED", json(response).get("code").asText());
			assertEquals("store", json(response).get("field").asText());
		}
	}

	// ---- shape

	@Test
	public void theMerchantListAnswersAPageWithTheTruncationFlag() throws IOException
	{
		final JsonNode body = json(request("/account/merchants?store=us&pageSize=10"));

		assertEquals(2, body.get("page").get("items").size());
		assertEquals(2, body.get("page").get("totalItems").asInt());
		assertFalse(body.get("truncated").asBoolean());
		assertEquals(1000, body.get("scanLimit").asInt());
	}

	@Test
	public void theSearchAndStatusParametersFilterTheWholeSet() throws IOException
	{
		final JsonNode found = json(request("/account/merchants?store=us&q=MERCHANT B"));
		final JsonNode none = json(request("/account/merchants?store=us&status=closed"));

		assertEquals("StubMerchantB", found.get("page").get("items").get(0).get("id").asText());
		assertEquals(0, none.get("page").get("items").size());
	}

	@Test
	public void anUnsupportedParameterOrAPageSizeAboveTheMaximumIsRefused() throws IOException
	{
		assertEquals(400, request("/account/merchants?store=us&bogus=1").getStatus());
		assertEquals(400, request("/account/merchants?store=us&pageSize=101").getStatus());
		assertEquals(400, request("/account/merchants/StubMerchantA/stores?store=us&q=x").getStatus());
		assertTrue(stub.requests().isEmpty());
	}

	@Test
	public void thePaymentMethodSettingsAnswerAPageAndTheTypesWithErrors() throws IOException
	{
		final JsonNode body = json(request("/account/merchants/StubMerchantA/payment-method-settings?store=us"));

		assertEquals(20, body.get("page").get("items").size());
		assertEquals("2", body.get("page").get("next").asText());
		assertTrue(body.get("typesWithErrors").isArray());
	}

	@Test
	public void theMerchantDetailsAnswerMerchantAndHints() throws IOException
	{
		final JsonNode body = json(request("/account/merchants/StubMerchantA?store=us"));

		assertEquals("StubCompany", body.get("merchant").get("companyId").asText());
		assertEquals("manual", body.get("merchant").get("captureDelay").asText());
		assertTrue(body.get("hints").isArray());
		assertEquals("the store captures immediately, Adyen does not: the capture hint only", 1, body.get("hints").size());
		assertEquals("CAPTURE_DELAY_MISMATCH", body.get("hints").get(0).get("code").asText());
	}
}
