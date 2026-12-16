package com.adyen.cockpit.stubs;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Map;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.adyen.cockpit.api.provider.Provider;
import com.adyen.cockpit.api.provider.ProviderError;
import com.adyen.cockpit.api.provider.ProviderErrorClassifier;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import de.hybris.bootstrap.annotations.UnitTest;

/**
 * Contract of the Checkout v71, Recurly and Chargebee stubs: each answers its success mapping and every error
 * profile as the README says, and the cockpit's classifier turns each answer into the expected code. A plain
 * HTTP client is used: the existing Recurly and Chargebee clients live in connector extensions the cockpit
 * does not depend on. All traffic goes through the loopback guard.
 */
@UnitTest
public class ProviderStubContractTest
{
	private static final ObjectMapper JSON = new ObjectMapper();
	/** Normal calls: generous, so a slow CI machine does not fail them. */
	private static final Duration TIMEOUT = Duration.ofMillis(1_000);
	/** Only where the timeout profile (a 1500 ms stall) is exercised. */
	private static final Duration SHORT_TIMEOUT = Duration.ofMillis(300);
	private static final ProviderErrorClassifier CLASSIFIER = new ProviderErrorClassifier();

	private StubServer stub;

	@Before
	public void setUp()
	{
		LoopbackGuard.reset();
	}

	@After
	public void tearDown()
	{
		if (stub != null)
		{
			stub.close();
		}
		assertTrue("Non-loopback call attempted: " + LoopbackGuard.violations(), LoopbackGuard.violations().isEmpty());
	}

	private HttpResponse<String> call(final String provider, final String profile, final String method, final String path,
			final String body) throws Exception
	{
		return call(provider, profile, method, path, body, "timeout".equals(profile) ? SHORT_TIMEOUT : TIMEOUT);
	}

	private HttpResponse<String> call(final String provider, final String profile, final String method, final String path,
			final String body, final Duration timeout) throws Exception
	{
		if (stub == null)
		{
			stub = StubServer.start(provider);
		}
		return LoopbackGuard.send(method, stub.baseUrl() + path, Map.of(StubServer.PROFILE_HEADER, profile,
				"Content-Type", "application/json"), body, timeout);
	}

	private ProviderError classify(final Provider provider, final HttpResponse<String> response)
	{
		return CLASSIFIER.classify(provider, response.statusCode(), response.headers().map(), response.body());
	}

	private void assertProfiles(final String provider, final Provider enumValue, final String method, final String path,
			final String body) throws Exception
	{
		assertEquals(401, call(provider, "401", method, path, body).statusCode());
		assertEquals("PROVIDER_UNAUTHORISED", classify(enumValue, call(provider, "401", method, path, body)).code().name());
		assertEquals("PROVIDER_FORBIDDEN", classify(enumValue, call(provider, "403", method, path, body)).code().name());
		assertEquals("PROVIDER_VALIDATION", classify(enumValue, call(provider, "422", method, path, body)).code().name());
		assertEquals("PROVIDER_REJECTED", classify(enumValue, call(provider, "500", method, path, body)).code().name());

		final HttpResponse<String> limited = call(provider, "429", method, path, body);
		final ProviderError error = classify(enumValue, limited);
		assertEquals("PROVIDER_RATE_LIMITED", error.code().name());
		assertEquals("2", error.retryAfter());

		final Throwable timeout = assertThrows(IOException.class, () -> call(provider, "timeout", method, path, body));
		assertTrue("A stalled answer is a timeout, got " + timeout, timeout instanceof HttpTimeoutException);
	}

	// --- Checkout v71 ----------------------------------------------------------------------------------

	@Test
	public void checkoutPaymentMethodsSuccess() throws Exception
	{
		final HttpResponse<String> response = call("checkout", "success", "POST", "/v71/paymentMethods", "{}");
		assertEquals(200, response.statusCode());
		final JsonNode body = JSON.readTree(response.body());
		assertEquals("scheme", body.path("paymentMethods").get(0).path("type").asText());
	}

	@Test
	public void checkoutAnswersEveryErrorProfile() throws Exception
	{
		assertProfiles("checkout", Provider.ADYEN, "POST", "/v71/paymentMethods", "{}");
	}

	// --- Recurly ---------------------------------------------------------------------------------------

	@Test
	public void recurlyAccountAndSubscriptionSuccess() throws Exception
	{
		assertEquals("stub-account",
				JSON.readTree(call("recurly", "success", "GET", "/accounts/code-stub-account", null).body()).path("code").asText());
		assertEquals("active",
				JSON.readTree(call("recurly", "success", "GET", "/subscriptions/stub-subscription-id", null).body()).path("state").asText());
	}

	@Test
	public void recurlyAnswersEveryErrorProfile() throws Exception
	{
		assertProfiles("recurly", Provider.RECURLY, "GET", "/accounts/code-stub-account", null);
	}

	// --- Chargebee -------------------------------------------------------------------------------------

	@Test
	public void chargebeeCustomerAndSubscriptionSuccess() throws Exception
	{
		assertEquals("stub-customer", JSON.readTree(call("chargebee", "success", "GET", "/api/v2/customers/stub-customer", null).body())
				.path("customer").path("id").asText());
		assertEquals("active", JSON.readTree(call("chargebee", "success", "GET", "/api/v2/subscriptions/stub-subscription", null).body())
				.path("subscription").path("status").asText());
	}

	@Test
	public void chargebeeAnswersEveryErrorProfile() throws Exception
	{
		assertProfiles("chargebee", Provider.CHARGEBEE, "GET", "/api/v2/customers/stub-customer", null);
	}

	// --- the stub server itself ------------------------------------------------------------------------

	@Test
	public void anUnmappedRequestIsA404WithTheMethodAndPath() throws Exception
	{
		final HttpResponse<String> response = call("checkout", "success", "GET", "/nothing/here", null);
		assertEquals(404, response.statusCode());
		assertTrue(response.body().contains("/nothing/here"));
	}

	@Test
	public void theServerProfileAppliesWhenTheRequestNamesNone() throws Exception
	{
		stub = StubServer.start("recurly");
		stub.profile("403");
		final HttpResponse<String> response = LoopbackGuard.send("GET", stub.baseUrl() + "/accounts/x", Map.of(), null, TIMEOUT);
		assertEquals(403, response.statusCode());
		// A header on the request wins over the server's profile.
		assertEquals(200, LoopbackGuard.send("GET", stub.baseUrl() + "/accounts/x",
				Map.of(StubServer.PROFILE_HEADER, "success"), null, TIMEOUT).statusCode());
	}

	@Test
	public void theStubIsBoundToTheLoopbackInterface()
	{
		stub = StubServer.start("management");
		assertTrue(stub.baseUrl().startsWith("http://127.0.0.1:"));
	}

	// --- the loopback guard ----------------------------------------------------------------------------

	@Test
	public void theGuardRefusesAnyNonLoopbackHostAndRecordsIt() throws Exception
	{
		assertThrows(LoopbackGuard.Refused.class, () -> LoopbackGuard.send("GET", "https://management-test.adyen.com/v3/me", Map.of(), null, TIMEOUT));
		assertThrows(LoopbackGuard.Refused.class, () -> LoopbackGuard.send("GET", "http://192.0.2.1/x", Map.of(), null, TIMEOUT));
		assertEquals(2, LoopbackGuard.violations().size());
		assertFalse(LoopbackGuard.isLoopback(java.net.URI.create("https://localhost.evil.example/")));
		LoopbackGuard.reset();
	}
}
