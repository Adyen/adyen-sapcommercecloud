package com.adyen.cockpit.access;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Set;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import com.adyen.cockpit.api.CockpitPermissions;

import de.hybris.bootstrap.annotations.UnitTest;
import de.hybris.platform.core.model.user.UserGroupModel;
import de.hybris.platform.core.model.user.UserModel;
import de.hybris.platform.servicelayer.user.UserService;
import de.hybris.platform.store.BaseStoreModel;

@UnitTest
public class DefaultCockpitStoreAssignmentServiceTest
{
	private final UserService users = mock(UserService.class);
	private final UserModel user = mock(UserModel.class);
	private final BaseStoreModel own = store("own");
	private final BaseStoreModel viaGroup = store("viaGroup");
	private final BaseStoreModel viaNestedGroup = store("viaNested");
	private final BaseStoreModel unassigned = store("unassigned");
	private DefaultCockpitStoreAssignmentService service;

	private static BaseStoreModel store(final String uid)
	{
		final BaseStoreModel store = mock(BaseStoreModel.class);
		when(store.getUid()).thenReturn(uid);
		return store;
	}

	private static UserGroupModel group(final BaseStoreModel... stores)
	{
		final UserGroupModel group = mock(UserGroupModel.class);
		when(group.getAdyenCockpitStores()).thenReturn(Set.of(stores));
		return group;
	}

	private static void signIn(final String... authorities)
	{
		final TestingAuthenticationToken token = new TestingAuthenticationToken("someone", "n/a", authorities);
		token.setAuthenticated(true);
		SecurityContextHolder.getContext().setAuthentication(token);
	}

	@Before
	public void setUp()
	{
		service = new DefaultCockpitStoreAssignmentService();
		service.setUserService(users);
		when(user.getAdyenCockpitStores()).thenReturn(Set.of(own));
		// The user service is stubbed with a flat set: walking nested groups is DefaultUserService's behaviour, not
		// something these tests prove. "viaNested" is just a second group in that set.
		final UserGroupModel direct = group(viaGroup);
		final UserGroupModel nested = group(viaNestedGroup);
		final UserGroupModel empty = group();
		when(users.getAllUserGroupsForUser(user)).thenReturn(Set.of(direct, nested, empty));
	}

	@After
	public void clearSecurity()
	{
		SecurityContextHolder.clearContext();
	}

	@Test
	public void assignedStoresAreTheUsersOwnPlusThoseOfEveryGroupTheUserServiceReturns()
	{
		assertEquals(Set.of("own", "viaGroup", "viaNested"), service.assignedStoreUids(user));
	}

	@Test
	public void aConfiguratorMayAccessAnOwnAndAGroupStoreButNotAnUnassignedOne()
	{
		signIn(CockpitPermissions.CONFIG_AUTHORITY);
		assertTrue(service.isLimited());
		assertTrue(service.mayAccess(user, own));
		assertTrue(service.mayAccess(user, viaGroup));
		assertTrue(service.mayAccess(user, viaNestedGroup));
		assertFalse(service.mayAccess(user, unassigned));
	}

	@Test
	public void aConfiguratorWithoutAnyAssignmentMayAccessNothing()
	{
		final UserModel nobody = mock(UserModel.class);
		when(nobody.getAdyenCockpitStores()).thenReturn(null);
		when(users.getAllUserGroupsForUser(nobody)).thenReturn(Set.of());
		signIn(CockpitPermissions.CONFIG_AUTHORITY);
		assertEquals(Set.of(), service.assignedStoreUids(nobody));
		assertFalse(service.mayAccess(nobody, own));
	}

	@Test
	public void administratorsAreNotLimited()
	{
		for (final String authority : new String[] { CockpitPermissions.ADMIN_AUTHORITY, "ROLE_ADMINGROUP" })
		{
			signIn(authority);
			assertFalse(authority, service.isLimited());
			assertTrue(authority, service.mayAccess(user, unassigned));
		}
	}

	@Test
	public void aConfiguratorWhoIsAlsoAnAdministratorIsNotLimited()
	{
		signIn(CockpitPermissions.CONFIG_AUTHORITY, CockpitPermissions.ADMIN_AUTHORITY);
		assertFalse(service.isLimited());
		signIn(CockpitPermissions.CONFIG_AUTHORITY, "ROLE_ADMINGROUP");
		assertFalse(service.isLimited());
		assertTrue(service.mayAccess(user, unassigned));
	}

	@Test
	public void viewersAndOperatorsAreNotLimitedBecauseTheStoreRuleTargetsConfiguratorsOnly()
	{
		for (final String authority : new String[] { CockpitPermissions.VIEWER_AUTHORITY,
				CockpitPermissions.OPERATOR_AUTHORITY })
		{
			signIn(authority);
			assertFalse(authority, service.isLimited());
			assertTrue(authority, service.mayAccess(user, unassigned));
		}
	}

	@Test
	public void aConfiguratorWhoIsAlsoAViewerOrOperatorIsStillLimited()
	{
		signIn(CockpitPermissions.CONFIG_AUTHORITY, CockpitPermissions.VIEWER_AUTHORITY,
				CockpitPermissions.OPERATOR_AUTHORITY);
		assertTrue(service.isLimited());
		assertFalse(service.mayAccess(user, unassigned));
	}

	@Test
	public void aNullUserHasNoStoresAndALimitedOneNoAccessAndNothingThrows()
	{
		signIn(CockpitPermissions.CONFIG_AUTHORITY);
		assertEquals(Set.of(), service.assignedStoreUids(null));
		assertFalse(service.mayAccess(null, own));
		signIn(CockpitPermissions.ADMIN_AUTHORITY);
		assertTrue("an unlimited user is never refused because of a null user", service.mayAccess(null, own));
	}

	@Test
	public void visibleStoresAreFilteredForALimitedUserOnlyAndOnePlaceDoesIt()
	{
		final java.util.List<BaseStoreModel> all = java.util.List.of(own, viaGroup, unassigned);
		signIn(CockpitPermissions.CONFIG_AUTHORITY);
		assertEquals(java.util.List.of(own, viaGroup), service.visibleStores(user, all, BaseStoreModel::getUid));
		signIn(CockpitPermissions.ADMIN_AUTHORITY);
		assertEquals(all, service.visibleStores(user, all, BaseStoreModel::getUid));
	}

	@Test
	public void nobodySignedInIsNotLimitedBecauseTheServletRefusesThemEarlier()
	{
		assertFalse(service.isLimited());
	}
}
