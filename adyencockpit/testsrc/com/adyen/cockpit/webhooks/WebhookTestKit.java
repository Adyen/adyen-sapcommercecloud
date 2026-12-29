package com.adyen.cockpit.webhooks;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import org.apache.commons.configuration2.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.web.client.RestTemplate;

import com.adyen.cockpit.api.ErrorCode;
import com.adyen.cockpit.api.provider.Provider;
import com.adyen.cockpit.api.provider.ProviderError;
import com.adyen.cockpit.lock.CockpitLock;
import com.adyen.cockpit.lock.CockpitLockService;
import com.adyen.cockpit.setup.DefaultCockpitSetupService;
import com.adyen.cockpit.setup.ManagementApiClient;
import com.adyen.cockpit.stubs.LoopbackGuard;
import com.adyen.cockpit.stubs.StubServer;

import de.hybris.platform.basecommerce.model.site.BaseSiteModel;
import de.hybris.platform.servicelayer.config.ConfigurationService;
import de.hybris.platform.servicelayer.model.ModelService;
import de.hybris.platform.store.BaseStoreModel;

/** Builds the pieces of the webhook tests: a store, the services over a stub or a fake Adyen, and the fake. */
public final class WebhookTestKit
{
	public static final String PASSWORD = "generated-password-7f3a9c";
	public static final String HMAC_KEY = "stub-hmac-placeholder";

	private WebhookTestKit()
	{
	}

	/** A store of one site, {@code electronics}, connected to merchant account {@code StubMerchantA}. */
	public static BaseStoreModel store(final boolean testMode, final String notificationUsername, final String hmacKey)
	{
		final BaseSiteModel site = mock(BaseSiteModel.class);
		when(site.getUid()).thenReturn("electronics");
		final BaseStoreModel store = mock(BaseStoreModel.class);
		when(store.getUid()).thenReturn("electronics");
		when(store.getAdyenTestMode()).thenReturn(testMode);
		when(store.getAdyenManagementApiKey()).thenReturn("management-key-placeholder");
		when(store.getAdyenMerchantAccount()).thenReturn("StubMerchantA");
		when(store.getAdyenNotificationUsername()).thenReturn(notificationUsername);
		when(store.getAdyenNotificationHMACKey()).thenReturn(hmacKey);
		when(store.getCmsSites()).thenReturn(List.of(site));
		return store;
	}

	/** The production client pointed at the stub through the loopback guard. */
	public static ManagementApiClient clientFor(final StubServer stub, final Consumer<String> logSink)
	{
		final ManagementApiClient client = new ManagementApiClient(1_000, 1_000, LoopbackGuard::wrap)
		{
			@Override
			public String endpointFor(final BaseStoreModel store)
			{
				return stub.baseUrl() + "/v3";
			}

			@Override
			protected void logLine(final boolean warn, final String pattern, final Object... args)
			{
				logSink.accept(org.slf4j.helpers.MessageFormatter.arrayFormat(pattern, args).getMessage());
				super.logLine(warn, pattern, args);
			}
		};
		client.setSleeper(millis ->
		{
		});
		return client;
	}

	public static CockpitLockService lockService()
	{
		final CockpitLockService locks = mock(CockpitLockService.class);
		final CockpitLock lock = new CockpitLock("electronics|webhooks", "token", "admin", 1, Instant.EPOCH,
				Instant.EPOCH.plusSeconds(600));
		when(locks.acquire(any(), anyString())).thenReturn(lock);
		return locks;
	}

	/** The real setup service, with a known password, over the given client; saving a store is a no-op. */
	public static DefaultCockpitSetupService setup(final ManagementApiClient client, final CockpitLockService locks)
	{
		final ConfigurationService configurationService = mock(ConfigurationService.class);
		when(configurationService.getConfiguration()).thenReturn(mock(Configuration.class));
		final DefaultCockpitSetupService setup = new DefaultCockpitSetupService()
		{
			@Override
			protected String newPassword()
			{
				return PASSWORD;
			}
		};
		setup.setConfigurationService(configurationService);
		setup.setModelService(mock(ModelService.class));
		setup.setManagementApiClient(client);
		setup.setLockService(locks);
		return setup;
	}

	public static DefaultCockpitWebhookService service(final ManagementApiClient client,
			final DefaultCockpitSetupService setup, final CockpitLockService locks)
	{
		return service(new DefaultCockpitWebhookService(), client, setup, locks);
	}

	public static DefaultCockpitWebhookService service(final DefaultCockpitWebhookService service,
			final ManagementApiClient client, final DefaultCockpitSetupService setup, final CockpitLockService locks)
	{
		service.setManagementApiClient(client);
		service.setSetupService(setup);
		service.setLockService(locks);
		return service;
	}

	/**
	 * Collects every log event of the JVM while open, with every logger opened to ALL so that DEBUG lines (what
	 * RestTemplate writes about a request body) are seen too. Closing restores the levels.
	 */
	public static final class LogCapture implements AutoCloseable
	{
		private final org.apache.logging.log4j.core.LoggerContext context;
		private final org.apache.logging.log4j.core.appender.AbstractAppender appender;
		private final Map<org.apache.logging.log4j.core.config.LoggerConfig, org.apache.logging.log4j.Level> levels = new LinkedHashMap<>();
		public final List<String> lines = new java.util.concurrent.CopyOnWriteArrayList<>();

		/** True where log4j-core is the backend (under the platform); a standalone runner forces a simple one. */
		public static boolean available()
		{
			return org.apache.logging.log4j.LogManager.getContext(false) instanceof org.apache.logging.log4j.core.LoggerContext;
		}

		public LogCapture()
		{
			if (!available())
			{
				context = null;
				appender = null;
				return;
			}
			context = (org.apache.logging.log4j.core.LoggerContext) org.apache.logging.log4j.LogManager.getContext(false);
			appender = new org.apache.logging.log4j.core.appender.AbstractAppender("cockpitWebhookCapture", null, null, true,
					org.apache.logging.log4j.core.config.Property.EMPTY_ARRAY)
			{
				@Override
				public void append(final org.apache.logging.log4j.core.LogEvent event)
				{
					final StringBuilder text = new StringBuilder(event.getLoggerName()).append(' ')
							.append(event.getMessage().getFormattedMessage());
					if (event.getThrown() != null)
					{
						final java.io.StringWriter trace = new java.io.StringWriter();
						event.getThrown().printStackTrace(new java.io.PrintWriter(trace));
						text.append('\n').append(trace);
					}
					lines.add(text.toString());
				}
			};
			appender.start();
			final org.apache.logging.log4j.core.config.Configuration configuration = context.getConfiguration();
			final List<org.apache.logging.log4j.core.config.LoggerConfig> loggers = new ArrayList<>(configuration.getLoggers().values());
			if (!loggers.contains(configuration.getRootLogger()))
			{
				loggers.add(configuration.getRootLogger());
			}
			for (final org.apache.logging.log4j.core.config.LoggerConfig logger : loggers)
			{
				levels.put(logger, logger.getLevel());
				logger.addAppender(appender, org.apache.logging.log4j.Level.ALL, null);
				logger.setLevel(org.apache.logging.log4j.Level.ALL);
			}
			context.updateLoggers();
		}

		@Override
		public void close()
		{
			if (context == null)
			{
				return;
			}
			levels.forEach((logger, level) ->
			{
				logger.removeAppender(appender.getName());
				logger.setLevel(level);
			});
			context.updateLoggers();
			appender.stop();
		}
	}

	/**
	 * A stateful stand-in for the Management API's webhooks: it keeps the webhooks, pages the list by the
	 * request's {@code pageNumber} and {@code pageSize}, and records every call as "METHOD /path".
	 */
	public static class FakeWebhooksApi extends ManagementApiClient
	{
		public final Map<String, Map<String, Object>> webhooks = new LinkedHashMap<>();
		public final List<String> calls = new ArrayList<>();
		public final List<Object> bodies = new ArrayList<>();
		/** The most items a page holds, whatever {@code pageSize} asks for; lowered to make a list span pages. */
		public int pageCap = 100;
		private int created;

		public FakeWebhooksApi()
		{
			super(new RestTemplate());
			setMaxAttempts(1);
		}

		@Override
		public String endpointFor(final BaseStoreModel store)
		{
			return "http://127.0.0.1/v3";
		}

		public void add(final String id, final String url, final String username)
		{
			final Map<String, Object> webhook = new LinkedHashMap<>();
			webhook.put("id", id);
			webhook.put("type", "standard");
			webhook.put("url", url);
			webhook.put("active", true);
			if (username != null)
			{
				webhook.put("username", username);
			}
			webhooks.put(id, webhook);
		}

		@Override
		@SuppressWarnings("unchecked")
		protected Response exchange(final String url, final HttpMethod method, final Object body, final String apiKey)
		{
			final String path = url.substring(url.indexOf("/v3") + 3);
			calls.add(method.name() + " " + path);
			bodies.add(body);
			final String route = path.contains("?") ? path.substring(0, path.indexOf('?')) : path;
			final String[] parts = route.split("/");
			// /merchants/{account}/webhooks[/{id}[/generateHmac]]
			if (parts.length == 4 && method == HttpMethod.GET)
			{
				return list(path);
			}
			if (parts.length == 4 && method == HttpMethod.POST)
			{
				final String id = "WH-NEW-" + (++created);
				// The standard body is a record; Jackson turns it into the map Adyen would have read.
				final Map<String, Object> sent = new LinkedHashMap<>(
						com.adyen.cockpit.api.CockpitJson.mapper().convertValue(body, Map.class));
				final Map<String, Object> webhook = new LinkedHashMap<>(sent);
				webhook.remove("password");
				webhook.put("id", id);
				webhook.put("hasPassword", sent.containsKey("password"));
				webhooks.put(id, webhook);
				return new Response(Map.of("id", id), null, 200, null);
			}
			final Map<String, Object> webhook = webhooks.get(parts[4]);
			if (webhook == null)
			{
				return new Response(Map.of(), Failure.REJECTED, 404,
						new ProviderError(ErrorCode.PROVIDER_NOT_FOUND, Provider.ADYEN, 404, null));
			}
			if (parts.length == 6 && method == HttpMethod.POST)
			{
				return new Response(Map.of("hmacKey", HMAC_KEY), null, 200, null);
			}
			if (method == HttpMethod.GET)
			{
				return new Response(webhook, null, 200, null);
			}
			if (method == HttpMethod.PATCH)
			{
				webhook.putAll((Map<String, Object>) body);
				return new Response(webhook, null, 200, null);
			}
			webhooks.remove(parts[4]);
			return new Response(Map.of(), null, 204, null);
		}

		private Response list(final String path)
		{
			int pageNumber = 1;
			int pageSize = pageCap;
			for (final String pair : path.substring(path.indexOf('?') + 1).split("&"))
			{
				if (pair.startsWith("pageNumber="))
				{
					pageNumber = Integer.parseInt(pair.substring(11));
				}
				else if (pair.startsWith("pageSize="))
				{
					pageSize = Math.min(pageCap, Integer.parseInt(pair.substring(9)));
				}
			}
			final List<Map<String, Object>> all = new ArrayList<>(webhooks.values());
			final int from = Math.min(all.size(), (pageNumber - 1) * pageSize);
			final int to = Math.min(all.size(), from + pageSize);
			return new Response(Map.of("data", all.subList(from, to), "itemsTotal", all.size(), "pagesTotal",
					Math.max(1, (all.size() + pageSize - 1) / pageSize)), null, 200, null);
		}
	}
}
