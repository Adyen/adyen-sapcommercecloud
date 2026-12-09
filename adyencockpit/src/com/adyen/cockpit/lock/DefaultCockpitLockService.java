package com.adyen.cockpit.lock;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.function.LongConsumer;
import java.util.function.Supplier;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.adyen.cockpit.model.AdyenCockpitLockModel;

import de.hybris.platform.core.Registry;
import de.hybris.platform.servicelayer.config.ConfigurationService;
import de.hybris.platform.servicelayer.model.ModelService;
import de.hybris.platform.servicelayer.search.FlexibleSearchQuery;
import de.hybris.platform.servicelayer.search.FlexibleSearchService;
import de.hybris.platform.servicelayer.session.SessionExecutionBody;
import de.hybris.platform.servicelayer.session.SessionService;
import de.hybris.platform.servicelayer.user.UserService;
import de.hybris.platform.store.BaseStoreModel;
import de.hybris.platform.tx.Transaction;

/**
 * Database lock over the AdyenCockpitLock item type.
 *
 * <h2>Why it is race-safe</h2>
 * Acquiring inserts a row. The unique index on {@code lockKey} lets exactly one of several concurrent inserts
 * commit; the others fail and then read the winner's row to find out who holds the lock. An expired row is
 * removed by its primary key and the insert is tried again: the removal cannot touch a row inserted after it
 * (a new row has a new primary key), and if several callers remove the same expired row and insert, the unique
 * index again lets one win. Release removes the row by primary key, and only if its token is still the
 * caller's.
 *
 * <h2>Outside any transaction</h2>
 * A SAP Commerce {@link Transaction} is bound to its thread and nested {@code begin()} calls join the outer
 * transaction; the platform offers no REQUIRES_NEW. A lock row inserted inside a caller's open transaction
 * would stay invisible to other nodes until that transaction ended, which defeats the lock, and a release
 * inside it would publish the release before the caller's writes commit. So {@link #acquire} and
 * {@link #release} fail fast with an {@link IllegalStateException} when the thread has a transaction
 * running. Each save and removal then commits on its own.
 *
 * <h2>Reads</h2>
 * Lock reads bypass the FlexibleSearch cache: a stale read of a row another node just removed or replaced
 * would misreport who holds the lock. The rounds are separated by a short pause for the same reason.
 *
 * <h2>Clock</h2>
 * Expiry is written and compared with the JVM clock of the node doing the work, not the database's, so clock
 * skew between nodes moves a lock's effective expiry by the skew. Keep node clocks synchronised and the time
 * to live far above any plausible skew.
 */
public class DefaultCockpitLockService implements CockpitLockService
{
	private static final Logger LOG = LoggerFactory.getLogger(DefaultCockpitLockService.class);

	static final String TTL_PROPERTY = "adyencockpit.lock.ttl.seconds";
	static final long DEFAULT_TTL_SECONDS = 600;
	/** Insert, look, take over, insert again: more rounds than that means the lock is churning. */
	private static final int MAX_ROUNDS = 5;
	private static final String NOT_IN_TRANSACTION = "The cockpit lock must be called outside a transaction: "
			+ "its insert has to commit on its own, and a release inside a caller transaction would publish "
			+ "the release before the caller's writes commit.";
	private static final String BY_KEY = "SELECT {pk} FROM {" + AdyenCockpitLockModel._TYPECODE + "} WHERE {"
			+ AdyenCockpitLockModel.LOCKKEY + "} = ?key";

	private ModelService modelService;
	private FlexibleSearchService flexibleSearchService;
	private UserService userService;
	private SessionService sessionService;
	private ConfigurationService configurationService;
	private Clock clock = Clock.systemUTC();
	private LongConsumer sleeper = DefaultCockpitLockService::sleepMillis;
	private final SecureRandom random = new SecureRandom();

	@Override
	public CockpitLock acquire(final BaseStoreModel store, final String operation)
	{
		final long seconds = configurationService.getConfiguration().getLong(TTL_PROPERTY, DEFAULT_TTL_SECONDS);
		return acquire(store, operation, Duration.ofSeconds(seconds > 0 ? seconds : DEFAULT_TTL_SECONDS));
	}

	@Override
	public CockpitLock acquire(final BaseStoreModel store, final String operation, final Duration ttl)
	{
		if (store == null || StringUtils.isBlank(store.getUid()) || StringUtils.isBlank(operation) || ttl == null
				|| ttl.isZero() || ttl.isNegative())
		{
			throw new IllegalArgumentException("A lock needs a store, an operation and a positive time to live.");
		}
		requireNoTransaction();
		final String key = keyOf(store.getUid(), operation);
		final String user = StringUtils.defaultIfBlank(userService.getCurrentUser().getUid(), "unknown");
		final int node = clusterNodeId();
		final String token = newToken();
		final Instant acquiredAt = clock.instant();

		final CockpitLock lock = runAsAdmin(() -> tryAcquire(store.getUid(), operation, key,
				new CockpitLock(key, token, user, node, acquiredAt, acquiredAt.plus(ttl))));
		LOG.info("Took lock {} for user {} on node {} until {}.", key, user, node, lock.expiresAt());
		return lock;
	}

	private CockpitLock tryAcquire(final String storeUid, final String operation, final String key, final CockpitLock wanted)
	{
		RuntimeException unexplained = null;
		for (int round = 0; round < MAX_ROUNDS; round++)
		{
			try
			{
				if (insert(storeUid, operation, wanted))
				{
					return wanted;
				}
			}
			catch (final RuntimeException e)
			{
				// The insert failed and no row of that key is visible. A database that reports the unique
				// violation before the winner's commit is visible looks exactly like this, so look again.
				unexplained = e;
				pause(round);
				continue;
			}
			final AdyenCockpitLockModel existing = find(key);
			if (existing == null)
			{
				// Released between our insert and our read: try again.
				continue;
			}
			if (!existing.getExpiresAt().toInstant().isBefore(clock.instant()))
			{
				throw new CockpitLockHeldException(key, existing.getHolderUser(), existing.getHolderNode(),
						existing.getExpiresAt().toInstant());
			}
			LOG.warn("Lock {} held by {} on node {} expired at {}; taking it over.", key, existing.getHolderUser(),
					existing.getHolderNode(), existing.getExpiresAt().toInstant());
			remove(existing);
			pause(round);
		}
		throw new IllegalStateException("Could not settle lock " + key + " after " + MAX_ROUNDS + " attempts.", unexplained);
	}

	private void pause(final int round)
	{
		sleeper.accept(50L * (round + 1));
	}

	private static void sleepMillis(final long millis)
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

	/** The id of this node in the cluster, as configured by cluster.id. */
	protected int clusterNodeId()
	{
		return Registry.getClusterID();
	}

	/** True when the row was written; false when the unique index refused it because the key exists. */
	protected boolean insert(final String storeUid, final String operation, final CockpitLock wanted)
	{
		final AdyenCockpitLockModel row = modelService.create(AdyenCockpitLockModel.class);
		row.setLockKey(wanted.key());
		row.setStoreUid(storeUid);
		row.setOperation(operation);
		row.setHolderUser(wanted.holderUser());
		row.setHolderNode(wanted.holderNode());
		row.setHolderToken(wanted.token());
		row.setAcquiredAt(Date.from(wanted.acquiredAt()));
		row.setExpiresAt(Date.from(wanted.expiresAt()));
		try
		{
			modelService.save(row);
			return true;
		}
		catch (final RuntimeException e)
		{
			modelService.detach(row);
			// Whatever the database called it, the question is whether the key is taken. If it is not, the
			// failure was something else and must not be mistaken for a held lock.
			if (find(wanted.key()) == null)
			{
				throw e;
			}
			LOG.debug("Insert of lock {} refused: the key exists.", wanted.key());
			return false;
		}
	}

	/**
	 * A failure to find or remove the row is logged and swallowed, so it never replaces the result or the
	 * exception of the operation the lock guarded; a row that could not be removed expires by its time to live.
	 * The only exception thrown is the {@link IllegalStateException} for a call inside a transaction, as for
	 * {@link #acquire}: that is a programming error in the caller, not a release failure, and is reported before
	 * anything is read or removed.
	 *
	 * @throws IllegalStateException
	 *            when called inside a transaction
	 */
	@Override
	public void release(final CockpitLock lock)
	{
		if (lock == null)
		{
			return;
		}
		requireNoTransaction();
		try
		{
			runAsAdmin(() -> {
				final AdyenCockpitLockModel row = find(lock.key());
				if (row != null && lock.token().equals(row.getHolderToken()))
				{
					remove(row);
					LOG.info("Released lock {}.", lock.key());
				}
				else
				{
					LOG.info("Lock {} was not released: it expired and is held by another caller or is gone.",
							lock.key());
				}
				return null;
			});
		}
		catch (final RuntimeException e)
		{
			// The key only: neither the token nor the exception text, which may carry row data.
			LOG.warn("Could not release lock {}; it expires by its time to live.", lock.key());
		}
	}

	/** Removes by primary key. A row someone else already removed is not an error. */
	protected void remove(final AdyenCockpitLockModel row)
	{
		try
		{
			modelService.remove(row);
		}
		catch (final RuntimeException e)
		{
			LOG.debug("Lock row {} could not be removed, probably already gone: {}", row.getLockKey(), e.toString());
		}
	}

	protected AdyenCockpitLockModel find(final String key)
	{
		final FlexibleSearchQuery query = new FlexibleSearchQuery(BY_KEY, Map.of("key", key));
		query.setDisableCaching(true);
		final List<AdyenCockpitLockModel> rows = flexibleSearchService.<AdyenCockpitLockModel> search(query)
				.getResult();
		return rows.isEmpty() ? null : rows.get(0);
	}

	/** True when the calling thread has a transaction running. */
	protected boolean inTransaction()
	{
		return Transaction.current().isRunning();
	}

	private void requireNoTransaction()
	{
		if (inTransaction())
		{
			throw new IllegalStateException(NOT_IN_TRANSACTION);
		}
	}

	/** Runs the work as the admin user, so that the caller's own rights do not decide whether a lock can be written. */
	protected <T> T runAsAdmin(final Supplier<T> work)
	{
		return sessionService.executeInLocalView(new SessionExecutionBody()
		{
			@Override
			public Object execute()
			{
				return work.get();
			}
		}, userService.getAdminUser());
	}

	static String keyOf(final String storeUid, final String operation)
	{
		return storeUid + "|" + operation;
	}

	private String newToken()
	{
		final byte[] bytes = new byte[24];
		random.nextBytes(bytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

	public void setModelService(final ModelService modelService)
	{
		this.modelService = modelService;
	}

	public void setFlexibleSearchService(final FlexibleSearchService flexibleSearchService)
	{
		this.flexibleSearchService = flexibleSearchService;
	}

	public void setUserService(final UserService userService)
	{
		this.userService = userService;
	}

	public void setSessionService(final SessionService sessionService)
	{
		this.sessionService = sessionService;
	}

	public void setConfigurationService(final ConfigurationService configurationService)
	{
		this.configurationService = configurationService;
	}

	/** For tests: what pauses between rounds, given the milliseconds. */
	void setSleeper(final LongConsumer sleeper)
	{
		this.sleeper = sleeper;
	}

	/** For tests: the clock expiry is written and compared with. */
	public void setClock(final Clock clock)
	{
		this.clock = clock;
	}
}
