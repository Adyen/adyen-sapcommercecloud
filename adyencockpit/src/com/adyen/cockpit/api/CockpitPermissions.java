package com.adyen.cockpit.api;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * The cockpit's own permissions, one per row of the permission matrix, and the matrix that says which Backoffice
 * authorities hold each. A route declares a permission from this list, never a group name, so a merchant can
 * remap who may do what by redefining the {@code adyencockpitPermissionMatrix} bean without touching a route.
 *
 * <p>Backoffice grants membership of a user group as the authority {@code ROLE_} plus the group uid in upper
 * case, nested groups included, the same way {@code admingroup} becomes {@code ROLE_ADMINGROUP}. The four
 * cockpit groups are created by the essential data of this extension.</p>
 */
public final class CockpitPermissions
{
	public static final String READ = "adyencockpit.read";
	public static final String WEBHOOK_TEST = "adyencockpit.webhook.test";
	public static final String SETTINGS_CHECKOUT = "adyencockpit.settings.checkout";
	/** Held by the configurator too, on test stores only: see {@code CockpitAccess.isTestStoreOnlyForLimitedUser}. */
	public static final String SETTINGS_TOKENIZATION = "adyencockpit.settings.tokenization";
	public static final String ENVIRONMENT = "adyencockpit.environment";
	public static final String CREDENTIALS = "adyencockpit.credentials";
	public static final String NOTIFICATIONS = "adyencockpit.notifications";
	public static final String BILLING = "adyencockpit.billing";
	public static final String SUBSCRIPTIONS_PRODUCTS = "adyencockpit.subscriptions.products";
	public static final String OPERATIONS = "adyencockpit.operations";
	public static final String PAYMENTS = "adyencockpit.payments";
	public static final String AUDIT = "adyencockpit.audit";
	public static final String SYSTEM = "adyencockpit.system";

	public static final String VIEWER_GROUP = "adyencockpitviewergroup";
	public static final String OPERATOR_GROUP = "adyencockpitoperatorgroup";
	public static final String CONFIG_GROUP = "adyencockpitconfiggroup";
	public static final String ADMIN_GROUP = "adyencockpitadmingroup";

	public static final String VIEWER_AUTHORITY = "ROLE_ADYENCOCKPITVIEWERGROUP";
	public static final String OPERATOR_AUTHORITY = "ROLE_ADYENCOCKPITOPERATORGROUP";
	public static final String CONFIG_AUTHORITY = "ROLE_ADYENCOCKPITCONFIGGROUP";
	public static final String ADMIN_AUTHORITY = "ROLE_ADYENCOCKPITADMINGROUP";

	private CockpitPermissions()
	{
	}

	/**
	 * The matrix of the roadmap (section 1.4): permission to the authorities that hold it. Used as a Spring
	 * factory method, so this is the one place the default lives. {@code ROLE_ADMINGROUP} is not listed: it
	 * holds every permission by rule.
	 */
	public static Map<String, Set<String>> defaultMatrix()
	{
		final Map<String, Set<String>> matrix = new LinkedHashMap<>();
		final Set<String> all = Set.of(VIEWER_AUTHORITY, OPERATOR_AUTHORITY, CONFIG_AUTHORITY, ADMIN_AUTHORITY);
		final Set<String> operatorUp = Set.of(OPERATOR_AUTHORITY, CONFIG_AUTHORITY, ADMIN_AUTHORITY);
		final Set<String> configUp = Set.of(CONFIG_AUTHORITY, ADMIN_AUTHORITY);
		final Set<String> operatorAndAdmin = Set.of(OPERATOR_AUTHORITY, ADMIN_AUTHORITY);
		final Set<String> adminOnly = Set.of(ADMIN_AUTHORITY);
		matrix.put(READ, all);
		matrix.put(WEBHOOK_TEST, operatorUp);
		matrix.put(SETTINGS_CHECKOUT, configUp);
		matrix.put(SETTINGS_TOKENIZATION, configUp);
		matrix.put(ENVIRONMENT, adminOnly);
		matrix.put(CREDENTIALS, adminOnly);
		matrix.put(NOTIFICATIONS, adminOnly);
		matrix.put(BILLING, adminOnly);
		matrix.put(SUBSCRIPTIONS_PRODUCTS, configUp);
		matrix.put(OPERATIONS, operatorAndAdmin);
		matrix.put(PAYMENTS, operatorAndAdmin);
		matrix.put(AUDIT, all);
		matrix.put(SYSTEM, adminOnly);
		return matrix;
	}
}
