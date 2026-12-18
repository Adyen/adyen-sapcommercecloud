import React, {RefObject, useCallback, useEffect, useRef} from "react";
import {AdyenCheckout, AdyenCheckoutError, Dropin, PromptPay} from '@adyen/adyen-web/auto';
import '@adyen/adyen-web/styles/adyen.css';
import {
    AdditionalDetailsActions,
    CardConfiguration,
    CoreConfiguration,
    SubmitActions,
    UIElement
} from "@adyen/adyen-web";
import { AdyenConfigData } from "../../types/adyenConfigData";
import { AddressData } from "../../types/addressData";
import { AddressModel } from "../../reducers/types";
import type { EcontextConfiguration } from "@adyen/adyen-web";

class IrisQrCodeElement extends PromptPay {}

(IrisQrCodeElement as any).type = 'iris';
(IrisQrCodeElement as any).txVariants = ['iris'];
AdyenCheckout.register(IrisQrCodeElement as any);

const firstNonBlank = (...values: Array<string | null | undefined>): string | undefined =>
    values.find((value): value is string => typeof value === "string" && value.trim().length > 0)?.trim();

interface PaymentDropInProps {
    adyenConfig: AdyenConfigData;
    shippingAddress?: AddressData;
    partialPaymentId?: string;
    onPayment: (state: any, element: UIElement, actions: SubmitActions) => void;
    onAdditionalDetails: (state: any, element: UIElement, actions: AdditionalDetailsActions) => void;
    onBalanceCheck: (resolve: any, reject: any, data: any) => Promise<void>;
    onOrderRequest: (resolve: any, reject: any, data: any) => Promise<void>;
    onError: (error: AdyenCheckoutError, element?: UIElement) => void;
    onDropInReady: (dropIn: Dropin) => void;
    billingAddress?: AddressModel;
    useDifferentBillingAddress: boolean;
}

export const PaymentDropIn: React.FC<PaymentDropInProps> = ({
    adyenConfig,
    shippingAddress,
    billingAddress,
    useDifferentBillingAddress,
    partialPaymentId,
    onPayment,
    onAdditionalDetails,
    onBalanceCheck,
    onOrderRequest,
    onError,
    onDropInReady
}) => {

    const paymentRef: RefObject<HTMLDivElement> = useRef(null);
    const dropInRef = useRef<Dropin | null>(null);
    const selectedBillingAddress = useDifferentBillingAddress ? billingAddress : undefined;

    const firstName = firstNonBlank(
        selectedBillingAddress?.firstName,
        shippingAddress?.firstName
    );

    const lastName = firstNonBlank(
        selectedBillingAddress?.lastName,
        shippingAddress?.lastName
    );

    const telephoneNumber = firstNonBlank(
        selectedBillingAddress?.phoneNumber,
        shippingAddress?.phone,
        shippingAddress?.cellphone
    );

    const shopperEmail = firstNonBlank(
        adyenConfig.shopperEmail,
        shippingAddress?.email
    );

    // Use refs to store callback functions to avoid dependency issues
    const callbacksRef = useRef({
        onPayment,
        onAdditionalDetails,
        onBalanceCheck,
        onOrderRequest,
        onError,
        onDropInReady
    });

    // Update refs when callbacks change
    useEffect(() => {
        callbacksRef.current = {
            onPayment,
            onAdditionalDetails,
            onBalanceCheck,
            onOrderRequest,
            onError,
            onDropInReady
        };
    }, [onPayment, onAdditionalDetails, onBalanceCheck, onOrderRequest, onError, onDropInReady]);

    const castToEnvironment = (env: string): CoreConfiguration['environment'] => {
        const validEnvironments: CoreConfiguration['environment'][] = ['test', 'live', 'live-us', 'live-au', 'live-apse', 'live-in'];
        if (validEnvironments.includes(env as CoreConfiguration['environment'])) {
            return env as CoreConfiguration['environment'];
        }
        throw new Error(`Invalid environment: ${env}`);
    };

    const getAdyenCheckoutConfig = useCallback((): CoreConfiguration => {
        const visaOnlyPaymentMethods = adyenConfig.paymentMethods.map(paymentMethod => {
            const method = paymentMethod as any;

            if (method.type !== 'scheme') {
                return paymentMethod;
            }

            const {
                mcDpaId,
                mcSrcClientId,
                ...visaConfiguration
            } = method.configuration ?? {};

            return {
                ...method,
                configuration: visaConfiguration
            };
        });

        const scheme = visaOnlyPaymentMethods.find(
            paymentMethod => paymentMethod.type === 'scheme'
        ) as any;

        console.log('CTP schemes:', {
            brands: scheme?.brands,
            visaEnabled: Boolean(
                scheme?.configuration?.visaSrciDpaId &&
                scheme?.configuration?.visaSrcInitiatorId
            ),
            mastercardEnabled: Boolean(
                scheme?.configuration?.mcDpaId ||
                scheme?.configuration?.mcSrcClientId
            )
        });

        return {
            paymentMethodsResponse: {
                paymentMethods: visaOnlyPaymentMethods,
                storedPaymentMethods: adyenConfig.storedPaymentMethodList
            },
            locale: 'en_US',
            environment: castToEnvironment(adyenConfig.environmentMode),
            clientKey: adyenConfig.adyenClientKey,
            countryCode: adyenConfig.countryCode,
            amount: adyenConfig.amount,
            analytics: {
                enabled: false
            },
            // @ts-ignore
            risk: {
                enabled: true
            },
            onError: callbacksRef.current.onError,
            onSubmit: (state: any, element: UIElement, actions: SubmitActions) => callbacksRef.current.onPayment(state.data, element, actions),
            onAdditionalDetails: (state: any, element: UIElement, actions: AdditionalDetailsActions) => callbacksRef.current.onAdditionalDetails(state.data, element, actions),
            onBalanceCheck: async (resolve: any, reject: any, data: any) => await callbacksRef.current.onBalanceCheck(resolve, reject, {...data, amount: adyenConfig.amount}),
            onOrderRequest: async (resolve: any, reject: any, data: any) => await callbacksRef.current.onOrderRequest(resolve, reject, {...data, amount: adyenConfig.amount})
        };
    }, [
        adyenConfig.paymentMethods,
        adyenConfig.storedPaymentMethodList,
        adyenConfig.environmentMode,
        adyenConfig.adyenClientKey,
        adyenConfig.countryCode,
        adyenConfig.amount
    ]);

    const getAdyenCardConfig = useCallback((): CardConfiguration => {
         const config: CardConfiguration ={
            type: 'card',
            hasHolderName: true,
            holderNameRequired: adyenConfig.cardHolderNameRequired,
            enableStoreDetails: adyenConfig.showRememberTheseDetails,
            clickToPayConfiguration: {
                merchantDisplayName: adyenConfig.merchantDisplayName,
                shopperEmail: adyenConfig.shopperEmail,
                locale: 'en_US',
            },
        };

        if (adyenConfig.installmentOptions) {
            config.installmentOptions = adyenConfig.installmentOptions;
        }

        return config;
    }, [
        adyenConfig.cardHolderNameRequired,
        adyenConfig.showRememberTheseDetails,
        adyenConfig.merchantDisplayName,
        adyenConfig.shopperEmail,
        adyenConfig.installmentOptions
    ]);

    // Separate from getAdyenCardConfig: the Adyen Drop-in resolves stored/one-click
    // card instances against paymentMethodsConfiguration.storedCard, not .card, so
    // hideCVC must live here to only ever skip CVC for stored payment methods.
    const getAdyenStoredCardConfig = useCallback((): CardConfiguration => ({
        type: 'card',
        hideCVC: adyenConfig.skipCvcForOneClick,
    }), [adyenConfig.skipCvcForOneClick]);

    const initializeDropIn = useCallback(async () => {
        if (!adyenConfig.adyenClientKey || !paymentRef.current) {
            return;
        }

        try {
            const adyenCheckout = await AdyenCheckout(getAdyenCheckoutConfig());

            const disclaimerMessage = adyenConfig.disclaimerMessage?.trim();
            const disclaimerLink = adyenConfig.disclaimerLink?.trim();
            const nonCardPaymentMethodConfigurations = disclaimerMessage
                ? Object.fromEntries(
                    adyenConfig.paymentMethods
                    .filter(paymentMethod => adyenConfig.openInvoiceMethods.includes(paymentMethod.type))
                    .map(paymentMethod => [paymentMethod.type, {
                        disclaimerMessage: disclaimerLink
                            ? {
                                message: `${disclaimerMessage} %{learnMore}`,
                                linkText: 'Learn more...',
                                link: disclaimerLink
                            }
                            : { message: disclaimerMessage }
                    }])
                )
                : {};

            const econtextConfiguration: EcontextConfiguration = {
                personalDetailsRequired: false,
                data: {
                    firstName,
                    lastName,
                    shopperEmail,
                    ...(telephoneNumber ? { telephoneNumber } : {})
                }
            };

            const cardConfig = getAdyenCardConfig();

            console.log('CTP runtime configuration:', {
                clickToPayConfiguration: cardConfig.clickToPayConfiguration,
                shopperLocale: adyenConfig.shopperLocale
            });

            const dropIn = new Dropin(adyenCheckout, {
                paymentMethodsConfiguration: {
                    ...nonCardPaymentMethodConfigurations,
                    card: cardConfig,
                    storedCard: getAdyenStoredCardConfig(),
                    econtext: econtextConfiguration,
                    econtext_atm: econtextConfiguration,
                    econtext_online: econtextConfiguration,
                    econtext_seven_eleven: econtextConfiguration,
                    econtext_stores: econtextConfiguration,
                    boletobancario: {
                        // @ts-ignore
                        personalDetailsRequired: true,
                        billingAddressRequired: false,
                        showEmailAddress: false,
                        data: {
                            firstName: shippingAddress?.firstName,
                            lastName: shippingAddress?.lastName,
                        }
                    },
                    giftcard: {
                        // @ts-ignore - Gift card styling configuration
                        styles: {
                            base: {
                                fontSize: '16px',
                                color: '#333'
                            }
                        }
                    }
                },
                paymentMethodComponents: [IrisQrCodeElement as any],
                showPayButton: true,
            }).mount(paymentRef.current);

            dropInRef.current = dropIn;
            callbacksRef.current.onDropInReady(dropIn);
        } catch (error) {
            console.error('Failed to initialize Adyen DropIn:', error);
            callbacksRef.current.onError(error as AdyenCheckoutError);
        }
    }, [
        adyenConfig.adyenClientKey,
        adyenConfig.disclaimerMessage,
        adyenConfig.disclaimerLink,
        adyenConfig.paymentMethods,
        adyenConfig.openInvoiceMethods,
        adyenConfig.shopperLocale,
        firstName,
        lastName,
        telephoneNumber,
        shopperEmail,
        shippingAddress?.firstName,
        shippingAddress?.lastName,
        getAdyenCheckoutConfig,
        getAdyenCardConfig,
        getAdyenStoredCardConfig
    ]);

    useEffect(() => {
        initializeDropIn();

        return () => {
            if (dropInRef.current) {
                dropInRef.current.unmount();
            }
        };
    }, [initializeDropIn]);

    return <div className="dropin-payment" ref={paymentRef} />;
};
