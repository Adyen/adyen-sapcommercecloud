package com.adyen.cockpit.webhooks.routes;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;

import org.apache.commons.lang3.StringUtils;

import com.adyen.cockpit.api.AbstractCockpitRoute;
import com.adyen.cockpit.api.CockpitApiException;
import com.adyen.cockpit.api.CockpitPermissions;
import com.adyen.cockpit.api.CockpitRequest;
import com.adyen.cockpit.api.ErrorCode;
import com.adyen.cockpit.audit.CockpitAuditEvent;
import com.adyen.cockpit.audit.CockpitAuditService;
import com.adyen.cockpit.lock.CockpitLockHeldException;
import com.adyen.cockpit.webhooks.CockpitWebhookService;
import com.fasterxml.jackson.databind.JsonNode;

import de.hybris.platform.core.model.user.UserModel;
import de.hybris.platform.servicelayer.user.UserService;
import de.hybris.platform.store.BaseStoreModel;
import de.hybris.platform.store.services.BaseStoreService;

/**
 * Shared by the webhook routes: all are store-scoped under {@code /stores/{storeUid}/webhooks}. Listing needs the
 * read permission, every write the notifications permission (administrators). The routes stay thin: the work is
 * in {@link CockpitWebhookService}, the route adds the audit record and turns a held lock into a 409.
 */
public abstract class AbstractWebhookRoute extends AbstractCockpitRoute
{
	public static final String STORE_VARIABLE = "storeUid";
	public static final String WEBHOOK_TARGET = "webhook";

	private CockpitWebhookService webhookService;
	private BaseStoreService baseStoreService;
	private UserService userService;
	private CockpitAuditService auditService;

	protected AbstractWebhookRoute(final Method method, final String path, final boolean write, final boolean dangerous,
			final String auditAction)
	{
		super(method, path, write ? CockpitPermissions.NOTIFICATIONS : CockpitPermissions.READ, write, dangerous, auditAction);
		storeVariable(STORE_VARIABLE);
	}

	@Override
	public String permissionDeniedMessage()
	{
		return write() ? "Changing a store's Adyen webhooks requires an Adyen Cockpit administrator."
				: super.permissionDeniedMessage();
	}

	protected CockpitWebhookService webhooks()
	{
		return webhookService;
	}

	/** The store of the path. The servlet has already resolved it and checked the user's assignment. */
	protected BaseStoreModel store(final CockpitRequest request)
	{
		final String uid = request.pathVariable(STORE_VARIABLE);
		BaseStoreModel store = null;
		if (StringUtils.isNotBlank(uid))
		{
			try
			{
				store = baseStoreService.getBaseStoreForUid(uid);
			}
			catch (final RuntimeException e)
			{
				store = null;
			}
		}
		if (store == null)
		{
			throw new CockpitApiException(ErrorCode.UNKNOWN_STORE, "Unknown base store.", STORE_VARIABLE, null);
		}
		return store;
	}

	/** The reason of a dangerous route's confirmation; null when there is none. */
	protected String reasonOf(final CockpitRequest request)
	{
		final JsonNode json = request.json();
		final JsonNode reason = json == null ? null : json.path("confirmation").path("reason");
		return reason == null || !reason.isTextual() ? null : reason.asText();
	}

	/** The store uid the user retyped in the confirmation; null when absent. */
	protected String storeNameOf(final CockpitRequest request)
	{
		final JsonNode json = request.json();
		final JsonNode name = json == null ? null : json.path("confirmation").path("storeName");
		return name == null || !name.isTextual() ? null : name.asText();
	}

	/**
	 * Runs a change and records it in the audit, with the outcome. A held lock becomes the 409 with the holder's
	 * data. {@code targetId} is the webhook id the path names, or null for a create, which is read from the result.
	 */
	protected <T> T audited(final CockpitRequest request, final BaseStoreModel store, final String targetId,
			final String reason, final Supplier<T> change, final Function<T, String> idOf)
	{
		final T result;
		try
		{
			result = change.get();
		}
		catch (final CockpitLockHeldException held)
		{
			final CockpitApiException refusal = operationInProgress(held);
			record(request, store, targetId, reason, CockpitAuditEvent.FAILURE + ":" + refusal.code());
			throw refusal;
		}
		catch (final CockpitApiException e)
		{
			record(request, store, failureTargetId(targetId, e), reason, CockpitAuditEvent.FAILURE + ":" + e.code());
			throw e;
		}
		catch (final RuntimeException e)
		{
			record(request, store, targetId, reason, CockpitAuditEvent.FAILURE + ":" + ErrorCode.INTERNAL_ERROR);
			throw e;
		}
		record(request, store, targetId != null ? targetId : idOf.apply(result), reason, CockpitAuditEvent.SUCCESS);
		return result;
	}

	/** The path's webhook id, or for a create the id the refusal names in {@code details.webhookId}. */
	protected String failureTargetId(final String targetId, final CockpitApiException failure)
	{
		if (targetId != null)
		{
			return targetId;
		}
		final Object id = failure.details() == null ? null : failure.details().get("webhookId");
		return id instanceof String text && !text.isBlank() ? text : null;
	}

	protected void record(final CockpitRequest request, final BaseStoreModel store, final String targetId,
			final String reason, final String result)
	{
		auditService.record(new CockpitAuditEvent(auditAction(), store.getUid(), WEBHOOK_TARGET, targetId, userUid(),
				reason, result, request.correlationId()));
	}

	protected String userUid()
	{
		final UserModel user = userService.getCurrentUser();
		return user == null ? null : user.getUid();
	}

	/** The 409 for a store whose lock another change holds; the same data as the setup routes give. */
	protected CockpitApiException operationInProgress(final CockpitLockHeldException held)
	{
		final Map<String, Object> details = new LinkedHashMap<>();
		details.put("holderUser", held.holderUser());
		details.put("holderNode", held.holderNode());
		details.put("expiresAt", held.expiresAt().toString());
		return new CockpitApiException(ErrorCode.OPERATION_IN_PROGRESS,
				"Another change to this store's Adyen webhooks is already running, started by " + held.holderUser()
						+ " on node " + held.holderNode() + ". Wait for it to finish; its lock expires at "
						+ held.expiresAt() + ".",
				null, details);
	}

	public void setWebhookService(final CockpitWebhookService webhookService)
	{
		this.webhookService = webhookService;
	}

	public void setBaseStoreService(final BaseStoreService baseStoreService)
	{
		this.baseStoreService = baseStoreService;
	}

	public void setUserService(final UserService userService)
	{
		this.userService = userService;
	}

	public void setAuditService(final CockpitAuditService auditService)
	{
		this.auditService = auditService;
	}
}
