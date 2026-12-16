/*
 *  Adyen Hybris Extension
 *
 *  Copyright (c) 2026 Adyen B.V.
 *  This file is open source and available under the MIT license.
 *  See the LICENSE file for more info.
 */
package com.adyen.commerce.services.impl;

import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.Before;
import org.junit.Test;

import com.adyen.commerce.services.AdyenOrderOwnershipService;
import com.adyen.v6.repository.OrderRepository;
import com.adyen.v6.service.AdyenBusinessProcessService;
import com.adyen.v6.service.ThreeDSAuthorizationService;

import de.hybris.bootstrap.annotations.UnitTest;
import de.hybris.platform.core.enums.OrderStatus;
import de.hybris.platform.core.model.order.OrderModel;
import de.hybris.platform.order.CartService;
import de.hybris.platform.order.InvalidCartException;
import de.hybris.platform.servicelayer.model.ModelService;
import de.hybris.platform.servicelayer.session.SessionService;

/**
 * A cart is restored from an order only when the order belongs to the current shopper.
 */
@UnitTest
public class DefaultAdyenCartRestorationServiceOwnershipTest
{
    private final OrderRepository orderRepository = mock(OrderRepository.class);
    private final AdyenOrderOwnershipService ownership = mock(AdyenOrderOwnershipService.class);
    private final SessionService sessionService = mock(SessionService.class);
    private final ThreeDSAuthorizationService threeDS = mock(ThreeDSAuthorizationService.class);
    private final CartService cartService = mock(CartService.class);
    private final AdyenBusinessProcessService businessProcessService = mock(AdyenBusinessProcessService.class);
    private final OrderModel order = mock(OrderModel.class);
    private DefaultAdyenCartRestorationService service;

    @Before
    public void setUp()
    {
        service = new DefaultAdyenCartRestorationService();
        service.setOrderRepository(orderRepository);
        service.setAdyenOrderOwnershipService(ownership);
        service.setSessionService(sessionService);
        service.setThreeDSAuthorizationService(threeDS);
        service.setCartService(cartService);
        when(orderRepository.getOrderModel("00001")).thenReturn(order);
    }

    @Test
    public void doesNotRestoreACartFromAnotherShoppersOrder() throws Exception
    {
        when(ownership.isOrderOfCurrentShopper(order)).thenReturn(false);

        service.restoreCartFromOrder("00001");

        verify(cartService, never()).hasSessionCart();
        verify(cartService, never()).setSessionCart(any());
    }

    /**
     * The code comes from the server-side session, so the lookup is not subject to the ownership check.
     */
    @Test
    public void theSessionOrderCodeLookupIsNotSubjectToTheOwnershipCheck() throws Exception
    {
        when(sessionService.getAttribute("adyen_pending_order_code")).thenReturn("00001");
        service.setModelService(mock(ModelService.class));
        service.setAdyenBusinessProcessService(businessProcessService);

        service.restoreCartFromOrderCodeInSession();

        verify(order).setStatus(OrderStatus.PROCESSING_ERROR);
        verify(businessProcessService).triggerOrderProcessEvent(any(), any());
        verify(sessionService, atLeastOnce()).removeAttribute("adyen_pending_order_code");
    }

    @Test
    public void anOwnershipServiceThatIsNotConfiguredFailsWithAClearMessage()
    {
        service.setAdyenOrderOwnershipService(null);

        final IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> service.restoreCartFromOrder("00001"));
        assertTrue(thrown.getMessage().contains("adyenOrderOwnershipService is not configured"));
    }
}
