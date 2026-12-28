package com.adyen.cockpit.access;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.Test;

import com.adyen.cockpit.stubs.StubServer;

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

	/**
	 * No other reading of the flag may creep back into the cockpit's sources (extension and Backoffice code). The scan
	 * must see CockpitStoreMode itself, so it cannot pass on a wrong or empty directory.
	 */
	@Test
	public void theFlagIsReadOnlyHere() throws IOException
	{
		final Path extension = StubServer.extensionDirectory();
		final Pattern reader = Pattern.compile("getAdyenTestMode\\b|ADYENTESTMODE");
		final List<Path> sources = new ArrayList<>();
		for (final String root : List.of("src", "backoffice/src"))
		{
			final Path dir = extension.resolve(root);
			if (Files.isDirectory(dir))
			{
				try (Stream<Path> files = Files.walk(dir))
				{
					files.filter(p -> p.toString().endsWith(".java")).forEach(sources::add);
				}
			}
		}
		assertTrue("The scan did not find CockpitStoreMode.java under " + extension,
				sources.stream().anyMatch(p -> p.endsWith("CockpitStoreMode.java")));
		final List<String> readers = new ArrayList<>();
		for (final Path source : sources)
		{
			if (!source.endsWith("CockpitStoreMode.java") && reader.matcher(Files.readString(source)).find())
			{
				readers.add(extension.relativize(source).toString());
			}
		}
		assertTrue("Read adyenTestMode through CockpitStoreMode: " + readers, readers.isEmpty());
	}
}
