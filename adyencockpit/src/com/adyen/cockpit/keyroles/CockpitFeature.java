package com.adyen.cockpit.keyroles;

import java.util.List;
import java.util.stream.Stream;

/**
 * Every cockpit feature that calls the Management API, with the roles it needs. This is the only place that
 * says so: a new feature is added here, its route checks it through {@link KeyRolesService}, and the key
 * permissions view lists it.
 */
public enum CockpitFeature
{
	MERCHANT_ACCOUNTS("merchant-accounts", ManagementRole.ACCOUNTS_READ),
	STOREFRONT_CREDENTIAL("storefront-credential", ManagementRole.API_CREDENTIALS_READ_WRITE),
	WEBHOOK_SETUP("webhook-setup", ManagementRole.WEBHOOKS_READ_WRITE),
	WEBHOOK_TEST("webhook-test", ManagementRole.WEBHOOKS_READ_WRITE);

	private final String id;
	private final List<ManagementRole> roles;

	CockpitFeature(final String id, final ManagementRole... roles)
	{
		this.id = id;
		this.roles = List.of(roles);
	}

	/** Stable name used in the API. */
	public String id()
	{
		return id;
	}

	public List<ManagementRole> roles()
	{
		return roles;
	}

	/** What a key needs to connect a store: the roles of every setup step, without repeats. */
	public static List<ManagementRole> setupRoles()
	{
		return Stream.of(STOREFRONT_CREDENTIAL, WEBHOOK_SETUP, MERCHANT_ACCOUNTS)
				.flatMap(feature -> feature.roles().stream()).distinct().toList();
	}
}
