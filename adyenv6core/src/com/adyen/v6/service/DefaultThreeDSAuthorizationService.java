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
 *  Adyen SAP Commerce Extension
 *
 *  Copyright (c) 2025 Adyen B.V.
 *  This file is open source and available under the MIT license.
 *  See the LICENSE file for more info.
 */
package com.adyen.v6.service;

import com.adyen.model.checkout.PaymentDetailsRequest;
import com.adyen.model.checkout.PaymentDetailsResponse;
import com.adyen.service.exception.ApiException;
import com.adyen.v6.constants.Adyenv6coreConstants;
import com.adyen.v6.event.AdyenPaymentAuthorizedEventPublisher;
import com.adyen.v6.exceptions.AdyenNonAuthorizedPaymentException;
import com.adyen.v6.factory.AdyenPaymentServiceFactory;
import com.adyen.v6.repository.OrderRepository;
import de.hybris.platform.commercefacades.order.data.OrderData;
import de.hybris.platform.core.enums.OrderStatus;
import de.hybris.platform.core.model.order.AbstractOrderModel;
import de.hybris.platform.core.model.order.OrderModel;
import de.hybris.platform.order.InvalidCartException;
import de.hybris.platform.servicelayer.dto.converter.Converter;
import de.hybris.platform.servicelayer.model.ModelService;
import de.hybris.platform.servicelayer.session.SessionService;
import de.hybris.platform.store.services.BaseStoreService;
import com.adyen.commerce.services.AdyenOrderOwnershipService;
import org.apache.commons.lang3.StringUtils;
import org.apache.log4j.Logger;

import java.util.Map;

import static com.adyen.commerce.facades.impl.DefaultAdyenCheckoutFacade.*;
import static com.adyen.constants.ApiConstants.ThreeDS2Property.THREEDS2_CHALLENGE_TOKEN;
import static com.adyen.constants.ApiConstants.ThreeDS2Property.THREEDS2_FINGERPRINT_TOKEN;
import static com.adyen.v6.constants.Adyenv6coreConstants.PAYMENT_METHOD;

/**
 * Default implementation of ThreeDSAuthorizationService.
 * This service handles all 3D Secure (3DS) related operations including authorization,
 * session management, and order status updates.
 */
public class DefaultThreeDSAuthorizationService implements ThreeDSAuthorizationService {

    private static final Logger LOGGER = Logger.getLogger(DefaultThreeDSAuthorizationService.class);

    private SessionService sessionService;
    private OrderRepository orderRepository;
    private AdyenPaymentServiceFactory adyenPaymentServiceFactory;
    private BaseStoreService baseStoreService;
    private AdyenOrderOwnershipService adyenOrderOwnershipService;
    private ModelService modelService;
    private AdyenTransactionService adyenTransactionService;
    private AdyenOrderService adyenOrderService;
    private AdyenBusinessProcessService adyenBusinessProcessService;
    private Converter<OrderModel, OrderData> orderConverter;
    private AdyenPaymentAuthorizedEventPublisher adyenPaymentAuthorizedEventPublisher;

    @Override
    public OrderData handle3DSResponse(PaymentDetailsRequest paymentsDetailsRequest) throws Exception {
        PaymentDetailsResponse paymentsDetailsResponse;
        try {
            paymentsDetailsResponse = authorize3DSPayment(paymentsDetailsRequest);
        } catch (Exception e) {
            LOGGER.error(e instanceof ApiException ? e.toString() : e.getMessage());
            throw new AdyenNonAuthorizedPaymentException(e.getMessage());
        }
        storeDonationPaymentData(paymentsDetailsResponse);

        String orderCode = paymentsDetailsResponse.getMerchantReference();
        OrderModel orderModel = retrievePendingOrderAndClear3DSSession(orderCode);
        updateOrderPaymentStatusAndInfo(orderModel, paymentsDetailsResponse);

        PaymentDetailsResponse.ResultCodeEnum resultCode = paymentsDetailsResponse.getResultCode();

        if (PaymentDetailsResponse.ResultCodeEnum.AUTHORISED.equals(resultCode) || 
            PaymentDetailsResponse.ResultCodeEnum.RECEIVED.equals(resultCode) ||
            PaymentDetailsResponse.ResultCodeEnum.PENDING.equals(resultCode)) {
            return orderConverter.convert(orderModel);
        }

        throw new AdyenNonAuthorizedPaymentException(paymentsDetailsResponse);
    }

    @Override
    public PaymentDetailsResponse authorize3DSPayment(PaymentDetailsRequest paymentsDetailsRequest) throws Exception {
        LOGGER.debug("Authorize 3DS payment");
        
        AdyenCheckoutApiService adyenPaymentService = adyenPaymentServiceFactory
            .createAdyenCheckoutApiService(baseStoreService.getCurrentBaseStore());
        
        return adyenPaymentService.authorise3DSPayment(paymentsDetailsRequest);
    }

    @Override
    public void updateOrderPaymentStatusAndInfo(OrderModel orderModel, PaymentDetailsResponse paymentDetailsResponse) {
        final boolean pending = PaymentDetailsResponse.ResultCodeEnum.PENDING == paymentDetailsResponse.getResultCode();

        if (PaymentDetailsResponse.ResultCodeEnum.RECEIVED != paymentDetailsResponse.getResultCode() && !pending) {
            // Payment authorization is finished, update payment info
            LOGGER.debug("Payment authorization is finished, updating payment info");

            adyenTransactionService.createPaymentTransactionFromResultCode(orderModel,
                    orderModel.getCode(),
                    paymentDetailsResponse.getPspReference(),
                    paymentDetailsResponse.getResultCode());
        }

        if (PaymentDetailsResponse.ResultCodeEnum.AUTHORISED == paymentDetailsResponse.getResultCode() || 
            PaymentDetailsResponse.ResultCodeEnum.RECEIVED == paymentDetailsResponse.getResultCode()) {
            // PAYMENT_PENDING status, will be processed by order management
            LOGGER.info("PAYMENT_PENDING status, will be processed by order management");

            orderModel.setStatus(OrderStatus.PAYMENT_PENDING);
            // The order was placed with the action's code (RedirectShopper, ChallengeShopper...). Now that the shopper
            // has finished, say so: left as it was, a finished payment would read as an abandoned redirect.
            orderModel.setStatusInfo(paymentDetailsResponse.getResultCode().getValue());
        } else if (pending) {
            // The outcome arrives with the AUTHORISATION webhook. An order it has already decided is not reopened.
            LOGGER.info("Payment is pending, waiting for the notification");
            if (OrderStatus.PAYMENT_PENDING.equals(orderModel.getStatus())) {
                orderModel.setStatusInfo(paymentDetailsResponse.getResultCode().getValue());
            }
        } else {
            // Payment was not authorized, cancel pending order
            LOGGER.warn("Payment was not authorized, cancel pending order: " + paymentDetailsResponse.getPspReference());

            orderModel.setStatus(OrderStatus.CANCELLED);
            orderModel.setStatusInfo(paymentDetailsResponse.getPspReference() + " - " + 
                paymentDetailsResponse.getResultCode().getValue());
        }
        
        modelService.save(orderModel);
        if (!pending) {
            // Without a transaction this event would end the order process in an error
            adyenBusinessProcessService.triggerOrderProcessEvent(orderModel,
                Adyenv6coreConstants.PROCESS_EVENT_ADYEN_PAYMENT_RESULT);
        }

        String paymentType = "";
        if (paymentDetailsResponse.getPaymentMethod() != null) {
            paymentType = paymentDetailsResponse.getPaymentMethod().getType();
        }

        Map<String, String> additionalData = paymentDetailsResponse.getAdditionalData();

        // Cast so this binds to the single implemented method rather than to the deprecated OrderModel
        // forwarder that only exists for callers compiled against the old signature.
        adyenOrderService.updatePaymentInfo((AbstractOrderModel) orderModel, paymentType, additionalData);
        if (PaymentDetailsResponse.ResultCodeEnum.AUTHORISED == paymentDetailsResponse.getResultCode()) {
            // The place-order hook has already run for a 3DS/redirect order, so subscription activation has
            // to be re-entered from here.
            publishAuthorizedEvent(orderModel);
        }
        adyenOrderService.storeFraudReport(orderModel, paymentDetailsResponse.getPspReference(),
            paymentDetailsResponse.getFraudResult());
    }

    /**
     * Announces the authorization once the transaction that persisted it has committed. The durability
     * rule itself lives in {@link AdyenPaymentAuthorizedEventPublisher}, shared with the ordinary
     * place-order path so the two cannot drift apart.
     */
    protected void publishAuthorizedEvent(final OrderModel orderModel) {
        adyenPaymentAuthorizedEventPublisher.publishAuthorized(orderModel);
    }

    @Override
    public void clear3DSSessionTokens() {
        sessionService.removeAttribute(THREEDS2_FINGERPRINT_TOKEN);
        sessionService.removeAttribute(THREEDS2_CHALLENGE_TOKEN);
        sessionService.removeAttribute(PAYMENT_METHOD);
    }

    protected void storeDonationPaymentData(final PaymentDetailsResponse response) {
        if (response == null) {
            return;
        }
        LOGGER.info("3DS payment details Giving data: donationToken=" + StringUtils.isNotBlank(response.getDonationToken())
                + ", pspReference=" + StringUtils.isNotBlank(response.getPspReference())
                + ", amount=" + (response.getAmount() != null));
        if (response.getAmount() != null) {
            sessionService.setAttribute(SESSION_DONATION_ORIGINAL_AMOUNT_VALUE, response.getAmount().getValue());
            sessionService.setAttribute(SESSION_DONATION_ORIGINAL_AMOUNT_CURRENCY, response.getAmount().getCurrency());
        }
        if (StringUtils.isNotBlank(response.getDonationToken()) && StringUtils.isNotBlank(response.getPspReference())) {
            sessionService.setAttribute(SESSION_DONATION_TOKEN, response.getDonationToken());
            sessionService.setAttribute(SESSION_DONATION_ORIGINAL_PSP_REFERENCE, response.getPspReference());
        }
    }

    @Override
    public OrderModel retrievePendingOrderAndClear3DSSession(String orderCode) throws Exception {
        if (StringUtils.isEmpty(orderCode)) {
            throw new InvalidCartException("Could not retrieve pending order: missing orderCode!");
        }

        OrderModel orderModel = orderRepository.getOrderModel(orderCode);
        if (orderModel == null) {
            throw new InvalidCartException("Order '" + orderCode + "' does not exist!");
        }
        if (!isOrderOfCurrentShopper(orderModel)) {
            // Same message as for a missing order, so a shopper cannot probe which codes exist
            LOGGER.warn("Rejected access to order '" + orderCode + "': the order belongs to another shopper or store");
            throw new InvalidCartException("Order '" + orderCode + "' does not exist!");
        }

        sessionService.removeAttribute(SESSION_PENDING_ORDER_CODE);
        clear3DSSessionTokens();

        return orderModel;
    }

    // Getters and Setters
    protected boolean isOrderOfCurrentShopper(OrderModel order) {
        final AdyenOrderOwnershipService ownershipService = getAdyenOrderOwnershipService();
        if (ownershipService == null) {
            throw new IllegalStateException("adyenOrderOwnershipService is not configured on " + getClass().getName());
        }
        return ownershipService.isOrderOfCurrentShopper(order);
    }

    public AdyenOrderOwnershipService getAdyenOrderOwnershipService() {
        return adyenOrderOwnershipService;
    }

    public void setAdyenOrderOwnershipService(AdyenOrderOwnershipService adyenOrderOwnershipService) {
        this.adyenOrderOwnershipService = adyenOrderOwnershipService;
    }

    public SessionService getSessionService() {
        return sessionService;
    }

    public void setSessionService(SessionService sessionService) {
        this.sessionService = sessionService;
    }

    public OrderRepository getOrderRepository() {
        return orderRepository;
    }

    public void setOrderRepository(OrderRepository orderRepository) {
        this.orderRepository = orderRepository;
    }

    public AdyenPaymentServiceFactory getAdyenPaymentServiceFactory() {
        return adyenPaymentServiceFactory;
    }

    public void setAdyenPaymentServiceFactory(AdyenPaymentServiceFactory adyenPaymentServiceFactory) {
        this.adyenPaymentServiceFactory = adyenPaymentServiceFactory;
    }

    public BaseStoreService getBaseStoreService() {
        return baseStoreService;
    }

    public void setBaseStoreService(BaseStoreService baseStoreService) {
        this.baseStoreService = baseStoreService;
    }

    public ModelService getModelService() {
        return modelService;
    }

    public void setModelService(ModelService modelService) {
        this.modelService = modelService;
    }

    public AdyenTransactionService getAdyenTransactionService() {
        return adyenTransactionService;
    }

    public void setAdyenTransactionService(AdyenTransactionService adyenTransactionService) {
        this.adyenTransactionService = adyenTransactionService;
    }

    public AdyenOrderService getAdyenOrderService() {
        return adyenOrderService;
    }

    public void setAdyenOrderService(AdyenOrderService adyenOrderService) {
        this.adyenOrderService = adyenOrderService;
    }

    public AdyenBusinessProcessService getAdyenBusinessProcessService() {
        return adyenBusinessProcessService;
    }

    public void setAdyenBusinessProcessService(AdyenBusinessProcessService adyenBusinessProcessService) {
        this.adyenBusinessProcessService = adyenBusinessProcessService;
    }

    public void setAdyenPaymentAuthorizedEventPublisher(
        final AdyenPaymentAuthorizedEventPublisher adyenPaymentAuthorizedEventPublisher) {
        this.adyenPaymentAuthorizedEventPublisher = adyenPaymentAuthorizedEventPublisher;
    }

    public Converter<OrderModel, OrderData> getOrderConverter() {
        return orderConverter;
    }

    public void setOrderConverter(Converter<OrderModel, OrderData> orderConverter) {
        this.orderConverter = orderConverter;
    }
}
