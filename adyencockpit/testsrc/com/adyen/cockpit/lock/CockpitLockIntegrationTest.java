package com.adyen.cockpit.lock;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import jakarta.annotation.Resource;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.adyen.cockpit.model.AdyenCockpitLockModel;

import de.hybris.bootstrap.annotations.IntegrationTest;
import de.hybris.platform.core.Registry;
import de.hybris.platform.core.Tenant;
import de.hybris.platform.jalo.JaloSession;
import de.hybris.platform.servicelayer.ServicelayerTest;
import de.hybris.platform.servicelayer.model.ModelService;
import de.hybris.platform.servicelayer.search.FlexibleSearchService;
import de.hybris.platform.servicelayer.user.UserService;
import de.hybris.platform.store.BaseStoreModel;

/**
 * Against the real database, with real commits. Deliberately not a transactional test base: a lock that
 * is only visible inside one rolled-back transaction proves nothing. Needs the AdyenCockpitLock type
 * deployed, that is, a system update after this extension was added.
 */
@IntegrationTest
public class CockpitLockIntegrationTest extends ServicelayerTest
{
	private static final String OPERATION = "setup";

	@Resource(name = "adyencockpitLockService")
	private CockpitLockService lockService;
	@Resource
	private ModelService modelService;
	@Resource
	private FlexibleSearchService flexibleSearchService;
	@Resource
	private UserService userService;

	private BaseStoreModel store;

	@Before
	public void setUp()
	{
		store = mock(BaseStoreModel.class);
		// A fresh key per run, so a row left behind by a crashed run cannot make this one fail.
		when(store.getUid()).thenReturn("lock-it-" + UUID.randomUUID());
	}

	@After
	public void removeLockRows()
	{
		final List<AdyenCockpitLockModel> rows = flexibleSearchService
				.<AdyenCockpitLockModel> search("SELECT {pk} FROM {AdyenCockpitLock} WHERE {storeUid} = ?uid",
						Map.of("uid", store.getUid()))
				.getResult();
		modelService.removeAll(rows);
	}

	/** Two threads, each outside any transaction and with its own tenant and session, line up and ask for the same key. */
	@Test
	public void ofTwoParallelCallersExactlyOneAcquiresTheLock() throws Exception
	{
		final Tenant tenant = Registry.getCurrentTenant();
		final CyclicBarrier start = new CyclicBarrier(2);
		final ExecutorService pool = Executors.newFixedThreadPool(2);
		try
		{
			final List<Future<Object>> attempts = new ArrayList<>();
			for (int i = 0; i < 2; i++)
			{
				attempts.add(pool.submit((Callable<Object>) () -> Registry.runAsTenant(tenant, () -> {
					try
					{
						start.await(30, TimeUnit.SECONDS);
						return lockService.acquire(store, OPERATION, Duration.ofMinutes(5));
					}
					catch (final CockpitLockHeldException held)
					{
						return held;
					}
					catch (final InterruptedException | BrokenBarrierException | TimeoutException e)
					{
						throw new IllegalStateException(e);
					}
					finally
					{
						JaloSession.deactivate();
					}
				})));
			}

			int acquired = 0;
			int refused = 0;
			CockpitLock winner = null;
			for (final Future<Object> attempt : attempts)
			{
				final Object result = attempt.get(60, TimeUnit.SECONDS);
				if (result instanceof CockpitLock lock)
				{
					acquired++;
					winner = lock;
				}
				else
				{
					refused++;
					assertEquals(OPERATION, ((CockpitLockHeldException) result).key().split("\\|")[1]);
				}
			}

			assertEquals("exactly one caller gets the lock", 1, acquired);
			assertEquals("the other one is told the lock is held", 1, refused);
			lockService.release(winner);
		}
		finally
		{
			pool.shutdownNow();
		}
	}

	@Test
	public void anExpiredLockIsTakenOverByTheNextCaller() throws Exception
	{
		// The date columns may have second precision: a one-second lifetime and a wait well beyond it.
		final CockpitLock first = lockService.acquire(store, OPERATION, Duration.ofSeconds(1));
		Thread.sleep(2500);

		final CockpitLock second = lockService.acquire(store, OPERATION, Duration.ofMinutes(5));

		assertNotEquals(first.token(), second.token());
		// The first holder finishing late must not release the second holder's lock.
		lockService.release(first);
		try
		{
			lockService.acquire(store, OPERATION, Duration.ofMinutes(5));
			throw new AssertionError("the second holder's lock must still be held");
		}
		catch (final CockpitLockHeldException expected)
		{
			assertTrue(expected.expiresAt().isAfter(first.expiresAt()));
		}
	}

	@Test
	public void aReleasedLockCanBeAcquiredAgain()
	{
		final CockpitLock first = lockService.acquire(store, OPERATION, Duration.ofMinutes(5));
		lockService.release(first);

		final CockpitLock again = lockService.acquire(store, OPERATION, Duration.ofMinutes(5));

		assertNotEquals(first.token(), again.token());
	}
}
