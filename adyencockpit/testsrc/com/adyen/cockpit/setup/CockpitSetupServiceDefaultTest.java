package com.adyen.cockpit.setup;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.Test;

import com.adyen.cockpit.setup.dto.StoreSetupView;

import de.hybris.bootstrap.annotations.UnitTest;
import de.hybris.platform.store.BaseStoreModel;

/** An implementation that predates {@code stores(Collection)} still works: the default sorts and describes. */
@UnitTest
public class CockpitSetupServiceDefaultTest
{
	private static BaseStoreModel store(final String uid)
	{
		final BaseStoreModel store = mock(BaseStoreModel.class);
		when(store.getUid()).thenReturn(uid);
		return store;
	}

	@Test
	public void theDefaultDescribesOnlyTheGivenStoresSortedByUid()
	{
		final CockpitSetupService service = mock(CockpitSetupService.class, CALLS_REAL_METHODS);
		final BaseStoreModel us = store("us");
		final BaseStoreModel eu = store("eu");
		final BaseStoreModel hidden = store("hidden");
		final StoreSetupView usView = new StoreSetupView("us", "US", true, null, false, false, false, false, false, List.of());
		final StoreSetupView euView = new StoreSetupView("eu", "EU", true, null, false, false, false, false, false, List.of());
		org.mockito.Mockito.doReturn(usView).when(service).describe(us);
		org.mockito.Mockito.doReturn(euView).when(service).describe(eu);

		assertEquals(List.of(euView, usView), service.stores(List.of(us, eu)));
		verify(service, never()).describe(hidden);
		verify(service, never()).stores();
	}
}
