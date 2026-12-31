package com.adyen.cockpit.account;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.Test;

import com.adyen.cockpit.account.FakeManagementApiClient.Call;
import com.adyen.cockpit.account.dto.AdyenStore;
import com.adyen.cockpit.account.dto.Merchant;
import com.adyen.cockpit.account.dto.MerchantPage;
import com.adyen.cockpit.account.dto.PaymentMethodSetting;
import com.adyen.cockpit.account.dto.PaymentMethodSettingsPage;
import com.adyen.cockpit.api.CockpitApiException;
import com.adyen.cockpit.api.CockpitJson;
import com.adyen.cockpit.api.ErrorCode;
import com.adyen.cockpit.api.page.Page;
import com.adyen.cockpit.api.page.PageRequest;
import com.adyen.cockpit.setup.ManagementApiClient;
import com.adyen.cockpit.setup.ManagementApiClient.Failure;

import de.hybris.bootstrap.annotations.UnitTest;
import de.hybris.platform.store.BaseStoreModel;

@UnitTest
public class DefaultAccountServiceTest
{
	private static final PageRequest FIRST = new PageRequest(1, 20, null);

	private FakeManagementApiClient client;
	private DefaultAccountService service;

	private void serve(final java.util.function.Function<Call, ManagementApiClient.Response> answer)
	{
		client = new FakeManagementApiClient(answer);
		service = new DefaultAccountService();
		service.setManagementApiClient(client);
	}

	private static BaseStoreModel store(final String uid, final String key, final Boolean testMode)
	{
		final BaseStoreModel store = mock(BaseStoreModel.class);
		when(store.getUid()).thenReturn(uid);
		when(store.getAdyenManagementApiKey()).thenReturn(key);
		when(store.getAdyenTestMode()).thenReturn(testMode);
		return store;
	}

	private static Map<String, Object> merchant(final int n, final String status, final String city)
	{
		final Map<String, Object> merchant = new LinkedHashMap<>();
		merchant.put("id", String.format("StubMerchant%04d", n));
		merchant.put("name", "Stub merchant " + n);
		merchant.put("status", status);
		merchant.put("merchantCity", city);
		return merchant;
	}

	private static List<Map<String, Object>> merchants(final int count)
	{
		final List<Map<String, Object>> all = new ArrayList<>();
		for (int i = 1; i <= count; i++)
		{
			all.add(merchant(i, "Active", "Stub City"));
		}
		return all;
	}

	private static CockpitApiException refusal(final Runnable call)
	{
		return assertThrows(CockpitApiException.class, call::run);
	}

	// ---- the store's own key and endpoint

	@Test
	public void eachStoreSendsItsOwnKeyToItsOwnEnvironment()
	{
		serve(call -> FakeManagementApiClient.listing(call, merchants(1)));

		service.merchants(store("us", "key-of-us", Boolean.TRUE), FIRST, null, List.of());
		service.merchants(store("eu", "key-of-eu", Boolean.FALSE), FIRST, null, List.of());

		final List<Call> calls = client.calls();
		assertEquals(2, calls.size());
		assertEquals("key-of-us", calls.get(0).key());
		assertTrue(calls.get(0).url(), calls.get(0).url().startsWith(ManagementApiClient.TEST_ENDPOINT + "/merchants"));
		assertEquals("key-of-eu", calls.get(1).key());
		assertTrue(calls.get(1).url(), calls.get(1).url().startsWith(ManagementApiClient.LIVE_ENDPOINT + "/merchants"));
	}

	@Test
	public void aStoreWithoutAKeyIsRejectedWithoutAnyRequestAndNeverBorrowsAnotherStoresKey()
	{
		serve(call -> FakeManagementApiClient.listing(call, merchants(1)));
		service.merchants(store("us", "key-of-us", Boolean.TRUE), FIRST, null, List.of());
		final int before = client.calls().size();

		for (final String missing : new String[] { null, "", "  " })
		{
			final CockpitApiException e = refusal(() -> service.merchants(store("eu", missing, Boolean.TRUE), FIRST, null,
					List.of()));
			assertEquals(ErrorCode.STORE_NOT_CONNECTED, e.code());
			assertEquals(422, e.code().status());
			assertEquals("store", e.field());
			assertEquals("This store has no Adyen Management API key. Connect the store first.", e.getMessage());
		}
		assertEquals("no request is sent for a store without a key", before, client.calls().size());
	}

	@Test
	public void everyOperationUsesTheKeyOfTheStoreItWasCalledWith()
	{
		serve(call -> call.path().endsWith("/paymentMethodSettings/PM1") || call.path().matches("/v3/merchants/M1")
				? FakeManagementApiClient.ok(Map.of("id", "x")) : FakeManagementApiClient.listing(call, List.of()));
		final BaseStoreModel store = store("us", "key-of-us", Boolean.TRUE);

		service.merchants(store, FIRST, null, List.of());
		service.merchants(store, FIRST, "q", List.of());
		service.merchant(store, "M1");
		service.stores(store, "M1", FIRST);
		service.paymentMethodSettings(store, "M1", FIRST, null, null);
		service.paymentMethodSetting(store, "M1", "PM1");

		assertEquals(6, client.calls().size());
		client.calls().forEach(c -> assertEquals("key-of-us", c.key()));
	}

	// ---- Adyen's refusals

	@Test
	public void adyenRefusalsKeepTheirOwnProviderCode()
	{
		final BaseStoreModel store = store("us", "k", Boolean.TRUE);
		serve(call -> FakeManagementApiClient.refused(Failure.UNRECOGNISED, 401, ErrorCode.PROVIDER_UNAUTHORISED));
		assertEquals(ErrorCode.PROVIDER_UNAUTHORISED, refusal(() -> service.merchant(store, "M1")).code());

		serve(call -> FakeManagementApiClient.refused(Failure.FORBIDDEN, 403, ErrorCode.PROVIDER_FORBIDDEN));
		final CockpitApiException forbidden = refusal(() -> service.stores(store, "M1", FIRST));
		assertEquals(ErrorCode.PROVIDER_FORBIDDEN, forbidden.code());
		assertTrue(forbidden.getMessage(), forbidden.getMessage().contains("stores"));
		assertEquals(403, forbidden.details().get("status"));

		serve(call -> FakeManagementApiClient.refused(Failure.REJECTED, 404, ErrorCode.PROVIDER_NOT_FOUND));
		assertEquals(ErrorCode.PROVIDER_NOT_FOUND, refusal(() -> service.paymentMethodSetting(store, "M1", "PM1")).code());
		for (final ErrorCode code : new ErrorCode[] { ErrorCode.PROVIDER_UNAUTHORISED, ErrorCode.PROVIDER_FORBIDDEN,
				ErrorCode.PROVIDER_NOT_FOUND })
		{
			assertEquals(502, code.status());
		}
	}

	@Test
	public void anAnswerOfTheWrongShapeIsAProviderErrorNotAnInternalOne()
	{
		serve(call -> FakeManagementApiClient.ok(Map.of("data", List.of(Map.of("dataCenters", "not-a-list")))));

		final CockpitApiException e = refusal(() -> service.merchants(store("us", "k", Boolean.TRUE), FIRST, null, List.of()));

		assertEquals(ErrorCode.PROVIDER_REJECTED, e.code());
	}

	// ---- paging

	@Test
	public void noPageAtAll()
	{
		serve(call -> FakeManagementApiClient.listing(call, List.of()));

		final MerchantPage result = service.merchants(store("us", "k", Boolean.TRUE), FIRST, null, List.of());

		assertTrue(result.page().items().isEmpty());
		assertEquals(Long.valueOf(0), result.page().totalItems());
		assertNull(result.page().next());
		assertFalse(result.truncated());
	}

	@Test
	public void aSinglePageHasNoNext()
	{
		serve(call -> FakeManagementApiClient.listing(call, merchants(5)));

		final Page<Merchant> page = service.merchants(store("us", "k", Boolean.TRUE), FIRST, null, List.of()).page();

		assertEquals(5, page.items().size());
		assertEquals(Long.valueOf(5), page.totalItems());
		assertNull(page.next());
	}

	@Test
	public void manyPagesGiveNextUntilTheLastAndPassTheRequestedPageToAdyen()
	{
		serve(call -> FakeManagementApiClient.listing(call, merchants(45)));
		final BaseStoreModel store = store("us", "k", Boolean.TRUE);

		final Page<Merchant> first = service.merchants(store, new PageRequest(1, 20, null), null, List.of()).page();
		final Page<Merchant> second = service.merchants(store, new PageRequest(2, 20, null), null, List.of()).page();
		final Page<Merchant> third = service.merchants(store, new PageRequest(3, 20, null), null, List.of()).page();

		assertEquals("2", first.next());
		assertEquals("3", second.next());
		assertNull(third.next());
		assertEquals(5, third.items().size());
		assertEquals(Long.valueOf(45), third.totalItems());
		assertEquals("StubMerchant0021", second.items().get(0).id());
		assertEquals("2", client.calls().get(1).query("pageNumber"));
		assertEquals("20", client.calls().get(1).query("pageSize"));
	}

	// ---- whole-set search

	@Test
	public void aSearchFindsAMerchantThatIsNotOnTheFirstAdyenPage()
	{
		final List<Map<String, Object>> all = merchants(250);
		all.get(229).put("name", "Needle Trading");
		serve(call -> FakeManagementApiClient.listing(call, all));

		final MerchantPage result = service.merchants(store("us", "k", Boolean.TRUE), FIRST, "needle", List.of());

		assertEquals(1, result.page().items().size());
		assertEquals("StubMerchant0230", result.page().items().get(0).id());
		assertEquals(Long.valueOf(1), result.page().totalItems());
		assertFalse(result.truncated());
		assertEquals(3, client.calls().size());
		client.calls().forEach(c -> assertEquals("100", c.query("pageSize")));
	}

	@Test
	public void aSearchReadsEveryPageWhenAdyenSendsNoLinks()
	{
		final List<Map<String, Object>> all = merchants(250);
		all.get(229).put("name", "Needle Trading");
		serve(call -> {
			final Map<String, Object> body = new java.util.LinkedHashMap<>(FakeManagementApiClient.listing(call, all).body());
			body.remove("_links");
			return FakeManagementApiClient.ok(body);
		});

		final MerchantPage result = service.merchants(store("us", "k", Boolean.TRUE), FIRST, "needle", List.of());

		assertEquals(1, result.page().items().size());
		assertFalse(result.truncated());
		assertEquals(3, client.calls().size());
	}

	@Test
	public void theMerchantDetailsCarryThePricingPlanAndTheLivePrefix()
	{
		serve(call -> FakeManagementApiClient.ok(Map.of("id", "M1", "pricingPlan", "stubPlan", "dataCenters",
				List.of(Map.of("name", "default", "livePrefix", "stub-prefix")))));

		final com.adyen.cockpit.account.dto.Merchant merchant = service.merchant(store("us", "k", Boolean.TRUE), "M1")
				.merchant();

		assertEquals("stubPlan", merchant.pricingPlan());
		assertEquals("stub-prefix", merchant.dataCenters().get(0).livePrefix());
	}

	@Test
	public void theSearchMatchesIdNameAndCityIgnoringCase()
	{
		final List<Map<String, Object>> all = merchants(3);
		all.get(1).put("merchantCity", "Amsterdam");
		serve(call -> FakeManagementApiClient.listing(call, all));
		final BaseStoreModel store = store("us", "k", Boolean.TRUE);

		assertEquals("StubMerchant0002", service.merchants(store, FIRST, "AMSTER", List.of()).page().items().get(0).id());
		assertEquals(1, service.merchants(store, FIRST, "stubmerchant0003", List.of()).page().items().size());
		assertEquals(3, service.merchants(store, FIRST, "STUB MERCHANT", List.of()).page().items().size());
		assertEquals(0, service.merchants(store, FIRST, "nothing like it", List.of()).page().items().size());
	}

	@Test
	public void theStatusFilterIsCaseInsensitiveAndWorksOnTheWholeSet()
	{
		final List<Map<String, Object>> all = merchants(150);
		all.get(140).put("status", "Closed");
		all.get(141).put("status", "InactiveWithModifications");
		serve(call -> FakeManagementApiClient.listing(call, all));
		final BaseStoreModel store = store("us", "k", Boolean.TRUE);

		final Page<Merchant> closed = service.merchants(store, FIRST, null, List.of("cLOSED")).page();
		final Page<Merchant> either = service.merchants(store, FIRST, null, List.of("closed", "INACTIVEWITHMODIFICATIONS")).page();

		assertEquals(List.of("StubMerchant0141"), closed.items().stream().map(Merchant::id).toList());
		assertEquals("Closed", closed.items().get(0).status());
		assertEquals(2, either.items().size());
	}

	@Test
	public void theMatchesArePagedAfterFiltering()
	{
		serve(call -> FakeManagementApiClient.listing(call, merchants(120)));
		final BaseStoreModel store = store("us", "k", Boolean.TRUE);

		final Page<Merchant> second = service.merchants(store, new PageRequest(2, 50, null), "stub", List.of()).page();
		final Page<Merchant> beyond = service.merchants(store, new PageRequest(9, 50, null), "stub", List.of()).page();

		assertEquals(50, second.items().size());
		assertEquals("StubMerchant0051", second.items().get(0).id());
		assertEquals(Long.valueOf(120), second.totalItems());
		assertEquals("3", second.next());
		assertTrue(beyond.items().isEmpty());
		assertNull(beyond.next());
	}

	@Test
	public void aSearchStopsAtTheCapAndSaysTheResultIsTruncated()
	{
		serve(call -> FakeManagementApiClient.listing(call, merchants(1200)));

		final MerchantPage result = service.merchants(store("us", "k", Boolean.TRUE), FIRST, "stub", List.of());

		assertTrue(result.truncated());
		assertEquals(AccountService.MAX_MERCHANTS_SCANNED, result.scanLimit());
		assertEquals(Long.valueOf(AccountService.MAX_MERCHANTS_SCANNED), result.page().totalItems());
		assertEquals(10, client.calls().size());
		assertEquals(MerchantPage.LIMIT, result.truncatedReason());
	}

	@Test
	public void aSetExactlyAtTheCapIsNotTruncated()
	{
		serve(call -> FakeManagementApiClient.listing(call, merchants(AccountService.MAX_MERCHANTS_SCANNED)));

		final MerchantPage result = service.merchants(store("us", "k", Boolean.TRUE), FIRST, "stub", List.of());

		assertFalse(result.truncated());
		assertEquals(Long.valueOf(AccountService.MAX_MERCHANTS_SCANNED), result.page().totalItems());
	}

	@Test
	public void aSearchFailingOnALaterPageIsAnErrorNotAPartialResult()
	{
		serve(call -> "2".equals(call.query("pageNumber"))
				? FakeManagementApiClient.refused(Failure.FORBIDDEN, 403, ErrorCode.PROVIDER_FORBIDDEN)
				: FakeManagementApiClient.listing(call, merchants(250)));

		assertEquals(ErrorCode.PROVIDER_FORBIDDEN,
				refusal(() -> service.merchants(store("us", "k", Boolean.TRUE), FIRST, "stub", List.of())).code());
	}

	@Test
	public void aTemporaryFailureOnALaterPageKeepsTheMatchesFoundSoFar()
	{
		for (final ErrorCode code : new ErrorCode[] { ErrorCode.PROVIDER_TIMEOUT, ErrorCode.PROVIDER_UNREACHABLE,
				ErrorCode.PROVIDER_RATE_LIMITED })
		{
			serve(call -> "2".equals(call.query("pageNumber")) ? FakeManagementApiClient.refused(Failure.UNREACHABLE, 0, code)
					: FakeManagementApiClient.listing(call, merchants(250)));
			client.setMaxAttempts(1);

			final MerchantPage result = service.merchants(store("us", "k", Boolean.TRUE), FIRST, "stub", List.of());

			assertTrue(code.name(), result.truncated());
			assertEquals(code.name(), code == ErrorCode.PROVIDER_TIMEOUT ? MerchantPage.TIME : MerchantPage.PROVIDER,
					result.truncatedReason());
			assertEquals(code.name(), Long.valueOf(100), result.page().totalItems());
		}
	}

	@Test
	public void anAdyenServerErrorOnALaterPageKeepsTheMatchesFoundSoFar()
	{
		for (final int status : new int[] { 500, 503 })
		{
			serve(call -> "2".equals(call.query("pageNumber"))
					? FakeManagementApiClient.refused(Failure.REJECTED, status, ErrorCode.PROVIDER_REJECTED)
					: FakeManagementApiClient.listing(call, merchants(250)));
			client.setMaxAttempts(1);

			final MerchantPage result = service.merchants(store("us", "k", Boolean.TRUE), FIRST, "stub", List.of());

			assertEquals(MerchantPage.PROVIDER, result.truncatedReason());
			assertEquals(Long.valueOf(100), result.page().totalItems());
		}
	}

	@Test
	public void aRejectedRequestOnALaterPageIsAnError()
	{
		serve(call -> "2".equals(call.query("pageNumber"))
				? FakeManagementApiClient.refused(Failure.REJECTED, 400, ErrorCode.PROVIDER_REJECTED)
				: FakeManagementApiClient.listing(call, merchants(250)));

		assertEquals(ErrorCode.PROVIDER_REJECTED,
				refusal(() -> service.merchants(store("us", "k", Boolean.TRUE), FIRST, "stub", List.of())).code());
	}

	@Test
	public void aPageBeyondATruncatedResultIsItsLastPage()
	{
		serve(call -> "2".equals(call.query("pageNumber"))
				? FakeManagementApiClient.refused(Failure.REJECTED, 429, ErrorCode.PROVIDER_RATE_LIMITED)
				: FakeManagementApiClient.listing(call, merchants(250)));
		client.setMaxAttempts(1);

		final Page<Merchant> page = service
				.merchants(store("us", "k", Boolean.TRUE), new PageRequest(8, 30, null), "stub", List.of()).page();

		assertEquals(4, page.pageNumber());
		assertEquals(10, page.items().size());
		assertNull(page.next());
	}

	@Test
	public void aTemporaryFailureOnTheFirstPageIsAnError()
	{
		serve(call -> FakeManagementApiClient.refused(Failure.UNREACHABLE, 0, ErrorCode.PROVIDER_TIMEOUT));
		client.setMaxAttempts(1);

		assertEquals(ErrorCode.PROVIDER_TIMEOUT,
				refusal(() -> service.merchants(store("us", "k", Boolean.TRUE), FIRST, "stub", List.of())).code());
	}

	@Test
	public void aScanCallIsNotRetriedPastTheRemainingScanBudget()
	{
		final AtomicLong now = new AtomicLong();
		serve(call ->
		{
			if ("2".equals(call.query("pageNumber")))
			{
				return FakeManagementApiClient.refused(Failure.REJECTED, 500, ErrorCode.PROVIDER_REJECTED);
			}
			now.addAndGet(AccountService.SCAN_BUDGET_MS - 1_000);
			return FakeManagementApiClient.listing(call, merchants(250));
		});
		client.setClock(now::get);
		client.setSleeper(millis -> now.addAndGet(millis));
		service.setClock(now::get);

		final MerchantPage result = service.merchants(store("us", "k", Boolean.TRUE), FIRST, "stub", List.of());

		assertEquals("page 2 is tried once", 2, client.calls().size());
		assertEquals(MerchantPage.PROVIDER, result.truncatedReason());
	}

	@Test
	public void aCallWithItsOwnDeadlineStartsNoRetryPastItAndNeverGetsMoreThanTheClientAllows()
	{
		serve(call -> FakeManagementApiClient.refused(Failure.REJECTED, 500, ErrorCode.PROVIDER_REJECTED));
		final AtomicLong now = new AtomicLong();
		client.setClock(now::get);
		client.setSleeper(millis -> now.addAndGet(millis));
		final BaseStoreModel store = store("us", "k", Boolean.TRUE);

		client.get(store, "/merchants", 1_000);
		assertEquals(1, client.calls().size());
		client.get(store, "/merchants");
		assertEquals("the client's own deadline is unchanged", 4, client.calls().size());

		client.setOverallDeadlineMs(1_000);
		client.get(store, "/merchants", 60_000);
		assertEquals(5, client.calls().size());
	}

	@Test
	public void aSlowScanStopsWhenItsTimeBudgetIsSpentAndIsMarkedTruncatedByTime()
	{
		final AtomicLong now = new AtomicLong();
		serve(call ->
		{
			now.addAndGet(10_000);
			return FakeManagementApiClient.listing(call, merchants(1200));
		});
		service.setClock(now::get);

		final MerchantPage result = service.merchants(store("us", "k", Boolean.TRUE), FIRST, "stub", List.of());

		assertTrue(result.truncated());
		assertEquals(MerchantPage.TIME, result.truncatedReason());
		assertEquals("pages read until 25 s were used", 3, client.calls().size());
		assertEquals(Long.valueOf(300), result.page().totalItems());
	}

	@Test
	public void aFastScanIsNotTruncatedByTime()
	{
		final AtomicLong now = new AtomicLong();
		serve(call -> FakeManagementApiClient.listing(call, merchants(250)));
		service.setClock(now::get);

		final MerchantPage result = service.merchants(store("us", "k", Boolean.TRUE), FIRST, "stub", List.of());

		assertFalse(result.truncated());
		assertNull(result.truncatedReason());
	}

	// ---- an unusable stored key or endpoint

	@Test
	public void anUnusableStoredEndpointIsAStoreNotConnectedNotAServerError()
	{
		serve(call -> new ManagementApiClient.Response(Map.of(), Failure.MISCONFIGURED, 0,
				new com.adyen.cockpit.api.provider.ProviderError(ErrorCode.PROVIDER_MISCONFIGURED,
						com.adyen.cockpit.api.provider.Provider.ADYEN, null, null)));

		final CockpitApiException e = refusal(() -> service.merchant(store("us", "k", Boolean.TRUE), "M1"));

		assertEquals(ErrorCode.STORE_NOT_CONNECTED, e.code());
		assertEquals("store", e.field());
		assertTrue(e.getMessage(), e.getMessage().contains("cannot be used"));
	}

	// ---- hints belong to the store's own merchant account

	private static BaseStoreModel storeOf(final String merchantAccount)
	{
		final BaseStoreModel store = store("us", "k", Boolean.TRUE);
		when(store.getAdyenMerchantAccount()).thenReturn(merchantAccount);
		when(store.getAdyenImmediateCapture()).thenReturn(Boolean.TRUE);
		return store;
	}

	@Test
	public void hintsAreComputedForTheStoresOwnMerchantOnly()
	{
		serve(call -> FakeManagementApiClient.ok(Map.of("id", "StubMerchantA", "captureDelay", "manual")));

		assertEquals(1, service.merchant(storeOf(" StubMerchantA "), "StubMerchantA").hints().size());
		assertEquals("merchant account codes are case-sensitive", List.of(),
				service.merchant(storeOf("stubmerchanta"), "StubMerchantA").hints());
		assertEquals("another merchant of the company", List.of(), service.merchant(storeOf("StubMerchantB"), "StubMerchantA").hints());
		assertEquals("a store with no merchant account", List.of(), service.merchant(storeOf(null), "StubMerchantA").hints());
		assertEquals(List.of(), service.merchant(storeOf(" "), "StubMerchantA").hints());
	}

	// ---- stores

	@Test
	public void theEleventhStoreIsOnTheSecondPage()
	{
		final List<Map<String, Object>> all = new ArrayList<>();
		for (int i = 1; i <= 25; i++)
		{
			all.add(new LinkedHashMap<>(Map.of("id", String.format("ST%04d", i), "reference", "StubStore" + i)));
		}
		serve(call -> FakeManagementApiClient.listing(call, all));
		final BaseStoreModel store = store("us", "k", Boolean.TRUE);

		final Page<AdyenStore> first = service.stores(store, "StubMerchantA", new PageRequest(1, 10, null));
		final Page<AdyenStore> second = service.stores(store, "StubMerchantA", new PageRequest(2, 10, null));

		assertEquals(10, first.items().size());
		assertEquals("2", first.next());
		assertEquals("ST0011", second.items().get(0).id());
		assertEquals("/v3/merchants/StubMerchantA/stores", client.calls().get(0).path());
	}

	// ---- payment method settings

	private static Map<String, Object> setting()
	{
		final Map<String, Object> setting = new LinkedHashMap<>();
		setting.put("id", "PM1");
		setting.put("type", "visa");
		setting.put("enabled", true);
		setting.put("storeIds", List.of("ST1", "ST2"));
		setting.put("storeId", "legacy-field-the-schema-does-not-have");
		setting.put("visa", Map.of("transactionDescription", Map.of("type", "dynamic")));
		return setting;
	}

	@Test
	public void settingsReadStoreIdsAsAListAndForwardTheFilters()
	{
		serve(call -> FakeManagementApiClient.listing(call, List.of(setting())));

		final PaymentMethodSettingsPage page = service.paymentMethodSettings(store("us", "k", Boolean.TRUE), "StubMerchantA",
				FIRST, " ST0001 ", "BL0001");

		assertEquals(List.of("ST1", "ST2"), page.page().items().get(0).storeIds());
		assertNull("a list leaves the raw JSON out", page.page().items().get(0).raw());
		assertEquals("Adyen sent no typesWithErrors", List.of(), page.typesWithErrors());
		final Call call = client.calls().get(0);
		assertEquals("/v3/merchants/StubMerchantA/paymentMethodSettings", call.path());
		assertEquals("ST0001", call.query("storeId"));
		assertEquals("BL0001", call.query("businessLineId"));
	}

	@Test
	public void theTypesAdyenCouldNotLoadAreReturned()
	{
		serve(call -> FakeManagementApiClient.ok(Map.of("data", List.of(setting()), "typesWithErrors",
				List.of("klarna", "swish"))));

		final PaymentMethodSettingsPage result = service.paymentMethodSettings(store("us", "k", Boolean.TRUE),
				"StubMerchantA", FIRST, null, null);

		assertEquals(List.of("klarna", "swish"), result.typesWithErrors());
		assertEquals(1, result.page().items().size());
	}

	@Test
	public void settingsWithoutFiltersSendNone()
	{
		serve(call -> FakeManagementApiClient.listing(call, List.of(setting())));

		service.paymentMethodSettings(store("us", "k", Boolean.TRUE), "StubMerchantA", FIRST, " ", null);

		assertNull(client.calls().get(0).query("storeId"));
		assertNull(client.calls().get(0).query("businessLineId"));
	}

	@Test
	public void settingDetailsCarryTheCompleteAdyenJsonAsRaw()
	{
		serve(call -> FakeManagementApiClient.ok(setting()));

		final PaymentMethodSetting detail = service.paymentMethodSetting(store("us", "k", Boolean.TRUE), "StubMerchantA", "PM1");

		assertEquals("visa", detail.type());
		assertEquals(setting(), detail.raw());
		assertEquals("/v3/merchants/StubMerchantA/paymentMethodSettings/PM1", client.calls().get(0).path());
	}

	// ---- identifiers taken from the request

	@Test
	public void anIdentifierThatCouldChangeTheUrlIsRefusedBeforeAnythingIsSent()
	{
		serve(call -> FakeManagementApiClient.ok(Map.of()));
		final BaseStoreModel store = store("us", "k", Boolean.TRUE);

		for (final String bad : new String[] { null, "", "  ", ".", "..", "...x/", "../me", "a/b", "a?b=c", "a#b", "a%2Fb", "{id}", "a b" })
		{
			assertEquals(String.valueOf(bad), ErrorCode.INVALID_REQUEST, refusal(() -> service.merchant(store, bad)).code());
			assertEquals(ErrorCode.INVALID_REQUEST,
					refusal(() -> service.paymentMethodSetting(store, "M1", bad)).code());
		}
		assertEquals(ErrorCode.INVALID_REQUEST,
				refusal(() -> service.paymentMethodSettings(store, "M1", FIRST, "ST1&pageSize=1", null)).code());
		assertEquals(ErrorCode.INVALID_REQUEST,
				refusal(() -> service.paymentMethodSettings(store, "M1", FIRST, null, "BL1&x=y")).code());
		assertTrue(client.calls().isEmpty());
	}

	// ---- JSON shape

	@Test
	public void aFieldAdyenDidNotSendIsOmittedFromTheJson() throws Exception
	{
		serve(call -> FakeManagementApiClient.ok(Map.of("id", "StubMerchantA", "status", "Active",
				"unknownNewField", "ignored")));

		final String json = CockpitJson.mapper().writeValueAsString(
				service.merchant(store("us", "k", Boolean.TRUE), "StubMerchantA"));

		assertEquals("{\"merchant\":{\"id\":\"StubMerchantA\",\"status\":\"Active\"},\"hints\":[]}", json);
	}
}
