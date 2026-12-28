package com.adyen.v6.service.impl;

import com.adyen.model.notification.NotificationRequest;
import com.adyen.model.notification.NotificationRequestItem;
import com.adyen.v6.events.DonationEvent;
import com.adyen.v6.model.AdyenNotificationModel;
import com.adyen.v6.repository.AdyenNotificationRepository;
import com.adyen.v6.repository.OrderRepository;
import de.hybris.bootstrap.annotations.UnitTest;
import de.hybris.platform.core.model.order.OrderModel;
import de.hybris.platform.servicelayer.event.EventService;
import de.hybris.platform.servicelayer.model.ModelService;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@UnitTest
@RunWith(MockitoJUnitRunner.class)
public class DefaultAdyenNotificationV2ServiceTest {
    private static final String DONATION = "DONATION";
    private static final String TEST_REFERENCE = "ADYENCOCKPIT-TEST-0b5c9a52-6f0e-4b8e-9f43-0d6f3f1c2a77";

    @Mock
    private ModelService modelService;
    @Mock
    private EventService eventService;
    @Mock
    private AdyenNotificationRepository adyenNotificationRepository;
    @Mock
    private OrderRepository orderRepository;
    @Mock
    private AdyenNotificationModel notificationModel;

    private DefaultAdyenNotificationV2Service service;

    @Before
    public void setUp() {
        service = new DefaultAdyenNotificationV2Service();
        service.setModelService(modelService);
        service.setEventService(eventService);
        service.setAdyenNotificationRepository(adyenNotificationRepository);
        service.setOrderRepository(orderRepository);
    }

    @Test
    public void createsDonationEventForDonationNotification() {
        when(notificationModel.getEventCode()).thenReturn(DONATION);

        assertTrue(service.createEvent(notificationModel).orElseThrow() instanceof DonationEvent);
    }

    @Test
    public void ignoresAlreadyProcessedDonationNotification() {
        final NotificationRequestItem item = donationNotification();
        final NotificationRequest request = new NotificationRequest();
        request.setNotificationItems(Collections.singletonList(item));
        when(adyenNotificationRepository.isProcessed("donation-psp", DONATION, true)).thenReturn(true);

        service.onRequest(request);

        verify(modelService, never()).save(any());
        verify(eventService, never()).publishEvent(any());
    }

    @Test
    public void doesNotLookUpProcessedStateForNonDonationNotification() {
        final NotificationRequestItem item = new NotificationRequestItem();
        item.setEventCode("AUTHORISATION");
        item.setPspReference("auth-psp");
        item.setSuccess(true);
        final NotificationRequest request = new NotificationRequest();
        request.setNotificationItems(Collections.singletonList(item));
        when(modelService.create(AdyenNotificationModel.class)).thenReturn(notificationModel);
        when(notificationModel.getEventCode()).thenReturn("AUTHORISATION");

        service.onRequest(request);

        verify(adyenNotificationRepository, never()).isProcessed(any(), any(), anyBoolean());
        verify(modelService).save(notificationModel);
        verify(eventService).publishEvent(any());
    }

    @Test
    public void looksUpProcessedStateForDonationNotification() {
        final NotificationRequest request = new NotificationRequest();
        request.setNotificationItems(Collections.singletonList(donationNotification()));
        when(modelService.create(AdyenNotificationModel.class)).thenReturn(notificationModel);
        when(notificationModel.getEventCode()).thenReturn(DONATION);

        service.onRequest(request);

        verify(adyenNotificationRepository).isProcessed("donation-psp", DONATION, true);
    }

    @Test
    public void processesDonationNotificationWhenDuplicateCheckFails() {
        final NotificationRequest request = new NotificationRequest();
        request.setNotificationItems(Collections.singletonList(donationNotification()));
        when(adyenNotificationRepository.isProcessed("donation-psp", DONATION, true))
                .thenThrow(new IllegalStateException("db down"));
        when(modelService.create(AdyenNotificationModel.class)).thenReturn(notificationModel);
        when(notificationModel.getEventCode()).thenReturn(DONATION);

        service.onRequest(request);

        verify(modelService).save(notificationModel);
        verify(eventService).publishEvent(any(DonationEvent.class));
    }

    @Test
    public void persistsAndPublishesNewDonationNotification() {
        final NotificationRequestItem item = donationNotification();
        final NotificationRequest request = new NotificationRequest();
        request.setNotificationItems(Collections.singletonList(item));
        when(modelService.create(AdyenNotificationModel.class)).thenReturn(notificationModel);
        when(notificationModel.getEventCode()).thenReturn(DONATION);

        service.onRequest(request);

        verify(modelService).save(notificationModel);
        verify(eventService).publishEvent(any(DonationEvent.class));
    }

    @Test
    public void ignoresTestNotificationThatMatchesNoOrder() {
        when(orderRepository.getOrderModel(TEST_REFERENCE)).thenReturn(null);

        service.onRequest(requestOf(authorisation(TEST_REFERENCE)));

        verify(modelService, never()).create(AdyenNotificationModel.class);
        verify(modelService, never()).save(any());
        verify(eventService, never()).publishEvent(any());
    }

    @Test
    public void processesTestPrefixedNotificationThatMatchesAnOrder() {
        when(orderRepository.getOrderModel(TEST_REFERENCE)).thenReturn(mock(OrderModel.class));
        givenAuthorisationIsStored();

        service.onRequest(requestOf(authorisation(TEST_REFERENCE)));

        verify(modelService).save(notificationModel);
        verify(eventService).publishEvent(any());
    }

    @Test
    public void processesTestPrefixedNotificationWhenTheOrderLookupFails() {
        when(orderRepository.getOrderModel(TEST_REFERENCE)).thenThrow(new IllegalStateException("db down"));
        givenAuthorisationIsStored();

        service.onRequest(requestOf(authorisation(TEST_REFERENCE)));

        verify(modelService).save(notificationModel);
        verify(eventService).publishEvent(any());
    }

    @Test
    public void processesNormalNotificationWithoutAnOrderLookup() {
        givenAuthorisationIsStored();

        service.onRequest(requestOf(authorisation("00001234")));

        verifyNoInteractions(orderRepository);
        verify(modelService).save(notificationModel);
        verify(eventService).publishEvent(any());
    }

    @Test
    public void ignoresOnlyTheTestItemOfAMixedRequest() {
        when(orderRepository.getOrderModel(TEST_REFERENCE)).thenReturn(null);
        givenAuthorisationIsStored();

        service.onRequest(requestOf(authorisation(TEST_REFERENCE), authorisation("00001234")));

        verify(modelService, times(1)).save(notificationModel);
        verify(eventService, times(1)).publishEvent(any());
    }

    private void givenAuthorisationIsStored() {
        when(modelService.create(AdyenNotificationModel.class)).thenReturn(notificationModel);
        when(notificationModel.getEventCode()).thenReturn("AUTHORISATION");
    }

    private NotificationRequest requestOf(final NotificationRequestItem... items) {
        final NotificationRequest request = new NotificationRequest();
        request.setNotificationItems(Arrays.asList(items));
        return request;
    }

    private NotificationRequestItem authorisation(final String merchantReference) {
        final NotificationRequestItem item = new NotificationRequestItem();
        item.setEventCode("AUTHORISATION");
        item.setPspReference("auth-psp");
        item.setMerchantReference(merchantReference);
        item.setSuccess(true);
        return item;
    }

    private NotificationRequestItem donationNotification() {
        final NotificationRequestItem item = new NotificationRequestItem();
        item.setEventCode(DONATION);
        item.setPspReference("donation-psp");
        item.setSuccess(true);
        return item;
    }
}
