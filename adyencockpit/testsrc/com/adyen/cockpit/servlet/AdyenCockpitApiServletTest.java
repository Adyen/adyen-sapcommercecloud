package com.adyen.cockpit.servlet;

import static com.adyen.cockpit.servlet.ServletTestSupport.call;
import static com.adyen.cockpit.servlet.ServletTestSupport.get;
import static com.adyen.cockpit.servlet.ServletTestSupport.json;
import static com.adyen.cockpit.servlet.ServletTestSupport.post;
import static com.adyen.cockpit.servlet.ServletTestSupport.servlet;
import static com.adyen.cockpit.servlet.ServletTestSupport.signIn;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.After;
import org.junit.Test;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

import com.adyen.cockpit.api.AbstractCockpitRoute;
import com.adyen.cockpit.api.CockpitApiException;
import com.adyen.cockpit.api.CockpitPermissions;
import com.adyen.cockpit.api.CockpitRequest;
import com.adyen.cockpit.api.CockpitResponse;
import com.adyen.cockpit.api.CockpitRoute;
import com.adyen.cockpit.api.DefaultCockpitRouteRegistry;
import com.adyen.cockpit.api.ErrorCode;
import com.fasterxml.jackson.databind.JsonNode;

import de.hybris.bootstrap.annotations.UnitTest;

@UnitTest
public class AdyenCockpitApiServletTest
{
	private static final String ADMIN = "ROLE_ADMINGROUP";

	/** A route with a configurable declaration; the handler runs a supplied action. */
	private static class TestRoute extends AbstractCockpitRoute
	{
		private final AtomicInteger calls = new AtomicInteger();
		private final java.util.function.Function<CockpitRequest, CockpitResponse> action;

		TestRoute(final Method method, final String path, final String permission, final boolean write,
				final boolean dangerous, final java.util.function.Function<CockpitRequest, CockpitResponse> action)
		{
			super(method, path, permission, write, dangerous, write ? "test.action" : null);
			this.action = action;
		}

		@Override
		public CockpitResponse handle(final CockpitRequest request)
		{
			calls.incrementAndGet();
			return action.apply(request);
		}
	}

	private static TestRoute readRoute(final String path, final String permission)
	{
		return new TestRoute(CockpitRoute.Method.GET, path, permission, false, false,
				r -> CockpitResponse.ok(Map.of("ok", true)));
	}

	private static TestRoute dangerousRoute()
	{
		return new TestRoute(CockpitRoute.Method.POST, "/danger/{store}", ADMIN, true, true,
				r -> CockpitResponse.ok(Map.of("done", true)))
		{
			{
				storeVariable("store");
			}
		};
	}

	@After
	public void clearSecurity()
	{
		SecurityContextHolder.clearContext();
	}

	private static JsonNode error(final MockHttpServletResponse response, final int status, final String code)
			throws IOException
	{
		assertEquals(status, response.getStatus());
		assertEquals("application/json", response.getContentType().split(";")[0]);
		assertEquals("no-store", response.getHeader("Cache-Control"));
		final JsonNode body = json(response);
		assertEquals(code, body.get("code").asText());
		assertFalse("no legacy error field", body.has("error"));
		assertNotNull(body.get("message"));
		assertEquals("header and body carry the same correlation id", response.getHeader("X-Correlation-Id"),
				body.get("correlationId").asText());
		java.util.UUID.fromString(body.get("correlationId").asText());
		return body;
	}

	@Test
	public void unknownPathAnswers404UnknownEndpoint() throws IOException
	{
		signIn(ADMIN);
		final MockHttpServletResponse response = call(servlet(List.of(readRoute("/known", ADMIN))), get("/nothing"));
		final JsonNode body = error(response, 404, "UNKNOWN_ENDPOINT");
		assertEquals("Unknown endpoint.", body.get("message").asText());
		assertFalse(body.has("field"));
		assertFalse(body.has("details"));
	}

	@Test
	public void knownPathWithAnotherMethodAnswers404() throws IOException
	{
		signIn(ADMIN);
		error(call(servlet(List.of(readRoute("/known", ADMIN))), post("/known", "{}")), 404, "UNKNOWN_ENDPOINT");
	}

	@Test
	public void unsupportedHttpMethodAnswers404InsteadOfCrashing() throws IOException
	{
		signIn(ADMIN);
		final MockHttpServletRequest request = new MockHttpServletRequest("TRACE", "/x");
		request.setPathInfo("/known");
		error(call(servlet(List.of(readRoute("/known", ADMIN))), request), 404, "UNKNOWN_ENDPOINT");
	}

	@Test
	public void missingPermissionAnswers403WithEnvelopeAndNeverRunsTheHandler() throws IOException
	{
		signIn("ROLE_BACKOFFICEADMINGROUP");
		final TestRoute route = readRoute("/secret", CockpitPermissions.SYSTEM);
		final JsonNode body = error(call(servlet(List.of(route)), get("/secret")), 403, "PERMISSION_DENIED");
		assertEquals("You do not have permission to do this.", body.get("message").asText());
		assertEquals(0, route.calls.get());
	}

	@Test
	public void aRouteCanDeclareItsOwnRefusalMessage() throws IOException
	{
		signIn("ROLE_BACKOFFICEADMINGROUP");
		final TestRoute route = new TestRoute(CockpitRoute.Method.GET, "/own", ADMIN, false, false,
				r -> CockpitResponse.ok(Map.of("ok", true)))
		{
			@Override
			public String permissionDeniedMessage()
			{
				return "Custom refusal.";
			}
		};
		final JsonNode body = error(call(servlet(List.of(route)), get("/own")), 403, "PERMISSION_DENIED");
		assertEquals("Custom refusal.", body.get("message").asText());
	}

	@Test
	public void permissionOutsideTheMatrixIsDeniedToEveryoneButAdmingroup() throws IOException
	{
		signIn(CockpitPermissions.ADMIN_AUTHORITY);
		final JsonNode body = error(call(servlet(List.of(readRoute("/other", "adyencockpit.unknown"))), get("/other")),
				403, "PERMISSION_DENIED");
		assertEquals("You do not have permission to do this.", body.get("message").asText());
	}

	@Test
	public void admingroupHoldsEvenAPermissionThatIsNotInTheMatrix() throws IOException
	{
		signIn(ADMIN);
		assertEquals(200, call(servlet(List.of(readRoute("/other", "adyencockpit.unknown"))), get("/other")).getStatus());
	}

	@Test
	public void noAuthenticationAnswers401EvenForAuthenticatedOnlyRoutes() throws IOException
	{
		final TestRoute route = readRoute("/open", CockpitRoute.AUTHENTICATED);
		error(call(servlet(List.of(route)), get("/open")), 401, "UNAUTHENTICATED");
		assertEquals(0, route.calls.get());
	}

	@Test
	public void authenticatedPermissionAcceptsAnyAuthority() throws IOException
	{
		signIn("ROLE_NOTHING_SPECIAL");
		final MockHttpServletResponse response = call(servlet(List.of(readRoute("/open", CockpitRoute.AUTHENTICATED))),
				get("/open"));
		assertEquals(200, response.getStatus());
		assertEquals(json("{\"ok\":true}"), json(response));
	}

	@Test
	public void writeWithWrongContentTypeAnswers415() throws IOException
	{
		signIn(ADMIN);
		final TestRoute route = new TestRoute(CockpitRoute.Method.POST, "/w", ADMIN, true, false,
				r -> CockpitResponse.ok(Map.of()));
		final MockHttpServletRequest request = post("/w", "{}");
		request.setContentType("application/x-www-form-urlencoded");
		error(call(servlet(List.of(route)), request), 415, "UNTRUSTED_WRITE");
		assertEquals(0, route.calls.get());
	}

	@Test
	public void writeFromAnotherSiteAnswers415() throws IOException
	{
		signIn(ADMIN);
		final TestRoute route = new TestRoute(CockpitRoute.Method.POST, "/w", ADMIN, true, false,
				r -> CockpitResponse.ok(Map.of()));
		final MockHttpServletRequest request = post("/w", "{}");
		request.addHeader("Sec-Fetch-Site", "cross-site");
		error(call(servlet(List.of(route)), request), 415, "UNTRUSTED_WRITE");
		assertEquals(0, route.calls.get());
	}

	@Test
	public void writeFromSameOriginIsTrusted() throws IOException
	{
		signIn(ADMIN);
		final TestRoute route = new TestRoute(CockpitRoute.Method.POST, "/w", ADMIN, true, false,
				r -> CockpitResponse.ok(Map.of("w", 1)));
		final MockHttpServletRequest request = post("/w", "{}");
		request.addHeader("Sec-Fetch-Site", "same-origin");
		request.addHeader("Origin", ServletTestSupport.ALLOWED_ORIGIN);
		assertEquals(200, call(servlet(List.of(route)), request).getStatus());
	}

	@Test
	public void permissionIsCheckedBeforeTheTrustedWriteCheck() throws IOException
	{
		signIn("ROLE_OTHER");
		final TestRoute route = new TestRoute(CockpitRoute.Method.POST, "/w", ADMIN, true, false,
				r -> CockpitResponse.ok(Map.of()));
		final MockHttpServletRequest request = post("/w", "{}");
		request.setContentType("text/plain");
		error(call(servlet(List.of(route)), request), 403, "PERMISSION_DENIED");
	}

	private void assertConfirmationRequired(final String requestBody) throws IOException
	{
		final TestRoute route = dangerousRoute();
		final JsonNode body = error(call(servlet(List.of(route)), post("/danger/us", requestBody)), 400,
				"CONFIRMATION_REQUIRED");
		assertEquals("confirmation", body.get("field").asText());
		assertEquals("Confirm this action to continue.", body.get("message").asText());
		assertEquals(0, route.calls.get());
	}

	private void assertReasonRequired(final String requestBody) throws IOException
	{
		final TestRoute route = dangerousRoute();
		final JsonNode body = error(call(servlet(List.of(route)), post("/danger/us", requestBody)), 400, "REASON_REQUIRED");
		assertEquals("confirmation.reason", body.get("field").asText());
		assertEquals("Give a reason for this action.", body.get("message").asText());
		assertEquals(0, route.calls.get());
	}

	@Test
	public void dangerousRouteWithoutBodyAnswersConfirmationRequired() throws IOException
	{
		signIn(ADMIN);
		assertConfirmationRequired("");
	}

	@Test
	public void dangerousRouteWithoutConfirmationObjectAnswersConfirmationRequired() throws IOException
	{
		signIn(ADMIN);
		assertConfirmationRequired("{\"value\":1}");
	}

	@Test
	public void dangerousRouteWithNonObjectBodyAnswersConfirmationRequired() throws IOException
	{
		signIn(ADMIN);
		assertConfirmationRequired("[1]");
	}

	@Test
	public void confirmationThatIsNotAnObjectAnswersConfirmationRequired() throws IOException
	{
		signIn(ADMIN);
		assertConfirmationRequired("{\"confirmation\":\"yes\"}");
		assertConfirmationRequired("{\"confirmation\":[\"rotate\"]}");
		assertConfirmationRequired("{\"confirmation\":null}");
	}

	@Test
	public void oldTopLevelReasonAndConfirmAreNoLongerAccepted() throws IOException
	{
		signIn(ADMIN);
		assertConfirmationRequired("{\"reason\":\"rotate key\",\"confirm\":true}");
	}

	@Test
	public void emptyConfirmationAnswersReasonRequired() throws IOException
	{
		signIn(ADMIN);
		assertReasonRequired("{\"confirmation\":{}}");
	}

	@Test
	public void blankOrNonTextualReasonAnswersReasonRequired() throws IOException
	{
		signIn(ADMIN);
		assertReasonRequired("{\"confirmation\":{\"reason\":\"   \"}}");
		assertReasonRequired("{\"confirmation\":{\"reason\":5}}");
	}

	@Test
	public void dangerousRouteWithConfirmationRunsTheHandlerWhichCanStillReadTheBody() throws IOException
	{
		signIn(ADMIN);
		final TestRoute route = new TestRoute(CockpitRoute.Method.POST, "/danger/{store}", ADMIN, true, true,
				r -> CockpitResponse.ok(Map.of("value", r.json().get("value").asInt(), "reason",
						r.json().get("confirmation").get("reason").asText())))
		{
			{
				storeVariable("store");
			}
		};
		final MockHttpServletResponse response = call(servlet(List.of(route)),
				post("/danger/us", "{\"confirmation\":{\"reason\":\"rotate key\"},\"value\":1}"));
		assertEquals(200, response.getStatus());
		assertEquals(json("{\"value\":1,\"reason\":\"rotate key\"}"), json(response));
		assertEquals(1, route.calls.get());
	}

	@Test
	public void storeNameInTheConfirmationIsNotCheckedYet() throws IOException
	{
		signIn(ADMIN);
		final TestRoute route = dangerousRoute();
		final MockHttpServletResponse response = call(servlet(List.of(route)),
				post("/danger/us", "{\"confirmation\":{\"reason\":\"rotate\",\"storeName\":\"anything\"}}"));
		assertEquals(200, response.getStatus());
		assertEquals(1, route.calls.get());
	}

	@Test
	public void unexpectedExceptionAnswers500WithAGenericMessageNeverTheExceptionText() throws IOException
	{
		signIn(ADMIN);
		final TestRoute route = new TestRoute(CockpitRoute.Method.GET, "/boom", ADMIN, false, false, r ->
		{
			throw new RuntimeException("secret");
		});
		final MockHttpServletResponse response = call(servlet(List.of(route)), get("/boom"));
		final JsonNode body = error(response, 500, "INTERNAL_ERROR");
		assertEquals("The request could not be completed.", body.get("message").asText());
		assertFalse(response.getContentAsString().contains("secret"));
	}

	@Test
	public void blankExceptionMessageStillGetsAMessageInTheEnvelope() throws IOException
	{
		signIn(ADMIN);
		for (final String blank : new String[] { null, "", "   " })
		{
			final TestRoute route = new TestRoute(CockpitRoute.Method.GET, "/blank", ADMIN, false, false, r ->
			{
				throw new CockpitApiException(ErrorCode.INVALID_REQUEST, blank);
			});
			final JsonNode body = error(call(servlet(List.of(route)), get("/blank")), 400, "INVALID_REQUEST");
			assertEquals("The request could not be completed.", body.get("message").asText());
		}
	}

	@Test
	public void failureOfTheRegistryLookupAnswers500() throws IOException
	{
		signIn(ADMIN);
		final AdyenCockpitApiServlet servlet = servlet((method, path) ->
		{
			throw new IllegalStateException("no context");
		});
		final MockHttpServletResponse response = call(servlet, get("/x"));
		error(response, 500, "INTERNAL_ERROR");
		assertFalse(response.getContentAsString().contains("no context"));
	}

	@Test
	public void apiExceptionCarriesCodeMessageFieldAndDetails() throws IOException
	{
		signIn(ADMIN);
		final TestRoute route = new TestRoute(CockpitRoute.Method.GET, "/limited", ADMIN, false, false, r ->
		{
			throw new CockpitApiException(ErrorCode.PROVIDER_RATE_LIMITED, "Adyen is busy.", "store",
					Map.of("provider", "adyen", "retryAfter", "30"));
		});
		final JsonNode body = error(call(servlet(List.of(route)), get("/limited")), 503, "PROVIDER_RATE_LIMITED");
		assertEquals("Adyen is busy.", body.get("message").asText());
		assertEquals("store", body.get("field").asText());
		assertEquals("30", body.get("details").get("retryAfter").asText());
	}

	@Test
	public void everyErrorCodeAnswersItsStatusAndEnvelope() throws IOException
	{
		signIn(ADMIN);
		final Map<ErrorCode, Integer> expected = new java.util.EnumMap<>(ErrorCode.class);
		expected.put(ErrorCode.INVALID_REQUEST, 400);
		expected.put(ErrorCode.REASON_REQUIRED, 400);
		expected.put(ErrorCode.CONFIRMATION_REQUIRED, 400);
		expected.put(ErrorCode.STORE_NAME_MISMATCH, 400);
		expected.put(ErrorCode.UNAUTHENTICATED, 401);
		expected.put(ErrorCode.PERMISSION_DENIED, 403);
		expected.put(ErrorCode.CROSS_SITE_REQUEST, 403);
		expected.put(ErrorCode.ORIGIN_NOT_ALLOWED, 403);
		expected.put(ErrorCode.ORIGIN_ALLOWLIST_EMPTY, 403);
		expected.put(ErrorCode.LIVE_STORE_ADMIN_ONLY, 403);
		expected.put(ErrorCode.STORE_NOT_ASSIGNED, 403);
		expected.put(ErrorCode.UNKNOWN_ENDPOINT, 404);
		expected.put(ErrorCode.UNKNOWN_STORE, 404);
		expected.put(ErrorCode.OPERATION_IN_PROGRESS, 409);
		expected.put(ErrorCode.CONCURRENT_MODIFICATION, 409);
		expected.put(ErrorCode.PAYLOAD_TOO_LARGE, 413);
		expected.put(ErrorCode.UNTRUSTED_WRITE, 415);
		expected.put(ErrorCode.REQUEST_REJECTED, 422);
		expected.put(ErrorCode.STORE_NOT_CONNECTED, 422);
		expected.put(ErrorCode.INTERNAL_ERROR, 500);
		expected.put(ErrorCode.PROVIDER_UNAUTHORISED, 502);
		expected.put(ErrorCode.PROVIDER_FORBIDDEN, 502);
		expected.put(ErrorCode.PROVIDER_NOT_FOUND, 502);
		expected.put(ErrorCode.PROVIDER_VALIDATION, 502);
		expected.put(ErrorCode.PROVIDER_REJECTED, 502);
		expected.put(ErrorCode.PROVIDER_UNREACHABLE, 502);
		expected.put(ErrorCode.PROVIDER_MISCONFIGURED, 500);
		expected.put(ErrorCode.PROVIDER_RATE_LIMITED, 503);
		expected.put(ErrorCode.PROVIDER_TIMEOUT, 504);
		assertEquals("the table lists every code", ErrorCode.values().length, expected.size());
		for (final Map.Entry<ErrorCode, Integer> entry : expected.entrySet())
		{
			final ErrorCode code = entry.getKey();
			final TestRoute route = new TestRoute(CockpitRoute.Method.GET, "/e", ADMIN, false, false, r ->
			{
				throw new CockpitApiException(code, "Message for " + code);
			});
			final JsonNode body = error(call(servlet(List.of(route)), get("/e")), entry.getValue(), code.name());
			assertEquals("Message for " + code, body.get("message").asText());
			assertEquals(entry.getValue().intValue(), code.status());
		}
	}

	@Test
	public void providerCodesNeverAnswer401Or403()
	{
		for (final ErrorCode code : ErrorCode.values())
		{
			if (code.name().startsWith("PROVIDER_"))
			{
				assertTrue(code + " must not look like a lost session or a missing permission",
						code.status() != 401 && code.status() != 403);
			}
		}
	}

	@Test
	public void routeSuccessKeepsItsStatusAndBodyAndNeverCachesIt() throws IOException
	{
		signIn(ADMIN);
		final TestRoute route = new TestRoute(CockpitRoute.Method.GET, "/created", ADMIN, false, false,
				r -> CockpitResponse.of(422, Map.of("usable", false)));
		final MockHttpServletResponse response = call(servlet(List.of(route)), get("/created"));
		assertEquals(422, response.getStatus());
		assertEquals("no-store", response.getHeader("Cache-Control"));
		assertEquals("UTF-8", response.getCharacterEncoding());
		assertEquals(json("{\"usable\":false}"), json(response));
		assertNotNull(response.getHeader("X-Correlation-Id"));
	}

	@Test
	public void pathVariablesReachTheHandler() throws IOException
	{
		signIn(ADMIN);
		final TestRoute route = new TestRoute(CockpitRoute.Method.GET, "/stores/{store}/config", ADMIN, false, false,
				r -> CockpitResponse.ok(Map.of("store", r.pathVariable("store"))));
		final MockHttpServletResponse response = call(servlet(List.of(route)), get("/stores/us/config"));
		assertEquals(json("{\"store\":\"us\"}"), json(response));
	}

	@Test
	public void eachRequestGetsItsOwnCorrelationId() throws IOException
	{
		signIn(ADMIN);
		final AdyenCockpitApiServlet servlet = servlet(List.of(readRoute("/known", ADMIN)));
		final String first = call(servlet, get("/nope")).getHeader("X-Correlation-Id");
		final String second = call(servlet, get("/nope")).getHeader("X-Correlation-Id");
		assertFalse(first.equals(second));
	}

	/**
	 * The extension point, in the production layout: the registry and every extension's route beans live in
	 * the core context ({@code <ext>-spring.xml} files merge into it), so a route another extension defines
	 * there under its own bean name is served without a change to adyencockpit, and so is a route in an
	 * ancestor context.
	 */
	@Test
	public void routeFromAnotherExtensionAndFromAnAncestorContextAreFoundAndCalledThroughTheServlet() throws IOException
	{
		signIn(ADMIN);
		final GenericApplicationContext ancestor = new GenericApplicationContext();
		ancestor.registerBeanDefinition("globalRoute", new RootBeanDefinition(SecondForeignRoute.class));
		ancestor.refresh();
		final GenericApplicationContext core = new GenericApplicationContext(ancestor);
		core.registerBeanDefinition("adyencockpitRouteRegistry", new RootBeanDefinition(DefaultCockpitRouteRegistry.class));
		core.registerBeanDefinition("subscriptionsPingRoute", new RootBeanDefinition(ForeignRoute.class));
		core.refresh();
		try
		{
			final AdyenCockpitApiServlet servlet = servlet(
					core.getBean("adyencockpitRouteRegistry", com.adyen.cockpit.api.CockpitRouteRegistry.class));
			final MockHttpServletResponse sameContext = call(servlet, get("/foreign/ping"));
			assertEquals(200, sameContext.getStatus());
			assertEquals(json("{\"from\":\"another extension\"}"), json(sameContext));
			assertEquals(json("{\"from\":\"ancestor\"}"), json(call(servlet, get("/foreign/ancestor"))));
		}
		finally
		{
			core.close();
			ancestor.close();
		}
	}

	/** Documents the limit: a route only in a CHILD context (the Backoffice web context layout) is not seen. */
	@Test
	public void routeDefinedOnlyInAChildContextIsNotFound() throws IOException
	{
		signIn(ADMIN);
		final GenericApplicationContext core = new GenericApplicationContext();
		core.registerBeanDefinition("adyencockpitRouteRegistry", new RootBeanDefinition(DefaultCockpitRouteRegistry.class));
		core.refresh();
		final GenericApplicationContext child = new GenericApplicationContext(core);
		child.registerBeanDefinition("backofficeOnlyRoute", new RootBeanDefinition(ForeignRoute.class));
		child.refresh();
		try
		{
			final AdyenCockpitApiServlet servlet = servlet(
					core.getBean("adyencockpitRouteRegistry", com.adyen.cockpit.api.CockpitRouteRegistry.class));
			error(call(servlet, get("/foreign/ping")), 404, "UNKNOWN_ENDPOINT");
		}
		finally
		{
			child.close();
			core.close();
		}
	}

	@Test
	public void anonymousTokenIsNotAuthenticatedAndGets401OnAnyRoute() throws IOException
	{
		SecurityContextHolder.getContext().setAuthentication(new org.springframework.security.authentication.AnonymousAuthenticationToken(
				"key", "anonymousUser", org.springframework.security.core.authority.AuthorityUtils.createAuthorityList(ADMIN)));
		final AdyenCockpitApiServlet servlet = servlet(
				List.of(readRoute("/open", CockpitRoute.AUTHENTICATED), readRoute("/admin", ADMIN)));
		error(call(servlet, get("/open")), 401, "UNAUTHENTICATED");
		error(call(servlet, get("/admin")), 401, "UNAUTHENTICATED");
	}

	@Test
	public void successBodyJacksonCannotSerialiseAnswersInternalErrorEnvelope() throws IOException
	{
		signIn(ADMIN);
		final TestRoute route = new TestRoute(CockpitRoute.Method.GET, "/bad", ADMIN, false, false,
				r -> CockpitResponse.ok(new Object()));
		final MockHttpServletResponse response = call(servlet(List.of(route)), get("/bad"));
		final JsonNode body = error(response, 500, "INTERNAL_ERROR");
		assertEquals("The request could not be completed.", body.get("message").asText());
	}

	@Test
	public void bodyOverTheLimitByContentLengthAnswers413WithoutReadingIt() throws IOException
	{
		signIn(ADMIN);
		final TestRoute route = new TestRoute(CockpitRoute.Method.POST, "/big", ADMIN, true, false,
				r -> CockpitResponse.ok(Map.of("read", r.body(Map.class) != null)));
		final MockHttpServletRequest request = post("/big", "{}");
		request.setContent(new byte[CockpitRequest.MAX_BODY_BYTES + 1]);
		final JsonNode body = error(call(servlet(List.of(route)), request), 413, "PAYLOAD_TOO_LARGE");
		assertEquals("body", body.get("field").asText());
	}

	@Test
	public void bodyOverTheLimitWithoutAContentLengthIsStillRefused() throws IOException
	{
		signIn(ADMIN);
		final TestRoute route = new TestRoute(CockpitRoute.Method.POST, "/big", ADMIN, true, false,
				r -> CockpitResponse.ok(Map.of("read", r.body(Map.class) != null)));
		final byte[] huge = new byte[CockpitRequest.MAX_BODY_BYTES + 10];
		java.util.Arrays.fill(huge, (byte) ' ');
		final MockHttpServletRequest request = new MockHttpServletRequest("POST", "/x")
		{
			@Override
			public long getContentLengthLong()
			{
				return -1;
			}
		};
		request.setPathInfo("/big");
		request.setContentType("application/json");
		request.setContent(huge);
		error(call(servlet(List.of(route)), request), 413, "PAYLOAD_TOO_LARGE");
	}

	@Test
	public void writeRouteThatIgnoresTheBodyStillGets413ForAnOversizedBody() throws IOException
	{
		signIn(ADMIN);
		final TestRoute route = new TestRoute(CockpitRoute.Method.POST, "/ignore", ADMIN, true, false,
				r -> CockpitResponse.ok(Map.of()));
		final MockHttpServletRequest withLength = post("/ignore", "{}");
		withLength.setContent(new byte[CockpitRequest.MAX_BODY_BYTES + 1]);
		error(call(servlet(List.of(route)), withLength), 413, "PAYLOAD_TOO_LARGE");

		final MockHttpServletRequest noLength = new MockHttpServletRequest("POST", "/x")
		{
			@Override
			public long getContentLengthLong()
			{
				return -1;
			}
		};
		noLength.setPathInfo("/ignore");
		noLength.setContentType("application/json");
		noLength.setContent(new byte[CockpitRequest.MAX_BODY_BYTES + 10]);
		error(call(servlet(List.of(route)), noLength), 413, "PAYLOAD_TOO_LARGE");
		assertEquals(0, route.calls.get());
	}

	@Test
	public void dangerousRouteWithAnOversizedBodyAnswers413NotAConfirmationCode() throws IOException
	{
		signIn(ADMIN);
		final TestRoute route = dangerousRoute();
		final MockHttpServletRequest request = post("/danger/us", "{}");
		request.setContent(new byte[CockpitRequest.MAX_BODY_BYTES + 1]);
		final JsonNode body = error(call(servlet(List.of(route)), request), 413, "PAYLOAD_TOO_LARGE");
		assertEquals("body", body.get("field").asText());
		assertEquals(0, route.calls.get());
	}

	@Test
	public void readRouteDoesNotReadTheBody() throws IOException
	{
		signIn(ADMIN);
		final TestRoute route = readRoute("/r", ADMIN);
		final MockHttpServletRequest request = get("/r");
		request.setContent(new byte[CockpitRequest.MAX_BODY_BYTES + 1]);
		assertEquals(200, call(servlet(List.of(route)), request).getStatus());
	}

	@Test
	public void bodyAtTheLimitIsAccepted() throws IOException
	{
		signIn(ADMIN);
		final TestRoute route = new TestRoute(CockpitRoute.Method.POST, "/ok", ADMIN, true, false,
				r -> CockpitResponse.ok(Map.of("json", r.json() != null)));
		final byte[] exact = new byte[CockpitRequest.MAX_BODY_BYTES];
		java.util.Arrays.fill(exact, (byte) ' ');
		exact[0] = '{';
		exact[exact.length - 1] = '}';
		final MockHttpServletRequest request = post("/ok", "{}");
		request.setContent(exact);
		assertEquals(200, call(servlet(List.of(route)), request).getStatus());
	}

	@Test
	public void emptyBodyGivesNullJsonAndNullObject() throws IOException
	{
		signIn(ADMIN);
		final TestRoute route = new TestRoute(CockpitRoute.Method.POST, "/empty", ADMIN, true, false,
				r -> CockpitResponse.ok(Map.of("json", r.json() == null, "obj", r.body(Map.class) == null)));
		assertEquals(json("{\"json\":true,\"obj\":true}"), json(call(servlet(List.of(route)), post("/empty", ""))));
	}

	// ---- Origin allowlist

	private TestRoute writeRoute()
	{
		return new TestRoute(CockpitRoute.Method.POST, "/w", ADMIN, true, false, r -> CockpitResponse.ok(Map.of("w", 1)));
	}

	private MockHttpServletResponse writeWith(final String allowlist, final String origin, final String fetchSite,
			final TestRoute route) throws IOException
	{
		signIn(ADMIN);
		final MockHttpServletRequest request = post("/w", "{}");
		if (origin != null)
		{
			request.addHeader("Origin", origin);
		}
		if (fetchSite != null)
		{
			request.addHeader("Sec-Fetch-Site", fetchSite);
		}
		return call(servlet(new DefaultCockpitRouteRegistry(List.of(route)), ServletTestSupport.policy(allowlist), ServletTestSupport.anyStoreIsATestStore()),
				request);
	}

	@Test
	public void writeFromAnAllowlistedOriginPasses() throws IOException
	{
		final TestRoute route = writeRoute();
		assertEquals(200, writeWith("https://backoffice.example.com", "https://backoffice.example.com", "same-origin",
				route).getStatus());
		assertEquals(1, route.calls.get());
	}

	@Test
	public void writeFromAForeignOriginAnswers403AndNeverRunsTheHandler() throws IOException
	{
		final TestRoute route = writeRoute();
		error(writeWith("https://backoffice.example.com", "https://evil.example.org", "same-origin", route), 403,
				"ORIGIN_NOT_ALLOWED");
		assertEquals(0, route.calls.get());
	}

	@Test
	public void writeWithTheLiteralNullOriginAnswers403() throws IOException
	{
		final TestRoute route = writeRoute();
		error(writeWith("https://backoffice.example.com", "null", null, route), 403, "ORIGIN_NOT_ALLOWED");
		assertEquals(0, route.calls.get());
	}

	@Test
	public void writeWithoutOriginPassesOnlyWhenSecFetchSiteIsAbsent() throws IOException
	{
		final TestRoute route = writeRoute();
		assertEquals(200, writeWith("https://backoffice.example.com", null, null, route).getStatus());
		error(writeWith("https://backoffice.example.com", null, "same-origin", route), 403, "ORIGIN_NOT_ALLOWED");
		assertEquals(1, route.calls.get());
	}

	@Test
	public void emptyAllowlistRefusesEveryWriteEvenWithoutOriginAndLogsOnce() throws IOException
	{
		final java.util.List<String> logged = new java.util.ArrayList<>();
		final com.adyen.cockpit.servlet.CockpitOriginPolicy policy = new com.adyen.cockpit.servlet.CockpitOriginPolicy()
		{
			@Override
			protected void logConfiguration(final String message)
			{
				logged.add(message);
			}
		};
		policy.setConfigurationService(ServletTestSupport.configurationService(""));
		final TestRoute route = writeRoute();
		signIn(ADMIN);
		final AdyenCockpitApiServlet servlet = servlet(new DefaultCockpitRouteRegistry(List.of(route)), policy, ServletTestSupport.anyStoreIsATestStore());
		for (int i = 0; i < 3; i++)
		{
			final MockHttpServletRequest request = post("/w", "{}");
			if (i == 1)
			{
				request.addHeader("Origin", "https://backoffice.example.com");
			}
			final JsonNode body = error(call(servlet, request), 403, "ORIGIN_ALLOWLIST_EMPTY");
			assertTrue(body.get("message").asText().contains("adyencockpit.security.allowedOrigins"));
		}
		assertEquals(1, logged.size());
		assertEquals(0, route.calls.get());
	}

	@Test
	public void originIsNeverComparedWithHost() throws IOException
	{
		final TestRoute route = writeRoute();
		signIn(ADMIN);
		final MockHttpServletRequest request = post("/w", "{}");
		request.setServerName("node-3.internal.example.net");
		request.setServerPort(9002);
		request.addHeader("Host", "node-3.internal.example.net:9002");
		request.addHeader("Origin", "https://backoffice.example.com");
		assertEquals(200, call(servlet(new DefaultCockpitRouteRegistry(List.of(route)),
				ServletTestSupport.policy("https://backoffice.example.com"), ServletTestSupport.anyStoreIsATestStore()), request).getStatus());

		final MockHttpServletRequest sameHost = post("/w", "{}");
		sameHost.addHeader("Host", "node-3.internal.example.net:9002");
		sameHost.addHeader("Origin", "https://node-3.internal.example.net:9002");
		error(call(servlet(new DefaultCockpitRouteRegistry(List.of(route)),
				ServletTestSupport.policy("https://backoffice.example.com"), ServletTestSupport.anyStoreIsATestStore()), sameHost), 403, "ORIGIN_NOT_ALLOWED");
	}

	@Test
	public void originsAreNormalisedOnBothSides() throws IOException
	{
		final String allowlist = " HTTPS://Backoffice.Example.com:443/ , http://plain.example.com:80, https://alt.example.com:8443 ,not-an-origin";
		final TestRoute route = writeRoute();
		for (final String origin : new String[] { "https://backoffice.example.com", "https://BACKOFFICE.example.com:443/",
				"http://plain.example.com", "https://alt.example.com:8443" })
		{
			assertEquals(origin, 200, writeWith(allowlist, origin, "same-origin", route).getStatus());
		}
		for (final String origin : new String[] { "https://alt.example.com", "http://backoffice.example.com",
				"https://backoffice.example.com:8443", "not-an-origin" })
		{
			error(writeWith(allowlist, origin, "same-origin", route), 403, "ORIGIN_NOT_ALLOWED");
		}
	}

	@Test
	public void readRoutesAreNotSubjectToTheOriginRule() throws IOException
	{
		signIn(ADMIN);
		final MockHttpServletRequest request = get("/known");
		request.addHeader("Origin", "https://evil.example.org");
		assertEquals(200, call(servlet(List.of(readRoute("/known", ADMIN))), request).getStatus());
	}

	@Test
	public void untrustedContentTypeIsRefusedBeforeTheOriginIsLookedAt() throws IOException
	{
		signIn(ADMIN);
		final MockHttpServletRequest request = post("/w", "{}");
		request.setContentType("text/plain");
		request.addHeader("Origin", "https://evil.example.org");
		error(call(servlet(List.of(writeRoute())), request), 415, "UNTRUSTED_WRITE");
	}

	// ---- Origin policy: what is logged

	private static class CapturingPolicy extends CockpitOriginPolicy
	{
		final java.util.List<String> logged = new java.util.ArrayList<>();
		String value;

		CapturingPolicy(final String value)
		{
			this.value = value;
			final de.hybris.platform.servicelayer.config.ConfigurationService service = org.mockito.Mockito
					.mock(de.hybris.platform.servicelayer.config.ConfigurationService.class);
			final org.apache.commons.configuration2.Configuration configuration = org.mockito.Mockito
					.mock(org.apache.commons.configuration2.Configuration.class);
			org.mockito.Mockito.when(service.getConfiguration()).thenReturn(configuration);
			org.mockito.Mockito.when(configuration.getString(CockpitOriginPolicy.PROPERTY, "")).thenAnswer(i -> this.value);
			setConfigurationService(service);
		}

		@Override
		protected void logConfiguration(final String message)
		{
			logged.add(message);
		}
	}

	@Test
	public void anInvalidEntryIsLoggedOncePerDistinctValueAndTheValidOnesStillWork()
	{
		final CapturingPolicy policy = new CapturingPolicy("https://backoffice.example.com, backoffice.example.com, ftp://x.example.com");
		for (int i = 0; i < 3; i++)
		{
			assertEquals(CockpitOriginPolicy.Decision.ALLOWED, policy.check("https://backoffice.example.com", null));
		}
		assertEquals(policy.logged.toString(), 2, policy.logged.size());
		assertTrue(policy.logged.get(0).contains("backoffice.example.com"));
	}

	@Test
	public void emptyAndInvalidOnlyAllowlistsAreReportedDistinctly()
	{
		final CapturingPolicy empty = new CapturingPolicy(" ");
		empty.check(null, null);
		assertEquals(1, empty.logged.size());
		assertTrue(empty.logged.get(0), empty.logged.get(0).contains("is empty"));

		final CapturingPolicy invalid = new CapturingPolicy("backoffice.example.com");
		assertEquals(CockpitOriginPolicy.Decision.ALLOWLIST_EMPTY, invalid.check(null, null));
		assertEquals(invalid.logged.toString(), 2, invalid.logged.size());
		assertTrue(invalid.logged.get(1), invalid.logged.get(1).contains("holds no valid origin"));
	}

	@Test
	public void aLaterReEmptyingIsLoggedAgain()
	{
		final CapturingPolicy policy = new CapturingPolicy("");
		policy.check(null, null);
		policy.check(null, null);
		assertEquals(1, policy.logged.size());
		policy.value = "https://backoffice.example.com";
		assertEquals(CockpitOriginPolicy.Decision.ALLOWED, policy.check(null, null));
		policy.value = "";
		policy.check(null, null);
		assertEquals(2, policy.logged.size());
	}

	// ---- Cross-site reads

	@Test
	public void readFromAnotherSiteAnswers403AndNeverRunsTheHandler() throws IOException
	{
		signIn(ADMIN);
		final TestRoute route = readRoute("/known", ADMIN);
		for (final String site : new String[] { "cross-site", "same-site", "none" })
		{
			final MockHttpServletRequest request = get("/known");
			request.addHeader("Sec-Fetch-Site", site);
			error(call(servlet(List.of(route)), request), 403, "CROSS_SITE_REQUEST");
		}
		assertEquals(0, route.calls.get());
	}

	@Test
	public void readWithSameOriginOrNoFetchSiteIsServed() throws IOException
	{
		signIn(ADMIN);
		final MockHttpServletRequest request = get("/known");
		request.addHeader("Sec-Fetch-Site", "same-origin");
		assertEquals(200, call(servlet(List.of(readRoute("/known", ADMIN))), request).getStatus());
		assertEquals(200, call(servlet(List.of(readRoute("/known", ADMIN))), get("/known")).getStatus());
	}

	// ---- Hardening

	@Test
	public void noResponseCarriesACorsHeaderAndEveryOneIsNoStore() throws IOException
	{
		signIn(ADMIN);
		final AdyenCockpitApiServlet servlet = servlet(List.of(readRoute("/known", ADMIN), writeRoute()));
		final MockHttpServletRequest preflight = new MockHttpServletRequest("OPTIONS", "/adyencockpit/api/known");
		preflight.setPathInfo("/known");
		preflight.addHeader("Origin", ServletTestSupport.ALLOWED_ORIGIN);
		preflight.addHeader("Access-Control-Request-Method", "POST");
		final MockHttpServletRequest crossSiteRead = get("/known");
		crossSiteRead.addHeader("Origin", "https://evil.example.org");
		final MockHttpServletRequest foreignWrite = post("/w", "{}");
		foreignWrite.addHeader("Origin", "https://evil.example.org");
		for (final MockHttpServletRequest request : List.of(get("/known"), crossSiteRead, preflight, foreignWrite,
				post("/w", "{}"), get("/missing")))
		{
			final MockHttpServletResponse response = call(servlet, request);
			assertEquals("no-store", response.getHeader("Cache-Control"));
			for (final String name : response.getHeaderNames())
			{
				assertFalse(name + " must not be set", name.toLowerCase(java.util.Locale.ROOT).startsWith("access-control-"));
			}
		}
	}

	// ---- Live-store rule

	private static final String LIVE_BODY = "{\"confirmation\":{\"reason\":\"rotate\"}}";

	private TestRoute storeRoute(final boolean dangerous)
	{
		return new TestRoute(CockpitRoute.Method.POST, "/stores/{store}/act", CockpitPermissions.SETTINGS_CHECKOUT, true,
				dangerous, r -> CockpitResponse.ok(Map.of("done", true)))
		{
			{
				storeVariable("store");
			}
		};
	}

	private final de.hybris.platform.store.BaseStoreModel testStore = store("test", Boolean.TRUE);
	private final de.hybris.platform.store.BaseStoreModel liveStore = store("live", Boolean.FALSE);
	private final de.hybris.platform.store.BaseStoreModel unsetStore = store("unset", null);
	private final de.hybris.platform.store.BaseStoreModel otherStore = store("other", Boolean.TRUE);

	/** A configurator assigned to the test, live and unset stores, but not to "other". */
	private de.hybris.platform.core.model.user.UserModel assignedUser()
	{
		return ServletTestSupport.userWithStores(testStore, liveStore, unsetStore);
	}

	private de.hybris.platform.store.services.BaseStoreService stores()
	{
		final de.hybris.platform.store.services.BaseStoreService stores = org.mockito.Mockito
				.mock(de.hybris.platform.store.services.BaseStoreService.class);
		org.mockito.Mockito.when(stores.getBaseStoreForUid("test")).thenReturn(testStore);
		org.mockito.Mockito.when(stores.getBaseStoreForUid("live")).thenReturn(liveStore);
		org.mockito.Mockito.when(stores.getBaseStoreForUid("unset")).thenReturn(unsetStore);
		org.mockito.Mockito.when(stores.getBaseStoreForUid("other")).thenReturn(otherStore);
		org.mockito.Mockito.when(stores.getBaseStoreForUid("nowhere")).thenThrow(new IllegalArgumentException("none"));
		return stores;
	}

	private static de.hybris.platform.store.BaseStoreModel store(final String uid, final Boolean testMode)
	{
		final de.hybris.platform.store.BaseStoreModel store = org.mockito.Mockito
				.mock(de.hybris.platform.store.BaseStoreModel.class);
		org.mockito.Mockito.when(store.getUid()).thenReturn(uid);
		org.mockito.Mockito.when(store.getAdyenTestMode()).thenReturn(testMode);
		return store;
	}

	private MockHttpServletResponse storeCall(final TestRoute route, final String store, final String authority)
			throws IOException
	{
		signIn(authority);
		return call(servlet(new DefaultCockpitRouteRegistry(List.of(route)), ServletTestSupport.policy(
				ServletTestSupport.ALLOWED_ORIGIN), stores(), assignedUser()), post("/stores/" + store + "/act", LIVE_BODY));
	}

	@Test
	public void dangerousRouteOnALiveStoreIsRefusedForAConfigurator() throws IOException
	{
		final TestRoute route = storeRoute(true);
		error(storeCall(route, "live", CockpitPermissions.CONFIG_AUTHORITY), 403, "LIVE_STORE_ADMIN_ONLY");
		assertEquals(0, route.calls.get());
	}

	@Test
	public void dangerousRouteOnALiveStoreIsServedToCockpitAdminsAndAdmingroup() throws IOException
	{
		final TestRoute route = storeRoute(true);
		assertEquals(200, storeCall(route, "live", CockpitPermissions.ADMIN_AUTHORITY).getStatus());
		assertEquals(200, storeCall(route, "live", ADMIN).getStatus());
		assertEquals(2, route.calls.get());
	}

	@Test
	public void dangerousRouteOnATestStoreIsServedToAConfigurator() throws IOException
	{
		assertEquals(200, storeCall(storeRoute(true), "test", CockpitPermissions.CONFIG_AUTHORITY).getStatus());
	}

	@Test
	public void ordinaryRouteOnALiveStoreIsServedToAConfigurator() throws IOException
	{
		assertEquals(200, storeCall(storeRoute(false), "live", CockpitPermissions.CONFIG_AUTHORITY).getStatus());
	}

	private TestRoute tokenizationRoute()
	{
		return new TestRoute(CockpitRoute.Method.POST, "/stores/{store}/act", CockpitPermissions.SETTINGS_TOKENIZATION, true,
				false, r -> CockpitResponse.ok(Map.of("done", true)))
		{
			{
				storeVariable("store");
			}
		};
	}

	@Test
	public void tokenizationOnALiveStoreIsRefusedForAConfiguratorAndNeverReachesTheHandler() throws IOException
	{
		final TestRoute route = tokenizationRoute();
		error(storeCall(route, "live", CockpitPermissions.CONFIG_AUTHORITY), 403, "LIVE_STORE_ADMIN_ONLY");
		error(storeCall(route, "unset", CockpitPermissions.CONFIG_AUTHORITY), 403, "LIVE_STORE_ADMIN_ONLY");
		assertEquals(0, route.calls.get());
	}

	@Test
	public void tokenizationWriteWithoutAStoreVariableIsRefusedForAConfiguratorAndServedToAnAdministrator() throws IOException
	{
		final TestRoute route = new TestRoute(CockpitRoute.Method.POST, "/act", CockpitPermissions.SETTINGS_TOKENIZATION, true,
				false, r -> CockpitResponse.ok(Map.of("done", true)));
		signIn(CockpitPermissions.CONFIG_AUTHORITY);
		error(call(servlet(List.of(route)), post("/act", LIVE_BODY)), 403, "LIVE_STORE_ADMIN_ONLY");
		assertEquals(0, route.calls.get());
		signIn(CockpitPermissions.ADMIN_AUTHORITY);
		assertEquals(200, call(servlet(List.of(route)), post("/act", LIVE_BODY)).getStatus());
	}

	@Test
	public void tokenizationReadOnALiveStoreIsServedToAConfigurator() throws IOException
	{
		final TestRoute route = new TestRoute(CockpitRoute.Method.GET, "/stores/{store}/act", CockpitPermissions.SETTINGS_TOKENIZATION,
				false, false, r -> CockpitResponse.ok(Map.of("done", true)))
		{
			{
				storeVariable("store");
			}
		};
		signIn(CockpitPermissions.CONFIG_AUTHORITY);
		final MockHttpServletResponse response = call(servlet(new DefaultCockpitRouteRegistry(List.of(route)),
				ServletTestSupport.policy(ServletTestSupport.ALLOWED_ORIGIN), stores(), assignedUser()), get("/stores/live/act"));
		assertEquals(200, response.getStatus());
	}

	@Test
	public void tokenizationOnATestStoreIsServedToAConfigurator() throws IOException
	{
		final TestRoute route = tokenizationRoute();
		assertEquals(200, storeCall(route, "test", CockpitPermissions.CONFIG_AUTHORITY).getStatus());
		assertEquals(1, route.calls.get());
	}

	@Test
	public void tokenizationOnALiveStoreIsServedToAdministrators() throws IOException
	{
		final TestRoute route = tokenizationRoute();
		assertEquals(200, storeCall(route, "live", CockpitPermissions.ADMIN_AUTHORITY).getStatus());
		assertEquals(200, storeCall(route, "live", ADMIN).getStatus());
	}

	@Test
	public void storeWithoutATestModeFlagCountsAsLive() throws IOException
	{
		error(storeCall(storeRoute(true), "unset", CockpitPermissions.CONFIG_AUTHORITY), 403, "LIVE_STORE_ADMIN_ONLY");
	}

	@Test
	public void unknownStoreAnswers404BeforeTheConfirmationIsChecked() throws IOException
	{
		final TestRoute route = storeRoute(true);
		signIn(ADMIN);
		final JsonNode body = error(call(servlet(new DefaultCockpitRouteRegistry(List.of(route)),
				ServletTestSupport.policy(ServletTestSupport.ALLOWED_ORIGIN), stores(), assignedUser()),
				post("/stores/nowhere/act", "{}")), 404, "UNKNOWN_STORE");
		assertEquals("store", body.get("field").asText());
		assertEquals(0, route.calls.get());
	}

	@Test
	public void liveStoreRuleIsCheckedBeforeTheConfirmation() throws IOException
	{
		signIn(CockpitPermissions.CONFIG_AUTHORITY);
		error(call(servlet(new DefaultCockpitRouteRegistry(List.of(storeRoute(true))),
				ServletTestSupport.policy(ServletTestSupport.ALLOWED_ORIGIN), stores(), assignedUser()),
				post("/stores/live/act", "{}")),
				403, "LIVE_STORE_ADMIN_ONLY");
	}

	// ---- Store assignment

	@Test
	public void configuratorOnAnUnassignedStoreAnswers403StoreNotAssignedAndNeverRunsTheHandler() throws IOException
	{
		final TestRoute route = storeRoute(false);
		final JsonNode body = error(storeCall(route, "other", CockpitPermissions.CONFIG_AUTHORITY), 403, "STORE_NOT_ASSIGNED");
		assertEquals("store", body.get("field").asText());
		assertEquals(0, route.calls.get());
	}

	@Test
	public void configuratorOnAnAssignedStorePasses() throws IOException
	{
		assertEquals(200, storeCall(storeRoute(false), "test", CockpitPermissions.CONFIG_AUTHORITY).getStatus());
	}

	@Test
	public void administratorsAreNotLimitedToAssignedStores() throws IOException
	{
		assertEquals(200, storeCall(storeRoute(false), "other", CockpitPermissions.ADMIN_AUTHORITY).getStatus());
		assertEquals(200, storeCall(storeRoute(false), "other", ADMIN).getStatus());
	}

	@Test
	public void aLimitedUserIsToldTheSameForAnUnknownAndAnUnassignedStore() throws IOException
	{
		signIn(CockpitPermissions.CONFIG_AUTHORITY);
		final AdyenCockpitApiServlet servlet = servlet(new DefaultCockpitRouteRegistry(List.of(storeRoute(false))),
				ServletTestSupport.policy(ServletTestSupport.ALLOWED_ORIGIN), stores(), assignedUser());
		final JsonNode unknown = error(call(servlet, post("/stores/nowhere/act", LIVE_BODY)), 403, "STORE_NOT_ASSIGNED");
		final JsonNode unassigned = error(call(servlet, post("/stores/other/act", LIVE_BODY)), 403, "STORE_NOT_ASSIGNED");
		assertEquals(unknown.get("message"), unassigned.get("message"));
		assertEquals(unknown.get("field"), unassigned.get("field"));
	}

	@Test
	public void assignmentIsCheckedBeforeTheLiveRule() throws IOException
	{
		signIn(CockpitPermissions.CONFIG_AUTHORITY);
		final AdyenCockpitApiServlet servlet = servlet(new DefaultCockpitRouteRegistry(List.of(storeRoute(true))),
				ServletTestSupport.policy(ServletTestSupport.ALLOWED_ORIGIN), stores(), ServletTestSupport.userWithStores());
		error(call(servlet, post("/stores/live/act", LIVE_BODY)), 403, "STORE_NOT_ASSIGNED");
	}

	@Test
	public void permissionIsStillCheckedFirstOnAStoreRoute() throws IOException
	{
		error(storeCall(storeRoute(true), "test", CockpitPermissions.VIEWER_AUTHORITY), 403, "PERMISSION_DENIED");
	}

	@Test(expected = NullPointerException.class)
	public void apiExceptionRequiresACode()
	{
		new CockpitApiException(null, "x");
	}

	public static class ForeignRoute extends AbstractCockpitRoute
	{
		public ForeignRoute()
		{
			super(Method.GET, "/foreign/ping", AUTHENTICATED, false, null);
		}

		@Override
		public CockpitResponse handle(final CockpitRequest request)
		{
			return CockpitResponse.ok(Map.of("from", "another extension"));
		}
	}

	public static class SecondForeignRoute extends AbstractCockpitRoute
	{
		public SecondForeignRoute()
		{
			super(Method.GET, "/foreign/ancestor", AUTHENTICATED, false, null);
		}

		@Override
		public CockpitResponse handle(final CockpitRequest request)
		{
			return CockpitResponse.ok(Map.of("from", "ancestor"));
		}
	}
}
