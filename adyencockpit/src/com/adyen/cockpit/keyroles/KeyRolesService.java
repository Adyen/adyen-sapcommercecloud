package com.adyen.cockpit.keyroles;

import de.hybris.platform.store.BaseStoreModel;

/** What a store's Management API key may do, read from Adyen and kept for a short time. */
public interface KeyRolesService
{
	KeyRoles rolesOf(BaseStoreModel store);

	/** Reads the roles from Adyen again, whatever is cached. */
	KeyRoles refresh(BaseStoreModel store);

	/**
	 * @throws com.adyen.cockpit.api.CockpitApiException {@code PROVIDER_ROLE_MISSING} naming the missing roles,
	 *            when the key is known to lack a role one of the features needs
	 */
	void requireRoles(BaseStoreModel store, CockpitFeature... features);

	/**
	 * For a call Adyen answered with 403 although {@link #requireRoles} let it through: a role may have been
	 * taken away since it was cached. Reads the roles again and throws like {@link #requireRoles} when one is
	 * missing. Returns normally otherwise, and the caller reports Adyen's refusal as such.
	 */
	void explainForbidden(BaseStoreModel store, CockpitFeature... features);
}
