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
 *  Copyright (c) 2017 Adyen B.V.
 *  This file is open source and available under the MIT license.
 *  See the LICENSE file for more info.
 */
package com.adyen.v6.factory;

import com.adyen.commerce.services.AdyenStoredPaymentMethodOwnershipService;
import com.adyen.commerce.services.PaymentMethodNameOverrideService;
import com.adyen.commerce.services.impl.DefaultAdyenRequestService;
import com.adyen.v6.service.*;
import com.adyen.v6.service.impl.DefaultAdyenDonationsService;
import com.adyen.v6.strategy.AdyenMerchantAccountStrategy;
import de.hybris.platform.store.BaseStoreModel;
import org.springframework.context.annotation.Lazy;
import org.springframework.retry.support.RetryTemplate;


public class AdyenPaymentServiceFactory {

    protected final AdyenMerchantAccountStrategy adyenMerchantAccountStrategy;
    private final DefaultAdyenRequestService defaultAdyenRequestService;
    private final PaymentMethodNameOverrideService paymentMethodNameOverrideService;
    private final RetryTemplate adyenCustomerInteractionRetryTemplate;
    private final RetryTemplate adyenBackgroundProcessRetryTemplate;
    protected PaymentAuthorisationGuardService paymentAuthorisationGuardService;
    protected AdyenStoredPaymentMethodOwnershipService adyenStoredPaymentMethodOwnershipService;


    public AdyenPaymentServiceFactory(final AdyenMerchantAccountStrategy adyenMerchantAccountStrategy, @Lazy DefaultAdyenRequestService defaultAdyenRequestService, PaymentMethodNameOverrideService paymentMethodNameOverrideService, RetryTemplate adyenCustomerInteractionRetryTemplate, RetryTemplate adyenBackgroundProcessRetryTemplate) {
        this.adyenMerchantAccountStrategy = adyenMerchantAccountStrategy;
        this.defaultAdyenRequestService = defaultAdyenRequestService;
        this.paymentMethodNameOverrideService = paymentMethodNameOverrideService;
        this.adyenCustomerInteractionRetryTemplate = adyenCustomerInteractionRetryTemplate;
        this.adyenBackgroundProcessRetryTemplate = adyenBackgroundProcessRetryTemplate;
    }
    
    public AdyenCheckoutApiService createAdyenCheckoutApiService(final BaseStoreModel baseStoreModel) {
        String webMerchantAccount = adyenMerchantAccountStrategy.getWebMerchantAccount(baseStoreModel);
        DefaultAdyenCheckoutApiService defaultAdyenCheckoutApiService = new DefaultAdyenCheckoutApiService(baseStoreModel, webMerchantAccount, defaultAdyenRequestService,paymentMethodNameOverrideService, adyenCustomerInteractionRetryTemplate, adyenBackgroundProcessRetryTemplate);
        defaultAdyenCheckoutApiService.setPaymentAuthorisationGuardService(paymentAuthorisationGuardService);
        defaultAdyenCheckoutApiService.setAdyenStoredPaymentMethodOwnershipService(adyenStoredPaymentMethodOwnershipService);
        return defaultAdyenCheckoutApiService;
    }

    public void setAdyenStoredPaymentMethodOwnershipService(final AdyenStoredPaymentMethodOwnershipService adyenStoredPaymentMethodOwnershipService) {
        this.adyenStoredPaymentMethodOwnershipService = adyenStoredPaymentMethodOwnershipService;
    }

    public void setPaymentAuthorisationGuardService(final PaymentAuthorisationGuardService paymentAuthorisationGuardService) {
        this.paymentAuthorisationGuardService = paymentAuthorisationGuardService;
    }

    public AdyenModificationsApiService createAdyenModificationsApiService(final BaseStoreModel baseStoreModel) {
        String webMerchantAccount = adyenMerchantAccountStrategy.getWebMerchantAccount(baseStoreModel);
        DefaultAdyenModificationsApiService adyenModificationsApiService = new DefaultAdyenModificationsApiService(baseStoreModel, webMerchantAccount, defaultAdyenRequestService, adyenCustomerInteractionRetryTemplate, adyenBackgroundProcessRetryTemplate);
        return adyenModificationsApiService;
    }

    public AdyenUtilityApiService createAdyenUtilityApiService(final BaseStoreModel baseStoreModel) {
        String webMerchantAccount = adyenMerchantAccountStrategy.getWebMerchantAccount(baseStoreModel);
        DefaultAdyenUtilityApiService adyenUtilityApiService = new DefaultAdyenUtilityApiService(baseStoreModel, webMerchantAccount, defaultAdyenRequestService, adyenCustomerInteractionRetryTemplate, adyenBackgroundProcessRetryTemplate);
        return adyenUtilityApiService;
    }

    public AdyenDonationsService createAdyenDonationsService(final BaseStoreModel baseStoreModel) {
        String webMerchantAccount = adyenMerchantAccountStrategy.getWebMerchantAccount(baseStoreModel);
        DefaultAdyenDonationsService adyenDonationsService = new DefaultAdyenDonationsService(baseStoreModel, webMerchantAccount, defaultAdyenRequestService, adyenCustomerInteractionRetryTemplate, adyenBackgroundProcessRetryTemplate);
        return adyenDonationsService;
    }
}
