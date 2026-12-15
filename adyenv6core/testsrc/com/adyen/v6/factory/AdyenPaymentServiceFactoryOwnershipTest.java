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
package com.adyen.v6.factory;

import static org.junit.Assert.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.reflect.Field;

import org.junit.Test;
import org.springframework.retry.support.RetryTemplate;

import com.adyen.commerce.services.AdyenStoredPaymentMethodOwnershipService;
import com.adyen.commerce.services.PaymentMethodNameOverrideService;
import com.adyen.commerce.services.impl.DefaultAdyenRequestService;
import com.adyen.v6.service.AdyenCheckoutApiService;
import com.adyen.v6.service.DefaultAdyenCheckoutApiService;
import com.adyen.v6.strategy.AdyenMerchantAccountStrategy;

import de.hybris.bootstrap.annotations.UnitTest;
import de.hybris.platform.store.BaseStoreModel;

/** The factory hands the stored payment method ownership service on to every checkout API service it creates. */
@UnitTest
public class AdyenPaymentServiceFactoryOwnershipTest
{
    @Test
    public void theCreatedCheckoutApiServiceGetsTheOwnershipService() throws Exception
    {
        final BaseStoreModel store = mock(BaseStoreModel.class);
        when(store.getAdyenTestMode()).thenReturn(Boolean.TRUE);
        final AdyenMerchantAccountStrategy strategy = mock(AdyenMerchantAccountStrategy.class);
        when(strategy.getWebMerchantAccount(store)).thenReturn("MERCHANT");
        final AdyenPaymentServiceFactory factory = new AdyenPaymentServiceFactory(strategy,
                mock(DefaultAdyenRequestService.class), mock(PaymentMethodNameOverrideService.class),
                new RetryTemplate(), new RetryTemplate());
        final AdyenStoredPaymentMethodOwnershipService ownershipService = mock(AdyenStoredPaymentMethodOwnershipService.class);
        factory.setAdyenStoredPaymentMethodOwnershipService(ownershipService);

        final AdyenCheckoutApiService created = factory.createAdyenCheckoutApiService(store);

        final Field field = DefaultAdyenCheckoutApiService.class.getDeclaredField("adyenStoredPaymentMethodOwnershipService");
        field.setAccessible(true);
        assertSame(ownershipService, field.get(created));
    }
}
