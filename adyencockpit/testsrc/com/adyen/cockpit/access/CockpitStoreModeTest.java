package com.adyen.cockpit.access;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.Test;

import de.hybris.bootstrap.annotations.UnitTest;
import de.hybris.platform.store.BaseStoreModel;

@UnitTest
public class CockpitStoreModeTest
{
	private final BaseStoreModel store = mock(BaseStoreModel.class);

	@Test
	public void onlyAnExplicitTrueIsATestStore()
	{
		when(store.getAdyenTestMode()).thenReturn(Boolean.TRUE);
		assertTrue(CockpitStoreMode.isTest(store));
		when(store.getAdyenTestMode()).thenReturn(Boolean.FALSE);
		assertFalse(CockpitStoreMode.isTest(store));
	}

	/** adyenv6core sends the payments of a store with no mode to live; the cockpit must read it the same way. */
	@Test
	public void aStoreWithNoModeIsLive()
	{
		when(store.getAdyenTestMode()).thenReturn(null);
		assertFalse(CockpitStoreMode.isTest(store));
		assertFalse(CockpitStoreMode.isTest(null));
	}

	/** No other reading of the flag may creep back into the cockpit's sources. */
	@Test
	public void theFlagIsReadOnlyHere() throws Exception
	{
		final java.nio.file.Path src = com.adyen.cockpit.stubs.StubServer.extensionDirectory().resolve("src");
		try (java.util.stream.Stream<java.nio.file.Path> files = java.nio.file.Files.walk(src))
		{
			final java.util.List<String> readers = files.filter(p -> p.toString().endsWith(".java"))
					.filter(p -> !p.endsWith("CockpitStoreMode.java"))
					.filter(p -> {
						try
						{
							return java.nio.file.Files.readString(p).contains("getAdyenTestMode()");
						}
						catch (final java.io.IOException e)
						{
							throw new java.io.UncheckedIOException(e);
						}
					})
					.map(p -> src.relativize(p).toString()).toList();
			assertTrue("Read adyenTestMode through CockpitStoreMode: " + readers, readers.isEmpty());
		}
	}
}
