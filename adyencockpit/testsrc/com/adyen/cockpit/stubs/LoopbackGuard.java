package com.adyen.cockpit.stubs;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.springframework.http.client.ClientHttpRequestFactory;

/**
 * Makes "no network call outside the loopback interface" something a test run can fail on. Every HTTP
 * client the contract tests use goes through here: {@link #wrap} for the request factory the production
 * Management API client builds and {@link #send} for the plain-HTTP provider tests. A URI whose
 * host is not loopback is refused before any socket is opened, recorded in {@link #violations()}, and the
 * tests assert that list is empty after every test. The guard covers the clients of these suites; it is not
 * a JVM-wide sandbox.
 */
public final class LoopbackGuard
{
	private static final List<String> VIOLATIONS = new CopyOnWriteArrayList<>();

	private LoopbackGuard()
	{
	}

	/** Hosts the stub server can be reached under. */
	public static boolean isLoopback(final URI uri)
	{
		final String host = uri.getHost();
		return "127.0.0.1".equals(host) || "localhost".equals(host) || "[::1]".equals(host) || "::1".equals(host);
	}

	/**
	 * Thrown for a refused target. Unchecked and an {@link IllegalArgumentException}, like a bad URL: a repeat
	 * cannot change the outcome, so the client must not retry it.
	 */
	public static final class Refused extends IllegalArgumentException
	{
		Refused(final String message)
		{
			super(message);
		}
	}

	/** Refuses a non-loopback target before anything is sent. */
	public static void require(final URI uri)
	{
		if (!isLoopback(uri))
		{
			VIOLATIONS.add(uri.getScheme() + "://" + uri.getHost());
			throw new Refused("Blocked by LoopbackGuard: " + uri.getHost() + " is not a loopback host");
		}
	}

	public static List<String> violations()
	{
		return List.copyOf(VIOLATIONS);
	}

	public static void reset()
	{
		VIOLATIONS.clear();
	}

	/**
	 * Wraps the request factory the production client builds (so its connect and read timeouts stay in force)
	 * and refuses any host that is not loopback before a request is created.
	 */
	public static ClientHttpRequestFactory wrap(final ClientHttpRequestFactory delegate)
	{
		return (uri, httpMethod) ->
		{
			require(uri);
			return delegate.createRequest(uri, httpMethod);
		};
	}

	/** One plain HTTP call against a stub, through the guard. */
	public static HttpResponse<String> send(final String method, final String url, final Map<String, String> headers,
			final String body, final Duration timeout) throws IOException, InterruptedException
	{
		final URI uri = URI.create(url);
		require(uri);
		final HttpRequest.Builder builder = HttpRequest.newBuilder(uri).timeout(timeout).method(method,
				body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
		headers.forEach(builder::header);
		return HttpClient.newBuilder().connectTimeout(timeout).build().send(builder.build(),
				HttpResponse.BodyHandlers.ofString());
	}
}
