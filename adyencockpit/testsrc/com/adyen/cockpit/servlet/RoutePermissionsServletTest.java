package com.adyen.cockpit.servlet;

import static com.adyen.cockpit.servlet.ServletTestSupport.call;
import static com.adyen.cockpit.servlet.ServletTestSupport.get;
import static com.adyen.cockpit.servlet.ServletTestSupport.json;
import static com.adyen.cockpit.servlet.ServletTestSupport.post;
import static com.adyen.cockpit.servlet.ServletTestSupport.signIn;
import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.util.List;
import java.util.Set;

import org.junit.After;
import org.junit.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

import com.adyen.cockpit.access.DefaultCockpitStoreAssignmentService;
import com.adyen.cockpit.api.CockpitPermissions;
import com.adyen.cockpit.setup.CockpitSetupService;
import com.adyen.cockpit.setup.dto.MerchantAccounts;
import com.adyen.cockpit.setup.routes.AbstractSetupRoute;
import com.adyen.cockpit.setup.routes.SetupManagementKeyRoute;
import com.adyen.cockpit.setup.routes.SetupMerchantAccountRoute;
import com.adyen.cockpit.setup.routes.SetupMerchantAccountsRoute;
import com.adyen.cockpit.setup.routes.SetupProvisionRoute;
import com.adyen.cockpit.setup.routes.SetupStoresRoute;

import de.hybris.bootstrap.annotations.UnitTest;
import de.hybris.platform.core.model.user.UserModel;
import de.hybris.platform.servicelayer.user.UserService;
import de.hybris.platform.store.BaseStoreModel;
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

	private final BaseStoreModel store = mock(BaseStoreModel.class);
	private final CockpitSetupService setup = mock(CockpitSetupService.class);
	private final BaseStoreService stores = mock(BaseStoreService.class);
	private final UserService users = mock(UserService.class);
	private final UserModel user = ServletTestSupport.userWithStores(store);
	private final DefaultCockpitStoreAssignmentService assignments = new DefaultCockpitStoreAssignmentService();
	private final AdyenCockpitApiServlet servlet;

	/** Every route is wired as in Spring, over a store "us" assigned to the signed-in user. */
	public RoutePermissionsServletTest()
	{
		when(store.getUid()).thenReturn("us");
		when(stores.getBaseStoreForUid("us")).thenReturn(store);
		when(stores.getAllBaseStores()).thenReturn(List.of(store));
		when(users.getCurrentUser()).thenReturn(user);
		when(users.getAllUserGroupsForUser(user)).thenReturn(Set.of());
		when(setup.stores(any())).thenReturn(List.of());
		when(setup.merchantAccounts(store)).thenReturn(new MerchantAccounts(List.of(), null));
		assignments.setUserService(users);
		servlet = ServletTestSupport.servlet(List.of(wire(new SetupStoresRoute()), wire(new SetupMerchantAccountsRoute()),
				wire(new SetupManagementKeyRoute()), wire(new SetupMerchantAccountRoute()), wire(new SetupProvisionRoute())));
	}

	private <T extends AbstractSetupRoute> T wire(final T route)
	{
		route.setSetupService(setup);
		route.setBaseStoreService(stores);
		route.setAssignmentService(assignments);
		route.setUserService(users);
		return route;
	}

	@After
	public void clearSecurity()
	{
		SecurityContextHolder.clearContext();
	}

	private List<MockHttpServletRequest> reads()
	{
		return List.of(get("/setup/stores"), merchantAccounts());
	}

	private MockHttpServletRequest merchantAccounts()
	{
		final MockHttpServletRequest request = get("/setup/merchant-accounts");
		request.setParameter("store", "us");
		return request;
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

	/** The permission check passed and the route answered: 200 for a read. */
	private void assertServed(final MockHttpServletRequest request) throws IOException
	{
		final MockHttpServletResponse response = call(servlet, request);
		assertEquals(request.getRequestURI() + " " + response.getContentAsString(), 200, response.getStatus());
	}

	/** The permission check passed and the handler refused the empty body: 400, not 403 and not 500. */
	private void assertReachedHandler(final MockHttpServletRequest request) throws IOException
	{
		final MockHttpServletResponse response = call(servlet, request);
		assertEquals(request.getRequestURI() + " " + response.getContentAsString(), 400, response.getStatus());
		assertEquals(request.getRequestURI(), "INVALID_REQUEST", json(response).get("code").asText());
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
				assertReachedHandler(request);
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
				assertServed(request);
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
