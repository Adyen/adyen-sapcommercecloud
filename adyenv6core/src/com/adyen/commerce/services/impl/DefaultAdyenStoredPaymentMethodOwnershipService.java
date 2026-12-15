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
package com.adyen.commerce.services.impl;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.adyen.commerce.services.AdyenStoredPaymentMethodOwnershipService;
import com.adyen.model.checkout.PaymentRequest;
import com.adyen.v6.repository.CartRepository;
import com.adyen.v6.service.PaymentAuthorisationRefusedException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import de.hybris.platform.commercefacades.order.data.CartData;
import de.hybris.platform.core.model.order.CartModel;
import de.hybris.platform.order.CartService;

/**
 * Accepts a shopper-supplied stored token only when it is one of the cart's stored payment methods
 * ({@code CartModel.getAdyenStoredCards()}). Fails closed: an unreadable request, a missing cart or an empty set of
 * stored methods refuses the payment.
 *
 * <p>The cart is the session cart when its code is the one in {@code cartData}, otherwise it is looked up by
 * code.</p>
 */
public class DefaultAdyenStoredPaymentMethodOwnershipService implements AdyenStoredPaymentMethodOwnershipService
{
    private static final Logger LOG = LoggerFactory.getLogger(DefaultAdyenStoredPaymentMethodOwnershipService.class);

    protected static final String ERROR_CODE = "storedPaymentMethodNotOwned";
    protected static final String MESSAGE_KEY = "checkout.error.authorization.payment.detail.not.found";
    protected static final String STORED_PAYMENT_METHOD_ID = "storedPaymentMethodId";
    protected static final String RECURRING_DETAIL_REFERENCE = "recurringDetailReference";

    private final ObjectMapper objectMapper = new ObjectMapper();

    private CartService cartService;
    private CartRepository cartRepository;

    @Override
    public void checkStoredPaymentMethodOfCurrentShopper(final CartData cartData, final PaymentRequest shopperRequest)
    {
        if (shopperRequest == null || shopperRequest.getPaymentMethod() == null)
        {
            return;
        }
        final List<String> tokens = extractStoredPaymentMethodIds(shopperRequest);
        if (tokens.isEmpty())
        {
            return;
        }
        final String cartCode = cartData == null ? null : cartData.getCode();
        final CartModel cart = cartData == null ? null : resolveCart(cartData);
        if (cart == null)
        {
            throw refuse(cartCode, "cart_not_found");
        }
        final Set<String> ownTokens = cart.getAdyenStoredCards();
        if (ownTokens == null || ownTokens.isEmpty() || !ownTokens.containsAll(tokens))
        {
            throw refuse(cartCode, "token_not_in_cart");
        }
    }

    /**
     * Reads {@code storedPaymentMethodId} and {@code recurringDetailReference} from the serialized payment method,
     * whatever its type, so no payment method type is forgotten.
     *
     * @return the non-blank values, possibly empty
     * @throws PaymentAuthorisationRefusedException when the payment method cannot be serialized
     */
    protected List<String> extractStoredPaymentMethodIds(final PaymentRequest shopperRequest)
    {
        final List<String> ids = new ArrayList<>();
        try
        {
            final JsonNode root = getObjectMapper().readTree(shopperRequest.getPaymentMethod().toJson());
            for (final String field : List.of(STORED_PAYMENT_METHOD_ID, RECURRING_DETAIL_REFERENCE))
            {
                final JsonNode node = root == null ? null : root.get(field);
                if (node != null && !node.isNull() && StringUtils.isNotBlank(node.asText()))
                {
                    ids.add(node.asText());
                }
            }
        }
        catch (final Exception e)
        {
            LOG.warn("event=stored_payment_method_refused reason=payment_method_unreadable");
            throw new PaymentAuthorisationRefusedException(ERROR_CODE, MESSAGE_KEY, List.of(), null);
        }
        return ids;
    }

    protected CartModel resolveCart(final CartData cartData)
    {
        if (getCartService() != null && getCartService().hasSessionCart())
        {
            final CartModel sessionCart = getCartService().getSessionCart();
            if (sessionCart != null && StringUtils.equals(sessionCart.getCode(), cartData.getCode()))
            {
                return sessionCart;
            }
        }
        return StringUtils.isBlank(cartData.getCode()) || getCartRepository() == null ? null
                : getCartRepository().getCart(cartData.getCode());
    }

    protected PaymentAuthorisationRefusedException refuse(final String cartCode, final String reason)
    {
        // Cart code only: neither the token nor anything that identifies the shopper goes into the log.
        LOG.warn("event=stored_payment_method_refused reason={} cart={}", reason, cartCode);
        return new PaymentAuthorisationRefusedException(ERROR_CODE, MESSAGE_KEY, List.of(), null);
    }

    protected ObjectMapper getObjectMapper()
    {
        return objectMapper;
    }

    protected CartService getCartService()
    {
        return cartService;
    }

    protected CartRepository getCartRepository()
    {
        return cartRepository;
    }

    public void setCartService(final CartService cartService)
    {
        this.cartService = cartService;
    }

    public void setCartRepository(final CartRepository cartRepository)
    {
        this.cartRepository = cartRepository;
    }
}
