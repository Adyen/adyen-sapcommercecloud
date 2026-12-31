package com.adyen.cockpit.access;

import de.hybris.platform.core.model.ItemModel;
import de.hybris.platform.servicelayer.interceptor.InterceptorContext;
import de.hybris.platform.servicelayer.interceptor.InterceptorException;
import de.hybris.platform.servicelayer.interceptor.RemoveInterceptor;

/**
 * The same administrator rule for the link item of the relation itself ({@code AdyenCockpitStoreAssignment}):
 * creating, changing or removing a link is a change of the assignment, whichever end it is made from. It reuses
 * the check of {@link CockpitStoreAssignmentValidateInterceptor}.
 */
public class CockpitStoreAssignmentLinkInterceptor extends CockpitStoreAssignmentValidateInterceptor
		implements RemoveInterceptor<ItemModel>
{
	@Override
	public void onValidate(final ItemModel model, final InterceptorContext ctx) throws InterceptorException
	{
		requireAdministrator();
	}

	@Override
	public void onRemove(final ItemModel model, final InterceptorContext ctx) throws InterceptorException
	{
		requireAdministrator();
	}
}
