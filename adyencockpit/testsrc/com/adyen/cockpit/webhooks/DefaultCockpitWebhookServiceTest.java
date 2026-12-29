package com.adyen.cockpit.webhooks;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.Before;
import org.junit.Test;

import com.adyen.cockpit.api.CockpitApiException;
import com.adyen.cockpit.api.ErrorCode;
import com.adyen.cockpit.lock.CockpitLockHeldException;
import com.adyen.cockpit.lock.CockpitLockService;
import com.adyen.cockpit.lock.CockpitLockService.Operations;
import com.adyen.cockpit.setup.DefaultCockpitSetupService;
import com.adyen.cockpit.webhooks.WebhookRequests.Advanced;
import com.adyen.cockpit.webhooks.WebhookRequests.Create;
import com.adyen.cockpit.webhooks.WebhookRequests.Update;
import com.adyen.cockpit.webhooks.WebhookTestKit.FakeWebhooksApi;

import de.hybris.bootstrap.annotations.UnitTest;
import de.hybris.platform.store.BaseStoreModel;

@UnitTest
public class DefaultCockpitWebhookServiceTest
{
	private static final String STORE_URL = "https://shop.example.com/adyenv6notificationv2/adyen/v6/notification/electronics/json";

	private FakeWebhooksApi adyen;
	private CockpitLockService locks;
	private DefaultCockpitWebhookService service;
	private BaseStoreModel store;

	@Before
	public void setUp()
	{
		adyen = new FakeWebhooksApi();
		locks = WebhookTestKit.lockService();
		final DefaultCockpitSetupService setup = WebhookTestKit.setup(adyen, locks);
		service = WebhookTestKit.service(adyen, setup, locks);
		store = WebhookTestKit.store(false, "sapcc-electronics", "AABBCC");
	}

	private WebhookView only(final String id)
	{
		return service.list(store).webhooks().stream().filter(w -> id.equals(w.id())).findFirst().orElseThrow();
	}

	// ---- list: pages, event codes

	@Test
	public void listsEveryPageOfTheMerchantAccount()
	{
		adyen.pageCap = 2;
		for (int i = 1; i <= 5; i++)
		{
			adyen.add("WH" + i, "https://other.example.com/hook" + i, null);
		}

		final WebhookList list = service.list(store);

		assertEquals(List.of("WH1", "WH2", "WH3", "WH4", "WH5"), list.webhooks().stream().map(WebhookView::id).toList());
		assertEquals("StubMerchantA", list.merchantAccount());
		assertEquals(3, adyen.calls.stream().filter(c -> c.startsWith("GET /merchants/StubMerchantA/webhooks?")).count());
	}

	@Test
	public void readsEventCodesFromAdditionalSettingsIncludeEventCodes()
	{
		adyen.add("WH1", STORE_URL, "sapcc-electronics");
		adyen.webhooks.get("WH1").put("additionalSettings", Map.of("includeEventCodes", List.of("AUTHORISATION", "CAPTURE")));
		adyen.webhooks.get("WH1").put("eventCodes", "not-this-field");
		adyen.add("WH2", "https://other.example.com/hook", null);

		assertEquals(List.of("AUTHORISATION", "CAPTURE"), only("WH1").eventCodes());
		assertEquals(List.of(), only("WH2").eventCodes());
	}

	@Test
	public void theListCarriesTheDefaultCodesAndTheStoresWebhookPath()
	{
		final WebhookList list = service.list(store);

		assertEquals(WebhookEventCodes.DEFAULTS, list.defaultEventCodes());
		assertEquals("/adyenv6notificationv2/adyen/v6/notification/electronics/json", list.storeWebhookPath());
		assertTrue(list.defaultEventCodes().containsAll(List.of("RECURRING_CONTRACT", "REPORT_AVAILABLE", "CHARGEBACK",
				"CHARGEBACK_REVERSED", "NOTIFICATION_OF_CHARGEBACK", "SECOND_CHARGEBACK", "PREARBITRATION_WON")));
	}

	@Test
	public void aStoreWithoutAKeyOrMerchantAccountIsRefusedBeforeAnyCall()
	{
		when(store.getAdyenManagementApiKey()).thenReturn(" ");
		assertEquals(ErrorCode.REQUEST_REJECTED, assertThrows(CockpitApiException.class, () -> service.list(store)).code());
		when(store.getAdyenManagementApiKey()).thenReturn("key");
		when(store.getAdyenMerchantAccount()).thenReturn(null);
		assertEquals(ErrorCode.REQUEST_REJECTED, assertThrows(CockpitApiException.class, () -> service.list(store)).code());
		assertTrue(adyen.calls.isEmpty());
	}

	// ---- URL matching: a match, a different site, a trailing slash, a billing platform

	@Test
	public void aWebhookToTheStoresNotificationPathIsLinkedToTheStore()
	{
		adyen.add("WH1", STORE_URL, "sapcc-electronics");

		assertTrue(only("WH1").linkedToStore());
	}

	@Test
	public void aWebhookToAnotherSitesPathIsNotLinked()
	{
		adyen.add("WH1", "https://shop.example.com/adyenv6notificationv2/adyen/v6/notification/apparel/json", "sapcc-electronics");

		final WebhookView view = only("WH1");
		assertFalse(view.linkedToStore());
		assertNull(view.hmacCheck());
	}

	@Test
	public void aTrailingSlashAndAnotherHostStillMatchTheStoresPath()
	{
		adyen.add("WH1", "https://tunnel.example.org:9002" + STORE_URL.substring(STORE_URL.indexOf("/adyenv6")) + "/",
				"sapcc-electronics");

		assertTrue(only("WH1").linkedToStore());
	}

	@Test
	public void theUsernameMustMatchWhenTheStoreHasOne()
	{
		adyen.add("WH1", STORE_URL, "someone-else");
		assertFalse(only("WH1").linkedToStore());

		when(store.getAdyenNotificationUsername()).thenReturn(null);
		assertTrue("without a stored username only the path decides", only("WH1").linkedToStore());
	}

	@Test
	public void recurlyAndChargebeeUrlsAreBillingPlatformWebhooks()
	{
		adyen.add("WH1", "https://example.recurly.com/webhooks/adyen", null);
		adyen.add("WH2", "https://hooks.chargebee.com/adyen", null);
		adyen.add("WH3", "https://notrecurly.com/hook", null);
		adyen.add("WH4", "https://shop.example.com/hook", null);

		assertEquals("RECURLY", only("WH1").billingPlatform());
		assertEquals("CHARGEBEE", only("WH2").billingPlatform());
		assertNull("a host that merely ends with the letters is not Recurly", only("WH3").billingPlatform());
		assertNull(only("WH4").billingPlatform());
	}

	@Test
	public void theUrlMatchingCanBeOverriddenByASubclass()
	{
		final DefaultCockpitWebhookService custom = WebhookTestKit.service(new DefaultCockpitWebhookService()
		{
			@Override
			protected String billingPlatformOf(final String url)
			{
				return "CUSTOM";
			}
		}, adyen, WebhookTestKit.setup(adyen, locks), locks);
		adyen.add("WH1", "https://shop.example.com/hook", null);

		assertEquals("CUSTOM", custom.list(store).webhooks().get(0).billingPlatform());
	}

	// ---- HMAC check

	private DefaultCockpitWebhookService serviceWithCheckValue(final Optional<String> computed)
	{
		return WebhookTestKit.service(new DefaultCockpitWebhookService()
		{
			@Override
			protected Optional<String> checkValueOf(final String hexHmacKey)
			{
				return computed;
			}
		}, adyen, WebhookTestKit.setup(adyen, locks), locks);
	}

	@Test
	public void theHmacCheckMatchesIgnoringCase()
	{
		adyen.add("WH1", STORE_URL, "sapcc-electronics");
		adyen.webhooks.get("WH1").put("hmacKeyCheckValue", "abc123");

		assertEquals("MATCHES", serviceWithCheckValue(Optional.of("ABC123")).list(store).webhooks().get(0).hmacCheck());
	}

	@Test
	public void theHmacCheckReportsAValueThatDiffers()
	{
		adyen.add("WH1", STORE_URL, "sapcc-electronics");
		adyen.webhooks.get("WH1").put("hmacKeyCheckValue", "abc123");

		assertEquals("DOES_NOT_MATCH", serviceWithCheckValue(Optional.of("ffffff")).list(store).webhooks().get(0).hmacCheck());
	}

	@Test
	public void theHmacCheckCannotBeCheckedWithoutAStoreKeyOrWithoutADocumentedAlgorithm()
	{
		adyen.add("WH1", STORE_URL, "sapcc-electronics");
		adyen.webhooks.get("WH1").put("hmacKeyCheckValue", "abc123");

		assertEquals("the algorithm is unconfirmed, so the default cannot compare", "CANNOT_BE_CHECKED",
				only("WH1").hmacCheck());
		when(store.getAdyenNotificationHMACKey()).thenReturn(null);
		assertEquals("no key on the store", "CANNOT_BE_CHECKED",
				serviceWithCheckValue(Optional.of("abc123")).list(store).webhooks().get(0).hmacCheck());
	}

	@Test
	public void noWebhookViewCarriesTheHmacKeyOrItsCheckValue() throws Exception
	{
		adyen.add("WH1", STORE_URL, "sapcc-electronics");
		adyen.webhooks.get("WH1").put("hmacKeyCheckValue", "check-value-123");
		adyen.webhooks.get("WH1").put("password", "must-not-appear");

		final String json = com.adyen.cockpit.api.CockpitJson.mapper().writeValueAsString(service.list(store));

		assertFalse(json, json.contains("AABBCC"));
		assertFalse(json, json.contains("check-value-123"));
		assertFalse(json, json.contains("must-not-appear"));
	}

	// ---- create

	@Test
	public void createsTheStandardWebhookWithTheDefaultCodesAndSavesTheCredentials()
	{
		final WebhookView created = service.create(store, new Create(null, "https://shop.example.com/", null, null));

		assertEquals("standard", created.type());
		assertEquals(STORE_URL, created.url());
		assertTrue(created.active());
		assertTrue(created.linkedToStore());
		assertEquals(WebhookEventCodes.DEFAULTS, created.eventCodes());
		assertEquals("sapcc-electronics", created.username());
		assertTrue(created.hasPassword());
		verify(store).setAdyenNotificationUsername("sapcc-electronics");
		verify(store).setAdyenNotificationPassword(WebhookTestKit.PASSWORD);
		verify(store).setAdyenNotificationHMACKey(WebhookTestKit.HMAC_KEY);
		assertTrue(adyen.calls.stream().anyMatch(c -> c.endsWith("/generateHmac")));
		verify(locks).acquire(store, Operations.SETUP);
	}

	@Test
	public void createsWithTheEditedEventCodes()
	{
		final WebhookView created = service.create(store,
				new Create(List.of("AUTHORISATION", "RECURRING_CONTRACT", "AUTHORISATION"), "https://shop.example.com", null, null));

		assertEquals(List.of("AUTHORISATION", "RECURRING_CONTRACT"), created.eventCodes());
	}

	@Test
	public void aSecondStandardWebhookIsRefusedNamingTheExistingOne()
	{
		adyen.add("WH-EXISTING", STORE_URL, "sapcc-electronics");

		final CockpitApiException refusal = assertThrows(CockpitApiException.class,
				() -> service.create(store, new Create(null, "https://shop.example.com", null, null)));

		assertEquals(ErrorCode.CONCURRENT_MODIFICATION, refusal.code());
		assertEquals("WH-EXISTING", refusal.details().get("webhookId"));
		assertTrue("nothing was created", adyen.calls.stream().noneMatch(c -> c.startsWith("POST")));
	}

	@Test
	public void aLinkedWebhookOnAnotherOriginDoesNotBlockTheStandardCreate()
	{
		adyen.add("WH-OTHER-ENV", "https://other-env.example.org" + STORE_URL.substring(STORE_URL.indexOf("/adyenv6")),
				"sapcc-electronics");

		final WebhookView created = service.create(store, new Create(null, "https://shop.example.com", null, null));

		assertEquals(STORE_URL, created.url());
		assertEquals(2, adyen.webhooks.size());
		assertTrue("the list still marks both as the store's", service.list(store).webhooks().stream()
				.allMatch(WebhookView::linkedToStore));
	}

	@Test
	public void aTruncatedListMarksItAndRefusesTheStandardCreate()
	{
		final DefaultCockpitWebhookService small = WebhookTestKit.service(new DefaultCockpitWebhookService()
		{
			@Override
			protected int maxPages()
			{
				return 2;
			}
		}, adyen, WebhookTestKit.setup(adyen, locks), locks);
		adyen.pageCap = 2;
		for (int i = 1; i <= 5; i++)
		{
			adyen.add("WH" + i, "https://other.example.com/hook" + i, null);
		}

		final WebhookList list = small.list(store);

		assertTrue(list.truncated());
		assertEquals(4, list.webhooks().size());
		assertFalse(service.list(store).truncated());
		final CockpitApiException refusal = assertThrows(CockpitApiException.class,
				() -> small.create(store, new Create(null, "https://shop.example.com", null, null)));
		assertEquals(ErrorCode.REQUEST_REJECTED, refusal.code());
		assertTrue(adyen.calls.stream().noneMatch(c -> c.startsWith("POST")));
	}

	@Test
	public void anAdvancedWebhookToTheStoresOwnPathIsRefused()
	{
		final CockpitApiException refusal = assertThrows(CockpitApiException.class, () -> service.create(store,
				new Create(null, null, null, new Advanced("standard", STORE_URL + "/", "json", true))));

		assertEquals("advanced.url", refusal.field());
		assertTrue(adyen.calls.isEmpty());
	}

	@Test
	public void aStandardCreateNeedsABaseUrlAndAnHttpsOneWithoutAPath()
	{
		assertEquals("notificationBaseUrl", assertThrows(CockpitApiException.class,
				() -> service.create(store, new Create(null, null, null, null))).field());
		assertEquals("notificationBaseUrl", assertThrows(CockpitApiException.class,
				() -> service.create(store, new Create(null, "http://shop.example.com", null, null))).field());
		assertEquals("notificationBaseUrl", assertThrows(CockpitApiException.class,
				() -> service.create(store, new Create(null, "https://shop.example.com/path", null, null))).field());
		assertTrue(adyen.calls.isEmpty());
	}

	@Test
	public void anEventCodeThatIsNotAnUpperCaseWordIsRefused()
	{
		final CockpitApiException refusal = assertThrows(CockpitApiException.class,
				() -> service.create(store, new Create(List.of("authorisation; drop"), "https://shop.example.com", null, null)));

		assertEquals(ErrorCode.INVALID_REQUEST, refusal.code());
		assertEquals("eventCodes", refusal.field());
	}

	@Test
	public void anAdvancedWebhookNeedsTheAcknowledgement()
	{
		final CockpitApiException refusal = assertThrows(CockpitApiException.class, () -> service.create(store,
				new Create(null, null, null, new Advanced("report-notification", "https://reports.example.com/x", "json", null))));

		assertEquals(ErrorCode.INVALID_REQUEST, refusal.code());
		assertEquals("advanced.acknowledgeUnverified", refusal.field());
		assertTrue(adyen.calls.isEmpty());
	}

	@Test
	public void anAdvancedWebhookIsCreatedWithoutTouchingTheStoresCredentials()
	{
		final WebhookView created = service.create(store, new Create(List.of(), null, null,
				new Advanced("report-notification", "https://reports.example.com/x", "json", true)));

		assertEquals("report-notification", created.type());
		assertFalse(created.linkedToStore());
		assertTrue("no HMAC key is generated", adyen.calls.stream().noneMatch(c -> c.endsWith("/generateHmac")));
		org.mockito.Mockito.verify(store, org.mockito.Mockito.never()).setAdyenNotificationPassword(org.mockito.ArgumentMatchers.anyString());
		org.mockito.Mockito.verify(store, org.mockito.Mockito.never()).setAdyenNotificationHMACKey(org.mockito.ArgumentMatchers.anyString());
		verify(locks).acquire(store, Operations.WEBHOOKS);
	}

	@Test
	public void anAdvancedWebhookNeedsAnHttpsUrl()
	{
		assertEquals("advanced.url", assertThrows(CockpitApiException.class, () -> service.create(store,
				new Create(null, null, null, new Advanced("report-notification", "ftp://x.example.com", "json", true)))).field());
	}

	// ---- edit, disable, delete

	@Test
	public void savedEventCodesAreReturnedWhenTheWebhookIsReadAgain()
	{
		adyen.add("WH1", STORE_URL, "sapcc-electronics");

		final WebhookView updated = service.update(store, "WH1", new Update(List.of("AUTHORISATION", "CHARGEBACK"), true));

		assertEquals(List.of("AUTHORISATION", "CHARGEBACK"), updated.eventCodes());
		assertEquals(List.of("AUTHORISATION", "CHARGEBACK"), only("WH1").eventCodes());
		assertTrue(adyen.calls.contains("PATCH /merchants/StubMerchantA/webhooks/WH1"));
	}

	@Test
	public void anEditKeepsTheOtherAdditionalSettings()
	{
		adyen.add("WH1", STORE_URL, "sapcc-electronics");
		adyen.webhooks.get("WH1").put("additionalSettings",
				Map.of("includeEventCodes", List.of("CAPTURE"), "excludeEventCodes", List.of("PENDING"), "properties",
						Map.of("addAcquirerResult", true)));

		service.update(store, "WH1", new Update(List.of("AUTHORISATION"), null));

		@SuppressWarnings("unchecked")
		final Map<String, Object> settings = (Map<String, Object>) adyen.webhooks.get("WH1").get("additionalSettings");
		assertEquals(Map.of("addAcquirerResult", true), settings.get("properties"));
		assertEquals("only properties and the codes are written back", java.util.Set.of("properties", "includeEventCodes"),
				settings.keySet());
	}

	@Test
	public void editingToInactiveIsRefusedAsDisableIsTheWayToDoThat()
	{
		adyen.add("WH1", STORE_URL, "sapcc-electronics");

		final CockpitApiException refusal = assertThrows(CockpitApiException.class,
				() -> service.update(store, "WH1", new Update(null, false)));

		assertEquals(ErrorCode.INVALID_REQUEST, refusal.code());
		assertEquals("active", refusal.field());
		assertTrue(adyen.calls.isEmpty());
	}

	@Test
	public void disableSendsActiveFalse()
	{
		adyen.add("WH1", STORE_URL, "sapcc-electronics");

		final WebhookView disabled = service.disable(store, "WH1");

		assertFalse(disabled.active());
		assertEquals(Map.of("active", false), adyen.bodies.get(0));
	}

	@Test
	public void deletingAnotherWebhookOfALiveStoreNeedsNoStoreName()
	{
		adyen.add("WH1", "https://other.example.com/hook", null);

		service.delete(store, "WH1", null);

		assertTrue(adyen.webhooks.isEmpty());
	}

	@Test
	public void deletingTheStoresWebhookOnALiveStoreNeedsTheStoreUid()
	{
		adyen.add("WH1", STORE_URL, "sapcc-electronics");

		for (final String typed : new String[] { null, "", "Electronics", "other" })
		{
			final CockpitApiException refusal = assertThrows(CockpitApiException.class, () -> service.delete(store, "WH1", typed));
			assertEquals(ErrorCode.STORE_NAME_MISMATCH, refusal.code());
			assertEquals("confirmation.storeName", refusal.field());
		}
		assertTrue("nothing was deleted", adyen.calls.stream().noneMatch(c -> c.startsWith("DELETE")));

		service.delete(store, "WH1", "electronics");
		assertTrue(adyen.webhooks.isEmpty());
	}

	@Test
	public void aTestStoreNeedsNoStoreNameToDeleteItsWebhook()
	{
		when(store.getAdyenTestMode()).thenReturn(true);
		adyen.add("WH1", STORE_URL, "sapcc-electronics");

		service.delete(store, "WH1", null);

		assertTrue(adyen.webhooks.isEmpty());
		assertEquals("a test store needs no read before the delete", List.of("DELETE /merchants/StubMerchantA/webhooks/WH1"),
				adyen.calls);
	}

	@Test
	public void aRetypedStoreUidNeedsNoReadEither()
	{
		adyen.add("WH1", STORE_URL, "sapcc-electronics");

		service.delete(store, "WH1", "electronics");

		assertEquals(List.of("DELETE /merchants/StubMerchantA/webhooks/WH1"), adyen.calls);
	}

	/** The view's flag and the delete guard use one rule: the path decides, the username does not, and a test store never asks. */
	@Test
	public void deleteRequiresStoreUidIsTrueForAStorePathWebhookOfALiveStoreEvenWithAnotherUsername()
	{
		adyen.add("WH1", STORE_URL, "someone-else");
		adyen.add("WH2", "https://other.example.com/hook", "sapcc-electronics");

		final WebhookView otherUser = only("WH1");
		assertFalse("not linked: another username", otherUser.linkedToStore());
		assertTrue("yet the delete guard asks for the uid", otherUser.deleteRequiresStoreUid());
		assertFalse(only("WH2").deleteRequiresStoreUid());

		when(store.getAdyenTestMode()).thenReturn(true);
		assertFalse("a test store never asks", only("WH1").deleteRequiresStoreUid());
	}

	@Test
	public void anExplicitDefaultPortIsTheSameOrigin()
	{
		assertEquals(service.originOf("https://shop.example.com"), service.originOf("https://SHOP.example.com:443/x"));
		assertEquals(service.originOf("http://shop.example.com"), service.originOf("http://shop.example.com:80"));
		assertFalse(service.originOf("https://shop.example.com").equals(service.originOf("https://shop.example.com:8443")));
		assertFalse("443 is not the default of http",
				service.originOf("http://shop.example.com").equals(service.originOf("http://shop.example.com:443")));
	}

	@Test
	public void theDeleteGuardMatchesOnThePathAloneEvenWithAnotherUsername()
	{
		adyen.add("WH1", STORE_URL, "someone-else");

		assertEquals(ErrorCode.STORE_NAME_MISMATCH,
				assertThrows(CockpitApiException.class, () -> service.delete(store, "WH1", null)).code());
	}

	@Test
	public void aWebhookIdThatIsNotAnIdIsRefusedBeforeAnyCall()
	{
		assertEquals(ErrorCode.INVALID_REQUEST,
				assertThrows(CockpitApiException.class, () -> service.disable(store, "../merchants")).code());
		assertTrue(adyen.calls.isEmpty());
	}

	@Test
	public void aWriteWhileTheStoreIsLockedIsRefusedAndNeverTouchesAdyen()
	{
		when(locks.acquire(store, Operations.WEBHOOKS)).thenThrow(new CockpitLockHeldException("electronics|webhooks",
				"admin", 2, java.time.Instant.parse("2026-12-04T10:30:00Z")));
		adyen.add("WH1", STORE_URL, "sapcc-electronics");

		assertThrows(CockpitLockHeldException.class, () -> service.disable(store, "WH1"));

		assertTrue(adyen.calls.isEmpty());
	}

	@Test
	public void theLockIsReleasedAfterAFailedChange()
	{
		assertThrows(CockpitApiException.class, () -> service.disable(store, "WH-MISSING"));

		verify(locks).release(org.mockito.ArgumentMatchers.any());
	}
}
