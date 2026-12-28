package com.adyen.cockpit.keyroles;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.adyen.cockpit.api.AbstractCockpitRoute;
import com.adyen.cockpit.api.CockpitAccess;
import com.adyen.cockpit.api.CockpitApiException;
import com.adyen.cockpit.api.CockpitRequest;
import com.adyen.cockpit.api.CockpitResponse;
import com.adyen.cockpit.api.ErrorCode;

import de.hybris.platform.store.BaseStoreModel;
import de.hybris.platform.store.services.BaseStoreService;

/**
 * The roles a store's Management API key holds and what each cockpit feature needs. {@code refresh=true} reads
 * them from Adyen again. A key whose roles could not be read is a normal answer with {@code failure} set, not
 * an error: the features stay available and the page says the check failed.
 */
public class KeyPermissionsRoute extends AbstractCockpitRoute
{
	private KeyRolesService keyRolesService;
	private BaseStoreService baseStoreService;

	public KeyPermissionsRoute()
	{
		super(Method.GET, "/stores/{storeUid}/key-permissions", CockpitAccess.ADMIN_AUTHORITY, false, null);
	}

	@Override
	public CockpitResponse handle(final CockpitRequest request)
	{
		final BaseStoreModel store = store(request.pathVariable("storeUid"));
		final KeyRoles roles = Boolean.parseBoolean(request.param("refresh")) ? keyRolesService.refresh(store)
				: keyRolesService.rolesOf(store);

		final Map<String, Object> body = new LinkedHashMap<>();
		body.put("store", store.getUid());
		body.put("keyPresent", roles.keyPresent());
		body.put("failure", roles.failure());
		body.put("roles", roles.names());
		body.put("features", Arrays.stream(CockpitFeature.values()).map(feature -> describe(feature, roles)).toList());
		return CockpitResponse.ok(body);
	}

	private static Map<String, Object> describe(final CockpitFeature feature, final KeyRoles roles)
	{
		final List<ManagementRole> missing = roles.missingFor(feature);
		final Map<String, Object> view = new LinkedHashMap<>();
		view.put("id", feature.id());
		view.put("available", roles.keyPresent() && missing.isEmpty());
		view.put("requiredRoles", feature.roles().stream().map(ManagementRole::label).toList());
		view.put("missingRoles", missing.stream().map(ManagementRole::label).toList());
		return view;
	}

	private BaseStoreModel store(final String uid)
	{
		BaseStoreModel store = null;
		try
		{
			store = baseStoreService.getBaseStoreForUid(uid);
		}
		catch (final RuntimeException e)
		{
			// The service throws for an unknown uid; reported below like a null answer.
		}
		if (store == null)
		{
			throw new CockpitApiException(ErrorCode.UNKNOWN_STORE, "Unknown base store.", "storeUid", null);
		}
		return store;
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
