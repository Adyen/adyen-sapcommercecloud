package com.adyen.cockpit.api.page;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.UriUtils;

/**
 * Turns each provider's paging fields into a {@link Page} (ADR 0002). Provider-neutral: the callers pass the
 * raw fields in, so this depends on no connector extension. Never throws on a missing or odd field.
 */
public class PageTranslators
{
	private static final Logger LOG = LoggerFactory.getLogger(PageTranslators.class);

	/** Adyen: {@code _links.next.href} and {@code itemsTotal}; {@code next} is the next page number. */
	public <T> Page<T> fromAdyen(final List<T> items, final PageRequest request, final Map<String, Object> links,
			final Number itemsTotal)
	{
		final String href = nextHref(links);
		final String next = href == null ? null : nextPageNumber(href, request);
		return new Page<>(items, request.pageNumber(), request.pageSize(),
				itemsTotal == null ? null : Long.valueOf(itemsTotal.longValue()), next);
	}

	/**
	 * Recurly: {@code has_more} and {@code next}; no total. Recurly's {@code next} is a full request path such as
	 * {@code /subscriptions?cursor=x&limit=20}; the page carries only the URL-decoded value of its
	 * {@code cursor} parameter, and the server rebuilds the path itself. No next page (null) when there is no
	 * more, or when {@code next} has no query, no non-blank {@code cursor}, or a malformed percent-encoding (logged
	 * at WARN without the value). A consumer must re-encode the cursor as a query value, including {@code +} as
	 * {@code %2B}, when it rebuilds the Recurly request.
	 */
	public <T> Page<T> fromRecurly(final List<T> items, final PageRequest request, final boolean hasMore,
			final String next)
	{
		return new Page<>(items, request.pageNumber(), request.pageSize(), null, hasMore ? recurlyCursor(next) : null);
	}

	/** Chargebee: {@code next_offset}; no total. */
	public <T> Page<T> fromChargebee(final List<T> items, final PageRequest request, final String nextOffset)
	{
		return new Page<>(items, request.pageNumber(), request.pageSize(), null,
				StringUtils.isNotBlank(nextOffset) ? nextOffset : null);
	}

	/** The decoded {@code cursor} query parameter of a Recurly {@code next} path, or null when there is none. */
	protected String recurlyCursor(final String next)
	{
		if (StringUtils.isBlank(next))
		{
			return null;
		}
		try
		{
			final String cursor = UriComponentsBuilder.fromUriString(next.trim()).build().getQueryParams()
					.getFirst("cursor");
			final String decoded = cursor == null ? null : UriUtils.decode(cursor, StandardCharsets.UTF_8);
			return StringUtils.isNotBlank(decoded) ? decoded : null;
		}
		catch (final RuntimeException e)
		{
			LOG.warn("Recurly returned a next link with a malformed cursor; paging stops here.");
			return null;
		}
	}

	protected String nextHref(final Map<String, Object> links)
	{
		if (links == null || !(links.get("next") instanceof Map<?, ?> next))
		{
			return null;
		}
		final Object href = next.get("href");
		return href instanceof String text && StringUtils.isNotBlank(text) ? text : null;
	}

	/** The {@code pageNumber} query parameter of the link, else the page after this one. */
	protected String nextPageNumber(final String href, final PageRequest request)
	{
		try
		{
			final String value = UriComponentsBuilder.fromUri(URI.create(href)).build().getQueryParams()
					.getFirst(PageRequest.PAGE_NUMBER);
			// A link that does not move forward would make a client loop: fall back to the next page instead.
			if (value != null && Integer.parseInt(value.trim()) > request.pageNumber())
			{
				return String.valueOf(Integer.parseInt(value.trim()));
			}
		}
		catch (final RuntimeException e)
		{
			// unparsable link: fall back below
		}
		return String.valueOf(request.pageNumber() + 1);
	}
}
