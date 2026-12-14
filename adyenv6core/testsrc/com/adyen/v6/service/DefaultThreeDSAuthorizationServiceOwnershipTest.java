/*
 *  Adyen Hybris Extension
 *
 *  Copyright (c) 2026 Adyen B.V.
 *  This file is open source and available under the MIT license.
 *  See the LICENSE file for more info.
 */
package com.adyen.v6.service;

import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.Before;
import org.junit.Test;

import com.adyen.commerce.services.AdyenOrderOwnershipService;
import com.adyen.commerce.services.impl.DefaultAdyenOrderOwnershipService;
import com.adyen.v6.repository.OrderRepository;

import de.hybris.bootstrap.annotations.UnitTest;
import de.hybris.platform.core.model.order.OrderModel;
import de.hybris.platform.order.InvalidCartException;
import de.hybris.platform.core.model.user.CustomerModel;
import de.hybris.platform.core.model.user.UserModel;
import de.hybris.platform.servicelayer.session.SessionService;
import de.hybris.platform.servicelayer.user.UserService;
import de.hybris.platform.store.BaseStoreModel;
import de.hybris.platform.store.services.BaseStoreService;

/**
 * The 3DS return may only pick up an order of the current shopper.
 */
@UnitTest
public class DefaultThreeDSAuthorizationServiceOwnershipTest
{
    private final OrderRepository orderRepository = mock(OrderRepository.class);
    private final AdyenOrderOwnershipService ownership = mock(AdyenOrderOwnershipService.class);
    private final SessionService sessionService = mock(SessionService.class);
    private final OrderModel order = mock(OrderModel.class);
    private DefaultThreeDSAuthorizationService service;

    @Before
    public void setUp()
    {
        service = new DefaultThreeDSAuthorizationService();
        service.setOrderRepository(orderRepository);
        service.setAdyenOrderOwnershipService(ownership);
        service.setSessionService(sessionService);
        when(orderRepository.getOrderModel("00001")).thenReturn(order);
    }

    @Test
    public void anotherShoppersOrderIsRejectedAndTheSessionIsKept()
    {
        when(ownership.isOrderOfCurrentShopper(order)).thenReturn(false);

        assertThrows(InvalidCartException.class, () -> service.retrievePendingOrderAndClear3DSSession("00001"));

        verify(sessionService, never()).removeAttribute("adyen_pending_order_code");
    }

    /**
     * The Spartacus redirect return is a navigation without a bearer token, so the shopper is anonymous
     * although the order belongs to a registered customer.
     */
    @Test
    public void anonymousRedirectReturnPicksUpARegisteredCustomersOrderOfTheSameStore() throws Exception
    {
        final UserService userService = mock(UserService.class);
        final BaseStoreService baseStoreService = mock(BaseStoreService.class);
        final BaseStoreModel store = mock(BaseStoreModel.class);
        final UserModel anonymous = mock(UserModel.class);
        when(userService.getCurrentUser()).thenReturn(anonymous);
        when(userService.isAnonymousUser(anonymous)).thenReturn(true);
        when(baseStoreService.getCurrentBaseStore()).thenReturn(store);
        when(order.getStore()).thenReturn(store);
        when(order.getUser()).thenReturn(mock(CustomerModel.class));
        final DefaultAdyenOrderOwnershipService realOwnership = new DefaultAdyenOrderOwnershipService();
        realOwnership.setUserService(userService);
        realOwnership.setBaseStoreService(baseStoreService);
        service.setAdyenOrderOwnershipService(realOwnership);

        assertSame(order, service.retrievePendingOrderAndClear3DSSession("00001"));
    }

    @Test
    public void ownOrderIsReturnedAndThePendingCodeCleared() throws Exception
    {
        when(ownership.isOrderOfCurrentShopper(order)).thenReturn(true);

        assertSame(order, service.retrievePendingOrderAndClear3DSSession("00001"));

        verify(sessionService).removeAttribute("adyen_pending_order_code");
    }
}
