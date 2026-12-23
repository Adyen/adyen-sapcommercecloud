package com.adyen.cockpit.access;

import java.util.Collection;

import com.adyen.cockpit.api.CockpitPermissions;

import de.hybris.platform.core.model.ItemModel;
import de.hybris.platform.core.model.security.PrincipalModel;
import de.hybris.platform.core.model.user.UserGroupModel;
import de.hybris.platform.core.model.user.UserModel;
import de.hybris.platform.servicelayer.interceptor.InterceptorContext;
import de.hybris.platform.servicelayer.interceptor.InterceptorException;
import de.hybris.platform.servicelayer.interceptor.ValidateInterceptor;
import de.hybris.platform.servicelayer.type.TypeService;
import de.hybris.platform.servicelayer.user.UserService;
import de.hybris.platform.store.BaseStoreModel;

/**
 * Refuses a change of the store assignment by anyone but an administrator. The check is on group membership of
 * the session user, nested groups included, and not on Spring authorities, so it holds for ImpEx, HAC, OCC and
 * every other path to the model, where there is no web authentication.
 *
 * <p>Registered for {@code Principal} (attribute {@code adyenCockpitStores}) and {@code BaseStore} (attribute
 * {@code adyenCockpitPrincipals}), the two ends of the relation. A new item with an empty assignment is not a
 * change and passes.</p>
 *
 * <p>Before the system update that creates the relation, the attribute exists in the generated model classes but not
 * in the type system, and the service layer cannot tell whether it was modified. No assignment can be stored then,
 * so the interceptor stands aside instead of failing every save of a user, group or store (a log-in saves the
 * user).</p>
 */
public class CockpitStoreAssignmentValidateInterceptor implements ValidateInterceptor<ItemModel>
{
	private UserService userService;
	private TypeService typeService;

	@Override
	public void onValidate(final ItemModel model, final InterceptorContext ctx) throws InterceptorException
	{
		final String qualifier = assignmentQualifier(model);
		if (qualifier == null || !isInTypeSystem(model, qualifier) || !ctx.isModified(model, qualifier))
		{
			return;
		}
		if (ctx.isNew(model) && isEmpty(assignmentOf(model)))
		{
			return;
		}
		requireAdministrator();
	}

	/**
	 * Whether the runtime type system knows the relation attribute, i.e. whether the system update that adds it has
	 * run. A type that cannot be read counts as known, so the check below stays in force.
	 */
	protected boolean isInTypeSystem(final ItemModel model, final String qualifier)
	{
		try
		{
			return typeService.hasAttribute(typeService.getComposedTypeForCode(model.getItemtype()), qualifier);
		}
		catch (final RuntimeException e)
		{
			return true;
		}
	}

	/** Refuses the session user unless they are an assignment administrator. */
	protected void requireAdministrator() throws InterceptorException
	{
		if (!isAssignmentAdministrator(userService.getCurrentUser()))
		{
			throw new InterceptorException("Only an administrator may change the Adyen Cockpit store assignment.", this);
		}
	}

	/** The relation attribute this item carries, or null for a type the rule does not cover. */
	protected String assignmentQualifier(final ItemModel model)
	{
		if (model instanceof PrincipalModel)
		{
			return PrincipalModel.ADYENCOCKPITSTORES;
		}
		if (model instanceof BaseStoreModel)
		{
			return BaseStoreModel.ADYENCOCKPITPRINCIPALS;
		}
		return null;
	}

	protected Collection<?> assignmentOf(final ItemModel model)
	{
		return model instanceof PrincipalModel ? ((PrincipalModel) model).getAdyenCockpitStores()
				: ((BaseStoreModel) model).getAdyenCockpitPrincipals();
	}

	protected boolean isEmpty(final Collection<?> values)
	{
		return values == null || values.isEmpty();
	}

	/** Member, directly or through nested groups, of admingroup or adyencockpitadmingroup. */
	protected boolean isAssignmentAdministrator(final UserModel user)
	{
		if (user == null)
		{
			return false;
		}
		return isMember(user, userService.getAdminUserGroup())
				|| isMember(user, groupOrNull(CockpitPermissions.ADMIN_GROUP));
	}

	protected boolean isMember(final UserModel user, final UserGroupModel group)
	{
		return group != null && userService.isMemberOfGroup(user, group);
	}

	/** The group, or null when it does not exist (yet): a system without the essential data has no such group. */
	protected UserGroupModel groupOrNull(final String uid)
	{
		try
		{
			return userService.getUserGroupForUID(uid);
		}
		catch (final RuntimeException e)
		{
			return null;
		}
	}

	public void setUserService(final UserService userService)
	{
		this.userService = userService;
	}

	public void setTypeService(final TypeService typeService)
	{
		this.typeService = typeService;
	}
}
