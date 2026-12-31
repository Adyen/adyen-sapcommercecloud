package com.adyen.cockpit.setup;

import com.adyen.cockpit.access.CockpitStoreMode;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Map;
import java.util.Objects;
import java.util.function.LongSupplier;
import java.util.function.UnaryOperator;

import javax.net.ssl.SSLException;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.helpers.MessageFormatter;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpRequest;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestTemplate;

import com.adyen.cockpit.api.ErrorCode;
import com.adyen.cockpit.api.provider.Provider;
import com.adyen.cockpit.api.provider.ProviderError;
import com.adyen.cockpit.api.provider.ProviderErrorClassifier;

import de.hybris.platform.store.BaseStoreModel;

/**
 * The Adyen Management API as the cockpit uses it: one store's key, against the environment that store
 * is in.
 *
 * <p>Refusals come back as a {@link Failure} rather than an exception. A 401 and a 403 mean different
 * things to a merchant - the key is not recognised, versus the key lacks a permission - and collapsing
 * them sends people looking for the wrong fix.</p>
 *
 * <p>Two entry points. The store-bound calls ({@code get(store, path)} and the like) take both the key and
 * the endpoint from the base store, and fail with {@link Failure#NO_KEY} when the store has no key: there
 * is no global key and no global endpoint to fall back to. The explicit calls ({@code get(environment, path,
 * key)}) are for the setup wizard, which checks a key that is not stored yet; they never read the store.</p>
 *
 * <p>Every call has a connect and a read timeout. A GET that times out, cannot connect (refused, reset), or
 * gets a 5xx or a 429 is tried again a bounded number of times, waiting as long as {@code Retry-After} says.
 * POST, PATCH and DELETE are never repeated: a repeated POST can create a second credential or webhook.</p>
 *
 * <p>Retry rules for a GET:</p>
 * <ul>
 * <li>Retried: connect and read timeouts, a refused or reset connection, 5xx (including a status Spring does
 * not know, such as 599) and 429.</li>
 * <li>Not retried, because a repeat cannot change the outcome: an unknown host, a TLS/SSL failure, a URI or
 * scheme problem (and a guard that refuses the target), 401, 403, 404 and 422.</li>
 * <li>Not retried when {@code Retry-After} asks for longer than {@code maxRetryAfterMs}: the 429/503 is
 * returned at once and its {@link ProviderError#retryAfter()} keeps the advised value.</li>
 * <li>Overall deadline: {@link #DEFAULT_OVERALL_DEADLINE_MS} (40 s, {@link #setOverallDeadlineMs}) counted
 * from the first attempt. No further attempt (and no sleep) is started when the wait plus a minimal attempt
 * ({@link #MINIMAL_ATTEMPT_MS}) would pass the deadline; the last failure is returned. The default keeps a
 * GET inside a Backoffice request thread's patience and well under a typical 60 s proxy timeout. The deadline
 * bounds the start of attempts: an attempt already running can still last up to the read timeout, unless the
 * caller set its own deadline ({@link #get(BaseStoreModel, String, long)}).</li>
 * </ul>
 */
public class ManagementApiClient implements DisposableBean
{
	private static final Logger LOG = LoggerFactory.getLogger(ManagementApiClient.class);

	public static final String TEST_ENDPOINT = "https://management-test.adyen.com/v3";
	public static final String LIVE_ENDPOINT = "https://management-live.adyen.com/v3";

	/** Used where no instance is at hand (the static fake-failure builder of {@link Response}). */
	private static final ProviderErrorClassifier DEFAULT_CLASSIFIER = new ProviderErrorClassifier();

	private static final String X_API_KEY = "X-API-Key";
	public static final int DEFAULT_CONNECT_TIMEOUT_MS = 10_000;
	public static final int DEFAULT_READ_TIMEOUT_MS = 30_000;
	public static final int DEFAULT_MAX_ATTEMPTS = 3;
	public static final long DEFAULT_MAX_RETRY_AFTER_MS = 5_000;
	public static final long DEFAULT_BACKOFF_MS = 250;
	/** Total time a GET may spend across all attempts and waits before no new attempt is started. */
	public static final long DEFAULT_OVERALL_DEADLINE_MS = 40_000;
	/** The least time worth starting another attempt for; the wait plus this must fit in the deadline. */
	public static final long MINIMAL_ATTEMPT_MS = 1_000;

	/** The Management API's two environments. Keys do not cross between them. */
	public enum Environment
	{
		TEST(TEST_ENDPOINT),
		LIVE(LIVE_ENDPOINT);

		private final String endpoint;

		Environment(final String endpoint)
		{
			this.endpoint = endpoint;
		}

		public String endpoint()
		{
			return endpoint;
		}

		/**
		 * A store in test mode talks to test and a live store to live. A store with no mode is live, as in
		 * adyenv6core, which sends its payments to live (see {@link CockpitStoreMode}).
		 */
		public static Environment of(final BaseStoreModel store)
		{
			return CockpitStoreMode.isTest(Objects.requireNonNull(store, "store")) ? TEST : LIVE;
		}
	}

	/** Waits between attempts. Injectable so tests do not sleep for real. */
	@FunctionalInterface
	public interface Sleeper
	{
		void sleep(long millis) throws InterruptedException;
	}

	public enum Failure
	{
		/** 401: Adyen does not know this key in this environment. */
		UNRECOGNISED,
		/** 403: the key is known but lacks the role this call needs. */
		FORBIDDEN,
		/** Any other status Adyen answered with. */
		REJECTED,
		/** No answer at all: DNS, TLS, timeout. */
		UNREACHABLE,
		/** The configured endpoint is not a usable URL. */
		MISCONFIGURED,
		/** The base store has no Management API key; nothing was sent. */
		NO_KEY
	}

	/**
	 * What Adyen answered. Exactly one of body and failure is set. {@code error} is the same failure in the
	 * API core's vocabulary (null on success): {@code failure} is what the store setup page shows, {@code
	 * error} is what later routes surface as a provider error. {@code detail} is a short English sentence for
	 * failures raised before any request (a store with no key); it never carries a key or provider text.
	 * {@code permanent} marks a transport failure a repeat cannot change (unknown host, TLS); it is never
	 * retried.
	 */
	public record Response(Map<String, Object> body, Failure failure, int status, ProviderError error, String detail,
			boolean permanent)
	{
		public Response(final Map<String, Object> body, final Failure failure, final int status, final ProviderError error)
		{
			this(body, failure, status, error, null, false);
		}

		public Response(final Map<String, Object> body, final Failure failure, final int status, final ProviderError error,
				final String detail)
		{
			this(body, failure, status, error, detail, false);
		}

		public boolean ok()
		{
			return failure == null;
		}

		static Response of(final Map<String, Object> body)
		{
			return new Response(body == null ? Map.of() : body, null, 200, null);
		}

		static Response failed(final Failure failure, final int status)
		{
			return new Response(Map.of(), failure, status, derive(failure, status));
		}

		/** For a failure built without a provider answer in hand (tests, fakes): the error its status implies. */
		private static ProviderError derive(final Failure failure, final int status)
		{
			final Integer httpStatus = status > 0 ? status : null;
			return switch (failure)
			{
				case UNRECOGNISED -> new ProviderError(ErrorCode.PROVIDER_UNAUTHORISED, Provider.ADYEN, httpStatus, null);
				case FORBIDDEN -> new ProviderError(ErrorCode.PROVIDER_FORBIDDEN, Provider.ADYEN, httpStatus, null);
				case UNREACHABLE -> new ProviderError(ErrorCode.PROVIDER_UNREACHABLE, Provider.ADYEN, null, null);
				case MISCONFIGURED, NO_KEY -> new ProviderError(ErrorCode.PROVIDER_MISCONFIGURED, Provider.ADYEN, null, null);
				case REJECTED -> httpStatus == null
						? new ProviderError(ErrorCode.PROVIDER_REJECTED, Provider.ADYEN, null, null)
						: DEFAULT_CLASSIFIER.classify(Provider.ADYEN, httpStatus, null, null);
			};
		}
	}

	private ProviderErrorClassifier classifier = new ProviderErrorClassifier();
	private final RestTemplate restTemplate;
	/** The JDK client behind the production factory, closed on {@link #destroy()}; null when a template was injected. */
	private final HttpClient httpClient;
	private final int readTimeoutMs;
	/** Set only while an attempt with its own time limit runs. */
	private final ThreadLocal<Long> attemptTimeoutMs = new ThreadLocal<>();
	private long overallDeadlineMs = DEFAULT_OVERALL_DEADLINE_MS;
	private int maxAttempts = DEFAULT_MAX_ATTEMPTS;
	private long maxRetryAfterMs = DEFAULT_MAX_RETRY_AFTER_MS;
	private long backoffMs = DEFAULT_BACKOFF_MS;
	private Sleeper sleeper = Thread::sleep;
	private LongSupplier clock = System::currentTimeMillis;

	public ManagementApiClient()
	{
		this(DEFAULT_CONNECT_TIMEOUT_MS, DEFAULT_READ_TIMEOUT_MS);
	}

	public ManagementApiClient(final int connectTimeoutMs, final int readTimeoutMs)
	{
		this(connectTimeoutMs, readTimeoutMs, UnaryOperator.identity());
	}

	/**
	 * The production constructor with a hook: {@code factoryDecorator} wraps the request factory this
	 * constructor builds (with its connect and read timeouts), so a test can add a loopback guard and still run
	 * on the production factory.
	 */
	public ManagementApiClient(final int connectTimeoutMs, final int readTimeoutMs,
			final UnaryOperator<ClientHttpRequestFactory> factoryDecorator)
	{
		// Without timeouts a stalled Adyen call holds a Backoffice request thread indefinitely.
		// The JDK client rather than HttpURLConnection: the latter cannot send PATCH.
		this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofMillis(connectTimeoutMs)).build();
		this.readTimeoutMs = readTimeoutMs;
		this.restTemplate = new RestTemplate(factoryDecorator.apply(this::createRequest));
	}

	/** For tests: answers come from the given template instead of the network. */
	protected ManagementApiClient(final RestTemplate restTemplate)
	{
		this.restTemplate = restTemplate;
		this.httpClient = null;
		this.readTimeoutMs = DEFAULT_READ_TIMEOUT_MS;
	}

	/** Releases the JDK client's selector thread and connections when the Spring context closes. */
	@Override
	public void destroy()
	{
		if (httpClient != null)
		{
			httpClient.close();
		}
	}

	/** The JDK client the production constructor built (null for an injected template). */
	HttpClient httpClient()
	{
		return httpClient;
	}

	// --- store-bound calls: key and endpoint both come from the store ----------------------------------

	public Response get(final BaseStoreModel store, final String path)
	{
		return forStore(store, HttpMethod.GET, path, null);
	}

	/**
	 * A GET that ends at the caller's deadline or the client's own, whichever is shorter: retries stop there and an
	 * attempt gets no more than the time that is left (at least {@link #MINIMAL_ATTEMPT_MS}).
	 */
	public Response get(final BaseStoreModel store, final String path, final long overallDeadlineMs)
	{
		return forStore(store, HttpMethod.GET, path, null, Math.min(overallDeadlineMs, this.overallDeadlineMs));
	}

	public Response post(final BaseStoreModel store, final String path, final Object body)
	{
		return forStore(store, HttpMethod.POST, path, body);
	}

	public Response patch(final BaseStoreModel store, final String path, final Object body)
	{
		return forStore(store, HttpMethod.PATCH, path, body);
	}

	public Response delete(final BaseStoreModel store, final String path)
	{
		return forStore(store, HttpMethod.DELETE, path, null);
	}

	private Response forStore(final BaseStoreModel store, final HttpMethod method, final String path, final Object body)
	{
		return forStore(store, method, path, body, null);
	}

	/** {@code callerDeadlineMs}: null for the client's own deadline, which does not cut a running attempt. */
	protected Response forStore(final BaseStoreModel store, final HttpMethod method, final String path, final Object body,
			final Long callerDeadlineMs)
	{
		final String key = StringUtils.trimToNull(store.getAdyenManagementApiKey());
		if (key == null)
		{
			// Names the store, never a key. No request is made and nothing else is tried.
			final String detail = "Base store '" + store.getUid() + "' has no Management API key configured.";
			logLine(true, detail);
			return new Response(Map.of(), Failure.NO_KEY, 0,
					new ProviderError(ErrorCode.PROVIDER_MISCONFIGURED, Provider.ADYEN, null, null), detail);
		}
		final String url = endpointFor(store) + path;
		return callerDeadlineMs == null ? execute(url, method, body, key)
				: execute(url, method, body, key, callerDeadlineMs, true);
	}

	/**
	 * The endpoint of the environment the store's test mode names. Override it together with the servlet's
	 * live-store check and the setup service's {@code isTestStore} to read test mode differently.
	 */
	public String endpointFor(final BaseStoreModel store)
	{
		return Environment.of(store).endpoint();
	}

	// --- explicit calls: a given environment and key, the store is not read ----------------------------

	public Response get(final Environment environment, final String path, final String apiKey)
	{
		return execute(environment.endpoint() + path, HttpMethod.GET, null, apiKey);
	}

	public Response post(final Environment environment, final String path, final Object body, final String apiKey)
	{
		return execute(environment.endpoint() + path, HttpMethod.POST, body, apiKey);
	}

	/** Against an explicit base URL such as {@code http://127.0.0.1:port/v3}: for tests and stubs, hence package-private. */
	Response call(final HttpMethod method, final String baseUrl, final String path, final Object body,
			final String apiKey)
	{
		return execute(StringUtils.removeEnd(baseUrl, "/") + path, method, body, apiKey);
	}

	// --- retry ------------------------------------------------------------------------------------------

	/** One call with the retry policy: GET only, bounded in attempts and in total time, honouring Retry-After. */
	protected Response execute(final String url, final HttpMethod method, final Object body, final String apiKey)
	{
		return execute(url, method, body, apiKey, overallDeadlineMs, false);
	}

	protected Response execute(final String url, final HttpMethod method, final Object body, final String apiKey,
			final long deadlineMs, final boolean cutsAttempts)
	{
		final long startedAt = clock.getAsLong();
		int attempt = 1;
		Response response = attempt(url, method, body, apiKey, cutsAttempts ? deadlineMs : readTimeoutMs);
		while (HttpMethod.GET.equals(method) && attempt < maxAttempts && retryable(response))
		{
			final String advisedHeader = response.error() == null ? null : response.error().retryAfter();
			if (parseRetryAfterMs(advisedHeader) > maxRetryAfterMs)
			{
				// The provider wants longer than we are willing to wait: hand the refusal to the caller now.
				logLine(false, "Not retrying GET {}: Retry-After exceeds the {} ms cap.", pathOf(url), maxRetryAfterMs);
				return response;
			}
			final long wait = delayBeforeRetry(response, attempt);
			final long elapsed = clock.getAsLong() - startedAt;
			if (elapsed + wait + MINIMAL_ATTEMPT_MS > deadlineMs)
			{
				logLine(false, "Not retrying GET {}: the {} ms overall deadline would be exceeded.", pathOf(url),
						deadlineMs);
				return response;
			}
			logLine(false, "Retrying GET {} in {} ms (attempt {} of {}).", pathOf(url), wait, attempt + 1, maxAttempts);
			try
			{
				sleeper.sleep(wait);
			}
			catch (final InterruptedException e)
			{
				Thread.currentThread().interrupt();
				return response;
			}
			attempt++;
			response = attempt(url, method, body, apiKey,
					cutsAttempts ? deadlineMs - (clock.getAsLong() - startedAt) : readTimeoutMs);
		}
		return response;
	}

	/** One attempt that may last no longer than {@code timeoutMs} (never more than the read timeout). */
	protected Response attempt(final String url, final HttpMethod method, final Object body, final String apiKey,
			final long timeoutMs)
	{
		attemptTimeoutMs.set(Math.max(MINIMAL_ATTEMPT_MS, timeoutMs));
		try
		{
			return exchange(url, method, body, apiKey);
		}
		finally
		{
			attemptTimeoutMs.remove();
		}
	}

	/** The read timeout, or less when the caller's deadline leaves less for this attempt. */
	protected long currentTimeoutMs()
	{
		final Long limit = attemptTimeoutMs.get();
		return limit == null ? readTimeoutMs : Math.min(limit, readTimeoutMs);
	}

	protected ClientHttpRequest createRequest(final URI uri, final HttpMethod method) throws IOException
	{
		final JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
		factory.setReadTimeout(Duration.ofMillis(currentTimeoutMs()));
		return factory.createRequest(uri, method);
	}

	/** A timeout, a refused connection, a 5xx or a 429. Anything else (401, 403, 404, 422, a bad URL) will not change. */
	protected boolean retryable(final Response response)
	{
		if (response.ok() || response.error() == null || response.permanent())
		{
			return false;
		}
		final ErrorCode code = response.error().code();
		return code == ErrorCode.PROVIDER_TIMEOUT || code == ErrorCode.PROVIDER_UNREACHABLE
				|| response.status() == 429 || response.status() >= 500;
	}

	/** Retry-After (seconds or an HTTP date) capped at the maximum; without one, a growing backoff. */
	protected long delayBeforeRetry(final Response response, final int attempt)
	{
		final long advised = parseRetryAfterMs(response.error() == null ? null : response.error().retryAfter());
		final long wanted = advised >= 0 ? advised : backoffMs * attempt;
		return Math.min(Math.max(0, wanted), maxRetryAfterMs);
	}

	/** Milliseconds the header asks for, or -1 when it is absent or unreadable. */
	protected long parseRetryAfterMs(final String header)
	{
		if (StringUtils.isBlank(header))
		{
			return -1;
		}
		final String value = header.trim();
		if (StringUtils.isNumeric(value))
		{
			try
			{
				return Math.multiplyExact(Long.parseLong(value), 1000L);
			}
			catch (final ArithmeticException | NumberFormatException e)
			{
				return Long.MAX_VALUE;
			}
		}
		try
		{
			final long at = ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli();
			return Math.max(0, at - clock.getAsLong());
		}
		catch (final DateTimeParseException e)
		{
			return -1;
		}
	}

	/**
	 * The one place a request leaves for Adyen. Separated so tests can answer for Adyen. Logs the path
	 * and the outcome only: the request carries a key and Adyen's error body can echo it.
	 */
	@SuppressWarnings("unchecked")
	protected Response exchange(final String url, final HttpMethod method, final Object body, final String apiKey)
	{
		final HttpHeaders headers = new HttpHeaders();
		headers.set(X_API_KEY, apiKey);
		headers.setAccept(java.util.List.of(MediaType.APPLICATION_JSON));
		if (body != null)
		{
			headers.setContentType(MediaType.APPLICATION_JSON);
		}
		final long sentAt = System.nanoTime();
		try
		{
			return Response.of(restTemplate.exchange(url, method, new HttpEntity<>(body, headers), Map.class).getBody());
		}
		catch (final RestClientResponseException e)
		{
			// Also Spring's UnknownHttpStatusCodeException (a status such as 599): the real code is kept.
			final HttpStatusCode status = e.getStatusCode();
			logLine(false, "Adyen answered {} to {} {}.", status.value(), method, pathOf(url));
			ProviderError error = getClassifier().classify(Provider.ADYEN, status.value(), e.getResponseHeaders(),
					e.getResponseBodyAsString());
			if (error.retryAfter() == null && e.getResponseHeaders() != null
					&& StringUtils.isNotBlank(e.getResponseHeaders().getFirst(HttpHeaders.RETRY_AFTER)))
			{
				// A 503 can carry Retry-After too; the retry loop honours it.
				error = new ProviderError(error.code(), error.provider(), error.status(),
						e.getResponseHeaders().getFirst(HttpHeaders.RETRY_AFTER).trim());
			}
			return new Response(Map.of(), failureOf(status.value()), status.value(), error);
		}
		catch (final ResourceAccessException e)
		{
			logLine(true, "Adyen could not be reached for {} {} ({}).", method, pathOf(url), e.getClass().getSimpleName());
			final ProviderError error = getClassifier().classifyTransport(Provider.ADYEN, e);
			// Keep failure and error consistent: a timeout stays UNREACHABLE for the page, a bad URL is MISCONFIGURED.
			return new Response(Map.of(), error.code() == ErrorCode.PROVIDER_MISCONFIGURED ? Failure.MISCONFIGURED
					: Failure.UNREACHABLE, 0, error, null, isPermanentTransportFailure(e));
		}
		catch (final IllegalArgumentException e)
		{
			logLine(true, "The Management API endpoint is not a usable absolute URL.");
			return new Response(Map.of(), Failure.MISCONFIGURED, 0, getClassifier().classifyTransport(Provider.ADYEN, e));
		}
		catch (final RestClientException e)
		{
			if (Duration.ofNanos(System.nanoTime() - sentAt).toMillis() >= currentTimeoutMs())
			{
				// Spring closes a body that is still arriving at the timeout and reports no timeout for it.
				logLine(true, "Adyen did not finish answering {} {} in time.", method, pathOf(url));
				return new Response(Map.of(), Failure.UNREACHABLE, 0,
						new ProviderError(ErrorCode.PROVIDER_TIMEOUT, Provider.ADYEN, null, null));
			}
			logLine(true, "Adyen call {} {} failed ({}).", method, pathOf(url), e.getClass().getSimpleName());
			return Response.failed(Failure.REJECTED, 0);
		}
	}

	/**
	 * A transport failure a repeat cannot change: an unknown host, a TLS/SSL failure, a URI problem. A refused or
	 * reset connection and any timeout are not permanent. (A bad URL or a guard refusing the target surfaces as
	 * an {@link IllegalArgumentException} and is classified as misconfigured, which is never retried.)
	 */
	protected boolean isPermanentTransportFailure(final Throwable failure)
	{
		int depth = 0;
		for (Throwable t = failure; t != null && depth < 16; t = t.getCause() == t ? null : t.getCause(), depth++)
		{
			if (t instanceof UnknownHostException || t instanceof SSLException || t instanceof URISyntaxException
					|| t instanceof java.nio.channels.UnresolvedAddressException)
			{
				return true;
			}
		}
		return false;
	}

	protected Failure failureOf(final int status)
	{
		return switch (status)
		{
			case 401 -> Failure.UNRECOGNISED;
			case 403 -> Failure.FORBIDDEN;
			default -> Failure.REJECTED;
		};
	}

	protected String pathOf(final String url)
	{
		final int versionAt = url.indexOf("/v3");
		return versionAt < 0 ? url : url.substring(versionAt);
	}

	/**
	 * Every line this client logs goes through here, so a test can capture them whatever the logging backend
	 * is. Lines name a path and an outcome; the key is never part of a request path, a status or an exception
	 * class name.
	 */
	protected void logLine(final boolean warn, final String pattern, final Object... args)
	{
		final String line = MessageFormatter.arrayFormat(pattern, args).getMessage();
		if (warn)
		{
			LOG.warn(line);
		}
		else
		{
			LOG.info(line);
		}
	}

	protected ProviderErrorClassifier getClassifier()
	{
		return classifier;
	}

	public void setClassifier(final ProviderErrorClassifier classifier)
	{
		this.classifier = classifier;
	}

	/** Total attempts for a GET, the first included. 1 turns retrying off. */
	public void setMaxAttempts(final int maxAttempts)
	{
		this.maxAttempts = Math.max(1, maxAttempts);
	}

	public void setMaxRetryAfterMs(final long maxRetryAfterMs)
	{
		this.maxRetryAfterMs = Math.max(0, maxRetryAfterMs);
	}

	public void setBackoffMs(final long backoffMs)
	{
		this.backoffMs = Math.max(0, backoffMs);
	}

	/** Total time a GET may spend across attempts and waits; see the class Javadoc. */
	public void setOverallDeadlineMs(final long overallDeadlineMs)
	{
		this.overallDeadlineMs = Math.max(0, overallDeadlineMs);
	}

	public void setSleeper(final Sleeper sleeper)
	{
		this.sleeper = sleeper;
	}

	public void setClock(final LongSupplier clock)
	{
		this.clock = clock;
	}
}
