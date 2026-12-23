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

/**
 * Shared by the routes of the Adyen account browser. They only read, so none is a write or dangerous route and
 * none has an audit action. Every call is made for the base store the request names with {@code store}; the
 * declaration is fixed in the constructor so a route can be inspected without its dependencies.
 */
public abstract class AbstractAccountRoute extends AbstractCockpitRoute
{
	/** The query parameter that names the base store, on every account route. */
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

	/**
	 * The store the request names.
	 *
	 * @throws CockpitApiException UNKNOWN_STORE when the parameter is blank or names no store
	 */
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
				found = null;
			}
		}
		if (found == null)
		{
			throw new CockpitApiException(ErrorCode.UNKNOWN_STORE, "Unknown base store.", STORE, null);
		}
		return found;
	}

	/** Paging plus the given filter fields; {@code store} is always allowed and nothing is sortable. */
	protected ListQuery listQuery(final CockpitRequest request, final String... filters)
	{
		final Set<String> fields = new LinkedHashSet<>(Set.of(STORE));
		fields.addAll(Set.of(filters));
		return ListQuery.from(request, Set.of(), fields);
	}

	/** The first value of a filter, or null. */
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
