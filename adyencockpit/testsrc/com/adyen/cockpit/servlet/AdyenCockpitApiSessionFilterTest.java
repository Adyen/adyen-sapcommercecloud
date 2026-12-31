package com.adyen.cockpit.servlet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;

import org.junit.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import com.adyen.cockpit.api.CockpitJson;
import com.fasterxml.jackson.databind.JsonNode;

import de.hybris.bootstrap.annotations.UnitTest;
import jakarta.servlet.http.HttpServletResponse;

@UnitTest
public class AdyenCockpitApiSessionFilterTest
{
	private final AdyenCockpitApiSessionFilter filter = new AdyenCockpitApiSessionFilter();

	@Test
	public void aLoginRedirectOfTheSecurityChainBecomes401WithTheJsonEnvelope() throws Exception
	{
		final MockHttpServletResponse response = new MockHttpServletResponse();
		final MockFilterChain chain = new MockFilterChain()
		{
			@Override
			public void doFilter(final jakarta.servlet.ServletRequest request, final jakarta.servlet.ServletResponse res)
					throws IOException, jakarta.servlet.ServletException
			{
				((HttpServletResponse) res).sendRedirect("https://backoffice.example.com/login.jsp");
			}
		};

		filter.doFilter(new MockHttpServletRequest("GET", "/adyencockpit/api/bootstrap"), response, chain);

		assertEquals(401, response.getStatus());
		assertEquals(null, response.getRedirectedUrl());
		assertEquals("application/json", response.getContentType().split(";")[0]);
		assertEquals("no-store", response.getHeader("Cache-Control"));
		final JsonNode body = CockpitJson.mapper().readTree(response.getContentAsByteArray());
		assertEquals("UNAUTHENTICATED", body.get("code").asText());
		assertEquals(response.getHeader("X-Correlation-Id"), body.get("correlationId").asText());
		assertFalse(response.getContentAsString().contains("login.jsp"));
	}

	@Test
	public void aRequestTheChainServesIsLeftAlone() throws Exception
	{
		final MockHttpServletResponse response = new MockHttpServletResponse();
		final MockFilterChain chain = new MockFilterChain()
		{
			@Override
			public void doFilter(final jakarta.servlet.ServletRequest request, final jakarta.servlet.ServletResponse res)
					throws IOException
			{
				res.getWriter().write("ok");
			}
		};

		filter.doFilter(new MockHttpServletRequest("GET", "/adyencockpit/api/bootstrap"), response, chain);

		assertEquals(200, response.getStatus());
		assertTrue(response.getContentAsString().equals("ok"));
	}
}
