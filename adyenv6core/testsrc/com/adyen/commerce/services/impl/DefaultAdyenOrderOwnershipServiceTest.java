/*
 *  Adyen Hybris Extension
 *
 *  Copyright (c) 2026 Adyen B.V.
 *  This file is open source and available under the MIT license.
 *  See the LICENSE file for more info.
 */
package com.adyen.commerce.services.impl;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.Before;
import org.junit.Test;

import de.hybris.bootstrap.annotations.UnitTest;
import de.hybris.platform.commerceservices.enums.CustomerType;
import de.hybris.platform.core.model.order.OrderModel;
import de.hybris.platform.core.model.user.CustomerModel;
import de.hybris.platform.core.model.user.UserModel;
import de.hybris.platform.servicelayer.user.UserService;
import de.hybris.platform.store.BaseStoreModel;
import de.hybris.platform.store.services.BaseStoreService;

/**
 * Which orders a shopper may act on through the pending-order lookups.
 */
@UnitTest
public class DefaultAdyenOrderOwnershipServiceTest
{
    private final UserService userService = mock(UserService.class);
    private final BaseStoreService baseStoreService = mock(BaseStoreService.class);
    private final BaseStoreModel store = mock(BaseStoreModel.class);
    private final OrderModel order = mock(OrderModel.class);
    private final CustomerModel shopper = mock(CustomerModel.class);
    private final UserModel anonymous = mock(UserModel.class);
    private DefaultAdyenOrderOwnershipService service;

    @Before
    public void setUp()
    {
        service = new DefaultAdyenOrderOwnershipService();
        service.setUserService(userService);
        service.setBaseStoreService(baseStoreService);
        when(baseStoreService.getCurrentBaseStore()).thenReturn(store);
        when(order.getStore()).thenReturn(store);
        when(userService.getCurrentUser()).thenReturn(shopper);
        when(userService.isAnonymousUser(shopper)).thenReturn(false);
        when(userService.isAnonymousUser(anonymous)).thenReturn(true);
    }

    @Test
    public void ownOrderIsAccepted()
    {
        when(order.getUser()).thenReturn(shopper);
        assertTrue(service.isOrderOfCurrentShopper(order));
    }

    @Test
    public void anotherRegisteredCustomersOrderIsRejected()
    {
        when(order.getUser()).thenReturn(mock(CustomerModel.class));
        assertFalse(service.isOrderOfCurrentShopper(order));
    }

    @Test
    public void anonymousSessionMayActOnARegisteredCustomersOrder()
    {
        final CustomerModel registered = mock(CustomerModel.class);
        when(registered.getType()).thenReturn(CustomerType.REGISTERED);
        when(userService.getCurrentUser()).thenReturn(anonymous);
        when(order.getUser()).thenReturn(registered);
        assertTrue(service.isOrderOfCurrentShopper(order));
    }

    @Test
    public void anonymousSessionMayActOnAGuestOrder()
    {
        final CustomerModel guest = mock(CustomerModel.class);
        when(guest.getType()).thenReturn(CustomerType.GUEST);
        when(userService.getCurrentUser()).thenReturn(anonymous);
        when(order.getUser()).thenReturn(guest);
        assertTrue(service.isOrderOfCurrentShopper(order));
    }

    @Test
    public void anOrderOfAnotherBaseStoreIsRejectedEvenForAnonymous()
    {
        when(userService.getCurrentUser()).thenReturn(anonymous);
        when(order.getUser()).thenReturn(shopper);
        when(order.getStore()).thenReturn(mock(BaseStoreModel.class));
        assertFalse(service.isOrderOfCurrentShopper(order));
    }

    @Test
    public void withoutACurrentBaseStoreOnlyTheUserIsChecked()
    {
        when(baseStoreService.getCurrentBaseStore()).thenReturn(null);
        when(order.getStore()).thenReturn(mock(BaseStoreModel.class));
        when(order.getUser()).thenReturn(shopper);
        assertTrue(service.isOrderOfCurrentShopper(order));
    }

    @Test
    public void aNullOrderIsRejected()
    {
        assertFalse(service.isOrderOfCurrentShopper(null));
    }
}
