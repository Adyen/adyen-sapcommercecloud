package com.adyen.cockpit.servlet;

import static com.adyen.cockpit.servlet.ServletTestSupport.call;
import static com.adyen.cockpit.servlet.ServletTestSupport.get;
import static com.adyen.cockpit.servlet.ServletTestSupport.json;
import static com.adyen.cockpit.servlet.ServletTestSupport.post;
import static com.adyen.cockpit.servlet.ServletTestSupport.signIn;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

import com.adyen.cockpit.keyroles.DefaultKeyRolesService;
import com.adyen.cockpit.keyroles.KeyPermissionsRoute;
import com.adyen.cockpit.setup.CockpitSetupService;
import com.adyen.cockpit.setup.dto.MerchantAccounts;
import com.adyen.cockpit.setup.routes.AbstractSetupRoute;
import com.adyen.cockpit.setup.routes.SetupMerchantAccountRoute;
import com.adyen.cockpit.setup.routes.SetupMerchantAccountsRoute;
import com.adyen.cockpit.setup.routes.SetupProvisionRoute;
import com.adyen.cockpit.stubs.StubbedManagementApi;
import com.fasterxml.jackson.databind.JsonNode;

import de.hybris.bootstrap.annotations.UnitTest;
import de.hybris.platform.store.BaseStoreModel;
import de.hybris.platform.store.services.BaseStoreService;

/** Key roles through the servlet: the permissions view, and setup routes called with a key that lacks a role. */
@UnitTest
public class KeyPermissionsServletTest
{
	private static final String PATH = "/stores/us/key-permissions";

	private final BaseStoreModel store = StubbedManagementApi.store("us", StubbedManagementApi.KEY);
	private StubbedManagementApi api;
	private CockpitSetupService setup;
	private BaseStoreService stores;
	private AdyenCockpitApiServlet servlet;
	private DefaultKeyRolesService keyRoles;

	@Before
	public void setUp()
	{
		api = new StubbedManagementApi();
		setup = mock(CockpitSetupService.class);
		stores = mock(BaseStoreService.class);
		when(stores.getBaseStoreForUid("us")).thenReturn(store);
		keyRoles = new DefaultKeyRolesService();
		keyRoles.setManagementApiClient(api.client());
		final KeyPermissionsRoute permissions = new KeyPermissionsRoute();
		permissions.setKeyRolesService(keyRoles);
		permissions.setBaseStoreService(stores);
		servlet = ServletTestSupport.servlet(List.of(permissions, wire(new SetupMerchantAccountsRoute()),
				wire(new SetupMerchantAccountRoute()), wire(new SetupProvisionRoute())));
		signIn("ROLE_ADMINGROUP");
	}

	private <T extends AbstractSetupRoute> T wire(final T route)
	{
		route.setSetupService(setup);
		route.setBaseStoreService(stores);
		route.setKeyRolesService(keyRoles);
		return route;
	}

	@After
	public void tearDown()
	{
		SecurityContextHolder.clearContext();
		api.close();
	}

	private static JsonNode feature(final JsonNode body, final String id)
	{
		for (final JsonNode feature : body.get("features"))
		{
			if (id.equals(feature.get("id").asText()))
			{
				return feature;
			}
		}
		throw new AssertionError("no feature " + id);
	}

	@Test
	public void aKeyWithAllRolesMakesEveryFeatureAvailable() throws IOException
	{
		final MockHttpServletResponse response = call(servlet, get(PATH));

		assertEquals(200, response.getStatus());
		final JsonNode body = json(response);
		assertEquals("us", body.get("store").asText());
		assertTrue(body.get("keyPresent").asBoolean());
		assertTrue(body.get("failure").isNull());
		assertEquals(5, body.get("roles").size());
		assertEquals(4, body.get("features").size());
		body.get("features").forEach(feature -> {
			assertTrue(feature.toString(), feature.get("available").asBoolean());
			assertEquals(feature.toString(), 0, feature.get("missingRoles").size());
		});
	}

	@Test
	public void aKeyWithSomeRolesMissingNamesThemPerFeature() throws IOException
	{
		api.stub().profile("missing-roles");

		final JsonNode body = json(call(servlet, get(PATH)));

		assertTrue(feature(body, "merchant-accounts").get("available").asBoolean());
		assertFalse(feature(body, "webhook-test").get("available").asBoolean());
		assertEquals("Management API\u2014Webhooks read and write",
				feature(body, "webhook-test").get("missingRoles").get(0).asText());
	}

	@Test
	public void rolesThatCannotBeReadLeaveTheFeaturesAvailable() throws IOException
	{
		api.stub().profile("403");

		final MockHttpServletResponse response = call(servlet, get(PATH));

		assertEquals(200, response.getStatus());
		assertEquals("PROVIDER_FORBIDDEN", json(response).get("failure").asText());
		assertTrue(feature(json(response), "webhook-test").get("available").asBoolean());
	}

	@Test
	public void refreshReadsTheRolesAgain() throws IOException
	{
		call(servlet, get(PATH));
		call(servlet, get(PATH));
		assertEquals(1, api.stub().requests().size());

		final MockHttpServletRequest request = get(PATH);
		request.addParameter("refresh", "true");
		call(servlet, request);
		assertEquals(2, api.stub().requests().size());
	}

	@Test
	public void unknownStoreAndNonAdministratorAreRefused() throws IOException
	{
		assertEquals(404, call(servlet, get("/stores/nowhere/key-permissions")).getStatus());
		signIn("ROLE_BACKOFFICEADMINGROUP");
		assertEquals(403, call(servlet, get(PATH)).getStatus());
	}

	@Test
	public void provisioningWithAKeyThatLacksARoleChangesNothing() throws IOException
	{
		api.stub().profile("missing-roles");
		when(setup.provisionProblem(any(), any())).thenReturn(Optional.empty());

		assertRoleMissing(call(servlet, post("/setup/provision", "{\"store\":\"us\"}")));

		verify(setup, never()).provision(any(), any());
	}

	@Test
	public void aForbiddenAccountListIsExplainedByTheRoleTakenAway() throws IOException
	{
		when(setup.merchantAccounts(store)).thenReturn(new MerchantAccounts(List.of(), "forbidden"));

		final MockHttpServletRequest request = get("/setup/merchant-accounts");
		request.addParameter("store", "us");
		final MockHttpServletResponse response = call(servlet, request);

		// Every role is still there, so the answer stays the one the setup page already explains.
		assertEquals(200, response.getStatus());
		assertEquals("forbidden", json(response).get("failure").asText());
		assertEquals("the roles were read again", 2, api.stub().requests().size());
	}

	private static void assertRoleMissing(final MockHttpServletResponse response) throws IOException
	{
		assertEquals(403, response.getStatus());
		assertEquals("PROVIDER_ROLE_MISSING", json(response).get("code").asText());
		assertEquals(2, json(response).get("details").get("missingRoles").size());
	}
}
