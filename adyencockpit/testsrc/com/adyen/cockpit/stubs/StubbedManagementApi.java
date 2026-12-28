package com.adyen.cockpit.stubs;

import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;

import com.adyen.cockpit.setup.ManagementApiClient;

import de.hybris.platform.store.BaseStoreModel;

/** The Management API stub with a production client pointed at it, for tests of what is built on the client. */
public final class StubbedManagementApi implements AutoCloseable
{
	/** Obviously fake. */
	public static final String KEY = "AQE-fake-key-for-contract-tests-0123456789";

	private final StubServer stub;
	private final ManagementApiClient client;

	public StubbedManagementApi()
	{
		LoopbackGuard.reset();
		stub = StubServer.start("management");
		client = new ManagementApiClient(1_000, 1_000, LoopbackGuard::wrap)
		{
			@Override
			public String endpointFor(final BaseStoreModel store)
			{
				return stub.baseUrl() + "/v3";
			}
		};
		client.setSleeper(millis -> {
			// Retries do not wait in tests.
		});
	}

	public ManagementApiClient client()
	{
		return client;
	}

	public StubServer stub()
	{
		return stub;
	}

	public static BaseStoreModel store(final String uid, final String key)
	{
		final BaseStoreModel store = mock(BaseStoreModel.class);
		when(store.getUid()).thenReturn(uid);
		when(store.getAdyenManagementApiKey()).thenReturn(key);
		when(store.getAdyenMerchantAccount()).thenReturn("StubMerchantA");
		return store;
	}

	@Override
	public void close()
	{
		client.destroy();
		stub.close();
		assertTrue("Non-loopback call attempted: " + LoopbackGuard.violations(),
				List.copyOf(LoopbackGuard.violations()).isEmpty());
	}
}
