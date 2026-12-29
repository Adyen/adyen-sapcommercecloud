package com.adyen.cockpit.audit;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Writes one INFO line per event. It is the default until a durable audit store replaces it. */
public class LoggingCockpitAuditService implements CockpitAuditService
{
	private static final Logger LOG = LoggerFactory.getLogger(LoggingCockpitAuditService.class);

	/** Longest reason written to the log; the text is typed by a user. */
	static final int MAX_REASON_LENGTH = 300;

	@Override
	public void record(final CockpitAuditEvent event)
	{
		try
		{
			LOG.info("{}", lineOf(event));
		}
		catch (final RuntimeException e)
		{
			LOG.warn("Could not write a cockpit audit line for action {}.", clean(event == null ? null : event.action()));
		}
	}

	/** The one line written for the event; nothing in it can span lines. */
	protected String lineOf(final CockpitAuditEvent event)
	{
		return "Cockpit audit: action=" + clean(event.action()) + " store=" + clean(event.storeUid()) + " target="
				+ clean(event.targetType()) + ":" + clean(event.targetId()) + " user=" + clean(event.userUid())
				+ " result=" + clean(event.result()) + " correlationId=" + clean(event.correlationId()) + " reason="
				+ reasonOf(event);
	}

	protected String reasonOf(final CockpitAuditEvent event)
	{
		return StringUtils.abbreviate(clean(event.reason()), MAX_REASON_LENGTH);
	}

	/** The text with CR, LF and other control characters replaced, so a typed value cannot forge a log line. */
	protected String clean(final String value)
	{
		if (value == null)
		{
			return "-";
		}
		final StringBuilder out = new StringBuilder(value.length());
		for (int i = 0; i < value.length(); i++)
		{
			final char c = value.charAt(i);
			out.append(Character.isISOControl(c) || c == '\u2028' || c == '\u2029' ? '_' : c);
		}
		return out.toString();
	}
}
