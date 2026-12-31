package com.adyen.cockpit.lock;

import java.time.Duration;

import de.hybris.platform.store.BaseStoreModel;

/**
 * A database lock on one operation for one base store, held across cluster nodes. The lock is a row of the
 * AdyenCockpitLock item type: the unique index on its key decides who wins, a held lock names its holder
 * and expiry, and an expired lock is taken over by the next caller.
 *
 * <p>
 * The lock must be taken and released outside any transaction: its insert has to commit on its own to be
 * visible to other nodes, and a release inside a caller transaction would publish the release before the
 * caller's writes commit. Both methods throw an {@link IllegalStateException} when called inside one.
 */
public interface CockpitLockService
{
	/**
	 * Operations that lock a store. Every operation that changes the same store's Adyen credentials shares
	 * {@link #SETUP}, so a key change cannot interleave with provisioning. Later operations (environment
	 * switch, rotation, deactivation, publishing, retries) add their own names; any non-blank name works.
	 */
	final class Operations
	{
		public static final String SETUP = "setup";
		/** Changes to a store's Adyen webhooks other than creating the standard one, which shares {@link #SETUP}. */
		public static final String WEBHOOKS = "webhooks";

		private Operations()
		{
		}
	}

	/** Takes the lock for the configured default time to live. */
	CockpitLock acquire(BaseStoreModel store, String operation);

	/**
	 * Takes the lock on the operation for that store.
	 *
	 * @throws CockpitLockHeldException
	 *            when another holder has it and it has not expired
	 * @throws IllegalStateException
	 *            when called inside a transaction
	 */
	CockpitLock acquire(BaseStoreModel store, String operation, Duration ttl);

	/**
	 * Gives the lock back. Does nothing when the lock expired and someone else holds it now. A failure to
	 * remove the row is logged and swallowed (the row expires by its time to live), so a release in a
	 * {@code finally} block never hides the operation's own outcome.
	 *
	 * @throws IllegalStateException
	 *            when called inside a transaction
	 */
	void release(CockpitLock lock);
}
