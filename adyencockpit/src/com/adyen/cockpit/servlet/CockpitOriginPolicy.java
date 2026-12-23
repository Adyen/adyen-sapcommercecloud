package com.adyen.cockpit.servlet;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import de.hybris.platform.servicelayer.config.ConfigurationService;

/**
 * Decides whether a write may come from the origin the browser reports. The public origins of Backoffice are
 * listed in {@code adyencockpit.security.allowedOrigins} (scheme, host and optional port, comma separated);
 * the request's {@code Origin} header is compared with that list and never with {@code Host}, which a reverse
 * proxy may rewrite. The property is read on every call, so a change in HAC applies at once.
 *
 * <p>The rules fail closed: an empty list refuses every write, and an {@code Origin} that is missing is
 * accepted only when the browser sent no {@code Sec-Fetch-Site} either (a client that is not a browser).</p>
 */
public class CockpitOriginPolicy
{
	/** Property holding the allowed origins. */
	public static final String PROPERTY = "adyencockpit.security.allowedOrigins";

	private static final Logger LOG = LoggerFactory.getLogger(CockpitOriginPolicy.class);
	private static final Pattern ORIGIN = Pattern.compile("^(https?)://([^/:?#@\\s]+)(?::(\\d{1,5}))?$");

	/** What to do with a write. */
	public enum Decision
	{
		ALLOWED, ALLOWLIST_EMPTY, NOT_ALLOWED
	}

	private final AtomicBoolean emptyLogged = new AtomicBoolean();
	private final Set<String> invalidLogged = ConcurrentHashMap.newKeySet();
	private ConfigurationService configurationService;

	/**
	 * The configured origins, normalised. Entries that are not an origin are ignored, and each distinct one is
	 * logged once so a typo is not silently a refused write.
	 */
	public Set<String> allowedOrigins()
	{
		final Set<String> origins = new LinkedHashSet<>();
		for (final String entry : rawEntries())
		{
			final String normalised = normalise(entry);
			if (normalised != null)
			{
				origins.add(normalised);
			}
			else if (invalidLogged.add(entry))
			{
				logConfiguration("Ignoring '" + entry.replaceAll("\\p{Cntrl}", "_") + "' in " + PROPERTY
						+ ": it is not an origin (scheme://host[:port]).");
			}
		}
		return origins;
	}

	/** The non-blank, trimmed entries of the property. */
	protected List<String> rawEntries()
	{
		final String raw = configurationService == null ? ""
				: configurationService.getConfiguration().getString(PROPERTY, "");
		final List<String> entries = new ArrayList<>();
		for (final String entry : raw.split(","))
		{
			if (!entry.isBlank())
			{
				entries.add(entry.trim());
			}
		}
		return entries;
	}

	/** True when at least one origin is configured. */
	public boolean isConfigured()
	{
		return !allowedOrigins().isEmpty();
	}

	/**
	 * @param origin    the {@code Origin} header, or null
	 * @param fetchSite the {@code Sec-Fetch-Site} header, or null
	 */
	public Decision check(final String origin, final String fetchSite)
	{
		final Set<String> allowed = allowedOrigins();
		if (allowed.isEmpty())
		{
			if (emptyLogged.compareAndSet(false, true))
			{
				final String why = rawEntries().isEmpty() ? "is empty" : "holds no valid origin";
				logConfiguration("Every write of the Adyen Cockpit is refused: " + PROPERTY + " " + why
						+ ". Set it to the public origin(s) of Backoffice, for example https://backoffice.example.com.");
			}
			return Decision.ALLOWLIST_EMPTY;
		}
		// Configured again: a later re-emptying is a new misconfiguration and is logged again.
		emptyLogged.set(false);
		if (origin == null)
		{
			return fetchSite == null ? Decision.ALLOWED : Decision.NOT_ALLOWED;
		}
		final String normalised = normalise(origin);
		return normalised != null && allowed.contains(normalised) ? Decision.ALLOWED : Decision.NOT_ALLOWED;
	}

	/**
	 * Lower case, no trailing slash, no default port; null when the text is not an http(s) origin (the literal
	 * {@code null} a browser sends from a sandboxed page is one of those).
	 */
	protected String normalise(final String text)
	{
		if (text == null)
		{
			return null;
		}
		String value = text.trim().toLowerCase(Locale.ROOT);
		while (value.endsWith("/"))
		{
			value = value.substring(0, value.length() - 1);
		}
		final Matcher matcher = ORIGIN.matcher(value);
		if (!matcher.matches())
		{
			return null;
		}
		final String scheme = matcher.group(1);
		final String port = matcher.group(3);
		final boolean defaultPort = port == null || ("https".equals(scheme) && "443".equals(port))
				|| ("http".equals(scheme) && "80".equals(port));
		return scheme + "://" + matcher.group(2) + (defaultPort ? "" : ":" + Integer.parseInt(port));
	}

	/** Writes a misconfiguration warning; a test can capture it. */
	protected void logConfiguration(final String message)
	{
		LOG.warn("{}", message);
	}

	public void setConfigurationService(final ConfigurationService configurationService)
	{
		this.configurationService = configurationService;
	}
}
