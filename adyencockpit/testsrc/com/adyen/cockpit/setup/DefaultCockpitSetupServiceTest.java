package com.adyen.cockpit.setup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.commons.configuration2.Configuration;
import org.junit.Before;
import org.junit.Test;
import org.mockito.InOrder;
import org.springframework.http.HttpMethod;
import org.springframework.web.client.RestTemplate;

import com.adyen.cockpit.lock.CockpitLock;
import com.adyen.cockpit.lock.CockpitLockHeldException;
import com.adyen.cockpit.lock.CockpitLockService;
import com.adyen.cockpit.setup.ManagementApiClient.Failure;
import com.adyen.cockpit.setup.ManagementApiClient.Response;
import com.adyen.cockpit.setup.dto.CredentialCheck;
import com.adyen.cockpit.setup.dto.MerchantAccounts;
import com.adyen.cockpit.setup.dto.ProvisionReport;
import com.adyen.cockpit.setup.dto.SetupRequests;
import com.fasterxml.jackson.databind.ObjectMapper;

import de.hybris.bootstrap.annotations.UnitTest;
import de.hybris.platform.basecommerce.model.site.BaseSiteModel;
import de.hybris.platform.servicelayer.config.ConfigurationService;
import de.hybris.platform.servicelayer.model.ModelService;
import de.hybris.platform.store.BaseStoreModel;
import de.hybris.platform.store.services.BaseStoreService;

@UnitTest
public class DefaultCockpitSetupServiceTest
{
	/**
	 * Verbatim from a company-level credential in the test environment. Adyen mixes dash characters within
	 * one response, so the names are kept exactly as returned rather than tidied to one convention.
	 */
	private static final List<String> ROLES_AS_ADYEN_RETURNS_THEM = List.of(
			"Management API - Accounts read",
			"Management API - Webhooks read",
			"Cloud Device API role",
			"Management API - API credentials read and write",
			"Management API - Stores read",
			"Management API — Payment methods read",
			"Allow SDK download for POS developers",
			"API Clientside Encryption Payments role",
			"Management API - Stores read and write",
			"Management API - Webhooks read and write",
			"Checkout encrypted cardholder data",
			"Merchant Recurring role",
			"Data Protection API",
			"Management API - Payout Account Settings Read",
			"Checkout webservice role",
			"Adyen Payments App role",
			"Management API - Accounts read and write",
			"Merchant PAL Webservice role");

	/** Stands in for Adyen: answers per "METHOD path" and records what was sent. */
	private static class FakeAdyen extends ManagementApiClient
	{
		final Map<String, Response> answers = new HashMap<>();
		final List<String> calls = new ArrayList<>();
		final List<Object> bodies = new ArrayList<>();
		final List<String> urls = new ArrayList<>();

		FakeAdyen()
		{
			// The fake answers exchange(), so it needs no network client: the template constructor builds no JDK
			// HttpClient, which would otherwise be left open with its selector thread after every test.
			super(new RestTemplate());
			// A retried GET would be recorded as a second call.
			setMaxAttempts(1);
		}

		@Override
		protected Response exchange(final String url, final HttpMethod method, final Object body, final String apiKey)
		{
			final String call = method.name() + " " + url.substring(url.indexOf("/v3") + 3);
			calls.add(call);
			urls.add(url);
			bodies.add(body);
			return answers.getOrDefault(call, Response.failed(Failure.REJECTED, 500));
		}

		void answer(final String call, final Map<String, Object> body)
		{
			answers.put(call, Response.of(body));
		}

		void refuse(final String call, final Failure failure, final int status)
		{
			answers.put(call, Response.failed(failure, status));
		}
	}

	private final ConfigurationService configurationService = mock(ConfigurationService.class);
	private final Configuration configuration = mock(Configuration.class);
	private final ModelService modelService = mock(ModelService.class);
	private final BaseStoreService baseStoreService = mock(BaseStoreService.class);
	private final CockpitLockService lockService = mock(CockpitLockService.class);
	private final CockpitLock lock = new CockpitLock("electronics|setup", "token", "admin", 1, Instant.EPOCH,
			Instant.EPOCH.plusSeconds(600));

	private FakeAdyen adyen;
	private DefaultCockpitSetupService service;
	private BaseStoreModel store;
	private BaseSiteModel site;

	@Before
	public void setUp()
	{
		when(configurationService.getConfiguration()).thenReturn(configuration);

		adyen = new FakeAdyen();

		service = new DefaultCockpitSetupService()
		{
			@Override
			protected String newPassword()
			{
				return "generated-password";
			}
		};
		service.setBaseStoreService(baseStoreService);
		service.setModelService(modelService);
		service.setConfigurationService(configurationService);
		service.setManagementApiClient(adyen);
		service.setLockService(lockService);
		when(lockService.acquire(any(), anyString())).thenReturn(lock);

		site = mock(BaseSiteModel.class);
		when(site.getUid()).thenReturn("electronics");
		when(site.getName()).thenReturn("Electronics Site");

		store = mock(BaseStoreModel.class);
		when(store.getUid()).thenReturn("electronics");
		when(store.getAdyenTestMode()).thenReturn(Boolean.TRUE);
		when(store.getCmsSites()).thenReturn(List.of(site));
	}

	private static Map<String, Object> me(final boolean active, final List<String> roles)
	{
		return Map.of("username", "ws_413377@Company.REPLYAccount", "companyName", "REPLYAccount",
				"active", active, "roles", roles);
	}

	// --- Management API key ------------------------------------------------------------------------------

	@Test
	public void acceptsAndStoresAKeyWithTheRolesAdyenActuallyReturns()
	{
		adyen.answer("GET /me", me(true, ROLES_AS_ADYEN_RETURNS_THEM));

		final CredentialCheck check = service.saveManagementKey(store, "  AQE-key  ");

		assertTrue(check.usable());
		assertTrue(check.missingRoles().isEmpty());
		assertNull(check.rejection());
		verify(store).setAdyenManagementApiKey("AQE-key");
		verify(modelService).save(store);
	}

	@Test
	public void refusesAKeyThatCannotListMerchantAccounts()
	{
		adyen.answer("GET /me", me(true, List.of(
				"Management API - API credentials read and write",
				"Management API - Webhooks read and write")));

		final CredentialCheck check = service.saveManagementKey(store, "key");

		assertFalse(check.usable());
		assertEquals(List.of("Management API—Accounts read"), check.missingRoles());
		verify(store, never()).setAdyenManagementApiKey(anyString());
	}

	@Test
	public void aRoleThatOnlyReadsDoesNotCountAsReadAndWrite()
	{
		adyen.answer("GET /me", me(true, List.of(
				"Management API - API credentials read",
				"Management API - Webhooks read and write",
				"Management API - Accounts read")));

		assertEquals(List.of("Management API—API credentials read and write"),
				service.saveManagementKey(store, "key").missingRoles());
	}

	@Test
	public void refusesAnInactiveCredentialEvenWithEveryRole()
	{
		adyen.answer("GET /me", me(false, ROLES_AS_ADYEN_RETURNS_THEM));

		assertFalse(service.saveManagementKey(store, "key").usable());
		verify(modelService, never()).save(any());
	}

	/** A 401 says nothing about roles; listing them as missing would send the merchant the wrong way. */
	@Test
	public void anUnrecognisedKeyReportsNoMissingRoles()
	{
		adyen.refuse("GET /me", Failure.UNRECOGNISED, 401);

		final CredentialCheck check = service.saveManagementKey(store, "key");

		assertEquals("unrecognised", check.rejection());
		assertTrue(check.missingRoles().isEmpty());
		verify(modelService, never()).save(any());
	}

	@Test
	public void aBlankKeyIsNotSentToAdyen()
	{
		assertEquals("missing", service.saveManagementKey(store, "   ").rejection());
		assertTrue(adyen.calls.isEmpty());
	}

	// --- environment -------------------------------------------------------------------------------------

	@Test
	public void aStoreTalksToTheEnvironmentItsTestModeNames()
	{
		when(store.getAdyenTestMode()).thenReturn(Boolean.TRUE);
		assertEquals(ManagementApiClient.TEST_ENDPOINT, adyen.endpointFor(store));

		when(store.getAdyenTestMode()).thenReturn(Boolean.FALSE);
		assertEquals(ManagementApiClient.LIVE_ENDPOINT, adyen.endpointFor(store));
	}

	/** The candidate key is checked against the environment the store's mode names, and not read from the store. */
	@Test
	public void aCandidateKeyIsValidatedAgainstTheStoresEnvironmentWithoutTheStoresOwnKey()
	{
		adyen.answer("GET /me", me(true, ROLES_AS_ADYEN_RETURNS_THEM));

		when(store.getAdyenTestMode()).thenReturn(Boolean.FALSE);
		service.saveManagementKey(store, "candidate");
		when(store.getAdyenTestMode()).thenReturn(Boolean.TRUE);
		service.saveManagementKey(store, "candidate");

		assertEquals(List.of(ManagementApiClient.LIVE_ENDPOINT + "/me", ManagementApiClient.TEST_ENDPOINT + "/me"), adyen.urls);
		verify(store, never()).getAdyenManagementApiKey();
	}

	@Test
	public void aStoreBoundCallWithoutAKeyFailsInsteadOfFallingBack()
	{
		when(store.getAdyenManagementApiKey()).thenReturn(null);

		final Response response = new ManagementApiClient().get(store, "/merchants");

		assertEquals(Failure.NO_KEY, response.failure());
		assertTrue(response.detail().contains("electronics"));
	}

	/** As in adyenv6core, which sends the payments of a store with no mode to live. */
	@Test
	public void aStoreWithNoModeIsTreatedAsLive()
	{
		when(store.getAdyenTestMode()).thenReturn(null);
		assertEquals(ManagementApiClient.LIVE_ENDPOINT, adyen.endpointFor(store));
		assertFalse("Setup must show such a store as live", service.describe(store).testMode());
	}

	/**
	 * No global endpoint override: the client's source never reads configuration, and the property that used
	 * to carry one is not in project.properties. Fails if either comes back.
	 */
	@Test
	public void noGlobalEndpointOverrideIsReadOrDefined() throws Exception
	{
		final java.nio.file.Path extension = com.adyen.cockpit.stubs.StubServer.extensionDirectory();
		final String source = java.nio.file.Files.readString(
				extension.resolve("src/com/adyen/cockpit/setup/ManagementApiClient.java"));
		final String properties = java.nio.file.Files.readString(extension.resolve("project.properties"));

		assertFalse("The client must not read configuration", source.contains("ConfigurationService")
				|| source.contains("getConfiguration"));
		assertFalse("No endpoint override property", properties.contains("management.api.endpoint"));
	}

	// --- merchant account --------------------------------------------------------------------------------

	@Test
	public void listsTheMerchantAccountsTheKeyCanSeeInIdOrder()
	{
		when(store.getAdyenManagementApiKey()).thenReturn("key");
		adyen.answer("GET /merchants?pageSize=100", Map.of("data", List.of(
				Map.of("id", "REPLYAccount_B", "name", "B", "status", "Active"),
				Map.of("id", "REPLYAccount_A", "status", "Active"))));

		final MerchantAccounts accounts = service.merchantAccounts(store);

		assertNull(accounts.failure());
		assertEquals(List.of("REPLYAccount_A", "REPLYAccount_B"), accounts.accounts().stream().map(a -> a.id()).toList());
		assertEquals("REPLYAccount_A", accounts.accounts().get(0).name());
	}

	@Test
	public void cannotListMerchantAccountsWithoutAKey()
	{
		assertEquals("no-key", service.merchantAccounts(store).failure());
		assertTrue(adyen.calls.isEmpty());
	}

	@Test
	public void storesOnlyAMerchantAccountTheKeyCanSee()
	{
		when(store.getAdyenManagementApiKey()).thenReturn("key");
		adyen.answer("GET /merchants?pageSize=100", Map.of("data", List.of(Map.of("id", "REPLYAccount_A"))));

		assertFalse(service.saveMerchantAccount(store, "SomeoneElse"));
		verify(store, never()).setAdyenMerchantAccount(anyString());

		assertTrue(service.saveMerchantAccount(store, "REPLYAccount_A"));
		verify(store).setAdyenMerchantAccount("REPLYAccount_A");
	}

	/** The id becomes part of a request path, so anything that is not an id never reaches Adyen. */
	@Test
	public void aMerchantAccountThatIsNotAnIdIsRefusedWithoutAskingAdyen()
	{
		when(store.getAdyenManagementApiKey()).thenReturn("key");
		assertFalse(service.saveMerchantAccount(store, "../apiCredentials"));
		assertTrue(adyen.calls.isEmpty());
	}

	// --- provisioning ------------------------------------------------------------------------------------

	private SetupRequests.Provision request(final String origin, final String siteUid, final String notificationBase)
	{
		return new SetupRequests.Provision("electronics", origin, siteUid, notificationBase);
	}

	private void readyToProvision()
	{
		when(store.getAdyenManagementApiKey()).thenReturn("key");
		when(store.getAdyenMerchantAccount()).thenReturn("REPLYAccount_A");
	}

	@Test
	public void refusesToStartWithoutAKeyOrMerchantAccount()
	{
		assertTrue(service.provisionProblem(store, request("https://shop.example.com", "electronics", null)).isPresent());
		when(store.getAdyenManagementApiKey()).thenReturn("key");
		assertTrue(service.provisionProblem(store, request("https://shop.example.com", "electronics", null))
				.orElseThrow().contains("merchant account"));
	}

	@Test
	public void refusesAnOriginThatIsNotSchemeAndHost()
	{
		readyToProvision();
		assertTrue(service.provisionProblem(store, request("http://shop.example.com", "electronics", null)).isPresent());
		assertTrue(service.provisionProblem(store, request("https://shop.example.com/checkout", "electronics", null)).isPresent());
		assertTrue(service.provisionProblem(store, request("https://shop.example.com:9002/", "electronics", null)).isEmpty());
	}

	@Test
	public void refusesASiteThatIsNotTheStores()
	{
		readyToProvision();
		assertTrue(service.provisionProblem(store, request("https://shop.example.com", "apparel-uk", null))
				.orElseThrow().contains("sites"));
	}

	@Test
	public void createsTheCredentialWebhookAndHmacKeySavingEach()
	{
		readyToProvision();
		adyen.answer("POST /merchants/REPLYAccount_A/apiCredentials",
				Map.of("apiKey", "checkout-key", "clientKey", "test_CLIENT", "username", "ws_1@Company.REPLYAccount"));
		adyen.answer("POST /merchants/REPLYAccount_A/webhooks", Map.of("id", "WBHK1"));
		adyen.answer("POST /merchants/REPLYAccount_A/webhooks/WBHK1/generateHmac", Map.of("hmacKey", "HMAC"));

		final ProvisionReport report = service.provision(store, request("https://shop.example.com/", "electronics", null));

		assertTrue(report.complete());
		assertEquals(List.of("credential", "allowedOrigin", "webhook", "hmac"),
				report.steps().stream().map(s -> s.name()).toList());
		verify(store).setAdyenAPIKey("checkout-key");
		verify(store).setAdyenClientKey("test_CLIENT");
		verify(store).setAdyenNotificationUsername("sapcc-electronics");
		verify(store).setAdyenNotificationPassword("generated-password");
		verify(store).setAdyenNotificationHMACKey("HMAC");
	}

	/** The notification endpoint lives under its own webapp context; a URL without it is a 404. */
	@Test
	public void pointsTheWebhookAtTheNotificationWebappForTheChosenSite()
	{
		readyToProvision();
		adyen.answer("POST /merchants/REPLYAccount_A/apiCredentials", Map.of("apiKey", "k", "username", "u"));
		adyen.answer("POST /merchants/REPLYAccount_A/webhooks", Map.of("id", "WBHK1"));
		adyen.answer("POST /merchants/REPLYAccount_A/webhooks/WBHK1/generateHmac", Map.of("hmacKey", "H"));

		service.provision(store, request("https://shop.example.com", "electronics", "https://hooks.example.com"));

		final Map<String, Object> webhook = asJson(adyen.bodies.get(1));
		assertEquals("https://hooks.example.com/adyenv6notificationv2/adyen/v6/notification/electronics/json",
				webhook.get("url"));
		@SuppressWarnings("unchecked")
		final Map<String, Object> credential = (Map<String, Object>) adyen.bodies.get(0);
		assertEquals(List.of("https://shop.example.com"), credential.get("allowedOrigins"));
	}

	@Test
	public void aWebhookWithoutAnIdReportsTheHmacStepAsFailedRatherThanOmittingIt()
	{
		readyToProvision();
		adyen.answer("POST /merchants/REPLYAccount_A/apiCredentials", Map.of("apiKey", "k", "username", "u"));
		adyen.answer("POST /merchants/REPLYAccount_A/webhooks", Map.of());

		final ProvisionReport report = service.provision(store, request("https://shop.example.com", "electronics", null));

		assertFalse(report.complete());
		final var last = report.steps().get(report.steps().size() - 1);
		assertEquals("hmac", last.name());
		assertFalse(last.done());
	}

	@Test
	public void stopsAtTheCredentialWhenAdyenRefusesIt()
	{
		readyToProvision();
		adyen.refuse("POST /merchants/REPLYAccount_A/apiCredentials", Failure.FORBIDDEN, 403);

		final ProvisionReport report = service.provision(store, request("https://shop.example.com", "electronics", null));

		assertFalse(report.complete());
		assertEquals(1, report.steps().size());
		assertTrue(report.steps().get(0).detail().contains("ws@Company"));
		assertEquals(1, adyen.calls.size());
		verify(store, never()).setAdyenAPIKey(anyString());
	}

	/** What Adyen receives, serialised by the same Jackson RestTemplate uses. */
	@SuppressWarnings("unchecked")
	private static Map<String, Object> asJson(final Object body)
	{
		try
		{
			final ObjectMapper json = new ObjectMapper();
			return json.readValue(json.writeValueAsString(body), Map.class);
		}
		catch (final Exception e)
		{
			throw new AssertionError(e);
		}
	}

	/** Every field Adyen's CreateMerchantWebhookRequest needs, under the names it defines. */
	@Test
	public void theWebhookRequestCarriesEveryFieldAdyenExpects()
	{
		final Map<String, Object> wire = asJson(new DefaultCockpitSetupService.WebhookRequest(
				"https://shop.example.com/hook", "sapcc-electronics", "s3cret", "SAP Commerce - electronics",
				List.of("AUTHORISATION")));

		assertEquals("standard", wire.get("type"));
		assertEquals("json", wire.get("communicationFormat"));
		assertEquals(Boolean.TRUE, wire.get("active"));
		assertEquals("https://shop.example.com/hook", wire.get("url"));
		assertEquals("sapcc-electronics", wire.get("username"));
		assertEquals("s3cret", wire.get("password"));
		assertEquals("SAP Commerce - electronics", wire.get("description"));
		assertEquals(8, wire.size());
	}

	/** The standard store webhook asks Adyen for the default codes, under the name Adyen reads them from. */
	@Test
	@SuppressWarnings("unchecked")
	public void theWebhookRequestCarriesTheEventCodesAsIncludeEventCodes()
	{
		final Map<String, Object> wire = asJson(new DefaultCockpitSetupService.WebhookRequest(
				"https://shop.example.com/hook", "sapcc-electronics", "s3cret", "d", List.of("AUTHORISATION", "CAPTURE")));

		assertEquals(8, wire.size());
		assertEquals(Map.of("includeEventCodes", List.of("AUTHORISATION", "CAPTURE")), wire.get("additionalSettings"));
	}

	@Test
	@SuppressWarnings("unchecked")
	public void provisioningSendsTheDefaultEventCodesIncludingRecurringContractChargebacksAndReports()
	{
		readyToProvision();
		adyen.answer("POST /merchants/REPLYAccount_A/apiCredentials", Map.of("apiKey", "k", "username", "u"));
		adyen.answer("POST /merchants/REPLYAccount_A/webhooks", Map.of("id", "WBHK1"));
		adyen.answer("POST /merchants/REPLYAccount_A/webhooks/WBHK1/generateHmac", Map.of("hmacKey", "H"));

		service.provision(store, request("https://shop.example.com", "electronics", null));

		final Map<String, Object> webhook = asJson(adyen.bodies.get(1));
		final List<String> codes = (List<String>) ((Map<String, Object>) webhook.get("additionalSettings")).get("includeEventCodes");
		assertEquals(com.adyen.cockpit.webhooks.WebhookEventCodes.DEFAULTS, codes);
		assertTrue(codes.containsAll(List.of("RECURRING_CONTRACT", "REPORT_AVAILABLE", "CHARGEBACK", "CHARGEBACK_REVERSED")));
	}

	@Test
	public void theStandardWebhookPathCreatesTheWebhookAndSavesUsernamePasswordAndKey()
	{
		readyToProvision();
		adyen.answer("POST /merchants/REPLYAccount_A/webhooks", Map.of("id", "WBHK1"));
		adyen.answer("POST /merchants/REPLYAccount_A/webhooks/WBHK1/generateHmac", Map.of("hmacKey", "HMAC"));

		final CockpitSetupService.StandardWebhook created = service.createStandardWebhook(store,
				"https://shop.example.com/hook", List.of("AUTHORISATION"));

		assertEquals("WBHK1", created.webhookId());
		assertTrue(created.hmacSaved());
		verify(store).setAdyenNotificationUsername("sapcc-electronics");
		verify(store).setAdyenNotificationPassword("generated-password");
		verify(store).setAdyenNotificationHMACKey("HMAC");
	}

	/** RestTemplate logs a request body at DEBUG through toString(). */
	@Test
	public void theWebhookPasswordNeverAppearsInTheRequestsTextForm()
	{
		final String text = new DefaultCockpitSetupService.WebhookRequest(
				"https://shop.example.com/hook", "sapcc-electronics", "s3cret", "d", List.of("AUTHORISATION")).toString();
		assertFalse(text.contains("s3cret"));
	}

	/** The in-JVM set is gone: a run that meets a lock held elsewhere is refused with the holder's data. */
	@Test
	public void refusesARunWhileTheStoreIsLockedAndNeverTouchesAdyen()
	{
		readyToProvision();
		final CockpitLockHeldException held = new CockpitLockHeldException("electronics|setup", "admin", 2,
				Instant.parse("2026-12-04T10:30:00Z"));
		when(lockService.acquire(any(), anyString())).thenThrow(held);

		final CockpitLockHeldException thrown = assertThrows(CockpitLockHeldException.class,
				() -> service.provision(store, request("https://shop.example.com", "electronics", null)));

		assertEquals("admin", thrown.holderUser());
		assertEquals(2, thrown.holderNode());
		assertTrue(adyen.calls.isEmpty());
		verify(lockService, never()).release(any());
	}

	@Test
	public void provisioningHoldsTheSetupLockAroundTheRunAndReleasesIt()
	{
		readyToProvision();
		adyen.answer("POST /merchants/REPLYAccount_A/apiCredentials", Map.of("apiKey", "k", "username", "u"));
		adyen.answer("POST /merchants/REPLYAccount_A/webhooks", Map.of("id", "WBHK1"));
		adyen.answer("POST /merchants/REPLYAccount_A/webhooks/WBHK1/generateHmac", Map.of("hmacKey", "H"));
		service.provision(store, request("https://shop.example.com", "electronics", null));

		final InOrder order = inOrder(lockService, modelService);
		order.verify(lockService).acquire(store, CockpitLockService.Operations.SETUP);
		order.verify(modelService, atLeastOnce()).save(any());
		order.verify(lockService).release(lock);
	}

	@Test
	public void aFailingReleaseDoesNotHideTheProvisioningReport()
	{
		readyToProvision();
		adyen.answer("POST /merchants/REPLYAccount_A/apiCredentials", Map.of("apiKey", "k", "username", "u"));
		adyen.answer("POST /merchants/REPLYAccount_A/webhooks", Map.of("id", "WBHK1"));
		adyen.answer("POST /merchants/REPLYAccount_A/webhooks/WBHK1/generateHmac", Map.of("hmacKey", "H"));
		doThrow(new IllegalStateException("release broke")).when(lockService).release(lock);

		final ProvisionReport report = service.provision(store, request("https://shop.example.com", "electronics", null));

		assertNotNull(report);
		assertTrue(report.complete());
		verify(lockService).release(lock);
	}

	@Test
	public void aFailingReleaseDoesNotReplaceTheExceptionOfTheRun()
	{
		readyToProvision();
		service.setManagementApiClient(new FakeAdyen()
		{
			@Override
			protected Response exchange(final String url, final HttpMethod method, final Object body, final String apiKey)
			{
				throw new IllegalStateException("boom");
			}
		});
		doThrow(new IllegalStateException("release broke")).when(lockService).release(lock);

		final IllegalStateException thrown = assertThrows(IllegalStateException.class,
				() -> service.provision(store, request("https://shop.example.com", "electronics", null)));

		assertEquals("boom", thrown.getMessage());
	}

	@Test
	public void provisioningReleasesTheLockWhenTheRunThrows()
	{
		readyToProvision();
		service.setManagementApiClient(new FakeAdyen()
		{
			@Override
			protected Response exchange(final String url, final HttpMethod method, final Object body, final String apiKey)
			{
				throw new IllegalStateException("boom");
			}
		});

		assertThrows(IllegalStateException.class,
				() -> service.provision(store, request("https://shop.example.com", "electronics", null)));

		verify(lockService).release(lock);
	}

	@Test
	public void savingTheManagementKeyHoldsTheSameSetupLockAndReleasesItEvenWhenAdyenRefusesTheKey()
	{
		adyen.refuse("GET /me", Failure.UNRECOGNISED, 401);

		service.saveManagementKey(store, "key");

		verify(lockService).acquire(store, CockpitLockService.Operations.SETUP);
		verify(lockService).release(lock);
	}

	@Test
	public void savingTheManagementKeyWhileTheStoreIsLockedDoesNotCallAdyen()
	{
		when(lockService.acquire(any(), anyString())).thenThrow(
				new CockpitLockHeldException("electronics|setup", "admin", 2, Instant.EPOCH));

		assertThrows(CockpitLockHeldException.class, () -> service.saveManagementKey(store, "key"));

		assertTrue(adyen.calls.isEmpty());
		verify(store, never()).setAdyenManagementApiKey(anyString());
	}

	@Test
	public void aBlankKeyDoesNotTakeTheLock()
	{
		service.saveManagementKey(store, "  ");

		verify(lockService, never()).acquire(any(), anyString());
	}

	@Test
	public void savingTheMerchantAccountHoldsTheSetupLockAndReleasesItWhenTheAccountIsUnknown()
	{
		when(store.getAdyenManagementApiKey()).thenReturn("key");
		adyen.refuse("GET /merchants?pageSize=100", Failure.REJECTED, 500);

		assertFalse(service.saveMerchantAccount(store, "REPLYAccount_A"));

		verify(lockService).acquire(store, CockpitLockService.Operations.SETUP);
		verify(lockService).release(lock);
	}

	@Test
	public void savingTheMerchantAccountWhileTheStoreIsLockedSavesNothing()
	{
		when(lockService.acquire(any(), anyString())).thenThrow(
				new CockpitLockHeldException("electronics|setup", "admin", 2, Instant.EPOCH));

		assertThrows(CockpitLockHeldException.class, () -> service.saveMerchantAccount(store, "REPLYAccount_A"));

		verify(modelService, never()).save(any());
	}

	@Test
	public void stripsEveryTrailingSlashFromAnOrigin()
	{
		assertEquals("https://shop.example.com", DefaultCockpitSetupService.normaliseOrigin("https://shop.example.com//"));
		assertNull(DefaultCockpitSetupService.normaliseOrigin("https://shop.example.com/a/"));
	}

	@Test
	public void theNotificationPathDefaultsToTheNotificationWebapp()
	{
		assertEquals("/adyenv6notificationv2/adyen/v6/notification/electronics/json",
				service.notificationPath("electronics"));
	}
}
