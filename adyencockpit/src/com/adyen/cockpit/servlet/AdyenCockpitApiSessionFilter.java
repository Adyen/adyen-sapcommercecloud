package com.adyen.cockpit.servlet;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.adyen.cockpit.api.ApiError;
import com.adyen.cockpit.api.CockpitJson;
import com.adyen.cockpit.api.ErrorCode;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;

/**
 * Answers an API call that has no Backoffice session with 401 and the JSON error envelope, instead of the
 * redirect to the login page that Backoffice's security chain sends: an XHR that follows that redirect gets
 * HTML and cannot tell an ended session from a broken API.
 *
 * <p>Mapped in {@code web-fragment.xml} ahead of {@code springSecurityFilterChain} for the API path only. It
 * wraps the response and turns a redirect issued while the chain runs into the 401. The API itself never
 * redirects, so any redirect on this path means the chain refused the request (the login redirect, or the
 * switch to https), and neither is something an XHR can follow.</p>
 */
public class AdyenCockpitApiSessionFilter implements Filter
{
	private static final Logger LOG = LoggerFactory.getLogger(AdyenCockpitApiSessionFilter.class);

	@Override
	public void doFilter(final ServletRequest request, final ServletResponse response, final FilterChain chain)
			throws IOException, ServletException
	{
		if (!(response instanceof HttpServletResponse http))
		{
			chain.doFilter(request, response);
			return;
		}
		chain.doFilter(request, new HttpServletResponseWrapper(http)
		{
			@Override
			public void sendRedirect(final String location) throws IOException
			{
				if (LOG.isDebugEnabled())
				{
					LOG.debug("A cockpit API request was redirected to {}; answering 401 instead.",
							String.valueOf(location).replaceAll("\\p{Cntrl}", "_"));
				}
				answerUnauthenticated(http);
			}
		});
	}

	protected void answerUnauthenticated(final HttpServletResponse response) throws IOException
	{
		final String correlationId = UUID.randomUUID().toString();
		final ApiError error = new ApiError(ErrorCode.UNAUTHENTICATED.name(),
				"Your Backoffice session has ended. Sign in again.", null, null, correlationId);
		response.resetBuffer();
		response.setStatus(ErrorCode.UNAUTHENTICATED.status());
		response.setHeader(AdyenCockpitApiServlet.CORRELATION_HEADER, correlationId);
		response.setContentType("application/json");
		response.setCharacterEncoding(StandardCharsets.UTF_8.name());
		response.setHeader("Cache-Control", "no-store");
		response.getOutputStream().write(CockpitJson.mapper().writeValueAsBytes(error));
		response.flushBuffer();
	}
}
