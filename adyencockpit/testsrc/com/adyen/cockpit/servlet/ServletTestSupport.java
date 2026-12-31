package com.adyen.cockpit.servlet;

import java.io.IOException;
import java.util.Collection;
import java.util.List;

import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import com.adyen.cockpit.api.CockpitJson;
import com.adyen.cockpit.api.CockpitRoute;
import com.adyen.cockpit.api.CockpitRouteRegistry;
import com.adyen.cockpit.api.DefaultCockpitRouteRegistry;
import com.fasterxml.jackson.databind.JsonNode;

/** Drives the servlet without a web application context: the registry comes from the test. */
final class ServletTestSupport
{
	private ServletTestSupport()
	{
	}

	/** The public Backoffice origin the default test policy allows. */
	static final String ALLOWED_ORIGIN = "https://backoffice.example.com";

	/** A policy whose allowlist is the given comma separated text, as {@code adyencockpit.security.allowedOrigins}. */
	static CockpitOriginPolicy policy(final String allowedOrigins)
	{
		final CockpitOriginPolicy policy = new CockpitOriginPolicy();
		policy.setConfigurationService(configurationService(allowedOrigins));
		return policy;
	}

	static de.hybris.platform.servicelayer.config.ConfigurationService configurationService(final String allowedOrigins)
	{
		final de.hybris.platform.servicelayer.config.ConfigurationService configurationService = org.mockito.Mockito
				.mock(de.hybris.platform.servicelayer.config.ConfigurationService.class);
		final org.apache.commons.configuration2.Configuration configuration = org.mockito.Mockito
				.mock(org.apache.commons.configuration2.Configuration.class);
		org.mockito.Mockito.when(configurationService.getConfiguration()).thenReturn(configuration);
		org.mockito.Mockito.when(configuration.getString(CockpitOriginPolicy.PROPERTY, "")).thenReturn(allowedOrigins);
		return configurationService;
	}

	static AdyenCockpitApiServlet servlet(final CockpitRouteRegistry registry)
	{
		return servlet(registry, policy(ALLOWED_ORIGIN), anyStoreIsATestStore());
	}

	/** A user with no stores assigned, to themselves or to any group. */
	static de.hybris.platform.core.model.user.UserModel userWithStores(
			final de.hybris.platform.store.BaseStoreModel... stores)
	{
		final de.hybris.platform.core.model.user.UserModel user = org.mockito.Mockito
				.mock(de.hybris.platform.core.model.user.UserModel.class);
		org.mockito.Mockito.when(user.getAdyenCockpitStores()).thenReturn(new java.util.HashSet<>(java.util.List.of(stores)));
		return user;
	}

	/** The assignment service as in production, over a user service that knows no groups. */
	static com.adyen.cockpit.access.CockpitStoreAssignmentService assignments()
	{
		final de.hybris.platform.servicelayer.user.UserService users = org.mockito.Mockito
				.mock(de.hybris.platform.servicelayer.user.UserService.class);
		org.mockito.Mockito.when(users.getAllUserGroupsForUser(org.mockito.ArgumentMatchers.any()))
				.thenReturn(java.util.Set.of());
		final com.adyen.cockpit.access.DefaultCockpitStoreAssignmentService service = new com.adyen.cockpit.access.DefaultCockpitStoreAssignmentService();
		service.setUserService(users);
		return service;
	}

	/** Resolves every uid to a store in test mode. */
	static de.hybris.platform.store.services.BaseStoreService anyStoreIsATestStore()
	{
		final de.hybris.platform.store.services.BaseStoreService stores = org.mockito.Mockito
				.mock(de.hybris.platform.store.services.BaseStoreService.class);
		final de.hybris.platform.store.BaseStoreModel store = org.mockito.Mockito
				.mock(de.hybris.platform.store.BaseStoreModel.class);
		org.mockito.Mockito.when(store.getAdyenTestMode()).thenReturn(Boolean.TRUE);
		org.mockito.Mockito.when(stores.getBaseStoreForUid(org.mockito.ArgumentMatchers.anyString())).thenReturn(store);
		return stores;
	}

	/** @param stores answers store lookups */
	static AdyenCockpitApiServlet servlet(final CockpitRouteRegistry registry, final CockpitOriginPolicy policy,
			final de.hybris.platform.store.services.BaseStoreService stores)
	{
		return servlet(registry, policy, stores, userWithStores());
	}

	static AdyenCockpitApiServlet servlet(final CockpitRouteRegistry registry, final CockpitOriginPolicy policy,
			final de.hybris.platform.store.services.BaseStoreService stores,
			final de.hybris.platform.core.model.user.UserModel user)
	{
		final com.adyen.cockpit.access.CockpitStoreAssignmentService assignments = assignments();
		return new AdyenCockpitApiServlet()
		{
			private static final long serialVersionUID = 1L;

			@Override
			protected com.adyen.cockpit.access.CockpitStoreAssignmentService assignmentService()
			{
				return assignments;
			}

			@Override
			protected de.hybris.platform.core.model.user.UserModel currentUser()
			{
				return user;
			}

			@Override
			protected CockpitOriginPolicy originPolicy()
			{
				return policy;
			}

			@Override
			protected de.hybris.platform.store.services.BaseStoreService baseStoreService()
			{
				return stores;
			}

			@Override
			protected com.adyen.cockpit.api.CockpitAccess access()
			{
				return new com.adyen.cockpit.api.CockpitAccess();
			}

			@Override
			protected CockpitRouteRegistry routeRegistry()
			{
				return registry;
			}
		};
	}

	static AdyenCockpitApiServlet servlet(final Collection<? extends CockpitRoute> routes)
	{
		return servlet(new DefaultCockpitRouteRegistry(routes));
	}

	static void signIn(final String... authorities)
	{
		final TestingAuthenticationToken token = new TestingAuthenticationToken("someone", "n/a", authorities);
		token.setAuthenticated(true);
		SecurityContextHolder.getContext().setAuthentication(token);
	}

	static MockHttpServletRequest get(final String path)
	{
		final MockHttpServletRequest request = new MockHttpServletRequest("GET", "/adyencockpit/api" + path);
		request.setPathInfo(path);
		return request;
	}

	/** A same-site JSON write, as the cockpit SPA sends it. */
	static MockHttpServletRequest post(final String path, final String json)
	{
		final MockHttpServletRequest request = new MockHttpServletRequest("POST", "/adyencockpit/api" + path);
		request.setPathInfo(path);
		request.setContentType("application/json");
		request.setContent(json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
		return request;
	}

	static MockHttpServletResponse call(final AdyenCockpitApiServlet servlet, final MockHttpServletRequest request)
			throws IOException
	{
		final MockHttpServletResponse response = new MockHttpServletResponse();
		servlet.service(request, response);
		return response;
	}

	static JsonNode json(final MockHttpServletResponse response) throws IOException
	{
		return CockpitJson.mapper().readTree(response.getContentAsByteArray());
	}

	static JsonNode json(final String text) throws IOException
	{
		return CockpitJson.mapper().readTree(text);
	}

	static List<String> names(final JsonNode node)
	{
		final List<String> names = new java.util.ArrayList<>();
		node.fieldNames().forEachRemaining(names::add);
		return names;
	}
}
