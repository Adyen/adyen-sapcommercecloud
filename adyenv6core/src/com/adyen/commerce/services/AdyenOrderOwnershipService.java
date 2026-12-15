/*
 *  Adyen Hybris Extension
 *
 *  Copyright (c) 2026 Adyen B.V.
 *  This file is open source and available under the MIT license.
 *  See the LICENSE file for more info.
 */
package com.adyen.commerce.services;

import de.hybris.platform.core.model.order.OrderModel;

/**
 * Decides whether an order may be acted on by the shopper of the current session, so that one logged-in
 * shopper cannot complete or restore another shopper's order by supplying its code.
 * <p>
 * An anonymous session is accepted for any order of the current base store. The redirect return of the
 * Spartacus storefront is a top-level browser navigation without a bearer token, so the shopper is
 * {@code anonymous} there even though the order belongs to a registered customer. The order code on those
 * paths comes from Adyen's {@code /payments/details} response, and the details payload that triggers it is a
 * bearer secret only the paying shopper holds.
 * <p>
 * This check is defence in depth, not the primary control: it does not stop an anonymous caller. It relies on
 * every payment reference sent to Adyen being set by the server, never taken from the shopper's request. A
 * caller that passes an order code taken directly from the request must correlate it with the session itself.
 */
public interface AdyenOrderOwnershipService
{
    /**
     * @param order the order to check, may be null
     * @return true when the order is of the current base store and belongs to the current shopper or the current
     *         user is anonymous; false for a null order
     */
    boolean isOrderOfCurrentShopper(OrderModel order);
}
