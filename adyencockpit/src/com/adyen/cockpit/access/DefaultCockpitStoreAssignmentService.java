package com.adyen.cockpit.access;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

import com.adyen.cockpit.api.CockpitAccess;

import de.hybris.platform.core.model.user.UserGroupModel;
import de.hybris.platform.core.model.user.UserModel;
import de.hybris.platform.servicelayer.user.UserService;
import de.hybris.platform.store.BaseStoreModel;

/**
 * Reads the assignment from the {@code AdyenCockpitStoreAssignment} relation, on the user and on every group
 * the user belongs to. The authority checks are those of {@link CockpitAccess}.
 */
public class DefaultCockpitStoreAssignmentService implements CockpitStoreAssignmentService
{
	private UserService userService;
	private CockpitAccess access = new CockpitAccess();

	@Override
	public boolean isLimited()
	{
		return access.isStoreLimited();
	}

	@Override
	public Set<String> assignedStoreUids(final UserModel user)
	{
		final Set<String> uids = new HashSet<>();
		if (user == null)
		{
			return uids;
		}
		collect(user.getAdyenCockpitStores(), uids);
		// getAllUserGroupsForUser walks the groups of the user and the groups of those groups.
		for (final UserGroupModel group : userService.getAllUserGroupsForUser(user))
		{
			collect(group.getAdyenCockpitStores(), uids);
		}
		return uids;
	}

	@Override
	public boolean mayAccess(final UserModel user, final BaseStoreModel store)
	{
		return !isLimited() || (user != null && store != null && assignedStoreUids(user).contains(store.getUid()));
	}

	@Override
	public <T> List<T> visibleStores(final UserModel user, final Collection<T> stores, final Function<T, String> uidOf)
	{
		if (!isLimited())
		{
			return List.copyOf(stores);
		}
		final Set<String> assigned = assignedStoreUids(user);
		return stores.stream().filter(store -> assigned.contains(uidOf.apply(store))).toList();
	}

	protected void collect(final Set<BaseStoreModel> stores, final Set<String> uids)
	{
		if (stores != null)
		{
			for (final BaseStoreModel store : stores)
			{
				uids.add(store.getUid());
			}
		}
	}

	public void setUserService(final UserService userService)
	{
		this.userService = userService;
	}

	public void setAccess(final CockpitAccess access)
	{
		this.access = access;
	}
}
