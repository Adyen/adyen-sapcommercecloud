package com.adyen.cockpit.access;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

import de.hybris.platform.core.model.user.UserModel;
import de.hybris.platform.store.BaseStoreModel;

/**
 * Which base stores a user may work on in the cockpit. Only a configurator is limited to assigned stores;
 * every other cockpit role, and {@code admingroup}, may work on all of them.
 */
public interface CockpitStoreAssignmentService
{
	/**
	 * True when the signed-in user is limited to assigned stores: a member of the configurator group who is
	 * neither a cockpit administrator nor in {@code admingroup}. A user who is also a viewer or an operator is
	 * still limited. That is the conservative reading of the rule: holding a lower role never widens access.
	 */
	boolean isLimited();

	/** The uids of the stores assigned to the user or to any group the user belongs to, nested groups included. Empty for a null user. */
	Set<String> assignedStoreUids(UserModel user);

	/**
	 * The stores the user may see: all of them for an unlimited user, only the assigned ones for a limited
	 * user. The one place lists are filtered, so every route that lists stores answers the same.
	 *
	 * @param uidOf the uid of an element
	 */
	<T> List<T> visibleStores(UserModel user, Collection<T> stores, Function<T, String> uidOf);

	/**
	 * True when the signed-in user is not limited, otherwise only when the store is among the assigned ones. False for a null user. */
	boolean mayAccess(UserModel user, BaseStoreModel store);
}
