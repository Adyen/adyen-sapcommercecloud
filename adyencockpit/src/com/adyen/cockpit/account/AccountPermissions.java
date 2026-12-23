package com.adyen.cockpit.account;

import com.adyen.cockpit.api.CockpitRoute;

/**
 * The permissions of the Adyen account browser routes. They are all read-only, so they need the viewer
 * level of the cockpit's four permission groups.
 */
public final class AccountPermissions
{
	/**
	 * What a route needs to read the Adyen account behind a store. Until per-route permission groups are enforced
	 * this is {@link CockpitRoute#AUTHENTICATED}; once they are, this one constant becomes the authority
	 * of the viewer group and every account route follows.
	 */
	public static final String VIEW = CockpitRoute.AUTHENTICATED;

	private AccountPermissions()
	{
	}
}
