package com.adyen.cockpit.servlet;

import static com.adyen.cockpit.servlet.ServletTestSupport.call;
import static com.adyen.cockpit.servlet.ServletTestSupport.get;
import static com.adyen.cockpit.servlet.ServletTestSupport.json;
import static com.adyen.cockpit.servlet.ServletTestSupport.post;
import static com.adyen.cockpit.servlet.ServletTestSupport.signIn;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.mockito.Mockito.mock;

import java.io.IOException;
import java.util.List;

import org.junit.After;
import org.junit.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

import com.adyen.cockpit.api.CockpitPermissions;
import com.adyen.cockpit.setup.CockpitSetupService;
import com.adyen.cockpit.setup.routes.AbstractSetupRoute;
import com.adyen.cockpit.setup.routes.SetupManagementKeyRoute;
import com.adyen.cockpit.setup.routes.SetupMerchantAccountRoute;
import com.adyen.cockpit.setup.routes.SetupMerchantAccountsRoute;
import com.adyen.cockpit.setup.routes.SetupProvisionRoute;
import com.adyen.cockpit.setup.routes.SetupStoresRoute;

import de.hybris.bootstrap.annotations.UnitTest;
import de.hybris.platform.store.services.BaseStoreService;

/**
 * The permission each setup route enforces, per group: the three writes (credentials) are for administrators
 * only, the two reads are open to every cockpit group, and a user in no cockpit group gets none of them.
 */
@UnitTest
public class RoutePermissionsServletTest
{
	private static final String VIEWER = CockpitPermissions.VIEWER_AUTHORITY;
	private static final String OPERATOR = CockpitPermissions.OPERATOR_AUTHORITY;
	private static final String CONFIG = CockpitPermissions.CONFIG_AUTHORITY;
	private static final String COCKPIT_ADMIN = CockpitPermissions.ADMIN_AUTHORITY;
	private static final String ADMINGROUP = "ROLE_ADMINGROUP";

	private final AdyenCockpitApiServlet servlet = ServletTestSupport.servlet(List.of(wire(new SetupStoresRoute()),
			wire(new SetupMerchantAccountsRoute()), wire(new SetupManagementKeyRoute()),
			wire(new SetupMerchantAccountRoute()), wire(new SetupProvisionRoute())));

	private <T extends AbstractSetupRoute> T wire(final T route)
	{
		route.setSetupService(mock(CockpitSetupService.class));
		route.setBaseStoreService(mock(BaseStoreService.class));
		return route;
	}

	@After
	public void clearSecurity()
	{
		SecurityContextHolder.clearContext();
	}

	private List<MockHttpServletRequest> reads()
	{
		return List.of(get("/setup/stores"), get("/setup/merchant-accounts"));
	}

	private List<MockHttpServletRequest> writes()
	{
		return List.of(post("/setup/management-key", "{}"), post("/setup/merchant-account", "{}"),
				post("/setup/provision", "{}"));
	}

	private void assertDenied(final MockHttpServletRequest request) throws IOException
	{
		final MockHttpServletResponse response = call(servlet, request);
		assertEquals(request.getRequestURI(), 403, response.getStatus());
		assertEquals(request.getRequestURI(), "PERMISSION_DENIED", json(response).get("code").asText());
	}

	private void assertPasses(final MockHttpServletRequest request) throws IOException
	{
		final MockHttpServletResponse response = call(servlet, request);
		assertNotEquals(request.getRequestURI() + " " + response.getContentAsString(), 403, response.getStatus());
	}

	@Test
	public void viewerOperatorAndConfiguratorAreRefusedEveryWrite() throws IOException
	{
		for (final String authority : new String[] { VIEWER, OPERATOR, CONFIG })
		{
			signIn(authority);
			for (final MockHttpServletRequest request : writes())
			{
				assertDenied(request);
			}
		}
	}

	@Test
	public void administratorsPassThePermissionCheckOfEveryWrite() throws IOException
	{
		for (final String authority : new String[] { COCKPIT_ADMIN, ADMINGROUP })
		{
			signIn(authority);
			for (final MockHttpServletRequest request : writes())
			{
				assertPasses(request);
			}
		}
	}

	@Test
	public void everyCockpitGroupPassesThePermissionCheckOfTheReads() throws IOException
	{
		for (final String authority : new String[] { VIEWER, OPERATOR, CONFIG, COCKPIT_ADMIN, ADMINGROUP })
		{
			signIn(authority);
			for (final MockHttpServletRequest request : reads())
			{
				assertPasses(request);
			}
		}
	}

	@Test
	public void aUserInNoCockpitGroupIsRefusedEveryRoute() throws IOException
	{
		signIn("ROLE_BACKOFFICEADMINGROUP", "ROLE_EMPLOYEEGROUP");
		for (final MockHttpServletRequest request : reads())
		{
			assertDenied(request);
		}
		for (final MockHttpServletRequest request : writes())
		{
			assertDenied(request);
		}
	}
}
