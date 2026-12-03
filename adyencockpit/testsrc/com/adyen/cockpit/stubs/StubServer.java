package com.adyen.cockpit.stubs;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * A small HTTP stub on the JDK's {@link HttpServer}, bound to 127.0.0.1 on an ephemeral port. It serves
 * WireMock-format JSON mappings from {@code testsrc/stubs/<provider>/mappings/*.json} so the same files can
 * later be loaded by a real WireMock. See {@code testsrc/stubs/README.md}.
 *
 * <p>Supported mapping fields: {@code priority}; {@code request.method} (or {@code ANY}),
 * {@code request.urlPath} or {@code request.urlPathPattern}, {@code request.headers.<name>.equalTo};
 * {@code response.status}, {@code response.headers}, {@code response.jsonBody} or {@code response.body},
 * {@code response.fixedDelayMilliseconds}.</p>
 *
 * <p>Error profiles: a mapping that requires {@code X-Stub-Profile: 429} only matches while that profile is
 * in force. The profile is the request's own {@code X-Stub-Profile} header when it sends one, otherwise the
 * server's current profile ({@link #profile(String)}, default {@code success}). Profile mappings carry a
 * lower priority number than the success mappings, so they win when they match.</p>
 */
public final class StubServer implements AutoCloseable
{
	public static final String PROFILE_HEADER = "X-Stub-Profile";
	public static final String SUCCESS = "success";

	/** What the stub received. Header names are lower-cased. */
	public record Received(String method, String path, String query, Map<String, String> headers, String body)
	{
	}

	private record Mapping(String file, int priority, String method, String path, Pattern pathPattern,
			Map<String, String> headerEquals, int status, Map<String, String> responseHeaders, byte[] body,
			long delayMs)
	{
		boolean matches(final String requestMethod, final String requestPath, final Map<String, String> headers)
		{
			if (!"ANY".equals(method) && !method.equalsIgnoreCase(requestMethod))
			{
				return false;
			}
			if (path != null ? !path.equals(requestPath) : !pathPattern.matcher(requestPath).matches())
			{
				return false;
			}
			for (final Map.Entry<String, String> required : headerEquals.entrySet())
			{
				if (!required.getValue().equals(headers.get(required.getKey())))
				{
					return false;
				}
			}
			return true;
		}
	}

	private static final ObjectMapper JSON = new ObjectMapper();

	private final HttpServer server;
	private final ExecutorService executor;
	private final List<Mapping> mappings;
	private final List<Received> received = new CopyOnWriteArrayList<>();
	private volatile String profile = SUCCESS;

	private StubServer(final List<Mapping> mappings) throws IOException
	{
		this.mappings = mappings;
		this.server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		this.executor = Executors.newCachedThreadPool(runnable ->
		{
			final Thread thread = new Thread(runnable, "stub-server");
			thread.setDaemon(true);
			return thread;
		});
		this.server.setExecutor(executor);
		this.server.createContext("/", this::handle);
		this.server.start();
	}

	/** Starts a stub for one provider folder under {@code testsrc/stubs}, for example {@code management}. */
	public static StubServer start(final String provider)
	{
		try
		{
			return new StubServer(loadMappings(stubsDirectory().resolve(provider).resolve("mappings")));
		}
		catch (final IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	/** {@code http://127.0.0.1:<port>}, no trailing slash. */
	public String baseUrl()
	{
		return "http://127.0.0.1:" + server.getAddress().getPort();
	}

	/** The profile answered to requests that do not name one themselves. */
	public void profile(final String name)
	{
		this.profile = name;
	}

	public List<Received> requests()
	{
		return List.copyOf(received);
	}

	public long count(final String method)
	{
		return received.stream().filter(r -> r.method().equalsIgnoreCase(method)).count();
	}

	@Override
	public void close()
	{
		server.stop(0);
		executor.shutdownNow();
	}

	// --- request handling ------------------------------------------------------------------------------

	private void handle(final HttpExchange exchange) throws IOException
	{
		try (exchange)
		{
			final Map<String, String> headers = new TreeMap<>();
			exchange.getRequestHeaders().forEach((name, values) -> headers.put(name.toLowerCase(Locale.ROOT),
					values.isEmpty() ? "" : values.get(0)));
			final String body;
			try (InputStream in = exchange.getRequestBody())
			{
				body = new String(in.readAllBytes(), StandardCharsets.UTF_8);
			}
			final URI uri = exchange.getRequestURI();
			final String method = exchange.getRequestMethod();
			received.add(new Received(method, uri.getPath(), uri.getRawQuery(), Map.copyOf(headers), body));

			// The effective profile is matched as a virtual request header, as a WireMock mapping would see it.
			final Map<String, String> matchable = new TreeMap<>(headers);
			matchable.putIfAbsent(PROFILE_HEADER.toLowerCase(Locale.ROOT), profile);

			final Mapping hit = mappings.stream()
					.filter(m -> m.matches(method, uri.getPath(), matchable))
					.min(Comparator.comparingInt(Mapping::priority)).orElse(null);
			if (hit == null)
			{
				final byte[] none = ("{\"stub\":\"no mapping\",\"method\":\"" + method + "\",\"path\":\"" + uri.getPath() + "\"}")
						.getBytes(StandardCharsets.UTF_8);
				exchange.getResponseHeaders().set("Content-Type", "application/json");
				exchange.sendResponseHeaders(404, none.length);
				exchange.getResponseBody().write(none);
				return;
			}
			if (hit.delayMs() > 0)
			{
				try
				{
					Thread.sleep(hit.delayMs());
				}
				catch (final InterruptedException e)
				{
					Thread.currentThread().interrupt();
					return;
				}
			}
			hit.responseHeaders().forEach((name, value) -> exchange.getResponseHeaders().set(name, value));
			if (hit.body().length == 0)
			{
				exchange.sendResponseHeaders(hit.status(), -1);
			}
			else
			{
				exchange.sendResponseHeaders(hit.status(), hit.body().length);
				exchange.getResponseBody().write(hit.body());
			}
		}
		catch (final IOException e)
		{
			// The client gave up (a timeout test): nothing to report.
		}
	}

	// --- mappings --------------------------------------------------------------------------------------

	private static List<Mapping> loadMappings(final Path directory) throws IOException
	{
		final List<Mapping> loaded = new ArrayList<>();
		try (Stream<Path> files = Files.list(directory))
		{
			for (final Path file : files.filter(f -> f.toString().endsWith(".json")).sorted().toList())
			{
				final JsonNode root = JSON.readTree(Files.readAllBytes(file));
				final JsonNode list = root.has("mappings") ? root.get("mappings") : JSON.createArrayNode().add(root);
				for (final JsonNode node : list)
				{
					loaded.add(parse(file.getFileName().toString(), node));
				}
			}
		}
		if (loaded.isEmpty())
		{
			throw new IllegalStateException("No stub mappings in " + directory);
		}
		return List.copyOf(loaded);
	}

	private static Mapping parse(final String file, final JsonNode node)
	{
		final JsonNode request = node.path("request");
		final JsonNode response = node.path("response");
		final Map<String, String> required = new TreeMap<>();
		request.path("headers").fields().forEachRemaining(
				e -> required.put(e.getKey().toLowerCase(Locale.ROOT), e.getValue().path("equalTo").asText()));
		final Map<String, String> responseHeaders = new TreeMap<>();
		response.path("headers").fields().forEachRemaining(e -> responseHeaders.put(e.getKey(), e.getValue().asText()));
		final byte[] body = response.has("jsonBody") ? response.get("jsonBody").toString().getBytes(StandardCharsets.UTF_8)
				: response.path("body").asText("").getBytes(StandardCharsets.UTF_8);
		final String path = request.has("urlPath") ? request.get("urlPath").asText() : null;
		final Pattern pattern = path == null ? Pattern.compile(request.path("urlPathPattern").asText()) : null;
		return new Mapping(file, node.path("priority").asInt(5), request.path("method").asText("ANY").toUpperCase(Locale.ROOT),
				path, pattern, required, response.path("status").asInt(200), responseHeaders, body,
				response.path("fixedDelayMilliseconds").asLong(0));
	}

	/**
	 * The {@code testsrc/stubs} folder. The platform build compiles testsrc into {@code <ext>/classes} and
	 * does not copy other files, so the mappings are read from the source tree: the extension folder is found
	 * from the location of the compiled test classes. {@code -Dadyencockpit.stubs.dir=...} overrides it.
	 */
	/** The extension folder (the parent of {@code testsrc}), for tests that read its sources. */
	public static Path extensionDirectory()
	{
		return stubsDirectory().getParent().getParent();
	}

	static Path stubsDirectory()
	{
		final String override = System.getProperty("adyencockpit.stubs.dir");
		if (override != null)
		{
			return Paths.get(override);
		}
		try
		{
			Path at = Paths.get(StubServer.class.getProtectionDomain().getCodeSource().getLocation().toURI());
			for (int i = 0; i < 4 && at != null; i++, at = at.getParent())
			{
				final Path candidate = at.resolve("testsrc").resolve("stubs");
				if (Files.isDirectory(candidate))
				{
					return candidate;
				}
			}
		}
		catch (final URISyntaxException e)
		{
			throw new IllegalStateException(e);
		}
		throw new IllegalStateException("testsrc/stubs not found next to the compiled classes; set -Dadyencockpit.stubs.dir");
	}
}
