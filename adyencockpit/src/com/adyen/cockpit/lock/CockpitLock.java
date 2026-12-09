package com.adyen.cockpit.lock;

import java.time.Instant;

/**
 * A lock a caller holds. Pass it back to {@link CockpitLockService#release(CockpitLock)}; the token is what
 * proves the caller still owns the row if the lock expired and was taken over in the meantime.
 */
public record CockpitLock(String key, String token, String holderUser, int holderNode, Instant acquiredAt,
		Instant expiresAt)
{
	/** The token is a credential for releasing the lock; it stays out of log lines. */
	@Override
	public String toString()
	{
		return "CockpitLock[key=" + key + ", holderUser=" + holderUser + ", holderNode=" + holderNode
				+ ", expiresAt=" + expiresAt + "]";
	}
}
