package com.adyen.v6.service;

import static org.junit.Assert.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.Map;

import org.junit.Before;
import org.junit.Test;
import org.mockito.InOrder;

import com.adyen.commerce.services.AdyenOrderOwnershipService;
import com.adyen.model.checkout.PaymentDetailsRequest;
import com.adyen.model.checkout.PaymentDetailsResponse;
import com.adyen.v6.event.AdyenPaymentAuthorizedEventPublisher;
import com.adyen.v6.repository.OrderRepository;

import de.hybris.bootstrap.annotations.UnitTest;
import de.hybris.platform.commercefacades.order.data.OrderData;
import de.hybris.platform.core.enums.OrderStatus;
import de.hybris.platform.core.model.order.AbstractOrderModel;
import de.hybris.platform.core.model.order.OrderModel;
import de.hybris.platform.servicelayer.dto.converter.Converter;
import de.hybris.platform.servicelayer.model.ModelService;
import de.hybris.platform.servicelayer.session.SessionService;

/**
 * Which 3DS/redirect outcomes announce an authorization. When the announcement actually reaches the
 * listeners is {@link AdyenPaymentAuthorizedEventPublisher}'s question, and is tested there.
 */
@UnitTest
public class DefaultThreeDSAuthorizationServiceTest
{
    private DefaultThreeDSAuthorizationService service;
    private ModelService modelService;
    private AdyenTransactionService transactionService;
    private AdyenOrderService orderService;
    private AdyenBusinessProcessService businessProcessService;
    private AdyenPaymentAuthorizedEventPublisher publisher;

    @Before
    public void setUp()
    {
        modelService = mock(ModelService.class);
        transactionService = mock(AdyenTransactionService.class);
        orderService = mock(AdyenOrderService.class);
        businessProcessService = mock(AdyenBusinessProcessService.class);
        publisher = mock(AdyenPaymentAuthorizedEventPublisher.class);

        service = new DefaultThreeDSAuthorizationService();
        service.setModelService(modelService);
        service.setAdyenTransactionService(transactionService);
        service.setAdyenOrderService(orderService);
        service.setAdyenBusinessProcessService(businessProcessService);
        service.setAdyenPaymentAuthorizedEventPublisher(publisher);
    }

    /**
     * The order has to carry its token before anyone is told the payment was authorized, or a listener
     * reading the PaymentInfo back finds it half written.
     */
    @Test
    public void announcesTheAuthorizationOnlyAfterPaymentInfoIsStored()
    {
        final OrderModel order = mock(OrderModel.class);
        final PaymentDetailsResponse response = mock(PaymentDetailsResponse.class);
        final Map<String, String> additionalData = Map.of("networkTxReference", "NTID-42");
        when(order.getCode()).thenReturn("00060001");
        when(response.getResultCode()).thenReturn(PaymentDetailsResponse.ResultCodeEnum.AUTHORISED);
        when(response.getAdditionalData()).thenReturn(additionalData);

        service.updateOrderPaymentStatusAndInfo(order, response);

        final InOrder sequence = inOrder(orderService, publisher);
        sequence.verify(orderService).updatePaymentInfo((AbstractOrderModel) order, "", additionalData);
        sequence.verify(publisher).publishAuthorized(order);
    }

    @Test
    public void announcesNothingForARefusedPayment()
    {
        final OrderModel order = mock(OrderModel.class);
        final PaymentDetailsResponse response = mock(PaymentDetailsResponse.class);
        when(order.getCode()).thenReturn("00060001");
        when(response.getResultCode()).thenReturn(PaymentDetailsResponse.ResultCodeEnum.REFUSED);

        service.updateOrderPaymentStatusAndInfo(order, response);

        verify(publisher, never()).publishAuthorized(order);
    }

    /**
     * RECEIVED means Adyen has taken the payment on but has not confirmed it. The order is left pending and
     * the confirmation arrives later as a notification, so nothing may be announced as authorized here.
     */
    @Test
    public void announcesNothingForAPaymentOnlyReceived()
    {
        final OrderModel order = mock(OrderModel.class);
        final PaymentDetailsResponse response = mock(PaymentDetailsResponse.class);
        when(order.getCode()).thenReturn("00060001");
        when(response.getResultCode()).thenReturn(PaymentDetailsResponse.ResultCodeEnum.RECEIVED);

        service.updateOrderPaymentStatusAndInfo(order, response);

        verify(publisher, never()).publishAuthorized(order);
    }

    /**
     * The order was placed with the action's code (RedirectShopper...). Once the shopper has finished and Adyen
     * answers Received or Authorised, the order must say so: left as it was it reads as an abandoned redirect,
     * which the duplicate-subscription check ignores, and a second purchase would get through.
     */
    @Test
    public void aFinishedPaymentReplacesTheActionCodeInStatusInfo()
    {
        for (final PaymentDetailsResponse.ResultCodeEnum resultCode : new PaymentDetailsResponse.ResultCodeEnum[] {
                PaymentDetailsResponse.ResultCodeEnum.RECEIVED, PaymentDetailsResponse.ResultCodeEnum.AUTHORISED })
        {
            final OrderModel order = mock(OrderModel.class);
            final PaymentDetailsResponse response = mock(PaymentDetailsResponse.class);
            when(order.getCode()).thenReturn("00060001");
            when(response.getResultCode()).thenReturn(resultCode);

            service.updateOrderPaymentStatusAndInfo(order, response);

            verify(order).setStatusInfo(resultCode.getValue());
        }
    }

    @Test
    public void aRefusedPaymentKeepsTheReferenceInStatusInfo()
    {
        final OrderModel order = mock(OrderModel.class);
        final PaymentDetailsResponse response = mock(PaymentDetailsResponse.class);
        when(order.getCode()).thenReturn("00060001");
        when(response.getResultCode()).thenReturn(PaymentDetailsResponse.ResultCodeEnum.REFUSED);
        when(response.getPspReference()).thenReturn("PSP123");

        service.updateOrderPaymentStatusAndInfo(order, response);

        verify(order).setStatusInfo("PSP123 - Refused");
    }

    /**
     * Pending is no outcome yet: the AUTHORISATION webhook brings it. A transaction would make that webhook look
     * already processed, and the event would run the order process into an error.
     */
    @Test
    public void aPendingPaymentKeepsTheOrderOpenForTheNotification()
    {
        final OrderModel order = mock(OrderModel.class);
        final PaymentDetailsResponse response = mock(PaymentDetailsResponse.class);
        when(order.getStatus()).thenReturn(OrderStatus.PAYMENT_PENDING);
        when(response.getResultCode()).thenReturn(PaymentDetailsResponse.ResultCodeEnum.PENDING);

        service.updateOrderPaymentStatusAndInfo(order, response);

        verify(order, never()).setStatus(any());
        verify(order).setStatusInfo("Pending");
        verify(modelService).save(order);
        verifyNoInteractions(transactionService, businessProcessService, publisher);
    }

    @Test
    public void aPendingPaymentDoesNotReopenAnOrderTheNotificationHasDecided()
    {
        for (final OrderStatus status : new OrderStatus[] { OrderStatus.PAYMENT_AUTHORIZED,
                OrderStatus.PAYMENT_NOT_AUTHORIZED, OrderStatus.CANCELLED })
        {
            final OrderModel order = mock(OrderModel.class);
            final PaymentDetailsResponse response = mock(PaymentDetailsResponse.class);
            when(order.getStatus()).thenReturn(status);
            when(response.getResultCode()).thenReturn(PaymentDetailsResponse.ResultCodeEnum.PENDING);

            service.updateOrderPaymentStatusAndInfo(order, response);

            verify(order, never()).setStatus(any());
            verify(order, never()).setStatusInfo(any());
        }
    }

    @Test
    public void aPending3DSResponseReturnsTheOrder() throws Exception
    {
        final OrderModel order = mock(OrderModel.class);
        final OrderData orderData = new OrderData();
        final PaymentDetailsResponse response = new PaymentDetailsResponse()
                .resultCode(PaymentDetailsResponse.ResultCodeEnum.PENDING).merchantReference("00060001");
        final OrderRepository orderRepository = mock(OrderRepository.class);
        final AdyenOrderOwnershipService ownership = mock(AdyenOrderOwnershipService.class);
        final Converter<OrderModel, OrderData> orderConverter = mock(Converter.class);
        when(orderRepository.getOrderModel("00060001")).thenReturn(order);
        when(ownership.isOrderOfCurrentShopper(order)).thenReturn(true);
        when(orderConverter.convert(order)).thenReturn(orderData);
        service = spy(service);
        service.setSessionService(mock(SessionService.class));
        service.setOrderRepository(orderRepository);
        service.setAdyenOrderOwnershipService(ownership);
        service.setOrderConverter(orderConverter);
        doReturn(response).when(service).authorize3DSPayment(any());

        assertSame(orderData, service.handle3DSResponse(new PaymentDetailsRequest()));
    }
}
