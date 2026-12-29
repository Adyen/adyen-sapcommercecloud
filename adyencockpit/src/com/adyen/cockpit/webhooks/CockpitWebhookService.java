package com.adyen.cockpit.webhooks;

import com.adyen.cockpit.webhooks.WebhookRequests.Create;
import com.adyen.cockpit.webhooks.WebhookRequests.Update;

import de.hybris.platform.store.BaseStoreModel;

/**
 * Manages the webhooks of a store's merchant account through the Management API. Every refusal is a
 * {@link com.adyen.cockpit.api.CockpitApiException}; a write that finds the store's lock held throws a
 * {@link com.adyen.cockpit.lock.CockpitLockHeldException}.
 */
public interface CockpitWebhookService
{
	/** Every webhook of the store's merchant account, all pages. */
	WebhookList list(BaseStoreModel store);

	/** The standard store webhook, or an advanced one when the request says so. */
	WebhookView create(BaseStoreModel store, Create request);

	/** Saves edited event codes and re-activates; reads the webhook again. */
	WebhookView update(BaseStoreModel store, String webhookId, Update request);

	WebhookView disable(BaseStoreModel store, String webhookId);

	/**
	 * Deletes a webhook. For the store's own webhook on a live store the caller must have retyped the store uid
	 * as {@code storeNameConfirmation}; nothing is deleted otherwise.
	 */
	void delete(BaseStoreModel store, String webhookId, String storeNameConfirmation);
}
