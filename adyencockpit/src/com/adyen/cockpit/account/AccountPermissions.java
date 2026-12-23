package com.adyen.cockpit.account;

import com.adyen.cockpit.api.CockpitRoute;

public final class AccountPermissions
{
	/** Any signed-in user until per-route permission groups are enforced; then the viewer group's authority. */
	public static final String VIEW = CockpitRoute.AUTHENTICATED;

	private AccountPermissions()
	{
	}
}
