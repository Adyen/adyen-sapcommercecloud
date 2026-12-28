package com.adyen.v6.service.impl;

import com.adyen.model.notification.NotificationRequest;
import com.adyen.model.notification.NotificationRequestItem;
import com.adyen.v6.events.AbstractNotificationEvent;
import com.adyen.v6.events.builder.*;
import com.adyen.v6.model.AdyenNotificationModel;
import com.adyen.v6.repository.AdyenNotificationRepository;
import com.adyen.v6.repository.OrderRepository;
import com.adyen.v6.service.AdyenNotificationV2Service;
import com.google.gson.Gson;
import de.hybris.platform.servicelayer.event.EventService;
import de.hybris.platform.servicelayer.model.ModelService;
import org.apache.commons.lang3.StringUtils;
import org.apache.log4j.Logger;

import java.util.*;


public class DefaultAdyenNotificationV2Service implements AdyenNotificationV2Service {
    private static final org.apache.log4j.Logger LOG = Logger.getLogger(DefaultAdyenNotificationV2Service.class);
    private static final String EVENT_CODE_DONATION = "DONATION";
    /**
     * Starts the merchant reference of every notification the Adyen Cockpit asks Adyen to send as a webhook test.
     * The cockpit sends the same value, so it must not be changed on one side only.
     */
    public static final String TEST_REFERENCE_PREFIX = "ADYENCOCKPIT-TEST-";

    private ModelService modelService;
    private EventService eventService;
    private AdyenNotificationRepository adyenNotificationRepository;
    private OrderRepository orderRepository;
    private Map<String, AbstractNotificationEventBuilder> eventTemplateMap;


    {
        eventTemplateMap = new HashMap<>();
        eventTemplateMap.put(NotificationRequestItem.EVENT_CODE_AUTHORISATION, new AuthorisationEventBuilder());
        eventTemplateMap.put(NotificationRequestItem.EVENT_CODE_CANCEL_OR_REFUND, new CancelOrRefundEventBuilder());
        eventTemplateMap.put(NotificationRequestItem.EVENT_CODE_CANCELLATION, new CancellationEventBuilder());
        eventTemplateMap.put(NotificationRequestItem.EVENT_CODE_CAPTURE, new CaptureEventBuilder());
        eventTemplateMap.put(NotificationRequestItem.EVENT_CODE_OFFER_CLOSED, new OfferClosedEventBuilder());
        eventTemplateMap.put(NotificationRequestItem.EVENT_CODE_REFUND, new RefundEventBuilder());
        eventTemplateMap.put(NotificationRequestItem.EVENT_CODE_CHARGEBACK, new ChargebackEventBuilder());
        eventTemplateMap.put(EVENT_CODE_DONATION, new DonationEventBuilder());
    }

    @Override
    public void onRequest(final NotificationRequest notificationRequest) {
        for (NotificationRequestItem item : notificationRequest.getNotificationItems()) {
            try {
                if (isTestNotification(item)) {
                    // the reference carries the id of the test run, so it is not logged
                    LOG.info("Ignoring webhook test notification " + item.getEventCode());
                    continue;
                }
                if (isDuplicate(item)) {
                    LOG.info("Ignoring already processed " + item.getEventCode()
                            + " notification with PSP reference " + item.getPspReference());
                    continue;
                }
                AdyenNotificationModel notificationModel = save(item);
                Optional<AbstractNotificationEvent> optionalEvent = createEvent(notificationModel);
                optionalEvent.ifPresent(this::publish);
            } catch (Exception e) {
                LOG.error("NotificationRequestItem processing failed.", e);
            }
        }
    }

    /**
     * A webhook test has the test prefix and matches no order. A reference that does match an order is a real
     * payment whatever it is called, and so is one that could not be looked up.
     */
    protected boolean isTestNotification(final NotificationRequestItem item) {
        final String merchantReference = item.getMerchantReference();
        if (!StringUtils.startsWith(merchantReference, TEST_REFERENCE_PREFIX)) {
            return false;
        }
        try {
            return orderRepository.getOrderModel(merchantReference) == null;
        } catch (RuntimeException e) {
            LOG.warn("Order lookup failed for a " + item.getEventCode()
                    + " notification with the webhook test prefix, processing it as a real one", e);
            return false;
        }
    }

    protected boolean isDuplicate(final NotificationRequestItem item) {
        if (!EVENT_CODE_DONATION.equals(item.getEventCode())) {
            return false;
        }
        try {
            return adyenNotificationRepository.isProcessed(item.getPspReference(), item.getEventCode(), item.isSuccess());
        } catch (RuntimeException e) {
            // fail open: the donation upsert by reference is idempotent, so processing it again is safe
            LOG.warn("Duplicate check failed for " + item.getEventCode() + " notification with PSP reference "
                    + item.getPspReference() + ", processing it anyway", e);
            return false;
        }
    }

    protected AdyenNotificationModel save(NotificationRequestItem notificationRequestItem) {
        AdyenNotificationModel adyenNotificationModel = populate(notificationRequestItem);
        modelService.save(adyenNotificationModel);
        return adyenNotificationModel;
    }

    protected AdyenNotificationModel populate(NotificationRequestItem source) {

        AdyenNotificationModel target = modelService.create(AdyenNotificationModel.class);
        Gson gson = new Gson();
        if (source.getAmount() != null) {
            target.setAmountCurrency(source.getAmount().getCurrency());
            target.setAmountValue(source.getAmount().getDecimalValue());
        }

        target.setUuid(UUID.randomUUID().toString());
        target.setEventCode(source.getEventCode());
        target.setEventDate(source.getEventDate());
        target.setMerchantAccountCode(source.getMerchantAccountCode());
        target.setMerchantReference(source.getMerchantReference());
        target.setOriginalReference(source.getOriginalReference());
        target.setPspReference(source.getPspReference());
        target.setReason(source.getReason());
        target.setSuccess(source.isSuccess());
        target.setPaymentMethod(source.getPaymentMethod());

        String additionalDataJson = gson.toJson(source.getAdditionalData());
        target.setAdditionalData(additionalDataJson);

        target.setCreatedAt(new Date());

        return target;
    }

    protected Optional<AbstractNotificationEvent> createEvent(AdyenNotificationModel adyenNotificationModel) {
        if (StringUtils.isNotEmpty(adyenNotificationModel.getEventCode())) {
            AbstractNotificationEventBuilder eventTemplate = eventTemplateMap.get(adyenNotificationModel.getEventCode());
            if (eventTemplate == null) {
                LOG.warn("Notification type " + adyenNotificationModel.getEventCode() + " not supported!");
                return Optional.empty();
            }
            return Optional.of(eventTemplate.buildEvent(adyenNotificationModel));
        } else {
            LOG.error("Event code is empty!");
            throw new IllegalArgumentException("Event code is empty!");
        }

    }


    protected void publish(AbstractNotificationEvent event) {
        getEventService().publishEvent(event);
    }

    public ModelService getModelService() {
        return modelService;
    }

    public void setModelService(final ModelService modelService) {
        this.modelService = modelService;
    }

    public EventService getEventService() {
        return eventService;
    }

    public void setEventService(EventService eventService) {
        this.eventService = eventService;
    }

    public void setAdyenNotificationRepository(final AdyenNotificationRepository adyenNotificationRepository) {
        this.adyenNotificationRepository = adyenNotificationRepository;
    }

    public void setOrderRepository(final OrderRepository orderRepository) {
        this.orderRepository = orderRepository;
    }
}
