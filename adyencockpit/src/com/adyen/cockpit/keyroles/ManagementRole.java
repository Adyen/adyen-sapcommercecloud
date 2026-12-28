package com.adyen.cockpit.keyroles;

import java.util.Collection;
import java.util.Locale;

/** The Management API roles the cockpit needs, as Adyen names them. */
public enum ManagementRole
{
	/** Adyen offers no read-only variant of this one. */
	API_CREDENTIALS_READ_WRITE("Management API\u2014API credentials read and write", "api credentials read and write"),
	WEBHOOKS_READ_WRITE("Management API\u2014Webhooks read and write", "webhooks read and write"),
	/** Also covered by "Accounts read and write". */
	ACCOUNTS_READ("Management API\u2014Accounts read", "accounts read");

	private final String label;
	private final String marker;

	ManagementRole(final String label, final String marker)
	{
		this.label = label;
		this.marker = marker;
	}

	/** The name to look for in the Customer Area. */
	public String label()
	{
		return label;
	}

	/**
	 * Whether one of the names {@code GET /me} returned is this role. Compared with case, dash characters and
	 * spacing normalised away: Adyen renders the dash inconsistently, even within one response.
	 */
	public boolean heldBy(final Collection<String> roleNames)
	{
		return roleNames.stream().anyMatch(name -> normalise(name).contains(marker));
	}

	private static String normalise(final String role)
	{
		return role.toLowerCase(Locale.ROOT).replaceAll("\\p{Pd}", " ").replaceAll("\\s+", " ").trim();
	}
}
