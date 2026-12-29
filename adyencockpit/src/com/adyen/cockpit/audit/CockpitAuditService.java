package com.adyen.cockpit.audit;

/**
 * Where the cockpit records its changes. The default implementation only logs one line; an extension that
 * keeps a durable audit trail replaces the Spring bean alias {@code cockpitAuditService}.
 */
public interface CockpitAuditService
{
	/** Records the event. An implementation must not throw: a failed audit must never undo or hide the change. */
	void record(CockpitAuditEvent event);
}
