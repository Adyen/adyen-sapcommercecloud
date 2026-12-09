package com.adyen.cockpit.setup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.ConnectException;
import java.net.UnknownHostException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.apache.logging.log4j.core.config.Property;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.http.HttpMethod;
import org.springframework.web.client.RestTemplate;

import com.adyen.cockpit.api.ErrorCode;
import com.adyen.cockpit.setup.ManagementApiClient.Failure;
import com.adyen.cockpit.setup.ManagementApiClient.Response;
import com.adyen.cockpit.stubs.LoopbackGuard;
import com.adyen.cockpit.stubs.StubServer;

import de.hybris.bootstrap.annotations.UnitTest;
import de.hybris.platform.store.BaseStoreModel;

/**
 * The Management API client against the Management v3 stub: success and every error profile, each mapped to
 * its cockpit error code. The client is built by the production constructor (so its connect and read
 * timeouts are the production factory's) with a loopback guard wrapped around the request factory, and with
 * a sleeper that records instead of sleeping.
 */
@UnitTest
public class ManagementApiStubContractTest
{
	/** Obviously fake. It is sent as X-API-Key and must never reach a log line. */
	private static final String KEY = "AQE-fake-key-for-contract-tests-0123456789";
	/** Normal calls. */
	private static final int READ_TIMEOUT_MS = 1_000;
	/** Only where the timeout profile (a 1500 ms stall) is exercised. */
	private static final int SHORT_READ_TIMEOUT_MS = 300;

	private final List<String> logLines = new CopyOnWriteArrayList<>();
	private final List<Long> sleeps = new CopyOnWriteArrayList<>();

	private StubServer stub;
	private ManagementApiClient client;

	@Before
	public void setUp()
	{
		LoopbackGuard.reset();
		stub = StubServer.start("management");
		client = newClient(READ_TIMEOUT_MS);
	}

	@After
	public void tearDown()
	{
		// A failed StubServer.start leaves no stub: that failure must be the one reported.
		if (client != null)
		{
			client.destroy();
		}
		if (stub != null)
		{
			stub.close();
		}
		// Every test, not only the dedicated one, proves that nothing it did leaked the key or left loopback.
		assertTrue("Non-loopback call attempted: " + LoopbackGuard.violations(), LoopbackGuard.violations().isEmpty());
		assertNoLeak();
	}

	/**
	 * Every line the client wrote through its {@code logLine} hook is free of the key. That is all this proves
	 * at runtime; that {@code logLine} is the only place the client logs is proven by
	 * {@link #theClientLogsOnlyThroughLogLine()}.
	 */
	private void assertNoLeak()
	{
		for (final String line : logLines)
		{
			assertFalse("Log line leaks the key: " + line, line.contains(KEY));
		}
	}

	private void useShortTimeouts()
	{
		client.destroy();
		client = newClient(SHORT_READ_TIMEOUT_MS);
	}

	/** A client pointed at the stub through the store-bound API: only the endpoint resolution is replaced. */
	private ManagementApiClient newClient(final int readTimeoutMs)
	{
		final ManagementApiClient created = new ManagementApiClient(1_000, readTimeoutMs, LoopbackGuard::wrap)
		{
			@Override
			public String endpointFor(final BaseStoreModel store)
			{
				return stub.baseUrl() + "/v3";
			}

			@Override
			protected void logLine(final boolean warn, final String pattern, final Object... args)
			{
				logLines.add(org.slf4j.helpers.MessageFormatter.arrayFormat(pattern, args).getMessage());
				super.logLine(warn, pattern, args);
			}
		};
		created.setSleeper(sleeps::add);
		return created;
	}

	private BaseStoreModel store(final String key)
	{
		final BaseStoreModel store = mock(BaseStoreModel.class);
		when(store.getUid()).thenReturn("electronics");
		when(store.getAdyenManagementApiKey()).thenReturn(key);
		return store;
	}

	private Response explicit(final HttpMethod method, final String path)
	{
		return client.call(method, stub.baseUrl() + "/v3", path, method == HttpMethod.GET ? null : Map.of("a", "b"), KEY);
	}

	private Response storeBound(final HttpMethod method, final String path)
	{
		final BaseStoreModel store = store(KEY);
		return switch (method.name())
		{
			case "GET" -> client.get(store, path);
			case "POST" -> client.post(store, path, Map.of("a", "b"));
			case "PATCH" -> client.patch(store, path, Map.of("a", "b"));
			default -> client.delete(store, path);
		};
	}

	// --- success ---------------------------------------------------------------------------------------

	@Test
	public void successThroughTheStoreBoundCallSendsTheStoresKey()
	{
		final Response response = client.get(store(KEY), "/me");

		assertTrue(response.ok());
		assertEquals("StubCompany", response.body().get("companyName"));
		assertEquals(KEY, stub.requests().get(0).headers().get("x-api-key"));
	}

	@Test
	public void successThroughTheExplicitCallSendsTheGivenKeyAndNeverReadsAStore()
	{
		final Response response = explicit(HttpMethod.GET, "/merchants?pageSize=100");

		assertTrue(response.ok());
		assertEquals(2, ((List<?>) response.body().get("data")).size());
		assertEquals(KEY, stub.requests().get(0).headers().get("x-api-key"));
		assertEquals("pageSize=100", stub.requests().get(0).query());
	}

	@Test
	public void writeCallsSucceedAgainstTheirMappings()
	{
		assertEquals("CRED-STUB-1", explicit(HttpMethod.POST, "/merchants/StubMerchantA/apiCredentials").body().get("id"));
		assertTrue(explicit(HttpMethod.PATCH, "/merchants/StubMerchantA/webhooks/WH-STUB-1").ok());
		assertTrue(explicit(HttpMethod.DELETE, "/merchants/StubMerchantA/apiCredentials/CRED-STUB-1").ok());
	}

	// --- store-bound key and endpoint ------------------------------------------------------------------

	@Test
	public void aStoreWithoutAKeyFailsNamingTheStoreAndSendsNothing()
	{
		for (final String blank : new String[] { null, "", "   " })
		{
			final Response response = client.get(store(blank), "/me");

			assertEquals(Failure.NO_KEY, response.failure());
			assertEquals(ErrorCode.PROVIDER_MISCONFIGURED, response.error().code());
			assertTrue(response.detail().contains("electronics"));
		}
		assertTrue("No request may be made without a key", stub.requests().isEmpty());
	}

	// --- error profiles --------------------------------------------------------------------------------

	@Test
	public void unauthorisedIsMappedAndNotRetried()
	{
		stub.profile("401");
		final Response response = explicit(HttpMethod.GET, "/me");

		assertEquals(Failure.UNRECOGNISED, response.failure());
		assertEquals(ErrorCode.PROVIDER_UNAUTHORISED, response.error().code());
		assertEquals(1, stub.requests().size());
		assertTrue(sleeps.isEmpty());
	}

	@Test
	public void forbiddenIsMappedAndNotRetried()
	{
		stub.profile("403");
		final Response response = storeBound(HttpMethod.GET, "/me");

		assertEquals(Failure.FORBIDDEN, response.failure());
		assertEquals(ErrorCode.PROVIDER_FORBIDDEN, response.error().code());
		assertEquals(1, stub.requests().size());
	}

	@Test
	public void unprocessableIsValidationAndNotRetried()
	{
		stub.profile("422");
		final Response response = explicit(HttpMethod.GET, "/me");

		assertEquals(Failure.REJECTED, response.failure());
		assertEquals(ErrorCode.PROVIDER_VALIDATION, response.error().code());
		assertEquals(1, stub.requests().size());
	}

	@Test
	public void tooManyRequestsIsRetriedHonouringRetryAfterThenGivesUp()
	{
		stub.profile("429");
		final Response response = explicit(HttpMethod.GET, "/me");

		assertEquals(ErrorCode.PROVIDER_RATE_LIMITED, response.error().code());
		assertEquals("2", response.error().retryAfter());
		assertEquals("Three attempts in total", 3, stub.requests().size());
		assertEquals("The stub says Retry-After: 2, so each wait is 2000 ms", List.of(2000L, 2000L), sleeps);
	}

	@Test
	public void retryAfterLongerThanTheCapIsNotRetriedAndKeepsItsValue()
	{
		client.setMaxRetryAfterMs(1_500);
		stub.profile("429");
		final Response response = explicit(HttpMethod.GET, "/me");

		assertEquals("The stub asks for 2 s, the cap is 1.5 s: no second attempt", 1, stub.requests().size());
		assertTrue(sleeps.isEmpty());
		assertEquals(ErrorCode.PROVIDER_RATE_LIMITED, response.error().code());
		assertEquals("2", response.error().retryAfter());
	}

	@Test
	public void retryAfterWithinTheCapIsHonouredExactly()
	{
		client.setMaxRetryAfterMs(2_000);
		stub.profile("429");
		explicit(HttpMethod.GET, "/me");

		assertEquals(List.of(2000L, 2000L), sleeps);
	}

	/** The clock moves with the (recording) sleeper, so the deadline is measured without sleeping. */
	@Test
	public void noAttemptIsStartedThatWouldPassTheOverallDeadline()
	{
		final AtomicLong now = new AtomicLong(0);
		client.setClock(now::get);
		client.setSleeper(ms ->
		{
			sleeps.add(ms);
			now.addAndGet(ms);
		});
		// Backoff 250 then 500; after the first wait, 250 + 500 + MINIMAL_ATTEMPT_MS (1000) = 1750 > 1700.
		client.setOverallDeadlineMs(1_700);
		stub.profile("500");

		final Response response = explicit(HttpMethod.GET, "/me");

		assertEquals(2, stub.requests().size());
		assertEquals(List.of(250L), sleeps);
		assertEquals(ErrorCode.PROVIDER_REJECTED, response.error().code());
	}

	@Test
	public void theDefaultDeadlineIsFortySeconds()
	{
		assertEquals(40_000, ManagementApiClient.DEFAULT_OVERALL_DEADLINE_MS);
		final AtomicLong now = new AtomicLong(0);
		client.setClock(now::get);
		client.setSleeper(ms ->
		{
			sleeps.add(ms);
			now.addAndGet(ms);
		});
		client.setMaxAttempts(100);
		stub.profile("429"); // Retry-After: 2, so a 2 s wait each time

		explicit(HttpMethod.GET, "/me");

		// Wait n starts at (n-1)*2 s and must satisfy 2n s + 1 s <= 40 s: 19 waits, 20 attempts.
		assertEquals(19, sleeps.size());
		assertEquals(20, stub.requests().size());
	}

	@Test
	public void serverErrorOnAGetIsRetriedWithABackoffThenGivesUp()
	{
		stub.profile("500");
		final Response response = explicit(HttpMethod.GET, "/me");

		assertEquals(ErrorCode.PROVIDER_REJECTED, response.error().code());
		assertEquals(3, stub.requests().size());
		assertEquals(List.of(ManagementApiClient.DEFAULT_BACKOFF_MS, ManagementApiClient.DEFAULT_BACKOFF_MS * 2), sleeps);
	}

	@Test
	public void aTimeoutIsRetriedAndMapsToTimeoutNotToAServerError()
	{
		useShortTimeouts();
		stub.profile("timeout");
		final Response response = explicit(HttpMethod.GET, "/me");

		assertEquals(Failure.UNREACHABLE, response.failure());
		assertEquals(ErrorCode.PROVIDER_TIMEOUT, response.error().code());
		assertNull(response.error().status());
		assertEquals(3, stub.requests().size());
	}

	/** Spring raises UnknownHttpStatusCodeException for 599: the real status must survive and the GET is retried. */
	@Test
	public void anUnknownServerStatusKeepsItsCodeAndIsRetriedOnAGet()
	{
		stub.profile("599");
		final Response response = explicit(HttpMethod.GET, "/me");

		assertEquals(599, response.status());
		assertEquals(Integer.valueOf(599), response.error().status());
		assertEquals(ErrorCode.PROVIDER_REJECTED, response.error().code());
		assertEquals(Failure.REJECTED, response.failure());
		assertEquals(3, stub.requests().size());
	}

	@Test
	public void anUnknownServerStatusOnAWriteIsSentOnce()
	{
		stub.profile("599");
		final Response response = explicit(HttpMethod.POST, "/merchants/StubMerchantA/webhooks");

		assertEquals(599, response.status());
		assertEquals(1, stub.requests().size());
	}

	// --- transport failures -----------------------------------------------------------------------------

	@Test
	public void aRefusedConnectionIsRetried()
	{
		final String closed = stub.baseUrl();
		stub.close(); // nothing listens on the port any more
		final Response response = client.call(HttpMethod.GET, closed + "/v3", "/me", null, KEY);

		assertEquals(Failure.UNREACHABLE, response.failure());
		assertEquals(ErrorCode.PROVIDER_UNREACHABLE, response.error().code());
		assertEquals("Retried up to the maximum", 2, sleeps.size());
	}

	/** A factory that fails every request with the given exception, counting the attempts. */
	private ManagementApiClient failingWith(final IOException failure, final AtomicLong attempts)
	{
		final ManagementApiClient failing = new ManagementApiClient(new RestTemplate((uri, method) ->
		{
			attempts.incrementAndGet();
			throw failure;
		}));
		failing.setSleeper(sleeps::add);
		return failing;
	}

	@Test
	public void changelessTransportFailuresAreNotRetriedButTransientOnesAre()
	{
		final ConnectException sslBehindAConnectException = new ConnectException("wrapper");
		sslBehindAConnectException.initCause(new javax.net.ssl.SSLException("bad cert"));
		final IOException[] permanent = { new UnknownHostException("management-test.adyen.com"),
				new javax.net.ssl.SSLHandshakeException("PKIX path building failed"), sslBehindAConnectException };
		for (final IOException failure : permanent)
		{
			final AtomicLong attempts = new AtomicLong();
			final Response response = failingWith(failure, attempts).get(ManagementApiClient.Environment.TEST, "/me", KEY);

			assertEquals(failure.toString(), 1, attempts.get());
			assertEquals(Failure.UNREACHABLE, response.failure());
		}
		assertTrue(sleeps.isEmpty());

		final IOException[] transient_ = { new ConnectException("Connection refused"),
				new java.net.SocketException("Connection reset"), new java.net.SocketTimeoutException("Read timed out"),
				new java.net.http.HttpConnectTimeoutException("connect timed out") };
		for (final IOException failure : transient_)
		{
			final AtomicLong attempts = new AtomicLong();
			failingWith(failure, attempts).get(ManagementApiClient.Environment.TEST, "/me", KEY);

			assertEquals(failure.toString(), 3, attempts.get());
		}
	}

	@Test
	public void aSuccessAfterAFailureStopsTheRetrying()
	{
		stub.profile("500");
		final ManagementApiClient flaky = new ManagementApiClient(1_000, READ_TIMEOUT_MS, LoopbackGuard::wrap)
		{
			@Override
			protected Response exchange(final String url, final HttpMethod method, final Object body, final String apiKey)
			{
				stub.profile(stub.requests().size() < 1 ? "500" : "success");
				return super.exchange(url, method, body, apiKey);
			}
		};
		flaky.setSleeper(sleeps::add);
		try
		{
			assertFlaky(flaky);
		}
		finally
		{
			flaky.destroy();
		}
	}

	private void assertFlaky(final ManagementApiClient flaky)
	{
		final Response response = flaky.call(HttpMethod.GET, stub.baseUrl() + "/v3", "/me", null, KEY);

		assertTrue(response.ok());
		assertEquals(2, stub.requests().size());
		assertEquals(1, sleeps.size());
	}

	@Test
	public void noErrorProfileEverMapsToAnInternalError()
	{
		useShortTimeouts();
		for (final String profile : new String[] { "401", "403", "422", "429", "500", "599", "timeout" })
		{
			stub.profile(profile);
			final Response response = explicit(HttpMethod.GET, "/me");
			assertNotEquals(profile, ErrorCode.INTERNAL_ERROR, response.error().code());
			assertNotEquals(profile, 500, response.error().code().status());
		}
	}

	// --- no retry for writes ---------------------------------------------------------------------------

	@Test
	public void postPatchAndDeleteAreSentExactlyOnceOnServerErrorRateLimitAndTimeout()
	{
		useShortTimeouts();
		final String[][] writes = { { "POST", "/merchants/StubMerchantA/webhooks" },
				{ "PATCH", "/merchants/StubMerchantA/webhooks/WH-STUB-1" },
				{ "DELETE", "/merchants/StubMerchantA/apiCredentials/CRED-STUB-1" } };
		for (final String profile : new String[] { "500", "429", "timeout" })
		{
			for (final String[] write : writes)
			{
				stub.profile(profile);
				final int before = stub.requests().size();
				final Response response = explicit(HttpMethod.valueOf(write[0]), write[1]);

				assertFalse(response.ok());
				assertEquals(write[0] + " under " + profile + " must be sent once", before + 1, stub.requests().size());
			}
		}
		assertTrue("A write is never retried, so nothing sleeps", sleeps.isEmpty());
	}

	@Test
	public void storeBoundWritesAreSentOnceToo()
	{
		stub.profile("500");
		storeBound(HttpMethod.POST, "/merchants/StubMerchantA/webhooks");
		storeBound(HttpMethod.PATCH, "/merchants/StubMerchantA/webhooks/WH-STUB-1");
		storeBound(HttpMethod.DELETE, "/merchants/StubMerchantA/apiCredentials/CRED-STUB-1");

		assertEquals(3, stub.requests().size());
	}

	// --- timeouts --------------------------------------------------------------------------------------

	/** Fails if the production constructor stops giving the JDK client its connect timeout. */
	@Test
	public void theProductionConstructorSetsTheConnectTimeout()
	{
		final ManagementApiClient built = new ManagementApiClient(1234, 5678, LoopbackGuard::wrap);
		try
		{
			assertEquals(Optional.of(Duration.ofMillis(1234)), built.httpClient().connectTimeout());
		}
		finally
		{
			built.destroy();
		}
		final ManagementApiClient defaults = new ManagementApiClient();
		try
		{
			assertEquals(Optional.of(Duration.ofMillis(ManagementApiClient.DEFAULT_CONNECT_TIMEOUT_MS)),
					defaults.httpClient().connectTimeout());
		}
		finally
		{
			defaults.destroy();
		}
	}

	/**
	 * Fails if the production constructor stops setting the read timeout: the stub holds its answer back for
	 * 1500 ms, so without a 300 ms read timeout the call would succeed.
	 */
	@Test
	public void theProductionConstructorSetsTheReadTimeout()
	{
		useShortTimeouts();
		client.setMaxAttempts(1);
		stub.profile("timeout");

		final Response response = explicit(HttpMethod.GET, "/me");

		assertFalse("The stalled answer must not be waited for", response.ok());
		assertEquals(ErrorCode.PROVIDER_TIMEOUT, response.error().code());
	}

	/** The client built for the request factory is the one {@code destroy()} closes. */
	@Test
	public void destroyClosesTheClientTheFactoryUses()
	{
		final ManagementApiClient built = new ManagementApiClient(1_000, 1_000, LoopbackGuard::wrap);
		final java.net.http.HttpClient http = built.httpClient();
		assertFalse(http.isTerminated());

		built.destroy();

		assertTrue(http.isTerminated());
	}

	// --- Retry-After parsing ---------------------------------------------------------------------------

	@Test
	public void retryAfterAcceptsSecondsAndHttpDates()
	{
		final ZonedDateTime now = ZonedDateTime.of(2026, 12, 2, 10, 0, 0, 0, ZoneOffset.UTC);
		client.setClock(() -> now.toInstant().toEpochMilli());

		assertEquals(7000, client.parseRetryAfterMs("7"));
		assertEquals(3000, client.parseRetryAfterMs(DateTimeFormatter.RFC_1123_DATE_TIME.format(now.plusSeconds(3))));
		assertEquals("A date in the past means no wait", 0,
				client.parseRetryAfterMs(DateTimeFormatter.RFC_1123_DATE_TIME.format(now.minusSeconds(60))));
		assertEquals(-1, client.parseRetryAfterMs("soon"));
		assertEquals(-1, client.parseRetryAfterMs(null));
	}

	// --- logs ------------------------------------------------------------------------------------------

	/**
	 * Proves: across every method and profile, store-bound and explicit, no line the client passed to its
	 * {@code logLine} hook contains the key, and the hook is live (known lines are in the capture). Does not
	 * prove, by itself, that nothing else logs: {@link #theClientLogsOnlyThroughLogLine()} does. There is no
	 * System.out/err capture: log4j2's console appender keeps its original stream, so such a capture would see
	 * nothing and prove nothing. Logging by Spring and other libraries below the client is checked by
	 * {@link #noLog4jEventContainsTheKeyAcrossEveryScenario()}, which runs only under the platform.
	 */
	@Test
	public void noLineThroughLogLineContainsTheKeyAcrossEveryScenario()
	{
		runEveryScenario();
		assertTrue(logLines.size() > 20);
		assertNoLeak();
	}

	/**
	 * Proves: with every log4j logger opened to ALL, no event that reached log4j during every scenario (its
	 * message, logger name or stack trace) contains the key. That covers Spring's RestTemplate and anything else
	 * that logs through log4j2, commons-logging or SLF4J, not only the client's own {@code logLine}.
	 * <p>
	 * Runs only where log4j-core is the logging backend, that is under the platform ({@code ant unittests},
	 * CI). A standalone runner without the platform has to force log4j's SimpleLoggerContextFactory,
	 * which has no appenders to attach to, so there the test is skipped, not passed. Logging by the JDK
	 * HttpClient through java.util.logging is not captured; it is off unless {@code jdk.httpclient.HttpClient.log}
	 * is set.
	 */
	@Test
	public void noLog4jEventContainsTheKeyAcrossEveryScenario()
	{
		assumeTrue("log4j-core is not the logging backend (standalone runner); runs under the platform",
				LogManager.getContext(false) instanceof LoggerContext);
		final List<String> events = new CopyOnWriteArrayList<>();
		try (Log4jCapture capture = Log4jCapture.attach(events::add))
		{
			runEveryScenario();
			// A failure below the client, so that exception messages and stack traces reach the capture too.
			client.call(HttpMethod.GET, "http://127.0.0.1:1/v3", "/me", null, KEY);
		}
		assertTrue("The capture must see the client's own known line: " + events,
				events.stream().anyMatch(event -> event.contains("Adyen answered 401 to GET /v3/me.")));
		for (final String event : events)
		{
			assertFalse("Log event leaks the key: " + event, event.contains(KEY));
		}
	}

	/** Every method against every profile, store-bound and explicit, plus the known-line checks of the capture. */
	private void runEveryScenario()
	{
		useShortTimeouts();
		stub.profile("401");
		explicit(HttpMethod.GET, "/me");
		assertTrue("The capture must see the client's known outcome line: " + logLines,
				logLines.contains("Adyen answered 401 to GET /v3/me."));

		client.get(store(null), "/me");
		assertTrue("The no-key line names the store: " + logLines,
				logLines.contains("Base store 'electronics' has no Management API key configured."));

		final List<HttpMethod> methods = new ArrayList<>(List.of(HttpMethod.GET, HttpMethod.POST, HttpMethod.PATCH, HttpMethod.DELETE));
		for (final String profile : new String[] { "success", "401", "403", "422", "429", "500", "599", "timeout" })
		{
			stub.profile(profile);
			for (final HttpMethod method : methods)
			{
				explicit(method, "/merchants/StubMerchantA/webhooks/WH-STUB-1");
				storeBound(method, "/merchants/StubMerchantA/webhooks/WH-STUB-1");
			}
		}
	}

	/**
	 * An appender attached to the root and to every configured logger, with every one of them opened to ALL
	 * (a logger configured at INFO, or not additive, would otherwise keep DEBUG events from the root). Closing it
	 * detaches the appender and restores every level.
	 */
	private static final class Log4jCapture implements AutoCloseable
	{
		private final LoggerContext context;
		private final AbstractAppender appender;
		private final Map<LoggerConfig, Level> previousLevels = new LinkedHashMap<>();

		private Log4jCapture(final LoggerContext context, final AbstractAppender appender)
		{
			this.context = context;
			this.appender = appender;
		}

		static Log4jCapture attach(final Consumer<String> sink)
		{
			final LoggerContext context = (LoggerContext) LogManager.getContext(false);
			final AbstractAppender appender = new AbstractAppender("cockpitKeyLeakCapture", null, null, true, Property.EMPTY_ARRAY)
			{
				@Override
				public void append(final LogEvent event)
				{
					final StringBuilder text = new StringBuilder(event.getLoggerName()).append(' ')
							.append(event.getMessage().getFormattedMessage());
					if (event.getThrown() != null)
					{
						final StringWriter trace = new StringWriter();
						event.getThrown().printStackTrace(new PrintWriter(trace));
						text.append('\n').append(trace);
					}
					sink.accept(text.toString());
				}
			};
			appender.start();
			final Log4jCapture capture = new Log4jCapture(context, appender);
			final Configuration configuration = context.getConfiguration();
			final List<LoggerConfig> loggers = new ArrayList<>(configuration.getLoggers().values());
			if (!loggers.contains(configuration.getRootLogger()))
			{
				loggers.add(configuration.getRootLogger());
			}
			for (final LoggerConfig logger : loggers)
			{
				capture.previousLevels.put(logger, logger.getLevel());
				logger.addAppender(appender, Level.ALL, null);
				logger.setLevel(Level.ALL);
			}
			context.updateLoggers();
			return capture;
		}

		@Override
		public void close()
		{
			for (final Map.Entry<LoggerConfig, Level> entry : previousLevels.entrySet())
			{
				entry.getKey().removeAppender(appender.getName());
				entry.getKey().setLevel(entry.getValue());
			}
			context.updateLoggers();
			appender.stop();
		}
	}

	/**
	 * Source-level: every {@code LOG.} call in ManagementApiClient.java sits inside the {@code logLine} method,
	 * and nothing prints to System.out/err or a stack trace. Together with the capture in
	 * {@link #noLineThroughLogLineContainsTheKeyAcrossEveryScenario()} this is what makes the "no key in any
	 * log line" claim hold for this class. A new LOG call outside logLine fails this test.
	 */
	@Test
	public void theClientLogsOnlyThroughLogLine() throws IOException
	{
		final Path file = StubServer.extensionDirectory().resolve("src/com/adyen/cockpit/setup/ManagementApiClient.java");
		final String source = Files.readString(file);
		final int methodAt = source.indexOf("protected void logLine(");
		assertTrue("logLine not found in " + file, methodAt > 0);
		final int open = source.indexOf('{', source.indexOf(')', methodAt));
		int depth = 0;
		int close = -1;
		for (int i = open; i < source.length(); i++)
		{
			if (source.charAt(i) == '{')
			{
				depth++;
			}
			else if (source.charAt(i) == '}' && --depth == 0)
			{
				close = i;
				break;
			}
		}
		assertTrue("end of logLine not found", close > open);

		final Matcher logCalls = Pattern.compile("\\bLOG\\s*\\.").matcher(source);
		int found = 0;
		while (logCalls.find())
		{
			found++;
			assertTrue("LOG call outside logLine at offset " + logCalls.start(), logCalls.start() > open && logCalls.start() < close);
		}
		assertTrue("The check must see the LOG calls inside logLine", found >= 2);
		for (final String forbidden : new String[] { "System.out", "System.err", "printStackTrace", "java.util.logging" })
		{
			assertFalse(forbidden + " in ManagementApiClient", source.contains(forbidden));
		}
	}

	// --- the loopback guard ----------------------------------------------------------------------------

	/**
	 * Proves the guard fails closed: the client's real store-bound endpoint is refused, recorded once, mapped
	 * as misconfigured and never retried.
	 */
	@Test
	public void theGuardBlocksTheRealAdyenEndpointsOnceWithoutRetry()
	{
		final ManagementApiClient real = new ManagementApiClient(500, 500, LoopbackGuard::wrap);
		real.setSleeper(sleeps::add);
		final BaseStoreModel store = store(KEY);
		when(store.getAdyenTestMode()).thenReturn(Boolean.TRUE);

		final Response response;
		try
		{
			response = real.get(store, "/me");
		}
		finally
		{
			real.destroy();
		}

		assertEquals(Failure.MISCONFIGURED, response.failure());
		assertEquals(List.of("https://management-test.adyen.com"), LoopbackGuard.violations());
		assertTrue("A refusal is not retried", sleeps.isEmpty());
		assertTrue("Nothing reached the stub either", stub.requests().isEmpty());
		LoopbackGuard.reset();
	}
}
