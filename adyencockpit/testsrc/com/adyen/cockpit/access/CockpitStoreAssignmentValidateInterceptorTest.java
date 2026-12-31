package com.adyen.cockpit.access;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Set;

import org.junit.Before;
import org.junit.Test;

import com.adyen.cockpit.api.CockpitPermissions;

import de.hybris.bootstrap.annotations.UnitTest;
import de.hybris.platform.core.model.user.EmployeeModel;
import de.hybris.platform.core.model.user.UserGroupModel;
import de.hybris.platform.core.model.user.UserModel;
import de.hybris.platform.servicelayer.interceptor.InterceptorContext;
import de.hybris.platform.core.model.type.ComposedTypeModel;
import de.hybris.platform.servicelayer.exceptions.AttributeNotSupportedException;
import de.hybris.platform.servicelayer.interceptor.InterceptorException;
import de.hybris.platform.servicelayer.type.TypeService;
import de.hybris.platform.servicelayer.user.UserService;
import de.hybris.platform.store.BaseStoreModel;

@UnitTest
public class CockpitStoreAssignmentValidateInterceptorTest
{
	private final UserService users = mock(UserService.class);
	private final InterceptorContext ctx = mock(InterceptorContext.class);
	private final UserGroupModel adminGroup = mock(UserGroupModel.class);
	private final UserGroupModel cockpitAdminGroup = mock(UserGroupModel.class);
	private final UserModel session = mock(UserModel.class);
	private final EmployeeModel employee = mock(EmployeeModel.class);
	private final BaseStoreModel store = mock(BaseStoreModel.class);
	private final TypeService types = mock(TypeService.class);
	private final ComposedTypeModel composedType = mock(ComposedTypeModel.class);
	private final CockpitStoreAssignmentValidateInterceptor interceptor = new CockpitStoreAssignmentValidateInterceptor();

	@Before
	public void setUp()
	{
		interceptor.setUserService(users);
		interceptor.setTypeService(types);
		when(employee.getItemtype()).thenReturn("Employee");
		when(store.getItemtype()).thenReturn("BaseStore");
		when(types.getComposedTypeForCode(anyString())).thenReturn(composedType);
		when(types.hasAttribute(any(), anyString())).thenReturn(true);
		when(users.getCurrentUser()).thenReturn(session);
		when(users.getAdminUserGroup()).thenReturn(adminGroup);
		when(users.getUserGroupForUID(CockpitPermissions.ADMIN_GROUP)).thenReturn(cockpitAdminGroup);
		when(employee.getAdyenCockpitStores()).thenReturn(Set.of(store));
		when(ctx.isModified(employee, "adyenCockpitStores")).thenReturn(true);
		when(ctx.isModified(store, "adyenCockpitPrincipals")).thenReturn(true);
		when(store.getAdyenCockpitPrincipals()).thenReturn(Set.of(employee));
	}

	private void assertRefused(final de.hybris.platform.core.model.ItemModel model)
	{
		try
		{
			interceptor.onValidate(model, ctx);
			fail("a non-administrator must be refused");
		}
		catch (final InterceptorException e)
		{
			assertTrue(e.getMessage(), e.getMessage().contains("administrator"));
		}
	}

	@Test
	public void anAdmingroupMemberMayChangeTheAssignmentFromEitherSide() throws InterceptorException
	{
		when(users.isMemberOfGroup(session, adminGroup)).thenReturn(true);
		interceptor.onValidate(employee, ctx);
		interceptor.onValidate(store, ctx);
	}

	@Test
	public void aCockpitAdministratorMayChangeTheAssignment() throws InterceptorException
	{
		when(users.isMemberOfGroup(session, cockpitAdminGroup)).thenReturn(true);
		interceptor.onValidate(employee, ctx);
		interceptor.onValidate(store, ctx);
	}

	@Test
	public void aConfiguratorIsRefusedFromEitherSide()
	{
		assertRefused(employee);
		assertRefused(store);
	}

	@Test
	public void whenTheCockpitAdminGroupDoesNotExistYetOnlyAdmingroupCounts() throws InterceptorException
	{
		when(users.getUserGroupForUID(CockpitPermissions.ADMIN_GROUP)).thenThrow(new RuntimeException("unknown"));
		assertRefused(employee);
		when(users.isMemberOfGroup(session, adminGroup)).thenReturn(true);
		interceptor.onValidate(employee, ctx);
	}

	@Test
	public void clearingTheAssignmentIsAChangeToo()
	{
		when(employee.getAdyenCockpitStores()).thenReturn(Set.of());
		assertRefused(employee);
	}

	@Test
	public void anUnrelatedChangeByAnyoneIsNotChecked() throws InterceptorException
	{
		when(ctx.isModified(any(), org.mockito.ArgumentMatchers.eq("adyenCockpitStores"))).thenReturn(false);
		when(ctx.isModified(any(), org.mockito.ArgumentMatchers.eq("adyenCockpitPrincipals"))).thenReturn(false);
		interceptor.onValidate(employee, ctx);
		interceptor.onValidate(store, ctx);
	}

	@Test
	public void aNewItemWithNoAssignmentPassesButOneWithAnAssignmentFromANonAdministratorDoesNot() throws InterceptorException
	{
		when(ctx.isNew(employee)).thenReturn(true);
		when(employee.getAdyenCockpitStores()).thenReturn(null);
		interceptor.onValidate(employee, ctx);
		when(employee.getAdyenCockpitStores()).thenReturn(Set.of());
		interceptor.onValidate(employee, ctx);
		when(ctx.isNew(store)).thenReturn(true);
		when(store.getAdyenCockpitPrincipals()).thenReturn(Set.of());
		interceptor.onValidate(store, ctx);

		when(employee.getAdyenCockpitStores()).thenReturn(Set.of(store));
		assertRefused(employee);
	}

	@Test
	public void beforeTheSystemUpdateASaveIsNotBlockedAndTheModifiedCheckIsNotMade() throws InterceptorException
	{
		// Without the relation in the type system the service layer throws on isModified; a log-in saves the user.
		when(types.hasAttribute(composedType, "adyenCockpitStores")).thenReturn(false);
		when(types.hasAttribute(composedType, "adyenCockpitPrincipals")).thenReturn(false);
		when(ctx.isModified(any(), anyString())).thenThrow(new AttributeNotSupportedException("non-SL", "adyenCockpitStores"));
		interceptor.onValidate(employee, ctx);
		interceptor.onValidate(store, ctx);
		verify(ctx, never()).isModified(any(), anyString());
	}

	@Test
	public void aTypeThatCannotBeReadKeepsTheCheckInForce()
	{
		when(types.getComposedTypeForCode(anyString())).thenThrow(new RuntimeException("type system unavailable"));
		assertRefused(employee);
	}

	// ---- The link item of the relation

	private final CockpitStoreAssignmentLinkInterceptor link = new CockpitStoreAssignmentLinkInterceptor();
	private final de.hybris.platform.core.model.ItemModel linkModel = mock(de.hybris.platform.core.model.ItemModel.class);

	@Test
	public void aNonAdministratorCreatingOrRemovingALinkIsRefused()
	{
		link.setUserService(users);
		try
		{
			link.onValidate(linkModel, ctx);
			fail("creating a link must be refused");
		}
		catch (final InterceptorException e)
		{
			assertTrue(e.getMessage(), e.getMessage().contains("administrator"));
		}
		try
		{
			link.onRemove(linkModel, ctx);
			fail("removing a link must be refused");
		}
		catch (final InterceptorException e)
		{
			assertTrue(e.getMessage(), e.getMessage().contains("administrator"));
		}
	}

	@Test
	public void administratorsMayCreateAndRemoveALink() throws InterceptorException
	{
		link.setUserService(users);
		when(users.isMemberOfGroup(session, cockpitAdminGroup)).thenReturn(true);
		link.onValidate(linkModel, ctx);
		link.onRemove(linkModel, ctx);
		when(users.isMemberOfGroup(session, cockpitAdminGroup)).thenReturn(false);
		when(users.isMemberOfGroup(session, adminGroup)).thenReturn(true);
		link.onValidate(linkModel, ctx);
		link.onRemove(linkModel, ctx);
	}
}
