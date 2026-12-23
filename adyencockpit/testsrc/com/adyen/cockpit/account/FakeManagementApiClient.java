package com.adyen.cockpit.account;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

import org.springframework.http.HttpMethod;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import com.adyen.cockpit.api.ErrorCode;
import com.adyen.cockpit.api.provider.Provider;
import com.adyen.cockpit.api.provider.ProviderError;
import com.adyen.cockpit.setup.ManagementApiClient;

/**
 * A Management API client that answers from a function instead of the network, and records every request with
 * the key it carried. The store-bound calls still run, so the key check, the endpoint choice and the
 * test or live environment are the real ones. The stub server cannot page (it ignores the query string), so the
 * multi-page cases run here.
 */
final class FakeManagementApiClient extends ManagementApiClient
{
	record Call(String url, String key)
	{
		String query(final String name)
		{
			return UriComponentsBuilder.fromUriString(url).build().getQueryParams().getFirst(name);
		}

		String path()
		{
			final int at = url.indexOf("/v3");
			final int end = url.indexOf('?');
			return url.substring(at, end < 0 ? url.length() : end);
		}
	}

	private final List<Call> calls = new CopyOnWriteArrayList<>();
	private final Function<Call, Response> answer;

	FakeManagementApiClient(final Function<Call, Response> answer)
	{
		super(new RestTemplate());
		this.answer = answer;
	}

	List<Call> calls()
	{
		return List.copyOf(calls);
	}

	@Override
	protected Response exchange(final String url, final HttpMethod method, final Object body, final String apiKey)
	{
		final Call call = new Call(url, apiKey);
		calls.add(call);
		return answer.apply(call);
	}

	static Response ok(final Map<String, Object> body)
	{
		return new Response(body, null, 200, null);
	}

	static Response refused(final Failure failure, final int status, final ErrorCode code)
	{
		return new Response(Map.of(), failure, status, new ProviderError(code, Provider.ADYEN, status, null));
	}

	/** Adyen's paging envelope for the requested page of {@code all}: {@code data}, {@code itemsTotal}, {@code _links.next}. */
	static Response listing(final Call call, final List<Map<String, Object>> all)
	{
		final int size = Integer.parseInt(call.query("pageSize"));
		final int number = Integer.parseInt(call.query("pageNumber"));
		final int from = Math.min((number - 1) * size, all.size());
		final int to = Math.min(from + size, all.size());
		final Map<String, Object> body = new LinkedHashMap<>();
		body.put("itemsTotal", all.size());
		body.put("pagesTotal", Math.max(1, (all.size() + size - 1) / size));
		final Map<String, Object> links = new LinkedHashMap<>();
		if (to < all.size())
		{
			links.put("next", Map.of("href", "https://management-test.adyen.com/v3" + call.path() + "?pageNumber="
					+ (number + 1) + "&pageSize=" + size));
		}
		body.put("_links", links);
		body.put("data", new ArrayList<>(all.subList(from, to)));
		return ok(body);
	}
}
