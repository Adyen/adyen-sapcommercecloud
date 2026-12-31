package com.adyen.cockpit.servlet;

import com.adyen.cockpit.access.CockpitStoreMode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.helpers.MessageFormatter;
import org.springframework.context.ApplicationContext;
import org.springframework.web.context.support.WebApplicationContextUtils;

import com.adyen.cockpit.access.CockpitStoreAssignmentService;
import com.adyen.cockpit.api.ApiError;
import com.adyen.cockpit.api.CockpitAccess;
import com.adyen.cockpit.api.CockpitApiException;
import com.adyen.cockpit.api.CockpitJson;
import com.adyen.cockpit.api.CockpitRequest;
import com.adyen.cockpit.api.CockpitResponse;
import com.adyen.cockpit.api.CockpitRoute;
import com.adyen.cockpit.api.CockpitRouteRegistry;
import com.adyen.cockpit.api.CockpitRouteRegistry.RouteMatch;
import com.adyen.cockpit.api.ErrorCode;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;

import de.hybris.platform.core.model.user.UserModel;
import de.hybris.platform.servicelayer.user.UserService;
import de.hybris.platform.store.BaseStoreModel;
import de.hybris.platform.store.services.BaseStoreService;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Backs the cockpit application. It runs inside the Backoffice webapp, behind Backoffice's own security
 * chain, so the caller is whoever is signed in to Backoffice and there is no second login to get wrong.
 *
 * <p>The servlet knows no endpoint. It finds the {@link CockpitRoute} for the request and enforces what the
 * route declares, in a fixed order: route, session, permission, trusted write (see
 * {@link #isTrustedWrite}), origin allowlist ({@link CockpitOriginPolicy}), body size, store and the live-store
 * rule, reason and confirmation of a dangerous route, then the handler. Every error
 * leaves as the same JSON envelope and carries the correlation id of the request.</p>
 */
public class AdyenCockpitApiServlet extends HttpServlet
{
	private static final long serialVersionUID = 1L;
	private static final Logger LOG = LoggerFactory.getLogger(AdyenCockpitApiServlet.class);

	static final String CORRELATION_HEADER = "X-Correlation-Id";
	private static final String DEFAULT_MESSAGE = "The request could not be completed.";

	@Override
	protected void service(final HttpServletRequest request, final HttpServletResponse response) throws IOException
	{
		final String correlationId = UUID.randomUUID().toString();
		response.setHeader(CORRELATION_HEADER, correlationId);
		final String path = StringUtils.defaultString(request.getPathInfo());
		try
		{
			final CockpitRoute.Method method = CockpitRoute.Method.fromName(request.getMethod());
			final Optional<RouteMatch> match = method == null ? Optional.empty() : routeRegistry().find(method, path);
			if (match.isEmpty())
			{
				fail(request, response, path, correlationId, ErrorCode.UNKNOWN_ENDPOINT, "Unknown endpoint.", null, null);
				return;
			}
			final CockpitRoute route = match.get().route();
			if (!access().isAuthenticated())
			{
				fail(request, response, path, correlationId, ErrorCode.UNAUTHENTICATED,
						"Your Backoffice session has ended. Sign in again.", null, null);
				return;
			}
			if (!route.write() && !isSameSiteFetch(request))
			{
				// A cross-site <img> or <script> must not trigger a read that calls out to Adyen.
				fail(request, response, path, correlationId, ErrorCode.CROSS_SITE_REQUEST,
						"This request does not come from the cockpit.", null, null);
				return;
			}
			if (!access().hasPermission(route.permission()))
			{
				fail(request, response, path, correlationId, ErrorCode.PERMISSION_DENIED, route.permissionDeniedMessage(),
						null, null);
				return;
			}
			if (route.write() && !isTrustedWrite(request))
			{
				fail(request, response, path, correlationId, ErrorCode.UNTRUSTED_WRITE,
						"Send the request as JSON from the cockpit.", null, null);
				return;
			}
			if (route.write())
			{
				final CockpitOriginPolicy.Decision origin = originPolicy().check(request.getHeader("Origin"),
						request.getHeader("Sec-Fetch-Site"));
				if (origin == CockpitOriginPolicy.Decision.ALLOWLIST_EMPTY)
				{
					fail(request, response, path, correlationId, ErrorCode.ORIGIN_ALLOWLIST_EMPTY,
							"Writes are disabled until an administrator sets " + CockpitOriginPolicy.PROPERTY + ".", null, null);
					return;
				}
				if (origin == CockpitOriginPolicy.Decision.NOT_ALLOWED)
				{
					fail(request, response, path, correlationId, ErrorCode.ORIGIN_NOT_ALLOWED,
							"This request does not come from an allowed Backoffice origin.", null, null);
					return;
				}
			}
			final CockpitRequest cockpitRequest = new CockpitRequest(request, match.get().pathVariables(), correlationId);
			if (route.write())
			{
				// The limit holds for every write route, whether or not the handler reads the body.
				cockpitRequest.checkBodySize();
			}
			if (route.write() && route.storeVariable() == null && access().isTestStoreOnlyForLimitedUser(route.permission()))
			{
				// Without a store the servlet cannot tell a live store from a test one, so it refuses (fail closed).
				fail(request, response, path, correlationId, ErrorCode.LIVE_STORE_ADMIN_ONLY,
						"Your role may change this setting on a test store only.", null, null);
				return;
			}
			if (route.storeVariable() != null)
			{
				final BaseStoreModel store = findStore(match.get().pathVariables().get(route.storeVariable()));
				if (store == null)
				{
					// A limited user is told the same for an unknown and an unassigned uid, so the answer does
					// not reveal which store uids exist.
					if (assignmentService().isLimited())
					{
						fail(request, response, path, correlationId, ErrorCode.STORE_NOT_ASSIGNED,
								"This store is not assigned to you.", route.storeVariable(), null);
						return;
					}
					fail(request, response, path, correlationId, ErrorCode.UNKNOWN_STORE, "Unknown base store.",
							route.storeVariable(), null);
					return;
				}
				if (!checkStoreAccess(currentUser(), store))
				{
					fail(request, response, path, correlationId, ErrorCode.STORE_NOT_ASSIGNED,
							"This store is not assigned to you.", route.storeVariable(), null);
					return;
				}
				if (route.write() && !isTestStore(store) && access().isTestStoreOnlyForLimitedUser(route.permission()))
				{
					fail(request, response, path, correlationId, ErrorCode.LIVE_STORE_ADMIN_ONLY,
							"Your role may change this setting on a test store only.", null, null);
					return;
				}
				if (route.dangerous() && !isTestStore(store) && !access().isCockpitAdmin())
				{
					fail(request, response, path, correlationId, ErrorCode.LIVE_STORE_ADMIN_ONLY,
							"This action on a live store requires an Adyen Cockpit administrator.", null, null);
					return;
				}
			}
			if (route.dangerous())
			{
				final JsonNode json = cockpitRequest.json();
				final JsonNode confirmation = json == null ? null : json.get("confirmation");
				if (confirmation == null || !confirmation.isObject())
				{
					fail(request, response, path, correlationId, ErrorCode.CONFIRMATION_REQUIRED,
							"Confirm this action to continue.", "confirmation", null);
					return;
				}
				final JsonNode reason = confirmation.get("reason");
				if (reason == null || !reason.isTextual() || StringUtils.isBlank(reason.asText()))
				{
					fail(request, response, path, correlationId, ErrorCode.REASON_REQUIRED,
							"Give a reason for this action.", "confirmation.reason", null);
					return;
				}
				// confirmation.storeName is checked by the route that needs it (deleting a live store's webhook), not here.
			}
			final CockpitResponse result = route.handle(cockpitRequest);
			final byte[] bytes;
			try
			{
				bytes = CockpitJson.mapper().writeValueAsBytes(result.body());
			}
			catch (final JsonProcessingException e)
			{
				// Serialised before anything is written, so a body Jackson cannot handle still gets the envelope.
				internalError(request, response, path, correlationId, e);
				return;
			}
			write(response, result.status(), bytes);
		}
		catch (final CockpitApiException e)
		{
			fail(request, response, path, correlationId, e.code(), e.getMessage(), e.field(), e.details());
		}
		catch (final RuntimeException e)
		{
			internalError(request, response, path, correlationId, e);
		}
	}

	protected void internalError(final HttpServletRequest request, final HttpServletResponse response, final String path,
			final String correlationId, final Exception e) throws IOException
	{
		// The exception type only: a message here could carry a submitted key or Adyen's reply.
		logInternalError(MessageFormatter.arrayFormat("Cockpit request {} {} failed with {} ({}), correlationId {}.",
				new Object[] { request.getMethod(), loggable(path), ErrorCode.INTERNAL_ERROR,
						e.getClass().getSimpleName(), correlationId }).getMessage());
		send(response, ErrorCode.INTERNAL_ERROR.status(), new ApiError(ErrorCode.INTERNAL_ERROR.name(),
				DEFAULT_MESSAGE, null, null, correlationId));
	}

	protected void fail(final HttpServletRequest request, final HttpServletResponse response, final String path,
			final String correlationId, final ErrorCode code, final String message, final String field,
			final Map<String, Object> details) throws IOException
	{
		logRefusal(code, MessageFormatter.arrayFormat("Cockpit request {} {} refused with {}, correlationId {}.",
				new Object[] { request.getMethod(), loggable(path), code, correlationId }).getMessage());
		send(response, code.status(), new ApiError(code.name(), StringUtils.defaultIfBlank(message, DEFAULT_MESSAGE),
				field, details, correlationId));
	}

	/** Writes the finished log line of a refusal: WARN for a server-side code, INFO otherwise. A test can capture it. */
	protected void logRefusal(final ErrorCode code, final String line)
	{
		if (code.status() >= 500)
		{
			LOG.warn("{}", line);
		}
		else
		{
			LOG.info("{}", line);
		}
	}

	/** Writes the finished log line of an unexpected failure at ERROR. A test can capture it. */
	protected void logInternalError(final String line)
	{
		LOG.error("{}", line);
	}

	/** The path with CR, LF and other control characters replaced, so a crafted path cannot forge log lines. */
	protected String loggable(final String path)
	{
		final StringBuilder out = new StringBuilder(path.length());
		for (int i = 0; i < path.length(); i++)
		{
			final char c = path.charAt(i);
			out.append(Character.isISOControl(c) ? '_' : c);
		}
		return out.toString();
	}

	/**
	 * Looked up per request on purpose. The Backoffice root context refreshes lazily on the first HTTP
	 * session, so a reference taken in {@code init()} can be taken too early. Protected so a test can supply
	 * a registry without a web application context.
	 */
	protected CockpitRouteRegistry routeRegistry()
	{
		final ApplicationContext context = WebApplicationContextUtils.getRequiredWebApplicationContext(getServletContext());
		return context.getBean("adyencockpitRouteRegistry", CockpitRouteRegistry.class);
	}

	/** Looked up per request for the same reason as the registry; protected so a test can override it. */
	protected CockpitAccess access()
	{
		final ApplicationContext context = WebApplicationContextUtils.getRequiredWebApplicationContext(getServletContext());
		return context.getBean("adyencockpitAccess", CockpitAccess.class);
	}

	/** Looked up per request for the same reason as the registry; protected so a test can override it. */
	protected CockpitOriginPolicy originPolicy()
	{
		final ApplicationContext context = WebApplicationContextUtils.getRequiredWebApplicationContext(getServletContext());
		return context.getBean("adyencockpitOriginPolicy", CockpitOriginPolicy.class);
	}

	/** Looked up per request for the same reason as the registry; protected so a test can override it. */
	protected BaseStoreService baseStoreService()
	{
		final ApplicationContext context = WebApplicationContextUtils.getRequiredWebApplicationContext(getServletContext());
		return context.getBean("baseStoreService", BaseStoreService.class);
	}

	/** The store of that uid, or null when the uid is blank or names no store. */
	protected BaseStoreModel findStore(final String uid)
	{
		if (StringUtils.isBlank(uid))
		{
			return null;
		}
		try
		{
			return baseStoreService().getBaseStoreForUid(uid);
		}
		catch (final RuntimeException e)
		{
			return null;
		}
	}

	/**
	 * Only an explicit {@code adyenTestMode = true} makes a store a test store; an unset flag is live, as in
	 * adyenv6core and everywhere else in the cockpit ({@link CockpitStoreMode}).
	 */
	protected boolean isTestStore(final BaseStoreModel store)
	{
		return CockpitStoreMode.isTest(store);
	}

	/**
	 * Whether the user may work on this store: an unlimited user always, a configurator only on the stores
	 * assigned to them or to one of their groups.
	 */
	protected boolean checkStoreAccess(final UserModel user, final BaseStoreModel store)
	{
		return assignmentService().mayAccess(user, store);
	}

	/** Looked up per request for the same reason as the registry; protected so a test can override it. */
	protected CockpitStoreAssignmentService assignmentService()
	{
		final ApplicationContext context = WebApplicationContextUtils.getRequiredWebApplicationContext(getServletContext());
		return context.getBean("adyencockpitStoreAssignmentService", CockpitStoreAssignmentService.class);
	}

	/** The signed-in user. Looked up per request; protected so a test can override it. */
	protected UserModel currentUser()
	{
		final ApplicationContext context = WebApplicationContextUtils.getRequiredWebApplicationContext(getServletContext());
		return context.getBean("userService", UserService.class).getCurrentUser();
	}

	/**
	 * Backoffice runs with CSRF protection off and its session cookie carries no SameSite attribute, so a
	 * write is only trusted when it could not have come from another site: it must be JSON, which an HTML
	 * form cannot send and a cross-site fetch cannot send without a preflight this servlet never answers,
	 * and, where the browser says where the request came from, it must say the same origin. The Origin
	 * header is not compared with the Host header because a reverse proxy may rewrite the latter.
	 */
	protected boolean isTrustedWrite(final HttpServletRequest request)
	{
		final String contentType = StringUtils.defaultString(request.getContentType()).toLowerCase(Locale.ROOT);
		if (!contentType.startsWith("application/json"))
		{
			return false;
		}
		return isSameSiteFetch(request);
	}

	/**
	 * Where the browser says the request came from: absent (a client that is not a browser) or same-origin.
	 * Applies to every API request, reads included.
	 */
	protected boolean isSameSiteFetch(final HttpServletRequest request)
	{
		final String fetchSite = request.getHeader("Sec-Fetch-Site");
		return fetchSite == null || "same-origin".equals(fetchSite);
	}

	protected void send(final HttpServletResponse response, final int status, final Object body) throws IOException
	{
		write(response, status, CockpitJson.mapper().writeValueAsBytes(body));
	}

	protected void write(final HttpServletResponse response, final int status, final byte[] bytes) throws IOException
	{
		response.setStatus(status);
		response.setContentType("application/json");
		response.setCharacterEncoding(StandardCharsets.UTF_8.name());
		response.setHeader("Cache-Control", "no-store");
		response.getOutputStream().write(bytes);
	}
}
