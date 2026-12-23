package com.adyen.cockpit.account;

import java.util.Collection;

import com.adyen.cockpit.account.dto.AdyenStore;
import com.adyen.cockpit.account.dto.MerchantDetails;
import com.adyen.cockpit.account.dto.MerchantPage;
import com.adyen.cockpit.account.dto.PaymentMethodSetting;
import com.adyen.cockpit.account.dto.PaymentMethodSettingsPage;
import com.adyen.cockpit.api.page.Page;
import com.adyen.cockpit.api.page.PageRequest;

import de.hybris.platform.store.BaseStoreModel;

/**
 * Reads the Adyen account behind a base store with that store's own key; there is no fallback to another key.
 * Failures are thrown as {@code CockpitApiException}.
 */
public interface AccountService
{
	/** A search stops after this many merchants and is marked truncated. */
	int MAX_MERCHANTS_SCANNED = 1000;

	/** No further page is requested after this time, and the result is marked truncated. */
	long SCAN_BUDGET_MS = 25_000;

	/** One page of Adyen's listing; with a query or statuses the whole set is read, filtered and paged here. */
	MerchantPage merchants(BaseStoreModel store, PageRequest page, String query, Collection<String> statuses);

	MerchantDetails merchant(BaseStoreModel store, String merchantId);

	Page<AdyenStore> stores(BaseStoreModel store, String merchantId, PageRequest page);

	PaymentMethodSettingsPage paymentMethodSettings(BaseStoreModel store, String merchantId, PageRequest page,
			String storeId, String businessLineId);

	PaymentMethodSetting paymentMethodSetting(BaseStoreModel store, String merchantId, String paymentMethodId);
}
