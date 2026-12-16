/*
 *                        ######
 *                        ######
 *  ############    ####( ######  #####. ######  ############   ############
 *  #############  #####( ######  #####. ######  #############  #############
 *         ######  #####( ######  #####. ######  #####  ######  #####  ######
 *  ###### ######  #####( ######  #####. ######  #####  #####   #####  ######
 *  ###### ######  #####( ######  #####. ######  #####          #####  ######
 *  #############  #############  #############  #############  #####  ######
 *   ############   ############  #############   ############  #####  ######
 *                                       ######
 *                                #############
 *                                ############
 *
 *  Adyen Hybris Extension
 *
 *  Copyright (c) 2026 Adyen B.V.
 *  This file is open source and available under the MIT license.
 *  See the LICENSE file for more info.
 */
package com.adyen.commerce.services;

import com.adyen.model.checkout.PaymentRequest;

import de.hybris.platform.commercefacades.order.data.CartData;

/**
 * Checks that a stored payment method (token) named by the shopper's browser belongs to the shopper who pays.
 *
 * <p>The browser sends the whole Adyen {@code PaymentRequest}, so the {@code storedPaymentMethodId} (and its
 * deprecated alias {@code recurringDetailReference}) in it is shopper input. The shopper's own tokens are the
 * stored payment methods recorded on the cart.</p>
 *
 * <p>This applies to the request coming from the shopper only, not to requests built on the server: subscription
 * handlers and the one-click payment handler set tokens themselves and must not be passed through here.</p>
 *
 * <p>This service checks the shopper's request only. {@code PaymentInfo.adyenSelectedReference}, which
 * {@code OneClickPaymentHandler} uses for the legacy flow without a shopper request, is not covered: it must only ever
 * be written from input validated against the same stored set, as {@code AdyenPaymentFormValidator} does.</p>
 */
public interface AdyenStoredPaymentMethodOwnershipService
{
    /**
     * Refuses, before anything is sent to Adyen, a payment whose shopper-supplied payment method names a stored
     * token ({@code storedPaymentMethodId} or {@code recurringDetailReference}) that is not one of the cart's
     * stored payment methods. A request that names no token is accepted.
     *
     * @param cartData       the cart being paid
     * @param shopperRequest the payment request as received from the shopper, may be {@code null}
     * @throws com.adyen.v6.service.PaymentAuthorisationRefusedException when a token is not the shopper's
     */
    void checkStoredPaymentMethodOfCurrentShopper(CartData cartData, PaymentRequest shopperRequest);
}
