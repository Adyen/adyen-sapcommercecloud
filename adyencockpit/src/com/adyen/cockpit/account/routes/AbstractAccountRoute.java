package com.adyen.cockpit.account.routes;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.apache.commons.lang3.StringUtils;

import com.adyen.cockpit.account.AccountPermissions;
import com.adyen.cockpit.account.AccountService;
import com.adyen.cockpit.api.AbstractCockpitRoute;
import com.adyen.cockpit.api.CockpitApiException;
import com.adyen.cockpit.api.CockpitRequest;
import com.adyen.cockpit.api.ErrorCode;
import com.adyen.cockpit.api.page.ListQuery;

import de.hybris.platform.store.BaseStoreModel;
import de.hybris.platform.store.services.BaseStoreService;

/** Base of the read-only account routes; the {@code store} parameter names the base store. */
public abstract class AbstractAccountRoute extends AbstractCockpitRoute
{
	protected static final String STORE = "store";

	private AccountService accountService;
	private BaseStoreService baseStoreService;

	protected AbstractAccountRoute(final String path)
	{
		super(Method.GET, path, AccountPermissions.VIEW, false, null);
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
			catch (final RuntimeException e)
			{
				// An unknown uid: refused below like a missing one.
			}
		}
		if (found == null)
		{
			throw new CockpitApiException(ErrorCode.UNKNOWN_STORE, "Unknown base store.", STORE, null);
		}
		return found;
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
}
