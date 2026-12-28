package com.adyen.cockpit.keyroles;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

import org.apache.commons.lang3.StringUtils;

import com.adyen.cockpit.api.CockpitApiException;
import com.adyen.cockpit.api.ErrorCode;
import com.adyen.cockpit.setup.ManagementApiClient;
import com.adyen.cockpit.setup.ManagementApiClient.Environment;
import com.adyen.cockpit.setup.ManagementApiClient.Response;

import de.hybris.platform.store.BaseStoreModel;

/**
 * Keeps the roles in memory, one entry per store on each node. An entry is only used for the key it was read
 * with, recognised by a digest, so a key replaced on one node is noticed at once on all of them. The time to
 * live covers the other case, roles changed in Adyen's Customer Area.
 */
public class DefaultKeyRolesService implements KeyRolesService
{
	static final long TTL_MS = 10 * 60 * 1000L;
	/** A failed read is kept only long enough not to repeat it on every request. */
	static final long FAILURE_TTL_MS = 30 * 1000L;

	private record Entry(String fingerprint, KeyRoles roles, long expiresAt)
	{
	}

	private final Map<String, Entry> cache = new ConcurrentHashMap<>();
	private ManagementApiClient managementApiClient;
	private LongSupplier clock = System::currentTimeMillis;

	@Override
	public KeyRoles rolesOf(final BaseStoreModel store)
	{
		final Entry entry = cache.get(store.getUid());
		if (entry != null && clock.getAsLong() < entry.expiresAt() && entry.fingerprint().equals(fingerprint(store)))
		{
			return entry.roles();
		}
		return refresh(store);
	}

	@Override
	public KeyRoles refresh(final BaseStoreModel store)
	{
		if (StringUtils.isBlank(store.getAdyenManagementApiKey()))
		{
			cache.remove(store.getUid());
			return KeyRoles.noKey();
		}
		// Taken before the call: a key replaced meanwhile must not be credited with the old key's roles.
		final String fingerprint = fingerprint(store);
		final Response me = managementApiClient.get(store, "/me");
		final KeyRoles roles = me.ok() ? KeyRoles.of(KeyRoles.namesIn(me.body())) : KeyRoles.unreadable(me.error().code());
		cache.put(store.getUid(),
				new Entry(fingerprint, roles, clock.getAsLong() + (me.ok() ? TTL_MS : FAILURE_TTL_MS)));
		return roles;
	}

	@Override
	public void requireRoles(final BaseStoreModel store, final CockpitFeature... features)
	{
		check(rolesOf(store), features);
	}

	@Override
	public void explainForbidden(final BaseStoreModel store, final CockpitFeature... features)
	{
		check(refresh(store), features);
	}

	private static void check(final KeyRoles roles, final CockpitFeature... features)
	{
		final List<CockpitFeature> lacking = Arrays.stream(features).filter(f -> !roles.missingFor(f).isEmpty()).toList();
		if (lacking.isEmpty())
		{
			return;
		}
		final List<String> missing = lacking.stream().flatMap(f -> roles.missingFor(f).stream()).distinct()
				.map(ManagementRole::label).toList();
		final Map<String, Object> details = new LinkedHashMap<>();
		details.put("feature", lacking.get(0).id());
		details.put("missingRoles", missing);
		throw new CockpitApiException(ErrorCode.PROVIDER_ROLE_MISSING,
				"This store's Management API key lacks a role this needs: " + String.join(", ", missing)
						+ ". Add it to the API credential in Adyen's Customer Area.",
				null, details);
	}

	/** Identifies key and environment without keeping the key. */
	private static String fingerprint(final BaseStoreModel store)
	{
		try
		{
			final String source = Environment.of(store) + ":" + StringUtils.trimToEmpty(store.getAdyenManagementApiKey());
			return HexFormat.of()
					.formatHex(MessageDigest.getInstance("SHA-256").digest(source.getBytes(StandardCharsets.UTF_8)));
		}
		catch (final NoSuchAlgorithmException e)
		{
			throw new IllegalStateException("SHA-256 is required of every Java platform", e);
		}
	}

	public void setManagementApiClient(final ManagementApiClient managementApiClient)
	{
		this.managementApiClient = managementApiClient;
	}

	void setClock(final LongSupplier clock)
	{
		this.clock = clock;
	}
}
