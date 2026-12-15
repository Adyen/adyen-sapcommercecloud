package com.adyen.cockpit.lock;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.commons.configuration2.Configuration;
import org.junit.Before;
import org.junit.Test;

import com.adyen.cockpit.model.AdyenCockpitLockModel;

import de.hybris.bootstrap.annotations.UnitTest;
import de.hybris.platform.core.model.user.UserModel;
import de.hybris.platform.servicelayer.config.ConfigurationService;
import de.hybris.platform.servicelayer.exceptions.ModelSavingException;
import de.hybris.platform.servicelayer.model.ModelService;
import de.hybris.platform.servicelayer.search.FlexibleSearchQuery;
import de.hybris.platform.servicelayer.search.FlexibleSearchService;
import de.hybris.platform.servicelayer.search.SearchResult;
import de.hybris.platform.servicelayer.user.UserService;
import de.hybris.platform.store.BaseStoreModel;

/**
 * The lock logic against an in-memory table that behaves like the database's unique index: a second insert
 * of a key fails. The real database, with real concurrent commits, is covered by the integration test.
 */
@UnitTest
public class DefaultCockpitLockServiceTest
{
	private static final Instant START = Instant.parse("2026-12-04T10:00:00Z");

	/** The lock table: lock key to row. */
	private final Map<String, AdyenCockpitLockModel> table = new HashMap<>();
	private final ModelService modelService = mock(ModelService.class);
	private final FlexibleSearchService flexibleSearchService = mock(FlexibleSearchService.class);
	private final UserService userService = mock(UserService.class);
	private final ConfigurationService configurationService = mock(ConfigurationService.class);
	private final Configuration configuration = mock(Configuration.class);
	private final BaseStoreModel store = mock(BaseStoreModel.class);

	private final List<FlexibleSearchQuery> queries = new java.util.ArrayList<>();
	private final List<Long> pauses = new java.util.ArrayList<>();
	/** When set, every lookup returns this row, like a read served from a stale cache. */
	private AdyenCockpitLockModel staleRow;
	private boolean inTransaction;
	private Instant now = START;
	private String currentUser = "alice";
	private DefaultCockpitLockService service;

	@Before
	@SuppressWarnings("unchecked")
	public void setUp()
	{
		when(store.getUid()).thenReturn("electronics");
		when(modelService.create(AdyenCockpitLockModel.class)).thenAnswer(call -> newRow());
		org.mockito.Mockito.doAnswer(call -> {
			final AdyenCockpitLockModel row = call.getArgument(0);
			if (table.containsKey(row.getLockKey()))
			{
				throw new ModelSavingException("unique index violation");
			}
			table.put(row.getLockKey(), row);
			return null;
		}).when(modelService).save(any(AdyenCockpitLockModel.class));
		org.mockito.Mockito.doAnswer(call -> {
			final AdyenCockpitLockModel row = call.getArgument(0);
			// By identity, like a primary key: a replacement row under the same key is not touched.
			table.values().removeIf(candidate -> candidate == row);
			return null;
		}).when(modelService).remove(any(Object.class));
		when(flexibleSearchService.search(any(FlexibleSearchQuery.class))).thenAnswer(call -> {
			final FlexibleSearchQuery query = call.getArgument(0);
			queries.add(query);
			final AdyenCockpitLockModel row = staleRow != null ? staleRow
					: table.get(query.getQueryParameters().get("key"));
			final SearchResult<AdyenCockpitLockModel> result = mock(SearchResult.class);
			when(result.getResult()).thenReturn(row == null ? List.of() : List.of(row));
			return result;
		});
		when(userService.getCurrentUser()).thenAnswer(call -> {
			final UserModel user = mock(UserModel.class);
			when(user.getUid()).thenReturn(currentUser);
			return user;
		});
		when(configurationService.getConfiguration()).thenReturn(configuration);
		when(configuration.getLong(anyString(), org.mockito.ArgumentMatchers.anyLong())).thenAnswer(call -> call.getArgument(1));

		service = new DefaultCockpitLockService()
		{
			@Override
			protected <T> T runAsAdmin(final java.util.function.Supplier<T> work)
			{
				return work.get();
			}

			@Override
			protected boolean inTransaction()
			{
				return inTransaction;
			}

			@Override
			protected int clusterNodeId()
			{
				return 3;
			}
		};
		service.setSleeper(pauses::add);
		service.setModelService(modelService);
		service.setFlexibleSearchService(flexibleSearchService);
		service.setUserService(userService);
		service.setConfigurationService(configurationService);
		service.setClock(new Clock()
		{
			@Override
			public ZoneOffset getZone()
			{
				return ZoneOffset.UTC;
			}

			@Override
			public Clock withZone(final java.time.ZoneId zone)
			{
				return this;
			}

			@Override
			public Instant instant()
			{
				return now;
			}
		});
	}

	/**
	 * A row that remembers what its setters were given. The generated model needs the platform to be
	 * instantiated, so it is mocked; the properties live in a map keyed by attribute name.
	 */
	private static AdyenCockpitLockModel newRow()
	{
		final Map<String, Object> properties = new HashMap<>();
		return mock(AdyenCockpitLockModel.class, call -> {
			final String name = call.getMethod().getName();
			if (name.startsWith("set"))
			{
				properties.put(name.substring(3), call.getArgument(0));
				return null;
			}
			if (name.startsWith("get"))
			{
				return properties.get(name.substring(3));
			}
			return null;
		});
	}

	@Test
	public void acquiresAFreeKeyAndRecordsHolderNodeAndExpiry()
	{
		final CockpitLock lock = service.acquire(store, "setup", Duration.ofMinutes(10));

		assertEquals("electronics|setup", lock.key());
		assertEquals("alice", lock.holderUser());
		assertEquals(3, lock.holderNode());
		assertEquals(START.plus(Duration.ofMinutes(10)), lock.expiresAt());
		final AdyenCockpitLockModel row = table.get("electronics|setup");
		assertEquals("electronics", row.getStoreUid());
		assertEquals("setup", row.getOperation());
		assertEquals(lock.token(), row.getHolderToken());
		assertEquals(Integer.valueOf(3), row.getHolderNode());
	}

	@Test
	public void aHeldKeyIsRefusedWithTheHoldersUserNodeAndExpiry()
	{
		service.acquire(store, "setup", Duration.ofMinutes(10));
		currentUser = "bob";
		now = START.plusSeconds(60);

		final CockpitLockHeldException held = assertThrows(CockpitLockHeldException.class,
				() -> service.acquire(store, "setup", Duration.ofMinutes(10)));

		assertEquals("alice", held.holderUser());
		assertEquals(3, held.holderNode());
		assertEquals(START.plus(Duration.ofMinutes(10)), held.expiresAt());
		assertEquals("alice", table.get("electronics|setup").getHolderUser());
	}

	@Test
	public void differentOperationsOfTheSameStoreDoNotBlockEachOther()
	{
		service.acquire(store, "setup", Duration.ofMinutes(10));

		service.acquire(store, "rotation", Duration.ofMinutes(10));

		assertEquals(2, table.size());
	}

	@Test
	public void anExpiredLockIsTakenOverByTheNextCaller()
	{
		final CockpitLock first = service.acquire(store, "setup", Duration.ofMinutes(10));
		currentUser = "bob";
		now = START.plus(Duration.ofMinutes(10)).plusSeconds(1);

		final CockpitLock second = service.acquire(store, "setup", Duration.ofMinutes(10));

		assertEquals("bob", second.holderUser());
		assertNotEquals(first.token(), second.token());
		assertEquals(second.token(), table.get("electronics|setup").getHolderToken());
		assertEquals(1, table.size());
	}

	@Test
	public void aLockIsNotExpiredAtTheExactInstantItExpires()
	{
		service.acquire(store, "setup", Duration.ofMinutes(10));
		now = START.plus(Duration.ofMinutes(10));

		assertThrows(CockpitLockHeldException.class, () -> service.acquire(store, "setup", Duration.ofMinutes(10)));
	}

	@Test
	public void aReleasedLockCanBeAcquiredAgain()
	{
		final CockpitLock lock = service.acquire(store, "setup", Duration.ofMinutes(10));

		service.release(lock);
		assertTrue(table.isEmpty());

		service.acquire(store, "setup", Duration.ofMinutes(10));
		assertEquals(1, table.size());
	}

	@Test
	public void releasingWithAForeignTokenLeavesTheRowAlone()
	{
		final CockpitLock first = service.acquire(store, "setup", Duration.ofMinutes(10));
		now = START.plus(Duration.ofMinutes(11));
		final CockpitLock second = service.acquire(store, "setup", Duration.ofMinutes(10));

		// The first holder finishes late and releases: the lock now belongs to the second holder.
		service.release(first);

		assertEquals(second.token(), table.get("electronics|setup").getHolderToken());
	}

	@Test
	public void aFailedInsertThatLeavesNoRowIsNotMistakenForAHeldLock()
	{
		org.mockito.Mockito.doThrow(new ModelSavingException("connection lost")).when(modelService)
				.save(any(AdyenCockpitLockModel.class));

		final IllegalStateException failure = assertThrows(IllegalStateException.class,
				() -> service.acquire(store, "setup", Duration.ofMinutes(10)));

		assertTrue(failure.getCause() instanceof ModelSavingException);
		assertEquals("one pause per failed round, growing", List.of(50L, 100L, 150L, 200L, 250L), pauses);
	}

	@Test
	public void theUnsavedRowIsDetachedAfterAFailedInsert()
	{
		service.acquire(store, "setup", Duration.ofMinutes(10));
		final AdyenCockpitLockModel stored = table.get("electronics|setup");
		currentUser = "bob";

		assertThrows(CockpitLockHeldException.class, () -> service.acquire(store, "setup", Duration.ofMinutes(10)));

		final org.mockito.ArgumentCaptor<AdyenCockpitLockModel> detached = org.mockito.ArgumentCaptor
				.forClass(AdyenCockpitLockModel.class);
		verify(modelService).detach(detached.capture());
		assertNotSame("the refused row, not the stored one", stored, detached.getValue());
		assertEquals("bob", detached.getValue().getHolderUser());
	}

	@Test
	public void lockReadsBypassTheFlexibleSearchCache()
	{
		service.acquire(store, "setup", Duration.ofMinutes(10));
		assertThrows(CockpitLockHeldException.class, () -> service.acquire(store, "setup", Duration.ofMinutes(10)));
		service.release(new CockpitLock("electronics|setup", "x", "alice", 3, START, START));

		assertFalse(queries.isEmpty());
		queries.forEach(query -> assertTrue(query.isDisableCaching()));
	}

	@Test
	public void aStaleReadOfTheRemovedExpiredRowEndsInTheBoundedRetryWithPauses()
	{
		service.acquire(store, "setup", Duration.ofMinutes(10));
		staleRow = table.get("electronics|setup");
		now = START.plus(Duration.ofMinutes(11));
		// Another node already replaced the expired row with its own; our reads keep serving the old one,
		// as a stale cache would, so the takeover removes nothing and the insert keeps being refused.
		table.put("electronics|setup", newRow());
		final IllegalStateException failure = assertThrows(IllegalStateException.class,
				() -> service.acquire(store, "setup", Duration.ofMinutes(10)));

		assertTrue(failure.getMessage().contains("5 attempts"));
		assertEquals("a pause after every takeover attempt", List.of(50L, 100L, 150L, 200L, 250L), pauses);
		verify(modelService, org.mockito.Mockito.times(5)).remove(staleRow);
	}

	@Test
	public void ofTwoCallersRacingToTakeOverTheSameExpiredRowOneWinsAndTheOtherIsToldWho()
	{
		service.acquire(store, "setup", Duration.ofMinutes(10));
		final AdyenCockpitLockModel expired = table.get("electronics|setup");
		now = START.plus(Duration.ofMinutes(11));
		// The other caller removes the expired row and inserts its own between our read and our removal.
		final CockpitLock[] winner = new CockpitLock[1];
		org.mockito.Mockito.doAnswer(call -> {
			table.values().removeIf(candidate -> candidate == expired);
			currentUser = "carol";
			winner[0] = service.acquire(store, "setup", Duration.ofMinutes(10));
			return null;
		}).doAnswer(call -> null).when(modelService).remove(expired);
		currentUser = "bob";

		final CockpitLockHeldException held = assertThrows(CockpitLockHeldException.class,
				() -> service.acquire(store, "setup", Duration.ofMinutes(10)));

		assertEquals("carol", held.holderUser());
		assertEquals(winner[0].token(), table.get("electronics|setup").getHolderToken());
		assertEquals(1, table.size());
	}

	@Test
	public void releaseNeverThrowsWhenTheLookupFails()
	{
		final CockpitLock lock = service.acquire(store, "setup", Duration.ofMinutes(10));
		when(flexibleSearchService.search(any(FlexibleSearchQuery.class))).thenThrow(new IllegalStateException("db down"));

		service.release(lock);

		assertEquals(1, table.size());
	}

	@Test
	public void acquireAndReleaseFailFastInsideATransaction()
	{
		final CockpitLock lock = service.acquire(store, "setup", Duration.ofMinutes(10));
		inTransaction = true;

		final IllegalStateException onAcquire = assertThrows(IllegalStateException.class,
				() -> service.acquire(store, "rotation", Duration.ofMinutes(10)));
		final IllegalStateException onRelease = assertThrows(IllegalStateException.class, () -> service.release(lock));

		assertTrue(onAcquire.getMessage().contains("outside a transaction"));
		assertTrue(onRelease.getMessage().contains("outside a transaction"));
		assertEquals("nothing was written or removed", 1, table.size());
		verify(modelService, never()).remove(any(Object.class));
	}

	@Test
	public void theDefaultTimeToLiveComesFromTheConfiguration()
	{
		when(configuration.getLong(DefaultCockpitLockService.TTL_PROPERTY, DefaultCockpitLockService.DEFAULT_TTL_SECONDS))
				.thenReturn(30L);

		final CockpitLock lock = service.acquire(store, "setup");

		assertEquals(START.plusSeconds(30), lock.expiresAt());
	}

	@Test
	public void refusesAMissingStoreOperationOrNonPositiveTimeToLive()
	{
		assertThrows(IllegalArgumentException.class, () -> service.acquire(null, "setup", Duration.ofMinutes(1)));
		assertThrows(IllegalArgumentException.class, () -> service.acquire(store, " ", Duration.ofMinutes(1)));
		assertThrows(IllegalArgumentException.class, () -> service.acquire(store, "setup", Duration.ZERO));
	}
}
