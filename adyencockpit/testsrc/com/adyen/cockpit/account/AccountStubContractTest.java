package com.adyen.cockpit.account;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.function.Function;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.adyen.cockpit.account.dto.AdyenStore;
import com.adyen.cockpit.account.dto.Merchant;
import com.adyen.cockpit.account.dto.MerchantDetails;
import com.adyen.cockpit.account.dto.MerchantHint;
import com.adyen.cockpit.account.dto.PaymentMethodSetting;
import com.adyen.cockpit.api.page.Page;
import com.adyen.cockpit.api.page.PageRequest;
import com.adyen.cockpit.setup.ManagementApiClient;
import com.adyen.cockpit.stubs.LoopbackGuard;
import com.adyen.cockpit.stubs.StubServer;
import com.fasterxml.jackson.databind.JsonNode;

import de.hybris.bootstrap.annotations.UnitTest;
import de.hybris.platform.store.BaseStoreModel;

/** The mappings are synthetic until recordings replace them (see {@code testsrc/stubs/README.md}). */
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
		when(store.getAdyenMerchantAccount()).thenReturn("stubmerchanta");
		when(store.getAdyenTestMode()).thenReturn(Boolean.FALSE);
		when(store.getAdyenImmediateCapture()).thenReturn(Boolean.TRUE);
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
	public void merchantDetailsCarryEverySchemaField()
	{
		final MerchantDetails details = service.merchant(store, "StubMerchantA");

		final Merchant merchant = details.merchant();
		assertEquals("StubMerchantA", merchant.id());
		assertEquals("Stub merchant A", merchant.name());
		assertEquals("StubCompany", merchant.companyId());
		assertEquals("immediate", merchant.captureDelay());
		assertEquals("Ecommerce", merchant.defaultShopperInteraction());
		assertEquals("Stub City", merchant.merchantCity());
		assertEquals("EUR", merchant.primarySettlementCurrency());
		assertEquals("stubPlan", merchant.pricingPlan());
		assertEquals("stub-reference-a", merchant.reference());
		assertEquals("https://shop.stub.example", merchant.shopWebAddress());
		assertEquals("Active", merchant.status());
		assertEquals("default", merchant.dataCenters().get(0).name());
		assertEquals("stub1a2b3c4d5e-StubCompany", merchant.dataCenters().get(0).livePrefix());
		assertEquals("the fixture agrees with the store, so no hint", List.of(), details.hints());
		assertEquals("/v3/merchants/StubMerchantA", stub.requests().get(0).path());
		assertEquals("stub-key-for-contract-tests", stub.requests().get(0).headers().get("x-api-key"));
	}

	@Test
	public void merchantDetailsRaiseTheHintsAgainstTheStore()
	{
		when(store.getAdyenImmediateCapture()).thenReturn(Boolean.FALSE);
		when(store.getAdyenAPIEndpointPrefix()).thenReturn("another-prefix");

		final MerchantDetails details = service.merchant(store, "StubMerchantA");

		assertEquals(List.of(MerchantHint.CAPTURE_DELAY_MISMATCH, MerchantHint.LIVE_PREFIX_MISMATCH),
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
	public void noColumnOfThePaymentMethodSettingsListIsEmpty()
	{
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

		assertEquals("visa", setting.type());
		assertEquals("Ecommerce", setting.shopperInteraction());
		assertEquals(List.of("stub-flag"), setting.customRoutingFlags());
		assertEquals("stub-pm-1", setting.reference());
		assertTrue(setting.raw().containsKey("visa"));
		assertEquals(List.of("ST0001", "ST0002"), setting.raw().get("storeIds"));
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
