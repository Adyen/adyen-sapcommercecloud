package com.adyen.cockpit.api;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.springframework.beans.factory.InitializingBean;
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
public class CockpitAccess implements InitializingBean
{
	private static final AuthenticationTrustResolver TRUST = new AuthenticationTrustResolverImpl();

	/** Granted by membership of admingroup; the authority Backoffice itself requires for /admin/**. */
	public static final String ADMIN_AUTHORITY = "ROLE_ADMINGROUP";

	private Map<String, Set<String>> permissionMatrix = CockpitPermissions.defaultMatrix();

	/** Authorities that limit a user to the stores assigned to them. See {@link #setStoreLimitedAuthorities}. */
	private Set<String> storeLimitedAuthorities = Set.of(CockpitPermissions.CONFIG_AUTHORITY);

	/** Authorities that lift every limit: the cockpit administrators. See {@link #setUnlimitedAuthorities}. */
	private Set<String> unlimitedAuthorities = Set.of(ADMIN_AUTHORITY, CockpitPermissions.ADMIN_AUTHORITY);

	/** Permissions a store-limited user may use on a test store only. See {@link #setTestStoreOnlyPermissions}. */
	private Set<String> testStoreOnlyPermissions = Set.of(CockpitPermissions.SETTINGS_TOKENIZATION);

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

	/**
	 * An administrator of the cockpit: holds one of the unlimited authorities, by default {@code admingroup} or
	 * {@code adyencockpitadmingroup}.
	 */
	public boolean isCockpitAdmin()
	{
		final Set<String> held = authorities();
		return held != null && holdsAny(held, unlimitedAuthorities);
	}

	/**
	 * True for a user limited to assigned stores: holds one of the store-limited authorities (by default the
	 * configurator group) and none of the unlimited ones. Membership of the viewer or operator group does not
	 * lift the limit.
	 */
	public boolean isStoreLimited()
	{
		final Set<String> held = authorities();
		return held != null && holdsAny(held, storeLimitedAuthorities) && !holdsAny(held, unlimitedAuthorities);
	}

	/**
	 * True when a store-limited user may use this permission on a test store only; the servlet then refuses the
	 * call on a live store. False for a user who is not store-limited.
	 */
	public boolean isTestStoreOnlyForLimitedUser(final String permission)
	{
		return permission != null && testStoreOnlyPermissions.contains(permission) && isStoreLimited();
	}

	protected boolean holdsAny(final Set<String> held, final Collection<String> authorities)
	{
		if (authorities != null)
		{
			for (final String authority : authorities)
			{
				if (held.contains(authority))
				{
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * Fails the start of the application when the limits would be open: both authority sets must be set and not
	 * empty, and every authority the matrix grants a store-scoped permission must be in one of them, so that a
	 * merchant who remaps the matrix to a group of its own cannot forget to limit it. The store-scoped
	 * permissions are those of {@link #storeScopedPermissions()}.
	 */
	@Override
	public void afterPropertiesSet()
	{
		requireNotEmpty("storeLimitedAuthorities", storeLimitedAuthorities);
		requireNotEmpty("unlimitedAuthorities", unlimitedAuthorities);
		if (testStoreOnlyPermissions == null)
		{
			throw new IllegalStateException("testStoreOnlyPermissions must be set (it may be empty).");
		}
		for (final String permission : storeScopedPermissions())
		{
			final Collection<String> granted = permissionMatrix.get(permission);
			if (granted == null)
			{
				continue;
			}
			for (final String authority : granted)
			{
				if (!storeLimitedAuthorities.contains(authority) && !unlimitedAuthorities.contains(authority))
				{
					throw new IllegalStateException("The permission matrix grants " + permission + " to " + authority
							+ ", which is in neither storeLimitedAuthorities nor unlimitedAuthorities. Add it to"
							+ " storeLimitedAuthorities, or its members get every store.");
				}
			}
		}
	}

	/**
	 * The permissions that act on one store's configuration, held by the configurator: checkout settings,
	 * tokenization settings, subscription products, and whatever is test-store-only. The read-only permissions
	 * and those of the operator (webhook tests, operations, payments) are not store-limited by design.
	 */
	protected Set<String> storeScopedPermissions()
	{
		final Set<String> scoped = new HashSet<>(Set.of(CockpitPermissions.SETTINGS_CHECKOUT,
				CockpitPermissions.SETTINGS_TOKENIZATION, CockpitPermissions.SUBSCRIPTIONS_PRODUCTS));
		if (testStoreOnlyPermissions != null)
		{
			scoped.addAll(testStoreOnlyPermissions);
		}
		return scoped;
	}

	protected void requireNotEmpty(final String name, final Set<String> authorities)
	{
		if (authorities == null || authorities.isEmpty())
		{
			throw new IllegalStateException(name + " must be set and not empty: an empty set would leave nobody "
					+ "limited or nobody unlimited.");
		}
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

	public Set<String> getStoreLimitedAuthorities()
	{
		return storeLimitedAuthorities;
	}

	/**
	 * The authorities whose holders may work on assigned stores only. A merchant who remaps the permission matrix
	 * to a group of its own must add that configurator group here, or its members get no store limit.
	 */
	public void setStoreLimitedAuthorities(final Set<String> storeLimitedAuthorities)
	{
		this.storeLimitedAuthorities = storeLimitedAuthorities;
	}

	public Set<String> getUnlimitedAuthorities()
	{
		return unlimitedAuthorities;
	}

	/** The authorities of the cockpit administrators: no store limit, and the live-store rule does not apply. */
	public void setUnlimitedAuthorities(final Set<String> unlimitedAuthorities)
	{
		this.unlimitedAuthorities = unlimitedAuthorities;
	}

	public Set<String> getTestStoreOnlyPermissions()
	{
		return testStoreOnlyPermissions;
	}

	/** Permissions a store-limited user may use on a test store only (the configurator's tokenization settings). */
	public void setTestStoreOnlyPermissions(final Set<String> testStoreOnlyPermissions)
	{
		if (testStoreOnlyPermissions == null)
		{
			throw new IllegalArgumentException("testStoreOnlyPermissions must not be null; use an empty set for none.");
		}
		this.testStoreOnlyPermissions = testStoreOnlyPermissions;
	}
}
