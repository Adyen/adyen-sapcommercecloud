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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;

import org.junit.Before;
import org.junit.Test;
import org.mockito.InOrder;
import org.springframework.retry.support.RetryTemplate;

import com.adyen.commerce.services.AdyenRequestService;
import com.adyen.commerce.services.AdyenStoredPaymentMethodOwnershipService;
import com.adyen.commerce.services.PaymentMethodNameOverrideService;
import com.adyen.model.checkout.PaymentRequest;
import com.adyen.v6.model.RequestInfo;

import de.hybris.bootstrap.annotations.UnitTest;
import de.hybris.platform.commercefacades.order.data.CartData;
import de.hybris.platform.core.model.user.CustomerModel;
import de.hybris.platform.store.BaseStoreModel;

/**
 * The shopper's stored token is checked before anything is assembled for Adyen, in both payment methods, and only
 * when there is a shopper request.
 */
@UnitTest
public class DefaultAdyenCheckoutApiServiceOwnershipTest
{
    private AdyenRequestService requestService;
    private AdyenStoredPaymentMethodOwnershipService ownershipService;
    private DefaultAdyenCheckoutApiService service;
    private final CartData cartData = new CartData();
    private final RequestInfo requestInfo = mock(RequestInfo.class);
    private final CustomerModel customer = mock(CustomerModel.class);
    private final PaymentRequest shopperRequest = new PaymentRequest();
    private final IllegalArgumentException sentinel = new IllegalArgumentException("past the ownership check");

    @Before
    public void setUp() throws Exception
    {
        requestService = mock(AdyenRequestService.class);
        ownershipService = mock(AdyenStoredPaymentMethodOwnershipService.class);
        final BaseStoreModel store = mock(BaseStoreModel.class);
        when(store.getAdyenTestMode()).thenReturn(Boolean.TRUE);
        service = new DefaultAdyenCheckoutApiService(store, "MERCHANT", requestService,
                mock(PaymentMethodNameOverrideService.class), new RetryTemplate(), new RetryTemplate());
        service.setAdyenStoredPaymentMethodOwnershipService(ownershipService);

        when(requestService.createPaymentsRequest(any(), any(), any(), any(), any(), any(), any(), any())).thenThrow(sentinel);
        when(requestService.createPartialPaymentRequest(any(), any(), any(), any(), any(), any(), any(), any(), any())).thenThrow(sentinel);
    }

    @Test
    public void aRefusalStopsThePaymentBeforeTheRequestIsBuilt()
    {
        final PaymentAuthorisationRefusedException refusal = new PaymentAuthorisationRefusedException("storedPaymentMethodNotOwned");
        doThrow(refusal).when(ownershipService).checkStoredPaymentMethodOfCurrentShopper(cartData, shopperRequest);

        assertSame(refusal, assertThrows(PaymentAuthorisationRefusedException.class,
                () -> service.processPaymentRequest(cartData, shopperRequest, requestInfo, customer, null)));
        assertSame(refusal, assertThrows(PaymentAuthorisationRefusedException.class,
                () -> service.processPaymentRequest(cartData, shopperRequest, requestInfo, customer)));

        verifyNoInteractions(requestService);
    }

    @Test
    public void aRefusalStopsThePartialPaymentBeforeTheRequestIsBuilt()
    {
        final PaymentAuthorisationRefusedException refusal = new PaymentAuthorisationRefusedException("storedPaymentMethodNotOwned");
        doThrow(refusal).when(ownershipService).checkStoredPaymentMethodOfCurrentShopper(cartData, shopperRequest);

        assertSame(refusal, assertThrows(PaymentAuthorisationRefusedException.class,
                () -> service.processPartialPaymentRequest(cartData, shopperRequest, requestInfo, customer,
                        BigDecimal.TEN, "EUR")));

        verifyNoInteractions(requestService);
    }

    @Test
    public void anAcceptedRequestGoesOnToBeBuilt()
    {
        assertSame(sentinel, assertThrows(IllegalArgumentException.class,
                () -> service.processPaymentRequest(cartData, shopperRequest, requestInfo, customer, null)));
        assertSame(sentinel, assertThrows(IllegalArgumentException.class,
                () -> service.processPartialPaymentRequest(cartData, shopperRequest, requestInfo, customer,
                        BigDecimal.TEN, "EUR")));

        verify(ownershipService, org.mockito.Mockito.times(2)).checkStoredPaymentMethodOfCurrentShopper(cartData, shopperRequest);
    }

    @Test
    public void withoutAShopperRequestTheOwnershipServiceIsNotCalled()
    {
        assertSame(sentinel, assertThrows(IllegalArgumentException.class,
                () -> service.processPaymentRequest(cartData, null, requestInfo, customer, null)));
        assertSame(sentinel, assertThrows(IllegalArgumentException.class,
                () -> service.processPartialPaymentRequest(cartData, null, requestInfo, customer,
                        BigDecimal.TEN, "EUR")));

        verifyNoInteractions(ownershipService);
    }

    @Test
    public void aMissingOwnershipServiceFailsClosedWithAShopperRequest()
    {
        service.setAdyenStoredPaymentMethodOwnershipService(null);

        assertThrows(IllegalStateException.class,
                () -> service.processPaymentRequest(cartData, shopperRequest, requestInfo, customer, null));
        assertThrows(IllegalStateException.class,
                () -> service.processPartialPaymentRequest(cartData, shopperRequest, requestInfo, customer,
                        BigDecimal.TEN, "EUR"));

        verifyNoInteractions(requestService);
    }

    @Test
    public void aMissingOwnershipServiceIsHarmlessWithoutAShopperRequest()
    {
        service.setAdyenStoredPaymentMethodOwnershipService(null);

        assertSame(sentinel, assertThrows(IllegalArgumentException.class,
                () -> service.processPaymentRequest(cartData, null, requestInfo, customer, null)));
    }

    @Test
    public void theGuardsRunBeforeTheOwnershipCheck()
    {
        final PaymentAuthorisationGuardService guardService = mock(PaymentAuthorisationGuardService.class);
        service.setPaymentAuthorisationGuardService(guardService);

        assertThrows(IllegalArgumentException.class,
                () -> service.processPaymentRequest(cartData, shopperRequest, requestInfo, customer, null));

        final InOrder order = inOrder(guardService, ownershipService);
        order.verify(guardService).check(cartData, PaymentAuthorisationStage.PAYMENT);
        order.verify(ownershipService).checkStoredPaymentMethodOfCurrentShopper(cartData, shopperRequest);
    }
}
