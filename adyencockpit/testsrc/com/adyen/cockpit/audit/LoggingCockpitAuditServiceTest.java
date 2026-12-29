package com.adyen.cockpit.audit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

import de.hybris.bootstrap.annotations.UnitTest;

@UnitTest
public class LoggingCockpitAuditServiceTest
{
	/** Captures the line the service would log, whatever the logging backend. */
	private static List<String> lines(final CockpitAuditEvent event)
	{
		final List<String> lines = new ArrayList<>();
		new LoggingCockpitAuditService()
		{
			@Override
			protected String lineOf(final CockpitAuditEvent e)
			{
				final String line = super.lineOf(e);
				lines.add(line);
				return line;
			}
		}.record(event);
		return lines;
	}

	@Test
	public void writesOneLineWithTheActionStoreTargetUserReasonAndResult()
	{
		final List<String> lines = lines(new CockpitAuditEvent("webhook.delete", "electronics", "webhook", "WH1", "admin",
				"Replaced", "SUCCESS", "corr-1"));

		assertEquals(lines.toString(), 1, lines.size());
		for (final String part : new String[] { "action=webhook.delete", "store=electronics", "target=webhook:WH1",
				"user=admin", "result=SUCCESS", "correlationId=corr-1", "reason=Replaced" })
		{
			assertTrue(lines.get(0), lines.get(0).contains(part));
		}
	}

	@Test
	public void aTypedReasonCannotForgeALogLine()
	{
		final List<String> lines = lines(new CockpitAuditEvent("webhook.disable", "electronics", "webhook", "WH1", "admin",
				"ok\nCockpit audit: action=forged", "SUCCESS", "c"));

		assertFalse(lines.get(0).contains("\n"));
	}

	@Test
	public void aLongReasonIsCut()
	{
		final List<String> lines = lines(new CockpitAuditEvent("a", "s", "t", "i", "u", "x".repeat(5000), "SUCCESS", "c"));

		assertTrue(lines.get(0).length() < 600);
	}

	@Test
	public void aNullFieldDoesNotBreakTheAudit()
	{
		final List<String> lines = lines(new CockpitAuditEvent("webhook.create", "electronics", "webhook", null, null, null,
				"FAILURE:INVALID_REQUEST", null));

		assertTrue(lines.get(0).contains("user=-"));
	}
}
