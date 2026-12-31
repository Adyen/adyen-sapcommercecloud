package com.adyen.cockpit.account;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.function.Function;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.adyen.cockpit.account.dto.AdyenStore;
import com.adyen.cockpit.account.dto.Merchant;
import com.adyen.cockpit.account.dto.MerchantDetails;
import com.adyen.cockpit.account.dto.MerchantHint;
import com.adyen.cockpit.account.dto.PaymentMethodSetting;
import com.adyen.cockpit.api.ErrorCode;
import com.adyen.cockpit.api.page.Page;
import com.adyen.cockpit.api.page.PageRequest;
import com.adyen.cockpit.setup.ManagementApiClient;
import com.adyen.cockpit.stubs.LoopbackGuard;
import com.adyen.cockpit.stubs.StubServer;
import com.fasterxml.jackson.databind.JsonNode;

import de.hybris.bootstrap.annotations.UnitTest;
import de.hybris.platform.store.BaseStoreModel;

/** Which mappings are recorded and which are synthetic: {@code testsrc/stubs/README.md}. */
@UnitTest
public class AccountStubContractTest
{
	private StubServer stub;
	private ManagementApiClient client;
	private DefaultAccountService service;
	private BaseStoreModel store;

	@Before
	public void setUp()
	{
		LoopbackGuard.reset();
		stub = StubServer.start("management");
		client = new ManagementApiClient(1_000, 2_000, LoopbackGuard::wrap)
		{
			@Override
			public String endpointFor(final BaseStoreModel any)
			{
				return stub.baseUrl() + "/v3";
			}
		};
		service = new DefaultAccountService();
		service.setManagementApiClient(client);
		store = mock(BaseStoreModel.class);
		when(store.getUid()).thenReturn("us");
		when(store.getAdyenManagementApiKey()).thenReturn("stub-key-for-contract-tests");
		when(store.getAdyenMerchantAccount()).thenReturn("StubMerchantA");
		when(store.getAdyenTestMode()).thenReturn(Boolean.FALSE);
		when(store.getAdyenImmediateCapture()).thenReturn(Boolean.FALSE);
		when(store.getAdyenAPIEndpointPrefix()).thenReturn("stub1a2b3c4d5e-StubCompany");
	}

	@After
	public void tearDown()
	{
		client.destroy();
		stub.close();
		assertTrue(LoopbackGuard.violations().toString(), LoopbackGuard.violations().isEmpty());
	}

	@Test
	public void merchantDetailsCarryTheRecordedFields()
	{
		final MerchantDetails details = service.merchant(store, "StubMerchantA");

		final Merchant merchant = details.merchant();
		assertEquals("StubMerchantA", merchant.id());
		assertEquals("stub-name-1", merchant.name());
		assertEquals("StubCompany", merchant.companyId());
		assertEquals("manual", merchant.captureDelay());
		assertEquals("Ecommerce", merchant.defaultShopperInteraction());
		assertEquals("stub-merchantCity-1", merchant.merchantCity());
		assertEquals("EUR", merchant.primarySettlementCurrency());
		assertNull("Adyen left it out", merchant.pricingPlan());
		assertEquals("stub-reference-1", merchant.reference());
		assertEquals("https://shop1.stub.example", merchant.shopWebAddress());
		assertEquals("Active", merchant.status());
		assertEquals("default", merchant.dataCenters().get(0).name());
		assertEquals("a test account has no live prefix", "", merchant.dataCenters().get(0).livePrefix());
		assertEquals("the fixture agrees with the store, so no hint", List.of(), details.hints());
		assertEquals("/v3/merchants/StubMerchantA", stub.requests().get(0).path());
		assertEquals("stub-key-for-contract-tests", stub.requests().get(0).headers().get("x-api-key"));
	}

	@Test
	public void merchantDetailsRaiseTheCaptureHintAgainstTheStore()
	{
		when(store.getAdyenImmediateCapture()).thenReturn(Boolean.TRUE);

		final MerchantDetails details = service.merchant(store, "StubMerchantA");

		assertEquals(List.of(MerchantHint.CAPTURE_DELAY_MISMATCH),
				details.hints().stream().map(MerchantHint::code).toList());
	}

	@Test
	public void theStubOffersMoreThanTenStoresAndTheEleventhIsVisible()
	{
		final Page<AdyenStore> page = service.stores(store, "StubMerchantA", new PageRequest(1, 20, null));

		assertEquals(12, page.items().size());
		assertEquals(Long.valueOf(12), page.totalItems());
		final AdyenStore eleventh = page.items().get(10);
		assertEquals("ST0011", eleventh.id());
		assertEquals("StubStore11", eleventh.reference());
		assertEquals("Stub store 11", eleventh.description());
		assertEquals("StubMerchantA", eleventh.merchantId());
		assertEquals("Stub shop", eleventh.shopperStatement());
		assertNotNull(eleventh.phoneNumber());
		assertEquals("active", eleventh.status());
		assertEquals("NL", eleventh.address().country());
		assertEquals(List.of("BL0000000000000000000001"), eleventh.businessLineIds());
		assertEquals("SC0000000000000000000001", eleventh.splitConfiguration().splitConfigurationId());
		assertEquals("stub-ext-11", eleventh.externalReferenceId());
	}

	@Test
	public void aCallersDeadlineCutsARunningAttempt()
	{
		stub.profile("timeout");

		assertTrue("the stub answers after 1.5 s, within the read timeout", client.get(store, "/merchants").ok());
		assertEquals(ErrorCode.PROVIDER_TIMEOUT, client.get(store, "/merchants", 1_000).error().code());
	}

	@Test
	public void aBodyStillArrivingAtTheDeadlineIsATimeoutNotARefusal() throws Exception
	{
		answering(call ->
		{
			call.sendResponseHeaders(200, 0);
			call.getResponseBody().write("{\"data\":[".getBytes(StandardCharsets.UTF_8));
			call.getResponseBody().flush();
			pause(2_500);
		}, slow -> assertEquals(ErrorCode.PROVIDER_TIMEOUT, slow.get(store, "/merchants", 1_000).error().code()));
	}

	@Test
	public void aRetriedAttemptGetsOnlyTheTimeThatIsLeft() throws Exception
	{
		final AtomicInteger calls = new AtomicInteger();
		answering(call ->
		{
			pause(calls.incrementAndGet() == 1 ? 1_500 : 4_000);
			call.sendResponseHeaders(500, -1);
		}, slow ->
		{
			final long startedAt = System.nanoTime();
			assertEquals(ErrorCode.PROVIDER_TIMEOUT, slow.get(store, "/merchants", 3_000).error().code());
			final long tookMs = (System.nanoTime() - startedAt) / 1_000_000;
			assertEquals(2, calls.get());
			assertTrue("took " + tookMs + " ms", tookMs < 4_000);
		});
	}

	@Test
	public void aCallersDeadlineCutsAnAttemptAlsoWhenTheClientsOwnIsShorter()
	{
		stub.profile("timeout");
		client.setOverallDeadlineMs(1_000);

		assertEquals(ErrorCode.PROVIDER_TIMEOUT, client.get(store, "/merchants", 25_000).error().code());
	}

	private static void pause(final long millis)
	{
		try
		{
			Thread.sleep(millis);
		}
		catch (final InterruptedException e)
		{
			Thread.currentThread().interrupt();
		}
	}

	/** Runs the check with a client whose requests the handler answers, for what the stub mappings cannot express. */
	private void answering(final HttpHandler handler, final Consumer<ManagementApiClient> check) throws IOException
	{
		final HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		final ExecutorService threads = Executors.newCachedThreadPool();
		server.setExecutor(threads);
		server.createContext("/", handler);
		server.start();
		final ManagementApiClient slow = new ManagementApiClient(1_000, 10_000, LoopbackGuard::wrap)
		{
			@Override
			public String endpointFor(final BaseStoreModel any)
			{
				return "http://127.0.0.1:" + server.getAddress().getPort() + "/v3";
			}
		};
		try
		{
			check.accept(slow);
		}
		finally
		{
			server.stop(0);
			threads.shutdownNow();
			slow.destroy();
		}
	}

	@Test
	public void aMerchantWithoutStoresIsAnEmptyPage()
	{
		stub.profile("empty");

		final Page<AdyenStore> page = service.stores(store, "StubMerchantA", new PageRequest(1, 20, null));

		assertEquals(List.of(), page.items());
		assertEquals(Long.valueOf(0), page.totalItems());
		assertNull(page.next());
	}

	@Test
	public void theRecordedPaymentMethodSettingsHaveASecondPageAlthoughAdyenSendsNoLinks()
	{
		final Page<PaymentMethodSetting> first = service.paymentMethodSettings(store, "StubMerchantA",
				new PageRequest(1, 20, null), null, null).page();
		final Page<PaymentMethodSetting> last = service.paymentMethodSettings(store, "StubMerchantA",
				new PageRequest(2, 20, null), null, null).page();

		assertEquals(20, first.items().size());
		assertEquals(Long.valueOf(22), first.totalItems());
		assertEquals("2", first.next());
		assertNull(last.next());
		assertEquals("bcmc", first.items().get(0).type());
		assertEquals(List.of("ANY"), first.items().get(0).countries());
		assertEquals(List.of("EUR"), first.items().get(0).currencies());
	}

	@Test
	public void noColumnOfThePaymentMethodSettingsListIsEmpty()
	{
		stub.profile("all-columns");
		final Page<PaymentMethodSetting> page = service.paymentMethodSettings(store, "StubMerchantA",
				new PageRequest(1, 20, null), null, null).page();

		assertEquals(3, page.items().size());
		page.items().forEach(setting -> assertNotNull(setting.id()));
		assertFilled(page, PaymentMethodSetting::type);
		assertFilled(page, PaymentMethodSetting::enabled);
		assertFilled(page, PaymentMethodSetting::allowed);
		assertFilled(page, PaymentMethodSetting::verificationStatus);
		assertFilled(page, PaymentMethodSetting::currencies);
		assertFilled(page, PaymentMethodSetting::countries);
		// The plural is what Adyen sends.
		assertFilled(page, PaymentMethodSetting::storeIds);
		assertFilled(page, PaymentMethodSetting::businessLineId);
		assertFilled(page, PaymentMethodSetting::shopperInteraction);
		assertFilled(page, PaymentMethodSetting::customRoutingFlags);
		assertFilled(page, PaymentMethodSetting::reference);
		assertEquals(List.of("ST0001", "ST0002"), page.items().get(0).storeIds());
	}

	private static void assertFilled(final Page<PaymentMethodSetting> page, final Function<PaymentMethodSetting, Object> column)
	{
		assertTrue(page.items().stream().map(column)
				.anyMatch(value -> value instanceof List<?> list ? !list.isEmpty() : value != null));
	}

	@Test
	public void theMerchantListCarriesEveryColumn()
	{
		final Merchant first = service.merchants(store, new PageRequest(1, 20, null), null, List.of()).page().items().get(0);

		assertEquals("StubMerchantA", first.id());
		assertEquals("Stub merchant A", first.name());
		assertEquals("Active", first.status());
		assertEquals("Stub City", first.merchantCity());
		assertEquals("EUR", first.primarySettlementCurrency());
		assertEquals("https://shop-a.stub.example", first.shopWebAddress());
	}

	@Test
	public void paymentMethodSettingDetailsKeepTheRawJson()
	{
		final PaymentMethodSetting setting = service.paymentMethodSetting(store, "StubMerchantA",
				"PM000000000000000000000001");

		assertEquals("bcmc", setting.type());
		assertEquals(Boolean.TRUE, setting.enabled());
		assertEquals(List.of(), setting.storeIds());
		assertEquals(java.util.Map.of("enableBcmcMobile", Boolean.FALSE), setting.raw().get("bcmc"));
		assertEquals("/v3/merchants/StubMerchantA/paymentMethodSettings/PM000000000000000000000001",
				stub.requests().get(0).path());
	}

	@Test
	public void theRecordsSerialiseWithTheSchemaNames() throws Exception
	{
		final JsonNode json = com.adyen.cockpit.api.CockpitJson.mapper().valueToTree(
				service.paymentMethodSettings(store, "StubMerchantA", new PageRequest(1, 20, null), null, null).page());

		final JsonNode first = json.get("items").get(0);
		assertTrue(first.has("storeIds"));
		assertFalse(first.has("storeId"));
		assertFalse("the list does not carry the raw JSON", first.has("raw"));
	}
}
