package com.adyen.cockpit.account.routes;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.apache.commons.lang3.StringUtils;

import com.adyen.cockpit.access.CockpitStoreAssignmentService;
import com.adyen.cockpit.account.AccountService;
import com.adyen.cockpit.api.AbstractCockpitRoute;
import com.adyen.cockpit.api.CockpitApiException;
import com.adyen.cockpit.api.CockpitPermissions;
import com.adyen.cockpit.api.CockpitRequest;
import com.adyen.cockpit.api.ErrorCode;
import com.adyen.cockpit.api.page.ListQuery;

import de.hybris.platform.servicelayer.exceptions.UnknownIdentifierException;
import de.hybris.platform.servicelayer.user.UserService;
import de.hybris.platform.store.BaseStoreModel;
import de.hybris.platform.store.services.BaseStoreService;

/** Base of the read-only account routes; the {@code store} parameter names the base store. */
public abstract class AbstractAccountRoute extends AbstractCockpitRoute
{
	protected static final String STORE = "store";

	private AccountService accountService;
	private BaseStoreService baseStoreService;
	private CockpitStoreAssignmentService assignmentService;
	private UserService userService;

	protected AbstractAccountRoute(final String path)
	{
		super(Method.GET, path, CockpitPermissions.READ, false, null);
	}

	protected AccountService account()
	{
		return accountService;
	}

	protected BaseStoreModel store(final CockpitRequest request)
	{
		final String uid = StringUtils.trimToNull(request.param(STORE));
		BaseStoreModel found = null;
		if (uid != null)
		{
			try
			{
				found = baseStoreService.getBaseStoreForUid(uid);
			}
			catch (final UnknownIdentifierException e)
			{
				// Refused below like a missing uid.
			}
		}
		requireAssigned(found);
		if (found == null)
		{
			throw new CockpitApiException(ErrorCode.UNKNOWN_STORE, "Unknown base store.", STORE, null);
		}
		return found;
	}

	/** A limited user gets the same refusal for an unknown store, so the answer does not reveal which stores exist. */
	protected void requireAssigned(final BaseStoreModel store)
	{
		if (assignmentService.isLimited()
				&& (store == null || !assignmentService.mayAccess(userService.getCurrentUser(), store)))
		{
			throw new CockpitApiException(ErrorCode.STORE_NOT_ASSIGNED, "This store is not assigned to you.", STORE, null);
		}
	}

	protected ListQuery listQuery(final CockpitRequest request, final String... filters)
	{
		final Set<String> fields = new LinkedHashSet<>(Set.of(STORE));
		fields.addAll(Set.of(filters));
		return ListQuery.from(request, Set.of(), fields);
	}

	protected String first(final ListQuery query, final String filter)
	{
		final List<String> values = query.filters().get(filter);
		return values == null || values.isEmpty() ? null : values.get(0);
	}

	public void setAccountService(final AccountService accountService)
	{
		this.accountService = accountService;
	}

	public void setBaseStoreService(final BaseStoreService baseStoreService)
	{
		this.baseStoreService = baseStoreService;
	}

	public void setAssignmentService(final CockpitStoreAssignmentService assignmentService)
	{
		this.assignmentService = assignmentService;
	}

	public void setUserService(final UserService userService)
	{
		this.userService = userService;
	}
}
