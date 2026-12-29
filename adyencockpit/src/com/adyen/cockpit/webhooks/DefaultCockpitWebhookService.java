package com.adyen.cockpit.webhooks;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.adyen.cockpit.access.CockpitStoreMode;
import com.adyen.cockpit.api.CockpitApiException;
import com.adyen.cockpit.api.ErrorCode;
import com.adyen.cockpit.lock.CockpitLock;
import com.adyen.cockpit.lock.CockpitLockService;
import com.adyen.cockpit.lock.CockpitLockService.Operations;
import com.adyen.cockpit.setup.CockpitSetupService;
import com.adyen.cockpit.setup.CockpitSetupService.StandardWebhook;
import com.adyen.cockpit.setup.ManagementApiClient;
import com.adyen.cockpit.setup.ManagementApiClient.Failure;
import com.adyen.cockpit.setup.ManagementApiClient.Response;
import com.adyen.cockpit.webhooks.WebhookRequests.Advanced;
import com.adyen.cockpit.webhooks.WebhookRequests.Create;
import com.adyen.cockpit.webhooks.WebhookRequests.Update;

import de.hybris.platform.basecommerce.model.site.BaseSiteModel;
import de.hybris.platform.servicelayer.config.ConfigurationService;
import de.hybris.platform.store.BaseStoreModel;

public class DefaultCockpitWebhookService implements CockpitWebhookService
{
	private static final Logger LOG = LoggerFactory.getLogger(DefaultCockpitWebhookService.class);

	/** The webhooks read, and whether the page cap cut the list short. */
	protected record Fetched(List<Map<String, Object>> webhooks, boolean truncated)
	{
	}

	/** Where a new standard webhook is reached when the request names no base URL. Not set by default. */
	static final String NOTIFICATION_BASE_URL_PROPERTY = "adyencockpit.notification.baseUrl";

	static final int PAGE_SIZE = 100;
	/** A merchant account with more than this many pages (5000 webhooks) is not a case worth looping on. */
	static final int MAX_PAGES = 50;

	/** Adyen merchant account ids and webhook ids; checked because they become part of a request path. */
	private static final Pattern MERCHANT_ACCOUNT_ID = Pattern.compile("^[A-Za-z0-9_.-]{1,80}$");
	private static final Pattern WEBHOOK_ID = Pattern.compile("^[A-Za-z0-9_-]{1,64}$");
	private static final Pattern EVENT_CODE = Pattern.compile("^[A-Z][A-Z0-9_]{1,63}$");
	private static final Pattern WEBHOOK_TYPE = Pattern.compile("^[a-z][a-z0-9-]{1,63}$");
	private static final Pattern ORIGIN = Pattern.compile("^https://[A-Za-z0-9.-]+(:[0-9]{1,5})?$");
	private static final List<String> COMMUNICATION_FORMATS = List.of("json", "soap", "http");

	private ManagementApiClient managementApiClient;
	private CockpitSetupService setupService;
	private CockpitLockService lockService;
	private ConfigurationService configurationService;

	// --- list ------------------------------------------------------------------------------------------

	@Override
	public WebhookList list(final BaseStoreModel store)
	{
		final String merchantAccount = requireReady(store);
		final List<String> paths = storePaths(store);
		final Fetched fetched = fetchAll(store, merchantAccount);
		final List<WebhookView> views = fetched.webhooks().stream().map(webhook -> view(store, webhook, paths)).toList();
		return new WebhookList(store.getUid(), merchantAccount, paths.isEmpty() ? null : paths.get(0),
				setupService.defaultEventCodes(), views, fetched.truncated());
	}

	/** The most pages read; protected so that a test can lower it. */
	protected int maxPages()
	{
		return MAX_PAGES;
	}

	/** Every page of the merchant account's webhooks, in the order Adyen returns them. */
	protected Fetched fetchAll(final BaseStoreModel store, final String merchantAccount)
	{
		final List<Map<String, Object>> all = new ArrayList<>();
		int pages = 1;
		boolean truncated = false;
		for (int page = 1; page <= pages; page++)
		{
			if (page > maxPages())
			{
				truncated = true;
				LOG.warn("Base store {} has more than {} pages of webhooks; the list is cut short.", store.getUid(),
						maxPages());
				break;
			}
			final Response response = managementApiClient.get(store,
					"/merchants/" + merchantAccount + "/webhooks?pageNumber=" + page + "&pageSize=" + PAGE_SIZE);
			if (!response.ok())
			{
				throw failure(response);
			}
			if (response.body().get("data") instanceof List<?> data)
			{
				for (final Object item : data)
				{
					if (item instanceof Map<?, ?> map)
					{
						all.add(asMap(map));
					}
				}
			}
			if (response.body().get("pagesTotal") instanceof Number total)
			{
				pages = total.intValue();
			}
		}
		return new Fetched(all, truncated);
	}

	// --- create ----------------------------------------------------------------------------------------

	@Override
	public WebhookView create(final BaseStoreModel store, final Create request)
	{
		final String merchantAccount = requireReady(store);
		final Create body = request == null ? new Create(null, null, null, null) : request;
		final List<String> codes = validCodes(body.eventCodes(), "eventCodes");
		if (body.advanced() != null)
		{
			final Advanced advanced = body.advanced();
			requireAcknowledged(advanced);
			final Map<String, Object> webhook = advancedBody(store, advanced, codes);
			return withLock(store, Operations.WEBHOOKS, () -> createAdvanced(store, merchantAccount, webhook));
		}
		final String url = standardUrl(store, body);
		return withLock(store, Operations.SETUP,
				() -> createStandard(store, merchantAccount, url, codes.isEmpty() ? null : codes));
	}

	/**
	 * Creates the standard webhook. A webhook that is already linked to the store blocks it only when it points at
	 * the same origin (scheme, host, port) as the new one, so a test merchant account shared by several
	 * environments can hold one webhook per environment. {@code codes} null or empty means the default list.
	 */
	protected WebhookView createStandard(final BaseStoreModel store, final String merchantAccount, final String url,
			final List<String> codes)
	{
		final List<String> paths = storePaths(store);
		final Fetched fetched = fetchAll(store, merchantAccount);
		if (fetched.truncated())
		{
			throw new CockpitApiException(ErrorCode.REQUEST_REJECTED,
					"This merchant account has too many webhooks to check for the store's own one.");
		}
		final String origin = originOf(url);
		for (final Map<String, Object> existing : fetched.webhooks())
		{
			// Only a webhook on the same origin blocks: another environment may share the merchant account.
			if (isLinkedToStore(store, existing, paths) && origin != null && origin.equals(originOf(text(existing.get("url")))))
			{
				final Map<String, Object> details = new LinkedHashMap<>();
				details.put("webhookId", existing.get("id"));
				throw new CockpitApiException(ErrorCode.CONCURRENT_MODIFICATION,
						"This store already has its webhook. Edit or delete that one instead.", null, details);
			}
		}
		final StandardWebhook created = setupService.createStandardWebhook(store, url, codes);
		if (created.webhookId() == null)
		{
			throw created.failure() != null ? failure(created.failure())
					: new CockpitApiException(ErrorCode.PROVIDER_REJECTED, "Adyen did not return the new webhook's id.");
		}
		if (!created.hmacSaved())
		{
			final Map<String, Object> details = new LinkedHashMap<>();
			details.put("webhookId", created.webhookId());
			throw new CockpitApiException(ErrorCode.PROVIDER_REJECTED,
					"The webhook was created but Adyen returned no HMAC key, so its notifications cannot be verified. "
							+ "Generate a key in the Customer Area.",
					null, details);
		}
		return reread(store, merchantAccount, created.webhookId(), Map.of("type", "standard", "url", url));
	}

	protected WebhookView createAdvanced(final BaseStoreModel store, final String merchantAccount,
			final Map<String, Object> webhook)
	{
		final Response created = managementApiClient.post(store, "/merchants/" + merchantAccount + "/webhooks", webhook);
		if (!created.ok())
		{
			throw failure(created);
		}
		final String id = StringUtils.trimToNull((String) created.body().get("id"));
		if (id == null)
		{
			throw new CockpitApiException(ErrorCode.PROVIDER_REJECTED, "Adyen did not return the new webhook's id.");
		}
		return reread(store, merchantAccount, id, created.body());
	}

	/** The Management API body of an advanced webhook; it carries no username or password and never touches the store. */
	protected Map<String, Object> advancedBody(final BaseStoreModel store, final Advanced advanced,
			final List<String> codes)
	{
		if (!WEBHOOK_TYPE.matcher(StringUtils.defaultString(advanced.type())).matches())
		{
			throw new CockpitApiException(ErrorCode.INVALID_REQUEST, "Name the webhook type, for example report-notification.",
					"advanced.type", null);
		}
		if (!isHttpsUrl(advanced.url()))
		{
			throw new CockpitApiException(ErrorCode.INVALID_REQUEST, "The URL must be an https:// address.", "advanced.url",
					null);
		}
		if (pointsAtStorePath(advanced.url(), storePaths(store)))
		{
			throw new CockpitApiException(ErrorCode.INVALID_REQUEST,
					"Use the standard webhook for the store's own notification address.", "advanced.url", null);
		}
		final String format = StringUtils.defaultIfBlank(advanced.communicationFormat(), "json");
		if (!COMMUNICATION_FORMATS.contains(format))
		{
			throw new CockpitApiException(ErrorCode.INVALID_REQUEST, "The communication format must be json, soap or http.",
					"advanced.communicationFormat", null);
		}
		final Map<String, Object> body = new LinkedHashMap<>();
		body.put("type", advanced.type());
		body.put("communicationFormat", format);
		body.put("active", true);
		body.put("url", advanced.url().trim());
		body.put("description", "SAP Commerce - " + store.getUid() + " (" + advanced.type() + ")");
		if (!codes.isEmpty())
		{
			body.put("additionalSettings", new LinkedHashMap<>(Map.of("includeEventCodes", codes)));
		}
		return body;
	}

	protected void requireAcknowledged(final Advanced advanced)
	{
		if (!Boolean.TRUE.equals(advanced.acknowledgeUnverified()))
		{
			throw new CockpitApiException(ErrorCode.INVALID_REQUEST,
					"Confirm that SAP cannot verify the notifications of this webhook.", "advanced.acknowledgeUnverified", null);
		}
	}

	/** The store's notification URL: the base URL of the request (or the configured one) plus the site's path. */
	protected String standardUrl(final BaseStoreModel store, final Create request)
	{
		final String given = StringUtils.defaultIfBlank(request.notificationBaseUrl(),
				configurationService == null ? null : configurationService.getConfiguration().getString(NOTIFICATION_BASE_URL_PROPERTY));
		if (StringUtils.isBlank(given))
		{
			throw new CockpitApiException(ErrorCode.INVALID_REQUEST,
					"Give the address Adyen reaches this installation on.", "notificationBaseUrl", null);
		}
		final String base = normaliseBaseUrl(given);
		if (base == null)
		{
			throw new CockpitApiException(ErrorCode.INVALID_REQUEST,
					"The notification address must be https:// followed by a host, with no path.", "notificationBaseUrl", null);
		}
		final List<BaseSiteModel> sites = sitesOf(store);
		final BaseSiteModel site;
		if (StringUtils.isNotBlank(request.site()))
		{
			site = sites.stream().filter(s -> request.site().equals(s.getUid())).findFirst().orElse(null);
		}
		else
		{
			site = sites.size() == 1 ? sites.get(0) : null;
		}
		if (site == null)
		{
			throw new CockpitApiException(ErrorCode.INVALID_REQUEST,
					"Choose one of this store's sites to receive notifications.", "site", null);
		}
		return base + setupService.notificationPath(site.getUid());
	}

	// --- update, disable, delete -----------------------------------------------------------------------

	@Override
	public WebhookView update(final BaseStoreModel store, final String webhookId, final Update request)
	{
		final String merchantAccount = requireReady(store);
		requireWebhookId(webhookId);
		if (request == null || (request.eventCodes() == null && request.active() == null))
		{
			throw new CockpitApiException(ErrorCode.INVALID_REQUEST, "Send the event codes or active to change.");
		}
		if (Boolean.FALSE.equals(request.active()))
		{
			throw new CockpitApiException(ErrorCode.INVALID_REQUEST, "Use disable to deactivate a webhook.", "active", null);
		}
		final List<String> codes = request.eventCodes() == null ? null : validCodes(request.eventCodes(), "eventCodes");
		return withLock(store, Operations.WEBHOOKS, () ->
		{
			final Map<String, Object> body = new LinkedHashMap<>();
			if (codes != null)
			{
				// Only what may be written back: never the excluded codes or other fields of the read.
				final Map<String, Object> settings = new LinkedHashMap<>();
				if (current(store, merchantAccount, webhookId).get("additionalSettings") instanceof Map<?, ?> existing
						&& existing.get("properties") != null)
				{
					settings.put("properties", existing.get("properties"));
				}
				settings.put("includeEventCodes", codes);
				body.put("additionalSettings", settings);
			}
			if (Boolean.TRUE.equals(request.active()))
			{
				body.put("active", true);
			}
			return patch(store, merchantAccount, webhookId, body);
		});
	}

	@Override
	public WebhookView disable(final BaseStoreModel store, final String webhookId)
	{
		final String merchantAccount = requireReady(store);
		requireWebhookId(webhookId);
		return withLock(store, Operations.WEBHOOKS, () -> patch(store, merchantAccount, webhookId, Map.of("active", false)));
	}

	protected WebhookView patch(final BaseStoreModel store, final String merchantAccount, final String webhookId,
			final Map<String, Object> body)
	{
		final Response patched = managementApiClient.patch(store, "/merchants/" + merchantAccount + "/webhooks/" + webhookId,
				body);
		if (!patched.ok())
		{
			throw failure(patched);
		}
		return reread(store, merchantAccount, webhookId, patched.body());
	}

	@Override
	public void delete(final BaseStoreModel store, final String webhookId, final String storeNameConfirmation)
	{
		final String merchantAccount = requireReady(store);
		requireWebhookId(webhookId);
		// A test store, or a retyped store uid, needs no check and so no read. Otherwise the webhook is read
		// under the lock and a conservative match (the path only) decides whether the uid had to be typed.
		final boolean typed = StringUtils.equals(store.getUid(), storeNameConfirmation);
		withLock(store, Operations.WEBHOOKS, () ->
		{
			if (!typed && !isTestStore(store)
					&& deleteRequiresStoreUid(store, current(store, merchantAccount, webhookId), storePaths(store)))
			{
				throw new CockpitApiException(ErrorCode.STORE_NAME_MISMATCH,
						"Type the store's uid to delete the webhook that delivers its notifications.",
						"confirmation.storeName", null);
			}
			final Response deleted = managementApiClient.delete(store, "/merchants/" + merchantAccount + "/webhooks/" + webhookId);
			if (!deleted.ok())
			{
				throw failure(deleted);
			}
			return null;
		});
	}

	// --- reading one -----------------------------------------------------------------------------------

	protected Map<String, Object> current(final BaseStoreModel store, final String merchantAccount, final String webhookId)
	{
		final Response response = managementApiClient.get(store, "/merchants/" + merchantAccount + "/webhooks/" + webhookId);
		if (!response.ok())
		{
			throw failure(response);
		}
		return response.body();
	}

	/**
	 * The webhook as Adyen holds it now. When that read fails after a write that succeeded, the write's own answer
	 * stands in, so a finished change is not reported as failed.
	 */
	protected WebhookView reread(final BaseStoreModel store, final String merchantAccount, final String webhookId,
			final Map<String, Object> fallback)
	{
		final Response response = managementApiClient.get(store, "/merchants/" + merchantAccount + "/webhooks/" + webhookId);
		final Map<String, Object> webhook = new LinkedHashMap<>(response.ok() && !response.body().isEmpty() ? response.body() : fallback);
		webhook.putIfAbsent("id", webhookId);
		return view(store, webhook, storePaths(store));
	}

	// --- the view --------------------------------------------------------------------------------------

	protected WebhookView view(final BaseStoreModel store, final Map<String, Object> webhook, final List<String> storePaths)
	{
		final String url = text(webhook.get("url"));
		final boolean linked = isLinkedToStore(store, webhook, storePaths);
		final boolean typedUid = deleteRequiresStoreUid(store, webhook, storePaths);
		return new WebhookView(text(webhook.get("id")), text(webhook.get("type")), url, text(webhook.get("description")),
				Boolean.TRUE.equals(webhook.get("active")), Boolean.TRUE.equals(webhook.get("hasError")),
				text(webhook.get("communicationFormat")), text(webhook.get("sslVersion")), text(webhook.get("username")),
				Boolean.TRUE.equals(webhook.get("hasPassword")), eventCodesOf(webhook), linked, typedUid, billingPlatformOf(url),
				linked ? hmacCheck(store, webhook) : null);
	}

	/** From {@code additionalSettings.includeEventCodes}; empty when Adyen's defaults apply. */
	protected List<String> eventCodesOf(final Map<String, Object> webhook)
	{
		if (webhook.get("additionalSettings") instanceof Map<?, ?> settings
				&& settings.get("includeEventCodes") instanceof List<?> codes)
		{
			return codes.stream().filter(java.util.Objects::nonNull).map(Object::toString).toList();
		}
		return List.of();
	}

	// --- matching a webhook to the store ---------------------------------------------------------------

	/**
	 * Whether the webhook delivers the store's notifications: its URL path is the notification path of one of the
	 * store's sites (a trailing slash does not matter) and, when the store has a notification username, the
	 * webhook uses it. Protected so that the subscription cockpit can reuse or override the rule.
	 */
	protected boolean isLinkedToStore(final BaseStoreModel store, final Map<String, Object> webhook,
			final Collection<String> storePaths)
	{
		if (!pointsAtStorePath(text(webhook.get("url")), storePaths))
		{
			return false;
		}
		final String username = store.getAdyenNotificationUsername();
		return StringUtils.isBlank(username) || username.equals(webhook.get("username"));
	}

	/**
	 * Whether deleting the webhook needs the store's uid typed back: the store is live and the webhook's URL path is
	 * the store's notification path (the path only, not the username, so the check errs on the side of asking).
	 * The delete guard and {@code WebhookView.deleteRequiresStoreUid} both use it.
	 */
	protected boolean deleteRequiresStoreUid(final BaseStoreModel store, final Map<String, Object> webhook,
			final Collection<String> storePaths)
	{
		return !isTestStore(store) && pointsAtStorePath(text(webhook.get("url")), storePaths);
	}

	/** True when the URL's path, without trailing slashes, equals one of the paths. */
	protected boolean pointsAtStorePath(final String url, final Collection<String> storePaths)
	{
		final String path = normalisedPathOf(url);
		return path != null && storePaths.stream().map(this::trimTrailingSlashes).anyMatch(path::equals);
	}

	/** {@code RECURLY} or {@code CHARGEBEE} when the URL's host belongs to that platform, else null. */
	protected String billingPlatformOf(final String url)
	{
		final String host = hostOf(url);
		if (host == null)
		{
			return null;
		}
		if (hostIsOrEndsWith(host, "recurly.com"))
		{
			return WebhookView.RECURLY;
		}
		return hostIsOrEndsWith(host, "chargebee.com") ? WebhookView.CHARGEBEE : null;
	}

	protected boolean hostIsOrEndsWith(final String host, final String domain)
	{
		return host.equals(domain) || host.endsWith("." + domain);
	}

	protected String hostOf(final String url)
	{
		final URI uri = parse(url);
		return uri == null || uri.getHost() == null ? null : uri.getHost().toLowerCase(Locale.ROOT);
	}

	/** The URL's path with trailing slashes removed, or null for a URL that cannot be read. */
	protected String normalisedPathOf(final String url)
	{
		final URI uri = parse(url);
		return uri == null || uri.getRawPath() == null ? null : trimTrailingSlashes(uri.getRawPath());
	}

	protected String trimTrailingSlashes(final String path)
	{
		return StringUtils.stripEnd(path, "/");
	}

	/** Scheme, host and port of a URL in lower case, or null for a URL that cannot be read. */
	protected String originOf(final String url)
	{
		final URI uri = parse(url);
		if (uri == null || uri.getScheme() == null || uri.getHost() == null)
		{
			return null;
		}
		final String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
		final int port = uri.getPort();
		final boolean defaultPort = port < 0 || ("https".equals(scheme) && port == 443) || ("http".equals(scheme) && port == 80);
		return (scheme + "://" + uri.getHost() + (defaultPort ? "" : ":" + port)).toLowerCase(Locale.ROOT);
	}

	protected URI parse(final String url)
	{
		if (StringUtils.isBlank(url))
		{
			return null;
		}
		try
		{
			return new URI(url.trim());
		}
		catch (final URISyntaxException e)
		{
			return null;
		}
	}

	protected boolean isHttpsUrl(final String url)
	{
		final URI uri = parse(url);
		return uri != null && "https".equalsIgnoreCase(uri.getScheme()) && StringUtils.isNotBlank(uri.getHost());
	}

	/** The notification path of each of the store's sites, in site uid order. */
	protected List<String> storePaths(final BaseStoreModel store)
	{
		return sitesOf(store).stream().map(site -> setupService.notificationPath(site.getUid())).toList();
	}

	protected List<BaseSiteModel> sitesOf(final BaseStoreModel store)
	{
		return store.getCmsSites() == null ? List.of()
				: store.getCmsSites().stream().sorted(Comparator.comparing(BaseSiteModel::getUid)).toList();
	}

	// --- the HMAC key ----------------------------------------------------------------------------------

	/**
	 * Compares the check value Adyen holds for the webhook's key with the one of the key saved on the store.
	 * {@code CANNOT_BE_CHECKED} when the store has no key, Adyen sent no check value or the algorithm is unknown.
	 */
	protected String hmacCheck(final BaseStoreModel store, final Map<String, Object> webhook)
	{
		final String key = store.getAdyenNotificationHMACKey();
		final String adyenValue = text(webhook.get("hmacKeyCheckValue"));
		if (StringUtils.isBlank(key) || StringUtils.isBlank(adyenValue))
		{
			return WebhookView.HMAC_CANNOT_BE_CHECKED;
		}
		final Optional<String> expected = checkValueOf(key);
		if (expected.isEmpty())
		{
			return WebhookView.HMAC_CANNOT_BE_CHECKED;
		}
		return expected.get().equalsIgnoreCase(adyenValue.trim()) ? WebhookView.HMAC_MATCHES
				: WebhookView.HMAC_DOES_NOT_MATCH;
	}

	/**
	 * The check value Adyen shows for an HMAC key (hex), or empty when it cannot be computed. Adyen does not
	 * document how {@code hmacKeyCheckValue} is derived from the key (its API reference calls it only a "key
	 * checksum value"), and the algorithm has not been confirmed against a webhook whose key is known, so this
	 * returns empty and the page says "cannot be checked" instead of guessing. A merchant, or a follow-up once
	 * the algorithm is confirmed, overrides this method; the comparison ignores case.
	 */
	protected Optional<String> checkValueOf(final String hexHmacKey)
	{
		return Optional.empty();
	}

	// --- helpers ---------------------------------------------------------------------------------------

	/** The store's merchant account, or a refusal when the store is not connected to Adyen yet. */
	protected String requireReady(final BaseStoreModel store)
	{
		if (StringUtils.isBlank(store.getAdyenManagementApiKey()))
		{
			throw new CockpitApiException(ErrorCode.REQUEST_REJECTED, "Add a Management API key for this store first.");
		}
		final String merchantAccount = store.getAdyenMerchantAccount();
		if (merchantAccount == null || !MERCHANT_ACCOUNT_ID.matcher(merchantAccount).matches())
		{
			throw new CockpitApiException(ErrorCode.REQUEST_REJECTED, "Choose a merchant account for this store first.");
		}
		return merchantAccount;
	}

	protected void requireWebhookId(final String webhookId)
	{
		if (webhookId == null || !WEBHOOK_ID.matcher(webhookId).matches())
		{
			throw new CockpitApiException(ErrorCode.INVALID_REQUEST, "That is not a webhook id.", "webhookId", null);
		}
	}

	/** Trimmed, de-duplicated, in order; refuses anything that is not an upper-case event code. */
	protected List<String> validCodes(final List<String> codes, final String field)
	{
		if (codes == null)
		{
			return List.of();
		}
		final LinkedHashSet<String> valid = new LinkedHashSet<>();
		for (final String code : codes)
		{
			final String trimmed = StringUtils.trimToEmpty(code);
			if (!EVENT_CODE.matcher(trimmed).matches())
			{
				throw new CockpitApiException(ErrorCode.INVALID_REQUEST,
						"Event codes are upper case words such as AUTHORISATION.", field, null);
			}
			valid.add(trimmed);
		}
		return List.copyOf(valid);
	}

	protected String normaliseBaseUrl(final String value)
	{
		final String trimmed = StringUtils.stripEnd(StringUtils.trimToEmpty(value), "/");
		return ORIGIN.matcher(trimmed).matches() ? trimmed : null;
	}

	/** Whether the store is shown as a test store; the reading the rest of the cockpit uses. */
	protected boolean isTestStore(final BaseStoreModel store)
	{
		return CockpitStoreMode.isTest(store);
	}

	/** The refusal for a failed Management API call. The message names no provider text and no key. */
	protected CockpitApiException failure(final Response response)
	{
		if (response.error() == null)
		{
			return new CockpitApiException(ErrorCode.PROVIDER_REJECTED, "Adyen refused the request.");
		}
		return response.error().toException(response.failure() == Failure.NO_KEY ? response.detail() : null);
	}

	/** Runs the change under the store's cluster lock, outside any transaction, and always releases it. */
	protected <T> T withLock(final BaseStoreModel store, final String operation, final Supplier<T> change)
	{
		final CockpitLock lock = lockService.acquire(store, operation);
		try
		{
			return change.get();
		}
		finally
		{
			releaseQuietly(lock);
		}
	}

	protected void releaseQuietly(final CockpitLock lock)
	{
		try
		{
			lockService.release(lock);
		}
		catch (final RuntimeException e)
		{
			// The lock row expires by its time to live; the change's own outcome must stand.
		}
	}

	protected String text(final Object value)
	{
		return value instanceof String string ? string : null;
	}

	@SuppressWarnings("unchecked")
	protected Map<String, Object> asMap(final Map<?, ?> map)
	{
		return (Map<String, Object>) map;
	}

	public void setManagementApiClient(final ManagementApiClient managementApiClient)
	{
		this.managementApiClient = managementApiClient;
	}

	public void setSetupService(final CockpitSetupService setupService)
	{
		this.setupService = setupService;
	}

	public void setLockService(final CockpitLockService lockService)
	{
		this.lockService = lockService;
	}

	public void setConfigurationService(final ConfigurationService configurationService)
	{
		this.configurationService = configurationService;
	}
}
