package com.adyen.cockpit.account.dto;

import java.util.List;

import com.adyen.cockpit.api.page.Page;

/** {@code typesWithErrors}: payment method types Adyen failed to load, so the page lacks them. */
public record PaymentMethodSettingsPage(Page<PaymentMethodSetting> page, List<String> typesWithErrors)
{
}
