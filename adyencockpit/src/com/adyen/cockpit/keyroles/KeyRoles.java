package com.adyen.cockpit.keyroles;

import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.adyen.cockpit.api.ErrorCode;

/**
 * The roles of a store's Management API key as {@code GET /me} last reported them. When they could not be read,
 * {@code failure} says why and nothing is reported missing: Adyen enforces the roles anyway, so a failed check
 * must not take features away.
 */
public record KeyRoles(boolean keyPresent, List<String> names, ErrorCode failure)
{
	public KeyRoles
	{
		names = List.copyOf(names);
	}

	static KeyRoles of(final List<String> names)
	{
		return new KeyRoles(true, names, null);
	}

	static KeyRoles unreadable(final ErrorCode failure)
	{
		return new KeyRoles(true, List.of(), failure);
	}

	static KeyRoles noKey()
	{
		return new KeyRoles(false, List.of(), null);
	}

	/** The role names in a {@code GET /me} answer. */
	public static List<String> namesIn(final Map<String, Object> me)
	{
		return me.get("roles") instanceof List<?> list
				? list.stream().filter(Objects::nonNull).map(Object::toString).toList()
				: List.of();
	}

	/** Whether the roles are known, so that a missing one can be told apart from an unread one. */
	public boolean known()
	{
		return keyPresent && failure == null;
	}

	/** The roles the feature needs and the key lacks; empty when the roles are not known. */
	public List<ManagementRole> missingFor(final CockpitFeature feature)
	{
		return known() ? feature.roles().stream().filter(role -> !role.heldBy(names)).toList() : List.of();
	}
}
