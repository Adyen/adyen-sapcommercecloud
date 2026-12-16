/*
 *  Adyen Hybris Extension
 *
 *  Copyright (c) 2026 Adyen B.V.
 *  This file is open source and available under the MIT license.
 *  See the LICENSE file for more info.
 */
package com.adyen.commerce.facades.impl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;

import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import com.adyen.commerce.data.AdyenPartialPaymentOrderData;
import com.adyen.commerce.services.AdyenOrderOwnershipService;
import com.adyen.model.checkout.PaymentDetailsRequest;
import com.adyen.model.checkout.PaymentDetailsResponse;
import com.adyen.model.checkout.PaymentRequest;
import com.adyen.v6.model.RequestInfo;
import com.adyen.v6.repository.OrderRepository;
import com.adyen.v6.service.AdyenCheckoutApiService;
import com.adyen.v6.service.ThreeDSAuthorizationService;

import de.hybris.bootstrap.annotations.UnitTest;
import de.hybris.platform.commercefacades.order.data.CartData;
import de.hybris.platform.commercefacades.storesession.data.CurrencyData;
import de.hybris.platform.core.model.order.OrderModel;
import de.hybris.platform.core.model.user.CustomerModel;
import de.hybris.platform.order.InvalidCartException;
import de.hybris.platform.servicelayer.session.SessionService;

/**
 * A shopper-supplied order code must neither become the reference of the gift card leg nor let the shopper
 * complete somebody else's order on the additional-details call.
 */
@UnitTest
public class DefaultAdyenCheckoutFacadeOrderOwnershipTest
{
    private final AdyenCheckoutApiService apiService = mock(AdyenCheckoutApiService.class);
    private final OrderRepository orderRepository = mock(OrderRepository.class);
    private final AdyenOrderOwnershipService ownership = mock(AdyenOrderOwnershipService.class);
    private final ThreeDSAuthorizationService threeDS = mock(ThreeDSAuthorizationService.class);
    private final SessionService sessionService = mock(SessionService.class);
    private final OrderModel order = mock(OrderModel.class);
    private final PaymentDetailsResponse detailsResponse = mock(PaymentDetailsResponse.class);
    private DefaultAdyenCheckoutApiFacade facade;

    @Before
    public void setUp() throws Exception
    {
        facade = spy(new DefaultAdyenCheckoutApiFacade());
        facade.setOrderRepository(orderRepository);
        facade.setAdyenOrderOwnershipService(ownership);
        facade.setThreeDSAuthorizationService(threeDS);
        facade.setSessionService(sessionService);
        doReturn(apiService).when(facade).getAdyenPaymentService();
        when(orderRepository.getOrderModel("VICTIM-ORDER")).thenReturn(order);
        when(detailsResponse.getMerchantReference()).thenReturn("VICTIM-ORDER");
        when(apiService.getPaymentDetailsFromPayload(any(PaymentDetailsRequest.class))).thenReturn(detailsResponse);
    }

    @Test
    public void theGiftCardLegIsSentWithTheServerSidePspReferenceNotTheShopperOne() throws Exception
    {
        final PaymentRequest request = new PaymentRequest();
        request.setReference("VICTIM-ORDER");
        final AdyenPartialPaymentOrderData partial = new AdyenPartialPaymentOrderData();
        partial.setPspReference("GIFT-PSP");
        partial.setGiftCardChargedAmount(BigDecimal.TEN);
        final CurrencyData currency = new CurrencyData();
        currency.setIsocode("EUR");
        partial.setCurrency(currency);
        when(apiService.processPartialPaymentRequest(any(), any(), any(), any(), any(), any()))
                .thenReturn(new com.adyen.model.checkout.PaymentResponse());

        facade.processPartialPaymentAuthorization(new CartData(), request, mock(RequestInfo.class),
                mock(CustomerModel.class), partial);

        final ArgumentCaptor<PaymentRequest> sent = ArgumentCaptor.forClass(PaymentRequest.class);
        verify(apiService).processPartialPaymentRequest(any(), sent.capture(), any(), any(), any(), any());
        assertEquals("GIFT-PSP", sent.getValue().getReference());
    }

    @Test
    public void aGiftCardLegWithoutAServerSidePspReferenceIsRefused() throws Exception
    {
        final PaymentRequest request = new PaymentRequest();
        request.setReference("VICTIM-ORDER");

        assertThrows(IllegalArgumentException.class, () -> facade.processPartialPaymentAuthorization(
                new CartData(), request, mock(RequestInfo.class), mock(CustomerModel.class),
                new AdyenPartialPaymentOrderData()));

        verify(apiService, never()).processPartialPaymentRequest(any(), any(), any(), any(), any(), any());
    }

    @Test
    public void componentDetailsDoesNotBookAnotherShoppersOrder() throws Exception
    {
        when(ownership.isOrderOfCurrentShopper(order)).thenReturn(false);

        assertThrows(InvalidCartException.class, () -> facade.componentDetails(new PaymentDetailsRequest()));

        verify(threeDS, never()).updateOrderPaymentStatusAndInfo(any(), any());
        verify(threeDS, never()).clear3DSSessionTokens();
        verify(sessionService, never()).removeAttribute("adyen_pending_order_code");
    }

    @Test
    public void componentDetailsBooksTheShoppersOwnOrder() throws Exception
    {
        when(ownership.isOrderOfCurrentShopper(order)).thenReturn(true);

        assertSame(detailsResponse, facade.componentDetails(new PaymentDetailsRequest()));

        verify(threeDS).updateOrderPaymentStatusAndInfo(eq(order), eq(detailsResponse));
    }
}
