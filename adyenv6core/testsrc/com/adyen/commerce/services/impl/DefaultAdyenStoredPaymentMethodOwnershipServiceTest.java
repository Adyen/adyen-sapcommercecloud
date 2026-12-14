/*
 *  Adyen Hybris Extension
 *
 *  Copyright (c) 2026 Adyen B.V.
 *  This file is open source and available under the MIT license.
 *  See the LICENSE file for more info.
 */
package com.adyen.commerce.services.impl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.Set;

import org.junit.Before;
import org.junit.Test;

import com.adyen.model.checkout.CardDetails;
import com.adyen.model.checkout.CheckoutPaymentMethod;
import com.adyen.model.checkout.PayPalDetails;
import com.adyen.model.checkout.PaymentRequest;
import com.adyen.model.checkout.SepaDirectDebitDetails;
import com.adyen.v6.repository.CartRepository;
import com.adyen.v6.service.PaymentAuthorisationRefusedException;

import de.hybris.bootstrap.annotations.UnitTest;
import de.hybris.platform.commercefacades.order.data.CartData;
import de.hybris.platform.core.model.order.CartModel;
import de.hybris.platform.order.CartService;

/** A stored token named by the shopper's request must be one of the cart's own stored payment methods. */
@UnitTest
public class DefaultAdyenStoredPaymentMethodOwnershipServiceTest
{
    private static final String OWN = "8415-own-token";
    private static final String FOREIGN = "9999-foreign-token";

    private final CartService cartService = mock(CartService.class);
    private final CartRepository cartRepository = mock(CartRepository.class);
    private final CartModel cart = mock(CartModel.class);
    private final CartData cartData = new CartData();
    private DefaultAdyenStoredPaymentMethodOwnershipService service;

    @Before
    public void setUp()
    {
        cartData.setCode("00001");
        service = new DefaultAdyenStoredPaymentMethodOwnershipService();
        service.setCartService(cartService);
        service.setCartRepository(cartRepository);
        when(cartService.hasSessionCart()).thenReturn(true);
        when(cartService.getSessionCart()).thenReturn(cart);
        when(cart.getCode()).thenReturn("00001");
        when(cart.getAdyenStoredCards()).thenReturn(Set.of(OWN));
    }

    private static PaymentRequest card(final String storedId, final String recurringRef)
    {
        final CardDetails details = new CardDetails();
        details.setStoredPaymentMethodId(storedId);
        details.setRecurringDetailReference(recurringRef);
        return new PaymentRequest().paymentMethod(new CheckoutPaymentMethod(details));
    }

    private void assertRefused(final PaymentRequest request)
    {
        final PaymentAuthorisationRefusedException e = assertThrows(PaymentAuthorisationRefusedException.class,
                () -> service.checkStoredPaymentMethodOfCurrentShopper(cartData, request));
        assertEquals("storedPaymentMethodNotOwned", e.getErrorCode());
        assertEquals("checkout.error.authorization.payment.detail.not.found", e.getMessageKey());
    }

    @Test
    public void anOwnTokenPasses()
    {
        service.checkStoredPaymentMethodOfCurrentShopper(cartData, card(OWN, null));
    }

    @Test
    public void aForeignStoredPaymentMethodIdIsRefused()
    {
        assertRefused(card(FOREIGN, null));
    }

    @Test
    public void aForeignRecurringDetailReferenceOnACardIsRefused()
    {
        assertRefused(card(null, FOREIGN));
    }

    @Test
    public void anOwnIdDoesNotCoverAForeignAlias()
    {
        assertRefused(card(OWN, FOREIGN));
    }

    @Test
    public void aForeignTokenOnANonCardTypeIsRefused()
    {
        final PayPalDetails paypal = new PayPalDetails();
        paypal.setStoredPaymentMethodId(FOREIGN);
        assertRefused(new PaymentRequest().paymentMethod(new CheckoutPaymentMethod(paypal)));

        final SepaDirectDebitDetails sepa = new SepaDirectDebitDetails();
        sepa.setRecurringDetailReference(FOREIGN);
        assertRefused(new PaymentRequest().paymentMethod(new CheckoutPaymentMethod(sepa)));
    }

    @Test
    public void aNullSetOfStoredCardsRefusesEveryToken()
    {
        when(cart.getAdyenStoredCards()).thenReturn(null);
        assertRefused(card(OWN, null));
    }

    @Test
    public void anEmptySetOfStoredCardsRefusesEveryToken()
    {
        when(cart.getAdyenStoredCards()).thenReturn(Set.of());
        assertRefused(card(OWN, null));
    }

    @Test
    public void aRequestWithoutATokenDoesNotTouchTheCart()
    {
        service.checkStoredPaymentMethodOfCurrentShopper(cartData, card(null, null));
        service.checkStoredPaymentMethodOfCurrentShopper(cartData, card("  ", ""));

        verifyNoInteractions(cartService, cartRepository);
    }

    @Test
    public void aCartThatIsNotTheSessionCartIsLookedUpByCode()
    {
        final CartModel other = mock(CartModel.class);
        when(cart.getCode()).thenReturn("99999");
        when(cartRepository.getCart("00001")).thenReturn(other);
        when(other.getAdyenStoredCards()).thenReturn(Set.of(OWN));

        service.checkStoredPaymentMethodOfCurrentShopper(cartData, card(OWN, null));

        verify(cartRepository).getCart("00001");
    }

    @Test
    public void aCartThatCannotBeFoundRefusesThePayment()
    {
        when(cart.getCode()).thenReturn("99999");
        when(cartRepository.getCart("00001")).thenReturn(null);

        assertRefused(card(OWN, null));
    }

    @Test
    public void aNullRequestOrANullPaymentMethodReturns()
    {
        service.checkStoredPaymentMethodOfCurrentShopper(cartData, null);
        service.checkStoredPaymentMethodOfCurrentShopper(cartData, new PaymentRequest());

        verifyNoInteractions(cartService, cartRepository);
    }

    @Test
    public void withoutASessionCartTheCartIsLookedUpByCode()
    {
        final CartModel other = mock(CartModel.class);
        when(cartService.hasSessionCart()).thenReturn(false);
        when(cartRepository.getCart("00001")).thenReturn(other);
        when(other.getAdyenStoredCards()).thenReturn(Set.of(OWN));

        service.checkStoredPaymentMethodOfCurrentShopper(cartData, card(OWN, null));

        verify(cartRepository).getCart("00001");
        verify(cartService, never()).getSessionCart();
    }

    @Test
    public void withoutASessionCartAndWithoutAStoredCartThePaymentIsRefused()
    {
        when(cartService.hasSessionCart()).thenReturn(false);
        when(cartRepository.getCart("00001")).thenReturn(null);

        assertRefused(card(OWN, null));
    }

    @Test
    public void aTokenWithoutCartDataIsRefused()
    {
        final PaymentAuthorisationRefusedException e = assertThrows(PaymentAuthorisationRefusedException.class,
                () -> service.checkStoredPaymentMethodOfCurrentShopper(null, card(OWN, null)));
        assertEquals("storedPaymentMethodNotOwned", e.getErrorCode());
    }

    @Test
    public void anUnreadablePaymentMethodIsRefused() throws Exception
    {
        final CheckoutPaymentMethod unreadable = mock(CheckoutPaymentMethod.class);
        doThrow(new com.fasterxml.jackson.core.JsonProcessingException("boom") { }).when(unreadable).toJson();

        assertRefused(new PaymentRequest().paymentMethod(unreadable));
    }

    @Test
    public void bothFieldsSetToOwnTokensPass()
    {
        when(cart.getAdyenStoredCards()).thenReturn(Set.of(OWN, "8415-own-alias"));

        service.checkStoredPaymentMethodOfCurrentShopper(cartData, card(OWN, "8415-own-alias"));
    }
}
