package com.adyen.cockpit.setup;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import com.adyen.cockpit.setup.ManagementApiClient.Response;
import com.adyen.cockpit.setup.dto.CredentialCheck;
import com.adyen.cockpit.setup.dto.MerchantAccounts;
import com.adyen.cockpit.setup.dto.ProvisionReport;
import com.adyen.cockpit.setup.dto.ProvisionStep;
import com.adyen.cockpit.setup.dto.SetupRequests;
import com.adyen.cockpit.setup.dto.StoreSetupView;

import de.hybris.platform.store.BaseStoreModel;

/**
 * Connects a base store to Adyen, one step at a time: the Management API key, the merchant account, then
 * the credentials the storefront runs on. Each step saves what it produced, so a merchant can stop and
 * come back.
 */
public interface CockpitSetupService
{
	List<StoreSetupView> stores();

	/**
	 * Describes only the given stores, sorted by uid. Describing a store reads its secrets, so a caller that may
	 * show a user some stores only filters first and passes just those.
	 */
	default List<StoreSetupView> stores(final Collection<BaseStoreModel> stores)
	{
		return stores.stream().sorted(java.util.Comparator.comparing(BaseStoreModel::getUid)).map(this::describe).toList();
	}

	StoreSetupView describe(BaseStoreModel store);

	/** The path, relative to a public base URL, that Adyen posts a site's notifications to. */
	String notificationPath(String siteUid);

	/** Stores the key against the store only if Adyen confirms it is active and holds every required role. */
	CredentialCheck saveManagementKey(BaseStoreModel store, String apiKey);

	/** The merchant accounts the store's Management API key can see. */
	MerchantAccounts merchantAccounts(BaseStoreModel store);

	/** Stores the merchant account only if it is one the store's key can see. */
	boolean saveMerchantAccount(BaseStoreModel store, String merchantAccount);

	/** Why provisioning cannot start for this request, or empty when it can. */
	Optional<String> provisionProblem(BaseStoreModel store, SetupRequests.Provision request);

	ProvisionReport provision(BaseStoreModel store, SetupRequests.Provision request);

	/**
	 * What creating the standard store webhook produced.
	 *
	 * @param webhookId the new webhook's id; null when Adyen created none or returned no id
	 * @param hmacSaved true when the HMAC key was generated and saved to the store
	 * @param failure   the Adyen answer that failed, or null when no call failed (an answer without an id)
	 * @param steps     what happened, in the words the provisioning report uses
	 */
	record StandardWebhook(String webhookId, boolean hmacSaved, Response failure, List<ProvisionStep> steps)
	{
	}

	/** The event codes a new standard store webhook asks for when none are chosen; the one source of the list. */
	List<String> defaultEventCodes();

	/**
	 * The one path that creates the standard store webhook: type standard, JSON, active, the given URL, the
	 * username {@code sapcc-<store uid>} and a new password, which are saved to the store, then an HMAC key,
	 * which is saved too. The caller holds the store's lock. {@code eventCodes} null or empty means the default
	 * list.
	 */
	StandardWebhook createStandardWebhook(BaseStoreModel store, String url, List<String> eventCodes);
}
