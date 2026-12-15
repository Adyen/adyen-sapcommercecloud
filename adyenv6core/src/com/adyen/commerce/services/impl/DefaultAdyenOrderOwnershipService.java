/*
 *  Adyen Hybris Extension
 *
 *  Copyright (c) 2026 Adyen B.V.
 *  This file is open source and available under the MIT license.
 *  See the LICENSE file for more info.
 */
package com.adyen.commerce.services.impl;

import com.adyen.commerce.services.AdyenOrderOwnershipService;
import de.hybris.platform.core.model.order.OrderModel;
import de.hybris.platform.core.model.user.UserModel;
import de.hybris.platform.servicelayer.user.UserService;
import de.hybris.platform.store.BaseStoreModel;
import de.hybris.platform.store.services.BaseStoreService;

public class DefaultAdyenOrderOwnershipService implements AdyenOrderOwnershipService
{
    private UserService userService;
    private BaseStoreService baseStoreService;

    @Override
    public boolean isOrderOfCurrentShopper(final OrderModel order)
    {
        if (order == null)
        {
            return false;
        }

        final BaseStoreModel currentStore = getBaseStoreService().getCurrentBaseStore();
        if (currentStore != null && !currentStore.equals(order.getStore()))
        {
            return false;
        }

        final UserModel currentUser = getUserService().getCurrentUser();
        if (currentUser == null)
        {
            return false;
        }

        // See the interface javadoc for why an anonymous session is accepted.
        return getUserService().isAnonymousUser(currentUser) || currentUser.equals(order.getUser());
    }

    public UserService getUserService()
    {
        return userService;
    }

    public void setUserService(final UserService userService)
    {
        this.userService = userService;
    }

    public BaseStoreService getBaseStoreService()
    {
        return baseStoreService;
    }

    public void setBaseStoreService(final BaseStoreService baseStoreService)
    {
        this.baseStoreService = baseStoreService;
    }
}
