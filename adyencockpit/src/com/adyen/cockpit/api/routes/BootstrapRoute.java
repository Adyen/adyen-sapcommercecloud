package com.adyen.cockpit.api.routes;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.commons.lang3.StringUtils;

import com.adyen.cockpit.access.CockpitStoreAssignmentService;
import com.adyen.cockpit.api.AbstractCockpitRoute;
import com.adyen.cockpit.api.CockpitAccess;
import com.adyen.cockpit.api.CockpitPermissions;
import com.adyen.cockpit.api.CockpitRequest;
import com.adyen.cockpit.api.CockpitResponse;
import com.adyen.cockpit.servlet.CockpitOriginPolicy;

import de.hybris.platform.servicelayer.user.UserService;
import de.hybris.platform.store.BaseStoreModel;
import de.hybris.platform.store.services.BaseStoreService;

/**
 * What the SPA needs to start: who is signed in, whether that user is an administrator and which stores have
 * a Management key, the permissions the user holds and whether the Origin allowlist is set. Open to any signed-in user, so the SPA can tell a non-administrator why the setup is closed.
 * The perspective is visible to every Backoffice user, so the body also holds one aggregate flag, {@code connected},
 * for everyone: whether at least one base store has a Management API key. It names no store and says nothing about
 * test or live mode; the {@code stores} list stays limited to users who may read the cockpit.
 */
public class BootstrapRoute extends AbstractCockpitRoute
{
	private UserService userService;
	private BaseStoreService baseStoreService;
	private CockpitAccess access = new CockpitAccess();
	private CockpitOriginPolicy originPolicy;
	private CockpitStoreAssignmentService assignmentService;

	public BootstrapRoute()
	{
		super(Method.GET, "/bootstrap", AUTHENTICATED, false, null);
	}

	@Override
	public CockpitResponse handle(final CockpitRequest request)
	{
		final Map<String, Object> body = new LinkedHashMap<>();
		body.put("user", userService.getCurrentUser().getUid());
		body.put("admin", access.isAdmin());
		body.put("cockpitAdmin", access.isCockpitAdmin());
		// A store-limited user is told so, to see that no store is assigned to them rather than that none exist.
		body.put("storeLimited", access.isStoreLimited());
		body.put("permissions", access.effectivePermissions());
		// Only a user who may read the cockpit learns which stores exist: /setup/stores answers 403 to the rest.
		// A configurator sees only the stores assigned to them; everyone else with the permission sees all.
		final Collection<BaseStoreModel> allStores = baseStoreService.getAllBaseStores();
		final List<Map<String, Object>> stores = !access.hasPermission(CockpitPermissions.READ) ? List.of()
				: assignmentService
						.visibleStores(userService.getCurrentUser(), allStores, BaseStoreModel::getUid)
						.stream().map(store -> Map.<String, Object> of("uid", store.getUid(),
								"configured", StringUtils.isNotBlank(store.getAdyenManagementApiKey())))
						.toList();
		body.put("stores", stores);
		body.put("connected", isConnected(allStores));
		body.put("security", Map.of("originAllowlistConfigured", originPolicy != null && originPolicy.isConfigured()));
		return CockpitResponse.ok(body);
	}

	/** True when at least one base store, assigned to the user or not, has a Management API key. */
	protected boolean isConnected(final Collection<BaseStoreModel> allStores)
	{
		return allStores.stream()
				.anyMatch(store -> StringUtils.isNotBlank(store.getAdyenManagementApiKey()));
	}

	public void setUserService(final UserService userService)
	{
		this.userService = userService;
	}

	public void setBaseStoreService(final BaseStoreService baseStoreService)
	{
		this.baseStoreService = baseStoreService;
	}

	public void setAssignmentService(final CockpitStoreAssignmentService assignmentService)
	{
		this.assignmentService = assignmentService;
	}

	public void setOriginPolicy(final CockpitOriginPolicy originPolicy)
	{
		this.originPolicy = originPolicy;
	}

	public void setAccess(final CockpitAccess access)
	{
		this.access = access;
	}
}
