/*
 *  Adyen Hybris Extension
 *
 *  Copyright (c) 2026 Adyen B.V.
 *  This file is open source and available under the MIT license.
 *  See the LICENSE file for more info.
 */
package com.adyen.commerce.facades.impl;

import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.Before;
import org.junit.Test;

import com.adyen.commerce.services.AdyenOrderOwnershipService;
import com.adyen.model.checkout.PaymentCompletionDetails;
import com.adyen.model.checkout.PaymentDetailsRequest;
import com.adyen.model.checkout.PaymentDetailsResponse;
import com.adyen.v6.exceptions.AdyenNonAuthorizedPaymentException;
import com.adyen.v6.repository.OrderRepository;
import com.adyen.v6.service.AdyenCheckoutApiService;
import com.adyen.v6.service.ThreeDSAuthorizationService;

import de.hybris.bootstrap.annotations.UnitTest;
import de.hybris.platform.commercefacades.order.data.OrderData;
import de.hybris.platform.core.model.order.OrderModel;
import de.hybris.platform.servicelayer.dto.converter.Converter;
import de.hybris.platform.servicelayer.session.SessionService;

/**
 * A Pending answer to the additional details leaves the placed order waiting for its webhook, so the shopper gets
 * that order and not the cart back, which would invite a second payment.
 */
@UnitTest
public class DefaultAdyenCheckoutFacadePendingDetailsTest
{
    private final AdyenCheckoutApiService apiService = mock(AdyenCheckoutApiService.class);
    private final OrderModel order = mock(OrderModel.class);
    private final OrderData orderData = new OrderData();
    private final PaymentDetailsResponse response = new PaymentDetailsResponse().merchantReference("00060001");
    private DefaultAdyenCheckoutApiFacade facade;

    @Before
    public void setUp() throws Exception
    {
        final OrderRepository orderRepository = mock(OrderRepository.class);
        final AdyenOrderOwnershipService ownership = mock(AdyenOrderOwnershipService.class);
        final Converter<OrderModel, OrderData> orderConverter = mock(Converter.class);
        facade = spy(new DefaultAdyenCheckoutApiFacade());
        facade.setOrderRepository(orderRepository);
        facade.setAdyenOrderOwnershipService(ownership);
        facade.setThreeDSAuthorizationService(mock(ThreeDSAuthorizationService.class));
        facade.setSessionService(mock(SessionService.class));
        facade.setOrderConverter(orderConverter);
        doReturn(apiService).when(facade).getAdyenPaymentService();
        doReturn(null).when(facade).placePendingOrder(any());
        doNothing().when(facade).restoreCartFromOrder(any());
        when(orderRepository.getOrderModel("00060001")).thenReturn(order);
        when(ownership.isOrderOfCurrentShopper(order)).thenReturn(true);
        when(orderConverter.convert(order)).thenReturn(orderData);
        when(apiService.getPaymentDetailsFromPayload(any(PaymentDetailsRequest.class))).thenReturn(response);
        when(apiService.getPaymentDetailsFromPayload(any(PaymentCompletionDetails.class))).thenReturn(response);
    }

    @Test
    public void additionalDetailsReturnThePlacedOrder() throws Exception
    {
        response.setResultCode(PaymentDetailsResponse.ResultCodeEnum.PENDING);

        assertSame(orderData, facade.placeOrderWithAdditionalDetails(new PaymentDetailsRequest()).getOrderData());

        verify(facade, never()).placePendingOrder(any());
    }

    @Test
    public void aRedirectDoesNotRestoreTheCart() throws Exception
    {
        response.setResultCode(PaymentDetailsResponse.ResultCodeEnum.PENDING);

        assertSame(response, facade.handleRedirectPayload(new PaymentCompletionDetails()));

        verify(facade, never()).restoreCartFromOrder(any());
    }

    @Test
    public void aRefusedRedirectStillRestoresTheCart() throws Exception
    {
        response.setResultCode(PaymentDetailsResponse.ResultCodeEnum.REFUSED);

        facade.handleRedirectPayload(new PaymentCompletionDetails());

        verify(facade).restoreCartFromOrder("00060001");
    }

    @Test
    public void theComponentResultReturnsThePlacedOrder() throws Exception
    {
        assertSame(orderData, facade.handleComponentResult("Pending", "00060001"));
        assertThrows(AdyenNonAuthorizedPaymentException.class,
                () -> facade.handleComponentResult("Refused", "00060001"));
    }
}
