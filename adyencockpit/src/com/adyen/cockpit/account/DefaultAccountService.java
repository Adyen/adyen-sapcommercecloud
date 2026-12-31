package com.adyen.cockpit.account;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;

import com.adyen.cockpit.access.CockpitStoreMode;
import com.adyen.cockpit.account.dto.AdyenStore;
import com.adyen.cockpit.account.dto.DataCenter;
import com.adyen.cockpit.account.dto.Merchant;
import com.adyen.cockpit.account.dto.MerchantDetails;
import com.adyen.cockpit.account.dto.MerchantHint;
import com.adyen.cockpit.account.dto.MerchantPage;
import com.adyen.cockpit.account.dto.PaymentMethodSetting;
import com.adyen.cockpit.account.dto.PaymentMethodSettingsPage;
import com.adyen.cockpit.api.CockpitApiException;
import com.adyen.cockpit.api.CockpitJson;
import com.adyen.cockpit.api.ErrorCode;
import com.adyen.cockpit.api.page.Page;
import com.adyen.cockpit.api.page.PageRequest;
import com.adyen.cockpit.api.page.PageTranslators;
import com.adyen.cockpit.setup.ManagementApiClient;
import com.adyen.cockpit.setup.ManagementApiClient.Failure;
import com.adyen.cockpit.setup.ManagementApiClient.Response;

import de.hybris.platform.store.BaseStoreModel;

public class DefaultAccountService implements AccountService
{
	/** Largest page Adyen allows. */
	protected static final int SCAN_PAGE_SIZE = 100;
	protected static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,127}");

	/** A scan that hits one of these after the first page keeps what it has. */
	protected static final Set<ErrorCode> TEMPORARY_FAILURES = Set.of(ErrorCode.PROVIDER_TIMEOUT,
			ErrorCode.PROVIDER_UNREACHABLE, ErrorCode.PROVIDER_RATE_LIMITED);

	private final PageTranslators pageTranslators = new PageTranslators();
	private ManagementApiClient managementApiClient;
	private LongSupplier clock = System::currentTimeMillis;

	@Override
	public MerchantPage merchants(final BaseStoreModel store, final PageRequest page, final String query,
			final Collection<String> statuses)
	{
		final List<String> wantedStatuses = statuses == null ? List.of() : List.copyOf(statuses);
		final String text = StringUtils.trimToNull(query);
		if (text == null && wantedStatuses.isEmpty())
		{
			final Map<String, Object> body = read(store, "/merchants" + paging(page.pageNumber(), page.pageSize()),
					"the merchant accounts");
			return new MerchantPage(adyenPage(body, page, Merchant.class), false, null, MAX_MERCHANTS_SCANNED);
		}
		return searched(store, page, text, wantedStatuses);
	}

	protected MerchantPage searched(final BaseStoreModel store, final PageRequest page, final String text,
			final List<String> statuses)
	{
		final List<Merchant> matches = new ArrayList<>();
		int scanned = 0;
		String truncatedReason = null;
		final long startedAt = clock.getAsLong();
		for (int number = 1;; number++)
		{
			final Map<String, Object> body;
			try
			{
				body = read(store, "/merchants" + paging(number, SCAN_PAGE_SIZE), "the merchant accounts",
						SCAN_BUDGET_MS - (clock.getAsLong() - startedAt));
			}
			catch (final CockpitApiException e)
			{
				if (number == 1 || !temporary(e))
				{
					throw e;
				}
				truncatedReason = e.code() == ErrorCode.PROVIDER_TIMEOUT ? MerchantPage.TIME : MerchantPage.PROVIDER;
				break;
			}
			final List<Merchant> items = items(body, Merchant.class);
			scanned += items.size();
			for (final Merchant merchant : items)
			{
				if (matches(merchant, text, statuses))
				{
					matches.add(merchant);
				}
			}
			if (items.isEmpty() || !hasNext(body, number))
			{
				break;
			}
			if (scanned >= MAX_MERCHANTS_SCANNED)
			{
				truncatedReason = MerchantPage.LIMIT;
				break;
			}
			if (clock.getAsLong() - startedAt >= SCAN_BUDGET_MS)
			{
				// Many slow pages must not hold a request thread for minutes.
				truncatedReason = MerchantPage.TIME;
				break;
			}
		}
		// A truncated scan may find less than the previous one, so the page asked for may no longer exist.
		final int lastPage = Math.max(1, (matches.size() + page.pageSize() - 1) / page.pageSize());
		final int pageNumber = truncatedReason == null ? page.pageNumber() : Math.min(page.pageNumber(), lastPage);
		final int from = (int) Math.min((long) (pageNumber - 1) * page.pageSize(), matches.size());
		final int to = Math.min(from + page.pageSize(), matches.size());
		final String next = to < matches.size() ? String.valueOf(pageNumber + 1) : null;
		return new MerchantPage(new Page<>(matches.subList(from, to), pageNumber, page.pageSize(),
				Long.valueOf(matches.size()), next), truncatedReason != null, truncatedReason, MAX_MERCHANTS_SCANNED);
	}

	/** Adyen's 5xx carries the same code as a refused request, so the status decides. */
	protected boolean temporary(final CockpitApiException e)
	{
		return TEMPORARY_FAILURES.contains(e.code())
				|| e.details() != null && e.details().get("status") instanceof Integer status && status >= 500;
	}

	protected boolean matches(final Merchant merchant, final String text, final List<String> statuses)
	{
		if (!statuses.isEmpty() && statuses.stream().noneMatch(s -> s.equalsIgnoreCase(merchant.status())))
		{
			return false;
		}
		if (text == null)
		{
			return true;
		}
		final String needle = text.toLowerCase(Locale.ROOT);
		return contains(merchant.id(), needle) || contains(merchant.name(), needle) || contains(merchant.merchantCity(), needle);
	}

	protected boolean contains(final String value, final String lowerCaseNeedle)
	{
		return value != null && value.toLowerCase(Locale.ROOT).contains(lowerCaseNeedle);
	}

	@Override
	public MerchantDetails merchant(final BaseStoreModel store, final String merchantId)
	{
		final Map<String, Object> body = read(store, "/merchants/" + safe(merchantId, "merchantId"), "this merchant account");
		final Merchant merchant = convert(body, Merchant.class);
		// The hints compare with this store's configuration, so they only fit its own merchant account.
		final boolean own = StringUtils.isNotBlank(store.getAdyenMerchantAccount())
				&& store.getAdyenMerchantAccount().trim().equals(merchantId.trim());
		return new MerchantDetails(merchant, own ? hints(merchant, store) : List.of());
	}

	@Override
	public Page<AdyenStore> stores(final BaseStoreModel store, final String merchantId, final PageRequest page)
	{
		final Map<String, Object> body = read(store,
				"/merchants/" + safe(merchantId, "merchantId") + "/stores" + paging(page.pageNumber(), page.pageSize()),
				"the stores of this merchant account");
		return adyenPage(body, page, AdyenStore.class);
	}

	@Override
	public PaymentMethodSettingsPage paymentMethodSettings(final BaseStoreModel store, final String merchantId,
			final PageRequest page, final String storeId, final String businessLineId)
	{
		final StringBuilder path = new StringBuilder("/merchants/").append(safe(merchantId, "merchantId"))
				.append("/paymentMethodSettings").append(paging(page.pageNumber(), page.pageSize()));
		final String storeFilter = StringUtils.trimToNull(storeId);
		final String businessLine = StringUtils.trimToNull(businessLineId);
		if (storeFilter != null)
		{
			path.append("&storeId=").append(safe(storeFilter, "storeId"));
		}
		if (businessLine != null)
		{
			path.append("&businessLineId=").append(safe(businessLine, "businessLineId"));
		}
		final Map<String, Object> body = read(store, path.toString(), "the payment method settings of this merchant account");
		return new PaymentMethodSettingsPage(adyenPage(body, page, PaymentMethodSetting.class), typesWithErrors(body));
	}

	@Override
	public PaymentMethodSetting paymentMethodSetting(final BaseStoreModel store, final String merchantId,
			final String paymentMethodId)
	{
		final Map<String, Object> body = read(store, "/merchants/" + safe(merchantId, "merchantId")
				+ "/paymentMethodSettings/" + safe(paymentMethodId, "paymentMethodId"), "this payment method setting");
		return convert(body, PaymentMethodSetting.class).withRaw(new LinkedHashMap<>(body));
	}

	// --- hints -----------------------------------------------------------------------------------------

	protected List<MerchantHint> hints(final Merchant merchant, final BaseStoreModel store)
	{
		final List<MerchantHint> hints = new ArrayList<>();
		final MerchantHint capture = captureDelayHint(merchant, store);
		if (capture != null)
		{
			hints.add(capture);
		}
		final MerchantHint prefix = livePrefixHint(merchant, store);
		if (prefix != null)
		{
			hints.add(prefix);
		}
		return hints;
	}

	/** A store that does not capture immediately captures through the plugin, so Adyen must be on {@code manual}. */
	protected MerchantHint captureDelayHint(final Merchant merchant, final BaseStoreModel store)
	{
		final String delay = StringUtils.trimToNull(merchant.captureDelay());
		if (delay == null)
		{
			return null;
		}
		if (Boolean.TRUE.equals(store.getAdyenImmediateCapture()))
		{
			return "immediate".equalsIgnoreCase(delay) ? null : new MerchantHint(MerchantHint.CAPTURE_DELAY_MISMATCH,
					"This store captures payments immediately, but the merchant account's capture delay is '" + delay
							+ "'. Payments would be captured late or not at all.");
		}
		return "manual".equalsIgnoreCase(delay) ? null : new MerchantHint(MerchantHint.CAPTURE_DELAY_MISMATCH,
				"This store captures payments itself, but the merchant account's capture delay is '" + delay
						+ "', so Adyen captures them too. Payments may be captured twice. Set the capture delay to 'manual'.");
	}

	/** A live store needs a prefix; a test store without one is normal. */
	protected MerchantHint livePrefixHint(final Merchant merchant, final BaseStoreModel store)
	{
		final List<String> live = merchant.dataCenters() == null ? List.of()
				: merchant.dataCenters().stream().filter(Objects::nonNull).map(DataCenter::livePrefix).filter(StringUtils::isNotBlank)
						.map(String::trim).toList();
		if (live.isEmpty())
		{
			return null;
		}
		final String prefix = StringUtils.trimToNull(store.getAdyenAPIEndpointPrefix());
		if (prefix == null)
		{
			return !CockpitStoreMode.isTest(store)
					? new MerchantHint(MerchantHint.LIVE_PREFIX_MISMATCH,
							"This store is live but has no live endpoint prefix; the merchant account's is '" + live.get(0) + "'.")
					: null;
		}
		if (live.stream().anyMatch(prefix::equalsIgnoreCase))
		{
			return null;
		}
		return new MerchantHint(MerchantHint.LIVE_PREFIX_MISMATCH, "This store's live endpoint prefix does not match "
				+ "the merchant account's live prefix '" + live.get(0) + "'.");
	}

	// --- reading Adyen ---------------------------------------------------------------------------------

	protected Map<String, Object> read(final BaseStoreModel store, final String path, final String what)
	{
		return body(managementApiClient.get(store, path), what);
	}

	protected Map<String, Object> read(final BaseStoreModel store, final String path, final String what,
			final long deadlineMs)
	{
		return body(managementApiClient.get(store, path, deadlineMs), what);
	}

	protected Map<String, Object> body(final Response response, final String what)
	{
		if (response.ok())
		{
			return response.body();
		}
		if (response.failure() == Failure.MISCONFIGURED)
		{
			// PROVIDER_MISCONFIGURED would be an HTTP 500.
			throw new CockpitApiException(ErrorCode.STORE_NOT_CONNECTED, "The stored Adyen Management API key or endpoint of"
					+ " this store cannot be used. Check the store's Adyen settings.", "store", null);
		}
		if (response.failure() == Failure.NO_KEY)
		{
			throw new CockpitApiException(ErrorCode.STORE_NOT_CONNECTED,
					"This store has no Adyen Management API key. Connect the store first.", "store", null);
		}
		if (response.error() == null)
		{
			throw new CockpitApiException(ErrorCode.PROVIDER_REJECTED, "Adyen refused the request for " + what + ".");
		}
		throw response.error().toException(failureMessage(response.error().code(), what));
	}

	protected String failureMessage(final ErrorCode code, final String what)
	{
		return switch (code)
		{
			case PROVIDER_UNAUTHORISED -> "Adyen did not accept this store's Management API key. Check the key and the"
					+ " store's test mode.";
			case PROVIDER_FORBIDDEN -> "This store's Management API key may not read " + what
					+ ". Give the key the matching role in Adyen.";
			case PROVIDER_NOT_FOUND -> "Adyen does not know " + what + ", or the key cannot see it.";
			default -> null;
		};
	}

	/** Checked, not encoded: RestTemplate would encode an encoded value again. */
	protected String safe(final String value, final String field)
	{
		final String trimmed = StringUtils.trimToNull(value);
		if (trimmed == null || !SAFE_ID.matcher(trimmed).matches())
		{
			throw new CockpitApiException(ErrorCode.INVALID_REQUEST, "The " + field + " is missing or not valid.", field,
					null);
		}
		return trimmed;
	}

	protected String paging(final int pageNumber, final int pageSize)
	{
		return "?pageNumber=" + pageNumber + "&pageSize=" + pageSize;
	}

	protected <T> Page<T> adyenPage(final Map<String, Object> body, final PageRequest page, final Class<T> type)
	{
		final Object links = body.get("_links");
		final Object total = body.get("itemsTotal");
		@SuppressWarnings("unchecked")
		final Map<String, Object> linkMap = links instanceof Map<?, ?> ? (Map<String, Object>) links : null;
		final Page<T> result = pageTranslators.fromAdyen(items(body, type), page, linkMap,
				total instanceof Number n ? n : null);
		if (result.next() == null && hasNext(body, page.pageNumber()))
		{
			return new Page<>(result.items(), result.pageNumber(), result.pageSize(), result.totalItems(),
					String.valueOf(page.pageNumber() + 1));
		}
		return result;
	}

	/** Adyen sends some listings without {@code _links}; then only {@code pagesTotal} tells of a further page. */
	protected boolean hasNext(final Map<String, Object> body, final int pageNumber)
	{
		if (body.get("_links") instanceof Map<?, ?> links)
		{
			return links.get("next") instanceof Map<?, ?> next && next.get("href") instanceof String href
					&& StringUtils.isNotBlank(href);
		}
		return body.get("pagesTotal") instanceof Number pages && pages.intValue() > pageNumber;
	}

	protected List<String> typesWithErrors(final Map<String, Object> body)
	{
		return body.get("typesWithErrors") instanceof List<?> types
				? types.stream().filter(String.class::isInstance).map(String.class::cast).toList()
				: List.of();
	}

	protected <T> List<T> items(final Map<String, Object> body, final Class<T> type)
	{
		if (!(body.get("data") instanceof List<?> data))
		{
			return List.of();
		}
		final List<T> items = new ArrayList<>(data.size());
		for (final Object entry : data)
		{
			if (entry instanceof Map<?, ?>)
			{
				items.add(convert(entry, type));
			}
		}
		return items;
	}

	protected <T> T convert(final Object source, final Class<T> type)
	{
		try
		{
			return CockpitJson.mapper().convertValue(source, type);
		}
		catch (final IllegalArgumentException e)
		{
			throw new CockpitApiException(ErrorCode.PROVIDER_REJECTED, "Adyen answered in a format the cockpit does not"
					+ " understand.");
		}
	}

	public void setManagementApiClient(final ManagementApiClient managementApiClient)
	{
		this.managementApiClient = managementApiClient;
	}

	public void setClock(final LongSupplier clock)
	{
		this.clock = clock;
	}
}
