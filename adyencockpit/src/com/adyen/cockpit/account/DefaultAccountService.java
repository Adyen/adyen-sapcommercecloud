package com.adyen.cockpit.account;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;

import com.adyen.cockpit.account.dto.AdyenStore;
import com.adyen.cockpit.account.dto.DataCenter;
import com.adyen.cockpit.account.dto.Merchant;
import com.adyen.cockpit.account.dto.MerchantDetails;
import com.adyen.cockpit.account.dto.MerchantHint;
import com.adyen.cockpit.account.dto.MerchantPage;
import com.adyen.cockpit.account.dto.PaymentMethodSetting;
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

/**
 * {@link AccountService} on the untyped {@link ManagementApiClient}: Adyen's JSON is read into the cockpit's own
 * records, so the cockpit does not depend on the Adyen Java library.
 *
 * <p>Identifiers taken from a request (merchant id, payment method id, the filters forwarded to Adyen) are
 * checked against {@link #SAFE_ID} instead of being encoded. They end up in a URL the client hands to Spring's
 * {@code RestTemplate}, which would encode an already encoded {@code %} a second time; an identifier of Adyen
 * never needs more than letters, digits, dot, dash and underscore, and refusing the rest rules out a value that
 * changes the path or the query.</p>
 */
public class DefaultAccountService implements AccountService
{
	/** Largest page Adyen allows for these listings; used when the whole merchant set is read. */
	protected static final int SCAN_PAGE_SIZE = 100;
	protected static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,127}");

	private ManagementApiClient managementApiClient;
	private PageTranslators pageTranslators = new PageTranslators();
	private LongSupplier clock = System::currentTimeMillis;
	private long scanBudgetMs = SCAN_BUDGET_MS;

	@Override
	public MerchantPage merchants(final BaseStoreModel store, final PageRequest page, final String query,
			final Collection<String> statuses)
	{
		final List<String> wantedStatuses = statuses == null ? List.of()
				: statuses.stream().filter(StringUtils::isNotBlank).map(String::trim).toList();
		final String text = StringUtils.trimToNull(query);
		if (text == null && wantedStatuses.isEmpty())
		{
			final Map<String, Object> body = read(store, "/merchants" + paging(page.pageNumber(), page.pageSize()),
					"the merchant accounts");
			return new MerchantPage(adyenPage(body, page, Merchant.class), false, null, MAX_MERCHANTS_SCANNED);
		}
		return searched(store, page, text, wantedStatuses);
	}

	/** Reads every page of Adyen's listing (to the cap), filters it, and pages the matches. */
	protected MerchantPage searched(final BaseStoreModel store, final PageRequest page, final String text,
			final List<String> statuses)
	{
		final List<Merchant> matches = new ArrayList<>();
		int scanned = 0;
		String truncatedReason = null;
		final long startedAt = clock.getAsLong();
		for (int number = 1;; number++)
		{
			final Map<String, Object> body = read(store, "/merchants" + paging(number, SCAN_PAGE_SIZE),
					"the merchant accounts");
			final List<Merchant> items = items(body, Merchant.class);
			scanned += items.size();
			for (final Merchant merchant : items)
			{
				if (matches(merchant, text, statuses))
				{
					matches.add(merchant);
				}
			}
			if (items.isEmpty() || !hasNext(body))
			{
				break;
			}
			if (scanned >= MAX_MERCHANTS_SCANNED)
			{
				truncatedReason = MerchantPage.LIMIT;
				break;
			}
			if (clock.getAsLong() - startedAt >= scanBudgetMs)
			{
				// The scan shares one budget: an account with many slow pages must not hold a request thread for minutes.
				truncatedReason = MerchantPage.TIME;
				break;
			}
		}
		final int from = (int) Math.min((long) (page.pageNumber() - 1) * page.pageSize(), matches.size());
		final int to = Math.min(from + page.pageSize(), matches.size());
		final String next = to < matches.size() ? String.valueOf(page.pageNumber() + 1) : null;
		return new MerchantPage(new Page<>(matches.subList(from, to), page.pageNumber(), page.pageSize(),
				Long.valueOf(matches.size()), next), truncatedReason != null, truncatedReason, MAX_MERCHANTS_SCANNED);
	}

	/** The merchant has one of the statuses (when any are given) and the text is in its id, name or city. */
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

	private static boolean contains(final String value, final String lowerCaseNeedle)
	{
		return value != null && value.toLowerCase(Locale.ROOT).contains(lowerCaseNeedle);
	}

	@Override
	public MerchantDetails merchant(final BaseStoreModel store, final String merchantId)
	{
		final Map<String, Object> body = read(store, "/merchants/" + safe(merchantId, "merchantId"), "this merchant account");
		final Merchant merchant = convert(body, Merchant.class);
		// The hints compare the merchant with this store's configuration, so they only make sense for the store's
		// own merchant account; another merchant of the same company says nothing about this store.
		final boolean own = StringUtils.isNotBlank(store.getAdyenMerchantAccount())
				&& store.getAdyenMerchantAccount().trim().equalsIgnoreCase(merchantId.trim());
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
	public Page<PaymentMethodSetting> paymentMethodSettings(final BaseStoreModel store, final String merchantId,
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
		return adyenPage(read(store, path.toString(), "the payment method settings of this merchant account"), page,
				PaymentMethodSetting.class);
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

	/** What the merchant account says that the store's own configuration contradicts. Empty when they agree. */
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

	/**
	 * A store that captures immediately needs the merchant capture delay {@code immediate}. Any other store
	 * captures by itself in the plugin, so the merchant account must not capture too: the only agreeing delay is
	 * {@code manual}; {@code immediate} or a number of days would capture a second time. No hint when Adyen did
	 * not send a delay.
	 */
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

	/**
	 * The store's endpoint prefix must be one of the merchant's live prefixes. A live store without any prefix is
	 * reported too, because live requests need it; a test store without one is normal.
	 */
	protected MerchantHint livePrefixHint(final Merchant merchant, final BaseStoreModel store)
	{
		final List<String> live = merchant.dataCenters() == null ? List.of()
				: merchant.dataCenters().stream().map(DataCenter::livePrefix).filter(StringUtils::isNotBlank)
						.map(String::trim).toList();
		if (live.isEmpty())
		{
			return null;
		}
		final String prefix = StringUtils.trimToNull(store.getAdyenAPIEndpointPrefix());
		if (prefix == null)
		{
			return Boolean.FALSE.equals(store.getAdyenTestMode())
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

	/**
	 * One GET with the store's key. A failure becomes a {@link CockpitApiException}: a store without a key is
	 * {@code REQUEST_REJECTED} (a 422, the merchant's to fix, and nothing was sent), anything else the
	 * {@code PROVIDER_*} code the client classified, with a message that names what could not be read.
	 */
	protected Map<String, Object> read(final BaseStoreModel store, final String path, final String what)
	{
		final Response response = managementApiClient.get(store, path);
		if (response.ok())
		{
			return response.body();
		}
		if (response.failure() == Failure.MISCONFIGURED)
		{
			// A bad stored endpoint is the store's to fix; PROVIDER_MISCONFIGURED would be an HTTP 500.
			throw new CockpitApiException(ErrorCode.REQUEST_REJECTED, "The stored Adyen Management API key or endpoint of"
					+ " this store cannot be used. Check the store's Adyen settings.", "store", null);
		}
		if (response.failure() == Failure.NO_KEY)
		{
			throw new CockpitApiException(ErrorCode.REQUEST_REJECTED,
					"This store has no Adyen Management API key. Connect the store first.", "store", null);
		}
		if (response.error() == null)
		{
			throw new CockpitApiException(ErrorCode.PROVIDER_REJECTED, "Adyen refused the request for " + what + ".");
		}
		throw response.error().toException(failureMessage(response.error().code(), what));
	}

	/** English text for a merchant; null leaves the generic message of the error code. */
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

	/** The id if it is a plain identifier; blank or anything that could change the URL is INVALID_REQUEST. */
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
		return pageTranslators.fromAdyen(items(body, type), page, linkMap, total instanceof Number n ? n : null);
	}

	protected boolean hasNext(final Map<String, Object> body)
	{
		return body.get("_links") instanceof Map<?, ?> links && links.get("next") instanceof Map<?, ?> next
				&& next.get("href") instanceof String href && StringUtils.isNotBlank(href);
	}

	/** The {@code data} entries as records; no {@code data} (an empty account) is an empty list. */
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

	/** For tests: the clock the scan budget is measured on. */
	public void setClock(final LongSupplier clock)
	{
		this.clock = clock;
	}

	public void setScanBudgetMs(final long scanBudgetMs)
	{
		this.scanBudgetMs = scanBudgetMs;
	}

	public void setPageTranslators(final PageTranslators pageTranslators)
	{
		this.pageTranslators = pageTranslators;
	}
}
