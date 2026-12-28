package com.adyen.cockpit.keyroles;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.adyen.cockpit.api.CockpitApiException;
import com.adyen.cockpit.api.ErrorCode;
import com.adyen.cockpit.stubs.StubbedManagementApi;

import de.hybris.bootstrap.annotations.UnitTest;
import de.hybris.platform.store.BaseStoreModel;

/** The key's roles, read from the Management API stub. */
@UnitTest
public class DefaultKeyRolesServiceTest
{
	private static final String API_CREDENTIALS = "Management API\u2014API credentials read and write";
	private static final String WEBHOOKS = "Management API\u2014Webhooks read and write";

	private final AtomicLong now = new AtomicLong(1_000_000);
	private final BaseStoreModel store = StubbedManagementApi.store("electronics", StubbedManagementApi.KEY);
	private StubbedManagementApi api;
	private DefaultKeyRolesService service;

	@Before
	public void setUp()
	{
		api = new StubbedManagementApi();
		service = new DefaultKeyRolesService();
		service.setManagementApiClient(api.client());
		service.setClock(now::get);
	}

	@After
	public void tearDown()
	{
		api.close();
	}

	private int calls()
	{
		return api.stub().requests().size();
	}

	@Test
	public void aKeyWithAllRolesMayUseEveryFeature()
	{
		final KeyRoles roles = service.rolesOf(store);

		assertTrue(roles.known());
		for (final CockpitFeature feature : CockpitFeature.values())
		{
			assertEquals(feature.id(), List.of(), roles.missingFor(feature));
			service.requireRoles(store, feature);
		}
	}

	@Test
	public void aMissingRoleIsA403ThatNamesFeatureAndRoles()
	{
		api.stub().profile("missing-roles");

		final CockpitApiException refused = assertThrows(CockpitApiException.class,
				() -> service.requireRoles(store, CockpitFeature.STOREFRONT_CREDENTIAL, CockpitFeature.WEBHOOK_SETUP));

		assertEquals(ErrorCode.PROVIDER_ROLE_MISSING, refused.code());
		assertEquals(403, refused.code().status());
		assertEquals("storefront-credential", refused.details().get("feature"));
		assertEquals(List.of(API_CREDENTIALS, WEBHOOKS), refused.details().get("missingRoles"));
		assertTrue(refused.getMessage(), refused.getMessage().contains(API_CREDENTIALS));
		assertTrue(refused.getMessage(), refused.getMessage().contains(WEBHOOKS));
		// "Webhooks read" alone does not cover the test; "Accounts read" does cover the account list.
		assertThrows(CockpitApiException.class, () -> service.requireRoles(store, CockpitFeature.WEBHOOK_TEST));
		service.requireRoles(store, CockpitFeature.MERCHANT_ACCOUNTS);
	}

	@Test
	public void rolesAreReadOnceUntilTheTimeToLiveEnds()
	{
		service.rolesOf(store);
		now.addAndGet(DefaultKeyRolesService.TTL_MS - 1);
		service.rolesOf(store);
		assertEquals(1, calls());

		now.addAndGet(1);
		service.rolesOf(store);
		assertEquals(2, calls());
	}

	@Test
	public void aReplacedKeyAndAnotherEnvironmentAreNoticedAtOnce()
	{
		when(store.getAdyenTestMode()).thenReturn(Boolean.TRUE);
		service.rolesOf(store);
		when(store.getAdyenManagementApiKey()).thenReturn("AQE-another-fake-key");
		service.rolesOf(store);
		assertEquals(2, calls());
		assertEquals("AQE-another-fake-key", api.stub().requests().get(1).headers().get("x-api-key"));

		when(store.getAdyenTestMode()).thenReturn(Boolean.FALSE);
		service.rolesOf(store);
		assertEquals(3, calls());
	}

	@Test
	public void storesDoNotShareRoles()
	{
		service.rolesOf(store);
		service.rolesOf(StubbedManagementApi.store("apparel", "AQE-apparel-fake-key"));

		assertEquals(2, calls());
		assertEquals("AQE-apparel-fake-key", api.stub().requests().get(1).headers().get("x-api-key"));
	}

	@Test
	public void refreshIgnoresTheCache()
	{
		service.rolesOf(store);
		api.stub().profile("missing-roles");

		assertEquals(List.of(), service.rolesOf(store).missingFor(CockpitFeature.WEBHOOK_TEST));
		assertEquals(List.of(ManagementRole.WEBHOOKS_READ_WRITE),
				service.refresh(store).missingFor(CockpitFeature.WEBHOOK_TEST));
		assertEquals(List.of(ManagementRole.WEBHOOKS_READ_WRITE),
				service.rolesOf(store).missingFor(CockpitFeature.WEBHOOK_TEST));
	}

	@Test
	public void rolesThatCannotBeReadBlockNothingAndAreAskedForAgainSoon()
	{
		api.stub().profile("401");
		final KeyRoles roles = service.rolesOf(store);

		assertFalse(roles.known());
		assertEquals(ErrorCode.PROVIDER_UNAUTHORISED, roles.failure());
		service.requireRoles(store, CockpitFeature.values());
		assertEquals("the failure is cached", 1, calls());

		api.stub().profile("missing-roles");
		now.addAndGet(DefaultKeyRolesService.FAILURE_TTL_MS);
		assertThrows(CockpitApiException.class, () -> service.requireRoles(store, CockpitFeature.WEBHOOK_TEST));
	}

	@Test
	public void aRoleTakenAwayExplainsAForbiddenAnswer()
	{
		service.requireRoles(store, CockpitFeature.WEBHOOK_TEST);
		// The key still holds every role: Adyen refused for another reason.
		service.explainForbidden(store, CockpitFeature.WEBHOOK_TEST);

		api.stub().profile("missing-roles");
		final CockpitApiException refused = assertThrows(CockpitApiException.class,
				() -> service.explainForbidden(store, CockpitFeature.WEBHOOK_TEST));
		assertEquals(ErrorCode.PROVIDER_ROLE_MISSING, refused.code());
	}

	@Test
	public void aStoreWithoutAKeyIsNotAskedAbout()
	{
		final KeyRoles roles = service.rolesOf(StubbedManagementApi.store("bare", " "));

		assertFalse(roles.keyPresent());
		assertFalse(roles.known());
		assertEquals(0, calls());
	}
}
