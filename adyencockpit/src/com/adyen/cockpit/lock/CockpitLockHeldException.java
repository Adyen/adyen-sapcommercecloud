package com.adyen.cockpit.lock;

import java.time.Instant;

/** The lock is held by someone else and has not expired. Carries who holds it and until when. */
public class CockpitLockHeldException extends RuntimeException
{
	private static final long serialVersionUID = 1L;

	private final String key;
	private final String holderUser;
	private final int holderNode;
	private final Instant expiresAt;

	public CockpitLockHeldException(final String key, final String holderUser, final int holderNode,
			final Instant expiresAt)
	{
		super("Lock " + key + " is held by " + holderUser + " on node " + holderNode + " until " + expiresAt);
		this.key = key;
		this.holderUser = holderUser;
		this.holderNode = holderNode;
		this.expiresAt = expiresAt;
	}

	public String key()
	{
		return key;
	}

	public String holderUser()
	{
		return holderUser;
	}

	public int holderNode()
	{
		return holderNode;
	}

	public Instant expiresAt()
	{
		return expiresAt;
	}
}
