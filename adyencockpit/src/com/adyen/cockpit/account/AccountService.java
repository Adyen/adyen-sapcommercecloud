package com.adyen.cockpit.account;

import java.util.Collection;

import com.adyen.cockpit.account.dto.AdyenStore;
import com.adyen.cockpit.account.dto.MerchantDetails;
import com.adyen.cockpit.account.dto.MerchantPage;
import com.adyen.cockpit.account.dto.PaymentMethodSetting;
import com.adyen.cockpit.api.page.Page;
import com.adyen.cockpit.api.page.PageRequest;

import de.hybris.platform.store.BaseStoreModel;

/**
 * Reads the Adyen account behind a base store through the Management API, with that store's own key and
 * environment. Every call names its store: there is no global key and no fallback to another store.
 *
 * <p>Every method throws a {@code CockpitApiException} for a failure, never a bare runtime exception: a store
 * without a key is {@code REQUEST_REJECTED}, an Adyen refusal is the matching {@code PROVIDER_*} code.</p>
 */
public interface AccountService
{
	/** The most merchants a search or status filter reads from Adyen before it stops and marks the result truncated. */
	int MAX_MERCHANTS_SCANNED = 1000;

	/** The time a whole-set scan may spend reading Adyen, in milliseconds, before it stops and is marked truncated. */
	long SCAN_BUDGET_MS = 25_000;

	/**
	 * The merchant accounts the store's key can see. Without {@code query} and {@code statuses} this is one page
	 * of Adyen's own listing. With either, the whole set is read (up to {@link #MAX_MERCHANTS_SCANNED}),
	 * filtered here, and paged here.
	 *
	 * @param query    case-insensitive text matched against id, name and city; blank for none
	 * @param statuses Adyen statuses, compared case-insensitively; a merchant matches when it has any of them
	 */
	MerchantPage merchants(BaseStoreModel store, PageRequest page, String query, Collection<String> statuses);

	MerchantDetails merchant(BaseStoreModel store, String merchantId);

	Page<AdyenStore> stores(BaseStoreModel store, String merchantId, PageRequest page);

	/** @param storeId filter forwarded to Adyen, blank for none
	 *  @param businessLineId filter forwarded to Adyen, blank for none */
	Page<PaymentMethodSetting> paymentMethodSettings(BaseStoreModel store, String merchantId, PageRequest page,
			String storeId, String businessLineId);

	/** One setting, with the complete Adyen JSON in {@code raw}. */
	PaymentMethodSetting paymentMethodSetting(BaseStoreModel store, String merchantId, String paymentMethodId);
}
