package com.adyen.cockpit.access;

import de.hybris.platform.store.BaseStoreModel;

/**
 * The one reading of a store's {@code adyenTestMode} in the cockpit. Only an explicit {@code true} is a test store;
 * {@code false} and an unset flag are live. That is how adyenv6core picks the environment it sends payments to
 * ({@code Boolean.TRUE.equals(store.getAdyenTestMode())}), so the cockpit shows, calls and guards a store as the
 * environment that actually takes its payments. The attribute is mandatory with default true, but stores created
 * before it existed, or by other means, can hold null.
 */
public final class CockpitStoreMode
{
	private CockpitStoreMode()
	{
	}

	/** True only for {@code adyenTestMode = true}. */
	public static boolean isTest(final BaseStoreModel store)
	{
		return store != null && Boolean.TRUE.equals(store.getAdyenTestMode());
	}
}
