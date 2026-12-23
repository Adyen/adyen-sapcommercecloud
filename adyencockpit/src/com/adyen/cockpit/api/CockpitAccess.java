package com.adyen.cockpit.api;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.springframework.security.authentication.AuthenticationTrustResolver;
import org.springframework.security.authentication.AuthenticationTrustResolverImpl;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Decides whether the signed-in Backoffice user holds the permission a route declares. Kept apart from the
 * servlet so a route can ask the same question (the bootstrap answers which permissions the user holds),
 * and non-static so a merchant can override it.
 *
 * <p>A permission is a key of the matrix (see {@link CockpitPermissions}), mapped to the authorities that hold
 * it. {@code ROLE_ADMINGROUP} holds every permission. A permission that is neither
 * {@link CockpitRoute#AUTHENTICATED} nor in the matrix is held by {@code ROLE_ADMINGROUP} alone.</p>
 */
public class CockpitAccess
{
	private static final AuthenticationTrustResolver TRUST = new AuthenticationTrustResolverImpl();

	/** Granted by membership of admingroup; the authority Backoffice itself requires for /admin/**. */
	public static final String ADMIN_AUTHORITY = "ROLE_ADMINGROUP";

	private Map<String, Set<String>> permissionMatrix = CockpitPermissions.defaultMatrix();

	/** True when somebody is signed in. An anonymous token is "authenticated" to Spring Security but is nobody. */
	public boolean isAuthenticated()
	{
		return authentication() != null;
	}

	/**
	 * @param permission a key of the permission matrix, or {@link CockpitRoute#AUTHENTICATED} for any
	 *                   authenticated user
	 */
	public boolean hasPermission(final String permission)
	{
		final Set<String> held = authorities();
		if (held == null)
		{
			return false;
		}
		if (CockpitRoute.AUTHENTICATED.equals(permission))
		{
			return true;
		}
		if (permission == null || permission.isBlank())
		{
			return false;
		}
		return holdsPermission(held, permission);
	}

	/**
	 * The same rule Backoffice applies to its own administration area.
	 * UserService.isAdmin is not used: inside Backoffice it resolves to BackofficeUserService, which also
	 * counts backofficeadmingroup, and that group includes roles such as customer support administrators.
	 */
	public boolean isAdmin()
	{
		final Set<String> held = authorities();
		return held != null && held.contains(ADMIN_AUTHORITY);
	}

	/** An administrator of the cockpit: {@code admingroup} or {@code adyencockpitadmingroup}. */
	public boolean isCockpitAdmin()
	{
		final Set<String> held = authorities();
		return held != null && (held.contains(ADMIN_AUTHORITY) || held.contains(CockpitPermissions.ADMIN_AUTHORITY));
	}

	/**
	 * True for a user limited to assigned stores: in the configurator group, and neither a cockpit administrator
	 * nor in {@code admingroup}. Membership of the viewer or operator group does not lift the limit.
	 */
	public boolean isStoreLimited()
	{
		final Set<String> held = authorities();
		return held != null && held.contains(CockpitPermissions.CONFIG_AUTHORITY) && !held.contains(ADMIN_AUTHORITY)
				&& !held.contains(CockpitPermissions.ADMIN_AUTHORITY);
	}

	/** The permissions of the matrix the user holds, sorted. Empty for nobody. */
	public List<String> effectivePermissions()
	{
		final Set<String> held = authorities();
		final Set<String> result = new TreeSet<>();
		if (held != null)
		{
			for (final String permission : permissionMatrix.keySet())
			{
				if (holdsPermission(held, permission))
				{
					result.add(permission);
				}
			}
		}
		return List.copyOf(result);
	}

	protected boolean holdsPermission(final Set<String> held, final String permission)
	{
		if (held.contains(ADMIN_AUTHORITY))
		{
			return true;
		}
		final Collection<String> allowed = permissionMatrix.get(permission);
		if (allowed == null)
		{
			return false;
		}
		for (final String authority : allowed)
		{
			if (held.contains(authority))
			{
				return true;
			}
		}
		return false;
	}

	/** The authorities of the signed-in user, or null when nobody is signed in. */
	protected Set<String> authorities()
	{
		final Authentication authentication = authentication();
		if (authentication == null)
		{
			return null;
		}
		final Set<String> held = new HashSet<>();
		for (final GrantedAuthority authority : authentication.getAuthorities())
		{
			held.add(authority.getAuthority());
		}
		return held;
	}

	protected Authentication authentication()
	{
		final Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		if (authentication == null || !authentication.isAuthenticated() || TRUST.isAnonymous(authentication))
		{
			return null;
		}
		return authentication;
	}

	public Map<String, Set<String>> getPermissionMatrix()
	{
		return permissionMatrix;
	}

	public void setPermissionMatrix(final Map<String, Set<String>> permissionMatrix)
	{
		this.permissionMatrix = permissionMatrix;
	}
}
