package com.adyen.cockpit.account;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.Test;

import com.adyen.cockpit.account.dto.DataCenter;
import com.adyen.cockpit.account.dto.Merchant;
import com.adyen.cockpit.account.dto.MerchantHint;

import de.hybris.bootstrap.annotations.UnitTest;
import de.hybris.platform.store.BaseStoreModel;

@UnitTest
public class MerchantHintsTest
{
	private final DefaultAccountService service = new DefaultAccountService();

	private static BaseStoreModel store(final Boolean immediateCapture, final String prefix, final Boolean testMode)
	{
		final BaseStoreModel store = mock(BaseStoreModel.class);
		when(store.getUid()).thenReturn("us");
		when(store.getAdyenImmediateCapture()).thenReturn(immediateCapture);
		when(store.getAdyenAPIEndpointPrefix()).thenReturn(prefix);
		when(store.getAdyenTestMode()).thenReturn(testMode);
		return store;
	}

	private static Merchant merchant(final String captureDelay, final String... livePrefixes)
	{
		return new Merchant("StubMerchantA", null, null, captureDelay, null,
				java.util.Arrays.stream(livePrefixes).map(p -> new DataCenter("default", p)).toList(), null, null, null,
				null, null, null);
	}

	private List<String> codes(final Merchant merchant, final BaseStoreModel store)
	{
		return service.hints(merchant, store).stream().map(MerchantHint::code).toList();
	}

	// ---- capture delay

	@Test
	public void immediateStoreAgainstADelayedMerchantIsReported()
	{
		assertEquals(List.of(MerchantHint.CAPTURE_DELAY_MISMATCH),
				codes(merchant("manual"), store(Boolean.TRUE, null, Boolean.TRUE)));
		assertEquals(List.of(MerchantHint.CAPTURE_DELAY_MISMATCH),
				codes(merchant("3"), store(Boolean.TRUE, null, Boolean.TRUE)));
		assertTrue(service.hints(merchant("manual"), store(Boolean.TRUE, null, Boolean.TRUE)).get(0).message()
				.contains("'manual'"));
	}

	@Test
	public void delayedStoreAgainstAnImmediateMerchantIsReported()
	{
		assertEquals(List.of(MerchantHint.CAPTURE_DELAY_MISMATCH),
				codes(merchant("immediate"), store(Boolean.FALSE, null, Boolean.TRUE)));
		assertEquals("a store that has not said is not immediate", List.of(MerchantHint.CAPTURE_DELAY_MISMATCH),
				codes(merchant("immediate"), store(null, null, Boolean.TRUE)));
	}

	@Test
	public void agreeingCaptureSettingsGiveNoHint()
	{
		assertEquals(List.of(), codes(merchant("immediate"), store(Boolean.TRUE, null, Boolean.TRUE)));
		assertEquals("immediate is compared ignoring case", List.of(), codes(merchant("IMMEDIATE"), store(Boolean.TRUE, null, Boolean.TRUE)));
		assertEquals(List.of(), codes(merchant("manual"), store(Boolean.FALSE, null, Boolean.TRUE)));
		assertEquals("manual is compared ignoring case", List.of(), codes(merchant("MANUAL"), store(Boolean.FALSE, null, Boolean.TRUE)));
		assertEquals("a store that has not said captures itself", List.of(), codes(merchant("manual"), store(null, null, Boolean.TRUE)));
	}

	@Test
	public void aSelfCapturingStoreAgainstAnythingButManualRisksDoubleCapture()
	{
		for (final String delay : new String[] { "immediate", "1", "3", "7", "unknown" })
		{
			assertEquals(delay, List.of(MerchantHint.CAPTURE_DELAY_MISMATCH),
					codes(merchant(delay), store(Boolean.FALSE, null, Boolean.TRUE)));
			assertEquals(delay, List.of(MerchantHint.CAPTURE_DELAY_MISMATCH), codes(merchant(delay), store(null, null, Boolean.TRUE)));
		}
		assertTrue(service.hints(merchant("3"), store(Boolean.FALSE, null, Boolean.TRUE)).get(0).message()
				.contains("captured twice"));
	}

	@Test
	public void aMerchantWithoutACaptureDelayGivesNoHint()
	{
		assertEquals(List.of(), codes(merchant(null), store(Boolean.TRUE, null, Boolean.TRUE)));
		assertEquals(List.of(), codes(merchant(" "), store(Boolean.FALSE, null, Boolean.TRUE)));
	}

	// ---- live prefix

	@Test
	public void aStorePrefixThatIsNotAMerchantLivePrefixIsReported()
	{
		assertEquals(List.of(MerchantHint.LIVE_PREFIX_MISMATCH),
				codes(merchant("manual", "aaa-StubCompany"), store(Boolean.FALSE, "bbb-StubCompany", Boolean.FALSE)));
		assertEquals("a test store with a wrong prefix is reported too", List.of(MerchantHint.LIVE_PREFIX_MISMATCH),
				codes(merchant("manual", "aaa-StubCompany"), store(Boolean.FALSE, "bbb-StubCompany", Boolean.TRUE)));
	}

	@Test
	public void aLiveStoreWithoutAPrefixIsReportedWhenTheMerchantHasOne()
	{
		assertEquals(List.of(MerchantHint.LIVE_PREFIX_MISMATCH),
				codes(merchant("manual", "aaa-StubCompany"), store(Boolean.FALSE, null, Boolean.FALSE)));
		assertEquals(List.of(MerchantHint.LIVE_PREFIX_MISMATCH),
				codes(merchant("manual", "aaa-StubCompany"), store(Boolean.FALSE, "  ", Boolean.FALSE)));
		assertEquals("no mode counts as live", List.of(MerchantHint.LIVE_PREFIX_MISMATCH),
				codes(merchant("manual", "aaa-StubCompany"), store(Boolean.FALSE, null, null)));
	}

	@Test
	public void aMatchingPrefixOrNoPrefixToCompareGivesNoHint()
	{
		assertEquals(List.of(), codes(merchant("manual", "aaa-StubCompany"), store(Boolean.FALSE, "aaa-StubCompany", Boolean.FALSE)));
		assertEquals("any of several data centres", List.of(),
				codes(merchant("manual", "aaa", "bbb"), store(Boolean.FALSE, "BBB", Boolean.FALSE)));
		assertEquals("a test store needs no prefix", List.of(),
				codes(merchant("manual", "aaa-StubCompany"), store(Boolean.FALSE, null, Boolean.TRUE)));
		assertEquals("the merchant has no live prefix", List.of(),
				codes(merchant("manual"), store(Boolean.FALSE, "bbb", Boolean.FALSE)));
		assertEquals("a blank live prefix is no prefix", List.of(), codes(merchant("manual", " ", null), store(Boolean.FALSE, "bbb", Boolean.FALSE)));
		assertEquals(List.of(), codes(new Merchant("M", null, null, "manual", null, null, null, null, null, null, null, null),
				store(Boolean.FALSE, "bbb", Boolean.FALSE)));
	}

	@Test
	public void aNullDataCenterIsSkipped()
	{
		final Merchant merchant = new Merchant("StubMerchantA", null, null, "manual", null,
				java.util.Arrays.asList(null, new DataCenter("default", "aaa")), null, null, null, null, null, null);

		assertEquals(List.of(MerchantHint.LIVE_PREFIX_MISMATCH),
				codes(merchant, store(Boolean.FALSE, "bbb", Boolean.FALSE)));
	}

	@Test
	public void bothHintsCanApplyAtOnce()
	{
		assertEquals(List.of(MerchantHint.CAPTURE_DELAY_MISMATCH, MerchantHint.LIVE_PREFIX_MISMATCH),
				codes(merchant("manual", "aaa"), store(Boolean.TRUE, "bbb", Boolean.FALSE)));
	}
}
