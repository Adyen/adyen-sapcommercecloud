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
package com.adyen.v6.security;

import com.adyen.model.notification.NotificationRequest;
import com.adyen.model.notification.NotificationRequestItem;
import com.adyen.util.HMACValidator;
import de.hybris.platform.basecommerce.model.site.BaseSiteModel;
import de.hybris.platform.site.BaseSiteService;
import de.hybris.platform.store.BaseStoreModel;
import de.hybris.platform.store.services.BaseStoreService;
import org.apache.commons.lang3.StringUtils;
import org.apache.log4j.Logger;
import org.springframework.stereotype.Component;
import org.springframework.util.Assert;

import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SignatureException;
import java.util.Base64;

/**
 * Authenticates a request that is using Basic Authentication
 */
@Component
public class AdyenNotificationAuthenticationProvider {
    @Resource(name = "baseStoreService")
    private BaseStoreService baseStoreService;

    @Resource(name = "baseSiteService")
    private BaseSiteService baseSiteService;

    private static final Logger LOG = Logger.getLogger(AdyenNotificationAuthenticationProvider.class);

    /** Outcome of the HMAC check of a notification. */
    public enum HmacCheck {
        /** The signature is valid, or the store has no key and explicitly allows that. */
        PASSED,
        /** The store has a key and the signature does not match it. */
        FAILED,
        /** The store has no key and does not allow notifications without one. */
        EMPTY_KEY_REFUSED
    }

    /**
     * Which of the two checks a notification passed. For diagnostics inside SAP Commerce only: the caller of the
     * endpoint must not learn which check failed.
     */
    public record CredentialCheck(boolean basicPassed, HmacCheck hmac) {
        public boolean accepted() {
            return basicPassed && hmac == HmacCheck.PASSED;
        }
    }

    public boolean authenticate(final HttpServletRequest request, NotificationRequest notificationRequest, String baseSiteId) {
        return checkCredentials(request, notificationRequest, baseSiteId).accepted();
    }

    /**
     * Runs both checks, always, so that neither the answer nor its timing depends on which of them failed.
     */
    public CredentialCheck checkCredentials(final HttpServletRequest request, final NotificationRequest notificationRequest,
                                            final String baseSiteId) {
        LOG.debug("Trying to authenticate for baseSiteId " + baseSiteId);

        final BaseStoreModel baseStore = getBaseStore(baseSiteId);

        final boolean basicPassed = authenticateBasic(request, baseStore);
        final boolean hmacPassed = checkHMACFromAdditionalData(notificationRequest, baseStore);

        return new CredentialCheck(basicPassed, hmacCheck(hmacPassed, baseStore));
    }

    private HmacCheck hmacCheck(final boolean passed, final BaseStoreModel baseStore) {
        if (passed) {
            return HmacCheck.PASSED;
        }
        return StringUtils.isEmpty(baseStore.getAdyenNotificationHMACKey()) ? HmacCheck.EMPTY_KEY_REFUSED : HmacCheck.FAILED;
    }

    public boolean authenticate(final HttpServletRequest request, final String requestBody, String baseSiteId) {
        BaseStoreModel baseStore = getBaseStore(baseSiteId);

        boolean basicAuthenticated = authenticateBasic(request, baseStore);
        boolean checkHMAC = checkHMACFromHeader(request, requestBody, baseStore);

        return basicAuthenticated && checkHMAC;
    }

    protected BaseStoreModel getBaseStore(final String baseSiteId) {
        final BaseSiteModel requestedBaseSite = getBaseSiteService().getBaseSiteForUID(baseSiteId);
        if (requestedBaseSite != null) {
            final BaseSiteModel currentBaseSite = getBaseSiteService().getCurrentBaseSite();

            if (!requestedBaseSite.equals(currentBaseSite)) {
                getBaseSiteService().setCurrentBaseSite(requestedBaseSite, true);
            }
            BaseStoreModel baseStore = baseStoreService.getCurrentBaseStore();

            if (baseStore == null) {
                throw new RuntimeException("BaseStore does not exist for baseSite: " + baseSiteId);
            }
            return baseStore;
        }
        throw new RuntimeException("BaseSite does not exist: " + baseSiteId);
    }

    protected boolean authenticateBasic(final HttpServletRequest request, BaseStoreModel baseStoreModel) {
        final String authorization = request.getHeader("Authorization");
        if (authorization != null && authorization.startsWith("Basic")) {
            String base64Credentials = authorization.substring("Basic".length()).trim();
            String credentials = new String(Base64.getDecoder().decode(base64Credentials), Charset.forName("UTF-8"));
            final String[] values = credentials.split(":", 2);
            return tryToAuthenticate(values[0], values[1], baseStoreModel);
        }
        return false;
    }

    protected boolean tryToAuthenticate(String name, String password, BaseStoreModel baseStore) {

        String notificationUsername = baseStore.getAdyenNotificationUsername();
        String notificationPassword = baseStore.getAdyenNotificationPassword();

        Assert.notNull(notificationUsername, "notificationUsername can't be null");
        Assert.notNull(notificationPassword, "notificationPassword can't be null");

        if (notificationUsername.isEmpty() || notificationPassword.isEmpty()) {
            return false;
        }

        // Both values are compared, each in constant time, so the timing does not tell how much of a guess was right
        return constantTimeEquals(notificationUsername, name) & constantTimeEquals(notificationPassword, password);
    }

    private static boolean constantTimeEquals(final String expected, final String actual) {
        return actual != null && MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                actual.getBytes(StandardCharsets.UTF_8));
    }

    protected boolean checkHMACFromAdditionalData(NotificationRequest notificationRequest, BaseStoreModel baseStore) {
        String hmacKey = baseStore.getAdyenNotificationHMACKey();

        if (StringUtils.isNotEmpty(hmacKey)) {
            HMACValidator hmacValidator = getHMACValidator();
            try {
                for (NotificationRequestItem notificationItem : notificationRequest.getNotificationItems()) {
                    if (!hmacValidator.validateHMAC(notificationItem, hmacKey)) {
                        LOG.error("Signature check failed");
                        return false;
                    }
                }
            } catch (IllegalArgumentException | SignatureException e) {
                LOG.error("Signature check exception");
                return false;
            }
            return true;
        }
        return allowEmptyHMACKey(baseStore);
    }

    protected boolean checkHMACFromHeader(final HttpServletRequest request, final String requestBody, BaseStoreModel baseStore) {
        String hmacSignature = request.getHeader("hmacsignature");
        String hmacKey = baseStore.getAdyenNotificationHMACKey();

        if (StringUtils.isNotEmpty(hmacKey)) {
            HMACValidator hmacValidator = getHMACValidator();
            try {
                if (!hmacValidator.validateHMAC(hmacSignature, hmacKey, requestBody)) {
                    LOG.error("Signature check failed");
                    return false;
                }
            } catch (IllegalArgumentException | SignatureException e) {
                LOG.error("Signature check exception");
                return false;
            }
            return true;
        }
        return allowEmptyHMACKey(baseStore);
    }

    protected HMACValidator getHMACValidator() {
        return new HMACValidator();
    }

    protected boolean allowEmptyHMACKey(BaseStoreModel baseStore) {
        if (Boolean.TRUE.equals(baseStore.getAdyenAllowEmptyHMACKey())) {
            LOG.warn("HMAC authentication not configured; accepting notification because empty HMAC key is explicitly allowed for this BaseStore");
            return true;
        }
        LOG.error("HMAC authentication not configured and empty HMAC key is not allowed; rejecting notification");
        return false;
    }

    public BaseStoreService getBaseStoreService() {
        return baseStoreService;
    }

    protected BaseSiteService getBaseSiteService() {
        return baseSiteService;
    }

    public void setBaseStoreService(BaseStoreService baseStoreService) {
        this.baseStoreService = baseStoreService;
    }
}
