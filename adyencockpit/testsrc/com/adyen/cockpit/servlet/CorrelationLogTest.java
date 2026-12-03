package com.adyen.cockpit.servlet;

import static com.adyen.cockpit.servlet.ServletTestSupport.call;
import static com.adyen.cockpit.servlet.ServletTestSupport.get;
import static com.adyen.cockpit.servlet.ServletTestSupport.signIn;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.After;
import org.junit.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

import com.adyen.cockpit.api.AbstractCockpitRoute;
import com.adyen.cockpit.api.CockpitAccess;
import com.adyen.cockpit.api.CockpitApiException;
import com.adyen.cockpit.api.CockpitRequest;
import com.adyen.cockpit.api.CockpitResponse;
import com.adyen.cockpit.api.CockpitRoute;
import com.adyen.cockpit.api.CockpitRouteRegistry;
import com.adyen.cockpit.api.DefaultCockpitRouteRegistry;
import com.adyen.cockpit.api.ErrorCode;

import de.hybris.bootstrap.annotations.UnitTest;

/**
 * The correlation id of a failed request is in the log line of the failure, so support can go from the id in
 * an error body to the server log. The servlet hands each finished line to an overridable hook; the test
 * captures it there, which works with any logging backend.
 */
@UnitTest
public class CorrelationLogTest
{
	private static final String ADMIN = "ROLE_ADMINGROUP";

	private final List<String> refusals = new CopyOnWriteArrayList<>();
	private final List<String> internalErrors = new CopyOnWriteArrayList<>();

	@After
	public void clearSecurity()
	{
		SecurityContextHolder.clearContext();
	}

	private AdyenCockpitApiServlet servletFor(final CockpitRoute route)
	{
		final CockpitRouteRegistry registry = new DefaultCockpitRouteRegistry(List.of(route));
		return new AdyenCockpitApiServlet()
		{
			private static final long serialVersionUID = 1L;

			@Override
			protected CockpitAccess access()
			{
				return new CockpitAccess();
			}

			@Override
			protected CockpitRouteRegistry routeRegistry()
			{
				return registry;
			}

			@Override
			protected void logRefusal(final ErrorCode code, final String line)
			{
				refusals.add(line);
			}

			@Override
			protected void logInternalError(final String line)
			{
				internalErrors.add(line);
			}
		};
	}

	private static CockpitRoute route(final String path, final RuntimeException failure)
	{
		return new AbstractCockpitRoute(CockpitRoute.Method.GET, path, ADMIN, false, null)
		{
			@Override
			public CockpitResponse handle(final CockpitRequest request)
			{
				throw failure;
			}
		};
	}

	@Test
	public void refusalLogLineCarriesTheCorrelationId() throws IOException
	{
		signIn(ADMIN);
		final MockHttpServletResponse response = call(
				servletFor(route("/refuse", new CockpitApiException(ErrorCode.INVALID_REQUEST, "no"))), get("/refuse"));
		final String id = response.getHeader("X-Correlation-Id");
		assertNotNull(id);
		assertEquals(1, refusals.size());
		assertTrue(refusals.get(0).contains("INVALID_REQUEST"));
		assertTrue(refusals.get(0).contains(id));
		assertTrue(internalErrors.isEmpty());
	}

	@Test
	public void internalErrorLogLineCarriesTheCorrelationIdButNotTheExceptionText() throws IOException
	{
		signIn(ADMIN);
		final MockHttpServletResponse response = call(
				servletFor(route("/boom", new IllegalStateException("secret-text"))), get("/boom"));
		final String id = response.getHeader("X-Correlation-Id");
		assertNotNull(id);
		assertEquals(1, internalErrors.size());
		assertTrue(internalErrors.get(0).contains("INTERNAL_ERROR"));
		assertTrue(internalErrors.get(0).contains(id));
		assertFalse(internalErrors.get(0).contains("secret-text"));
		assertTrue(refusals.isEmpty());
	}
}
