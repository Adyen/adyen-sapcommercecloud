package com.adyen.cockpit.setup.routes;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import org.apache.commons.lang3.StringUtils;

import com.adyen.cockpit.access.CockpitStoreAssignmentService;
import com.adyen.cockpit.api.AbstractCockpitRoute;
import com.adyen.cockpit.api.CockpitPermissions;
import com.adyen.cockpit.api.CockpitApiException;
import com.adyen.cockpit.api.ErrorCode;
import com.adyen.cockpit.lock.CockpitLockHeldException;
import com.adyen.cockpit.setup.CockpitSetupService;

import de.hybris.platform.servicelayer.user.UserService;
import de.hybris.platform.store.BaseStoreModel;
import de.hybris.platform.store.services.BaseStoreService;

/**
 * Shared by the store setup routes. Only the writes put live credentials into store configuration, so only they
 * need the credentials permission (administrators); the reads answer presence flags and identifiers, never a
 * secret, so they need the read permission, and a configurator's reads are limited to the assigned stores. The dependencies are set by Spring and the declaration is fixed in the constructor, so
 * a route can be inspected without them.
 */
public abstract class AbstractSetupRoute extends AbstractCockpitRoute
{
	private CockpitSetupService setupService;
	private BaseStoreService baseStoreService;
	private CockpitStoreAssignmentService assignmentService;
	private UserService userService;

	protected AbstractSetupRoute(final Method method, final String path, final boolean write, final String auditAction)
	{
		super(method, path, write ? CockpitPermissions.CREDENTIALS : CockpitPermissions.READ, write, auditAction);
	}

	@Override
	public String permissionDeniedMessage()
	{
		return write() ? "Changing a store's Adyen connection requires an Adyen Cockpit administrator."
				: super.permissionDeniedMessage();
	}

	protected CockpitSetupService setup()
	{
		return setupService;
	}

	/**
	 * The 409 for a store whose setup lock another run holds. The message names the holder and the expiry
	 * (ISO-8601); the same three values are in {@code details} for the page.
	 */
	protected CockpitApiException operationInProgress(final CockpitLockHeldException held)
	{
		final Map<String, Object> details = new LinkedHashMap<>();
		details.put("holderUser", held.holderUser());
		details.put("holderNode", held.holderNode());
		details.put("expiresAt", held.expiresAt().toString());
		return new CockpitApiException(ErrorCode.OPERATION_IN_PROGRESS,
				"Another change to this store's Adyen setup is already running, started by " + held.holderUser()
						+ " on node " + held.holderNode() + ". Wait for it to finish; its lock expires at "
						+ held.expiresAt() + ".",
				null, details);
	}

	/**
	 * The stores the signed-in user may see, from a list of any element that carries a store uid. Protected so a
	 * merchant can override it.
	 */
	protected <T> List<T> visibleStores(final List<T> stores, final Function<T, String> uidOf)
	{
		return assignmentService.visibleStores(userService.getCurrentUser(), stores, uidOf);
	}

	/**
	 * Refuses a store the signed-in user is not assigned to. For a limited user an unknown uid is refused the
	 * same way, so the answer does not tell existing store uids from unknown ones.
	 */
	protected void requireAssigned(final BaseStoreModel store)
	{
		if (assignmentService.isLimited() && (store == null || !assignmentService.mayAccess(userService.getCurrentUser(), store)))
		{
			throw new CockpitApiException(ErrorCode.STORE_NOT_ASSIGNED, "This store is not assigned to you.", "store", null);
		}
	}

	/**
	 * The store of that uid, or null when the uid is blank or names no store. The uid comes from the query or the
	 * body, not the path, so the servlet's store assignment check does not see it. The writes need the
	 * credentials permission (administrators, never limited); a read a configurator may call, or any later
	 * route, must call {@link #requireAssigned} for the store it reads here.
	 */
	protected BaseStoreModel store(final String uid)
	{
		if (StringUtils.isBlank(uid))
		{
			return null;
		}
		try
		{
			return baseStoreService.getBaseStoreForUid(uid);
		}
		catch (final RuntimeException e)
		{
			return null;
		}
	}

	/** Every base store, before any limit of the signed-in user is applied. */
	protected List<BaseStoreModel> allStores()
	{
		return baseStoreService.getAllBaseStores();
	}

	public void setAssignmentService(final CockpitStoreAssignmentService assignmentService)
	{
		this.assignmentService = assignmentService;
	}

	public void setUserService(final UserService userService)
	{
		this.userService = userService;
	}

	public void setSetupService(final CockpitSetupService setupService)
	{
		this.setupService = setupService;
	}

	public void setBaseStoreService(final BaseStoreService baseStoreService)
	{
		this.baseStoreService = baseStoreService;
	}
}
