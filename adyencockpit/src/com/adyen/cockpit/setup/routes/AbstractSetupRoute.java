package com.adyen.cockpit.setup.routes;

import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.commons.lang3.StringUtils;

import com.adyen.cockpit.api.AbstractCockpitRoute;
import com.adyen.cockpit.api.CockpitAccess;
import com.adyen.cockpit.api.CockpitApiException;
import com.adyen.cockpit.api.ErrorCode;
import com.adyen.cockpit.keyroles.KeyRolesService;
import com.adyen.cockpit.lock.CockpitLockHeldException;
import com.adyen.cockpit.setup.CockpitSetupService;

import de.hybris.platform.store.BaseStoreModel;
import de.hybris.platform.store.services.BaseStoreService;

/**
 * Shared by the store setup routes. They write live credentials into store configuration, so each requires
 * an administrator. The dependencies are set by Spring and the declaration is fixed in the constructor, so
 * a route can be inspected without them.
 */
public abstract class AbstractSetupRoute extends AbstractCockpitRoute
{
	private CockpitSetupService setupService;
	private BaseStoreService baseStoreService;
	private KeyRolesService keyRolesService;

	protected AbstractSetupRoute(final Method method, final String path, final boolean write, final String auditAction)
	{
		super(method, path, CockpitAccess.ADMIN_AUTHORITY, write, auditAction);
	}

	@Override
	public String permissionDeniedMessage()
	{
		return "Connecting a store to Adyen requires a Backoffice administrator.";
	}

	protected CockpitSetupService setup()
	{
		return setupService;
	}

	protected KeyRolesService keyRoles()
	{
		return keyRolesService;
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

	/** The store of that uid, or null when the uid is blank or names no store. */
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

	public void setSetupService(final CockpitSetupService setupService)
	{
		this.setupService = setupService;
	}

	public void setKeyRolesService(final KeyRolesService keyRolesService)
	{
		this.keyRolesService = keyRolesService;
	}

	public void setBaseStoreService(final BaseStoreService baseStoreService)
	{
		this.baseStoreService = baseStoreService;
	}
}
