package com.adyen.cockpit.api.page;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;

import com.adyen.cockpit.api.CockpitApiException;
import com.adyen.cockpit.api.CockpitRequest;
import com.adyen.cockpit.api.ErrorCode;

/**
 * The paging, sorting and filtering parameters of a list route. The convention is shared with the SPA
 * ({@code page.types.ts}).
 *
 * <ul>
 * <li><b>Sort:</b> {@code sort=<field>,asc|desc}, one parameter per key. Repeat it for a secondary sort; the order
 * of appearance is the priority. The direction is required and lower-case. A malformed value, a field the route
 * does not allow, or the same field twice is refused with {@code INVALID_REQUEST}. The {@code field} of the
 * error is the submitted field name when it looks like an identifier (and the message names it), otherwise
 * {@code sort}.</li>
 * <li><b>Filters:</b> plain query parameters named after the field; several values by repeating the parameter
 * ({@code status=stuck&status=failed}). Values are trimmed, blank values are dropped, and a filter left with no
 * value is absent.</li>
 * <li><b>Unknown parameters:</b> any parameter that is not {@code pageNumber}, {@code pageSize}, {@code next},
 * {@code sort} or one of the route's filter fields is refused with {@code INVALID_REQUEST}. Its name goes into
 * {@code field} only when it looks like an identifier, otherwise the field is {@code query}.</li>
 * </ul>
 *
 * <p>The messages never echo a submitted value: the values are attacker-controlled text that would land in
 * logs and in the error body. Only a parameter or sort field name that looks like an identifier is echoed.</p>
 *
 * <p>A client changing the sort or a filter restarts at {@code pageNumber=1} and drops {@code next}; the server
 * does not enforce it, because a cursor token of the previous listing is simply meaningless for the new one.</p>
 */
public record ListQuery(PageRequest page, List<Sort> sort, Map<String, List<String>> filters)
{
	public static final String SORT = "sort";
	public static final String QUERY = "query";

	private static final Pattern SAFE_NAME = Pattern.compile("[A-Za-z][A-Za-z0-9_.-]{0,63}");
	private static final Set<String> RESERVED = Set.of(PageRequest.PAGE_NUMBER, PageRequest.PAGE_SIZE,
			PageRequest.NEXT, SORT);

	public ListQuery
	{
		Objects.requireNonNull(page, "page");
		Objects.requireNonNull(sort, "sort");
		Objects.requireNonNull(filters, "filters");
		sort = List.copyOf(sort);
		final Map<String, List<String>> copy = new LinkedHashMap<>();
		filters.forEach((k, v) ->
		{
			Objects.requireNonNull(k, "filter name");
			Objects.requireNonNull(v, "filter values");
			copy.put(k, List.copyOf(v));
		});
		filters = Collections.unmodifiableMap(copy);
	}

	public static ListQuery from(final CockpitRequest request, final Set<String> sortableFields,
			final Set<String> filterFields)
	{
		Objects.requireNonNull(sortableFields, "sortableFields");
		Objects.requireNonNull(filterFields, "filterFields");
		for (final String name : filterFields)
		{
			if (RESERVED.contains(name))
			{
				throw new IllegalArgumentException("filterFields contains a reserved name: " + name);
			}
		}
		for (final String name : sortableFields)
		{
			if (RESERVED.contains(name))
			{
				throw new IllegalArgumentException("sortableFields contains a reserved name: " + name);
			}
		}
		final PageRequest page = PageRequest.from(request);
		final List<Sort> sort = parseSort(request.params(SORT), sortableFields);

		final Map<String, List<String>> filters = new LinkedHashMap<>();
		for (final String name : new LinkedHashSet<>(request.paramNames()))
		{
			if (RESERVED.contains(name))
			{
				continue;
			}
			if (!filterFields.contains(name))
			{
				throw new CockpitApiException(ErrorCode.INVALID_REQUEST, "The query parameter is not supported.",
						SAFE_NAME.matcher(name).matches() ? name : QUERY, null);
			}
			final List<String> values = new ArrayList<>();
			for (final String raw : request.params(name))
			{
				final String value = StringUtils.trimToNull(raw);
				if (value != null)
				{
					values.add(value);
				}
			}
			if (!values.isEmpty())
			{
				filters.put(name, values);
			}
		}
		return new ListQuery(page, sort, filters);
	}

	private static List<Sort> parseSort(final List<String> raw, final Set<String> sortableFields)
	{
		final List<Sort> sort = new ArrayList<>();
		final Set<String> seen = new LinkedHashSet<>();
		for (final String value : raw)
		{
			final String[] parts = value == null ? new String[0] : value.split(",", -1);
			final String name = parts.length == 0 ? "" : parts[0];
			final boolean safe = SAFE_NAME.matcher(name).matches();
			final String field = safe ? name : SORT;
			final Sort.Direction direction = parts.length != 2 ? null : direction(parts[1]);
			if (!sortableFields.contains(name))
			{
				throw new CockpitApiException(ErrorCode.INVALID_REQUEST,
						safe ? "The field " + name + " is not sortable." : "The sort field is not supported.", field, null);
			}
			if (direction == null)
			{
				throw new CockpitApiException(ErrorCode.INVALID_REQUEST,
						"The sort must be a field and a direction of asc or desc.", field, null);
			}
			if (!seen.add(name))
			{
				throw new CockpitApiException(ErrorCode.INVALID_REQUEST,
						"The sort field " + name + " is repeated.", field, null);
			}
			sort.add(new Sort(name, direction));
		}
		return sort;
	}

	private static Sort.Direction direction(final String raw)
	{
		return switch (raw)
		{
			case "asc" -> Sort.Direction.ASC;
			case "desc" -> Sort.Direction.DESC;
			default -> null;
		};
	}
}
