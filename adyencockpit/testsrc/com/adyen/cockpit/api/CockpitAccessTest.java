package com.adyen.cockpit.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.After;
import org.junit.Test;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;

import de.hybris.bootstrap.annotations.UnitTest;

@UnitTest
public class CockpitAccessTest
{
	private final CockpitAccess access = new CockpitAccess();

	@After
	public void clearSecurity()
	{
		SecurityContextHolder.clearContext();
	}

	private static void signIn(final String... authorities)
	{
		final TestingAuthenticationToken token = new TestingAuthenticationToken("someone", "n/a", authorities);
		token.setAuthenticated(true);
		SecurityContextHolder.getContext().setAuthentication(token);
	}

	private static final Map<String, String> LOWEST_GROUP = Map.ofEntries(
			Map.entry(CockpitPermissions.READ, "V"), Map.entry(CockpitPermissions.AUDIT, "V"),
			Map.entry(CockpitPermissions.WEBHOOK_TEST, "O"), Map.entry(CockpitPermissions.OPERATIONS, "O"),
			Map.entry(CockpitPermissions.PAYMENTS, "O"), Map.entry(CockpitPermissions.SETTINGS_CHECKOUT, "C"),
			Map.entry(CockpitPermissions.SETTINGS_TOKENIZATION, "C"),
			Map.entry(CockpitPermissions.SUBSCRIPTIONS_PRODUCTS, "C"), Map.entry(CockpitPermissions.ENVIRONMENT, "A"),
			Map.entry(CockpitPermissions.CREDENTIALS, "A"), Map.entry(CockpitPermissions.NOTIFICATIONS, "A"),
			Map.entry(CockpitPermissions.BILLING, "A"), Map.entry(CockpitPermissions.SYSTEM, "A"));

	/**
	 * The matrix of the roadmap, row by row. V, O, C, A are the viewer, operator, configurator and administrator
	 * groups; operations and payments are O and A only (a configurator does not hold them).
	 */
	private static boolean expected(final String group, final String permission)
	{
		switch (permission)
		{
			case CockpitPermissions.OPERATIONS:
			case CockpitPermissions.PAYMENTS:
				return group.equals("O") || group.equals("A");
			default:
				final String lowest = LOWEST_GROUP.get(permission);
				return "VOCA".indexOf(group) >= "VOCA".indexOf(lowest);
		}
	}

	@Test
	public void everyGroupHoldsExactlyTheRowsOfTheMatrix()
	{
		final Map<String, String> authorities = Map.of("V", CockpitPermissions.VIEWER_AUTHORITY, "O",
				CockpitPermissions.OPERATOR_AUTHORITY, "C", CockpitPermissions.CONFIG_AUTHORITY, "A",
				CockpitPermissions.ADMIN_AUTHORITY);
		assertEquals("every permission is covered by the table", LOWEST_GROUP.keySet(), CockpitPermissions.defaultMatrix().keySet());
		for (final Map.Entry<String, String> group : authorities.entrySet())
		{
			signIn(group.getValue());
			for (final String permission : LOWEST_GROUP.keySet())
			{
				assertEquals(group.getKey() + " / " + permission, expected(group.getKey(), permission),
						access.hasPermission(permission));
			}
		}
	}

	@Test
	public void admingroupHoldsEveryPermissionAndIsAnAdminOfTheCockpit()
	{
		signIn("ROLE_ADMINGROUP");
		for (final String permission : CockpitPermissions.defaultMatrix().keySet())
		{
			assertTrue(permission, access.hasPermission(permission));
		}
		assertTrue(access.hasPermission("adyencockpit.not.in.the.matrix"));
		assertTrue(access.isAdmin());
		assertTrue(access.isCockpitAdmin());
		assertEquals(13, access.effectivePermissions().size());
	}

	@Test
	public void cockpitAdminIsNotAnAdminOfBackoffice()
	{
		signIn(CockpitPermissions.ADMIN_AUTHORITY);
		assertTrue(access.isCockpitAdmin());
		assertFalse(access.isAdmin());
		assertFalse(access.hasPermission("adyencockpit.not.in.the.matrix"));
	}

	@Test
	public void backofficeAdminGroupAndOtherRolesHoldNothing()
	{
		signIn("ROLE_BACKOFFICEADMINGROUP", "ROLE_CUSTOMERMANAGERGROUP");
		assertFalse(access.isCockpitAdmin());
		assertEquals(List.of(), access.effectivePermissions());
		assertFalse(access.hasPermission(CockpitPermissions.READ));
		assertTrue(access.hasPermission(CockpitRoute.AUTHENTICATED));
	}

	@Test
	public void effectivePermissionsAreSortedAndOfTheUsersGroups()
	{
		signIn(CockpitPermissions.OPERATOR_AUTHORITY);
		assertEquals(List.of("adyencockpit.audit", "adyencockpit.operations", "adyencockpit.payments", "adyencockpit.read",
				"adyencockpit.webhook.test"), access.effectivePermissions());
	}

	@Test
	public void nobodyAndAnonymousHoldNothing()
	{
		assertFalse(access.isAuthenticated());
		assertFalse(access.hasPermission(CockpitRoute.AUTHENTICATED));
		assertEquals(List.of(), access.effectivePermissions());
		SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken("key", "anonymousUser",
				AuthorityUtils.createAuthorityList("ROLE_ADMINGROUP")));
		assertFalse(access.isAuthenticated());
		assertFalse(access.isAdmin());
		assertFalse(access.isCockpitAdmin());
		assertFalse(access.hasPermission(CockpitPermissions.READ));
		assertEquals(List.of(), access.effectivePermissions());
	}

	@Test
	public void blankPermissionIsHeldByNobody()
	{
		signIn("ROLE_ADMINGROUP");
		assertFalse(access.hasPermission(""));
		assertFalse(access.hasPermission(null));
	}

	@Test
	public void aMerchantCanRemapAPermissionThroughTheMatrix()
	{
		final Map<String, Set<String>> matrix = new HashMap<>(CockpitPermissions.defaultMatrix());
		matrix.put(CockpitPermissions.CREDENTIALS, Set.of("ROLE_PAYMENTSTEAM"));
		access.setPermissionMatrix(matrix);
		signIn("ROLE_PAYMENTSTEAM");
		assertTrue(access.hasPermission(CockpitPermissions.CREDENTIALS));
		signIn(CockpitPermissions.ADMIN_AUTHORITY);
		assertFalse(access.hasPermission(CockpitPermissions.CREDENTIALS));
	}

	@Test
	public void aCustomConfiguratorGroupIsStoreLimitedOnceAddedToTheLimitedAuthorities()
	{
		final Map<String, Set<String>> matrix = new HashMap<>(CockpitPermissions.defaultMatrix());
		matrix.put(CockpitPermissions.SETTINGS_CHECKOUT, Set.of("ROLE_PAYMENTSCONFIG"));
		access.setPermissionMatrix(matrix);
		try
		{
			access.afterPropertiesSet();
			fail("a remapped configurator group that is not limited must fail the start");
		}
		catch (final IllegalStateException e)
		{
			assertTrue(e.getMessage(), e.getMessage().contains("ROLE_PAYMENTSCONFIG"));
		}

		access.setStoreLimitedAuthorities(Set.of("ROLE_PAYMENTSCONFIG", CockpitPermissions.CONFIG_AUTHORITY));
		access.afterPropertiesSet();
		signIn("ROLE_PAYMENTSCONFIG");
		assertTrue(access.isStoreLimited());
		assertFalse(access.isCockpitAdmin());
		signIn("ROLE_PAYMENTSCONFIG", "ROLE_ADMINGROUP");
		assertFalse("an unlimited authority lifts the limit", access.isStoreLimited());
	}

	@Test
	public void aCustomUnlimitedAuthorityMakesACockpitAdminAndLiftsTheLimit()
	{
		access.setUnlimitedAuthorities(Set.of("ROLE_PAYMENTSLEAD"));
		signIn(CockpitPermissions.CONFIG_AUTHORITY, "ROLE_PAYMENTSLEAD");
		assertTrue(access.isCockpitAdmin());
		assertFalse(access.isStoreLimited());
	}

	@Test
	public void testStoreOnlyPermissionsApplyToAStoreLimitedUserOnly()
	{
		signIn(CockpitPermissions.CONFIG_AUTHORITY);
		assertTrue(access.isTestStoreOnlyForLimitedUser(CockpitPermissions.SETTINGS_TOKENIZATION));
		assertFalse(access.isTestStoreOnlyForLimitedUser(CockpitPermissions.SETTINGS_CHECKOUT));
		assertFalse(access.isTestStoreOnlyForLimitedUser(null));
		signIn(CockpitPermissions.ADMIN_AUTHORITY);
		assertFalse(access.isTestStoreOnlyForLimitedUser(CockpitPermissions.SETTINGS_TOKENIZATION));
	}

	@Test
	public void theDefaultConfigurationPassesTheStartupValidation()
	{
		access.afterPropertiesSet();
	}

	@Test
	public void emptyOrMissingAuthoritySetsFailTheStart()
	{
		final CockpitAccess emptyLimited = new CockpitAccess();
		emptyLimited.setStoreLimitedAuthorities(Set.of());
		assertStartFails(emptyLimited, "storeLimitedAuthorities");
		final CockpitAccess nullLimited = new CockpitAccess();
		nullLimited.setStoreLimitedAuthorities(null);
		assertStartFails(nullLimited, "storeLimitedAuthorities");
		final CockpitAccess emptyUnlimited = new CockpitAccess();
		emptyUnlimited.setUnlimitedAuthorities(Set.of());
		assertStartFails(emptyUnlimited, "unlimitedAuthorities");
		final CockpitAccess nullUnlimited = new CockpitAccess();
		nullUnlimited.setUnlimitedAuthorities(null);
		assertStartFails(nullUnlimited, "unlimitedAuthorities");
	}

	private static void assertStartFails(final CockpitAccess candidate, final String mentioned)
	{
		try
		{
			candidate.afterPropertiesSet();
			fail("expected a startup failure mentioning " + mentioned);
		}
		catch (final IllegalStateException e)
		{
			assertTrue(e.getMessage(), e.getMessage().contains(mentioned));
		}
	}

	@Test
	public void aNullTestStoreOnlySetIsRejectedAndAnEmptyOneIsAllowed()
	{
		try
		{
			access.setTestStoreOnlyPermissions(null);
			fail("null must be rejected");
		}
		catch (final IllegalArgumentException expected)
		{
			// expected
		}
		access.setTestStoreOnlyPermissions(Set.of());
		access.afterPropertiesSet();
		signIn(CockpitPermissions.CONFIG_AUTHORITY);
		assertFalse(access.isTestStoreOnlyForLimitedUser(CockpitPermissions.SETTINGS_TOKENIZATION));
	}
}
