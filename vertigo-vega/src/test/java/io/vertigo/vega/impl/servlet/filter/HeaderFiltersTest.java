/*
 * vertigo - application development platform
 *
 * Copyright (C) 2013-2026, Vertigo.io, team@vertigo.io
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.vertigo.vega.impl.servlet.filter;

import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterConfig;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * The headers of CacheControlFilter and HeaderControlFilter are set on the response.
 */
public final class HeaderFiltersTest {

	/** The headers of the request (sent by the browser) don't change the headers set on the response. */
	@Test
	public void testCacheControlWithRequestHeader() throws Exception {
		final Map<String, String> responseHeaders = new HashMap<>();
		doFilter(new CacheControlFilter(), Map.of("Cache-Control", "no-cache, no-store"), responseHeaders);
		Assertions.assertEquals("no-cache, no-store", responseHeaders.get("Cache-Control"));
	}

	/** A Cache-Control already set on the response (by a previous filter) is kept (without force-override). */
	@Test
	public void testCacheControlAlreadySetOnResponse() throws Exception {
		final Map<String, String> responseHeaders = new HashMap<>(Map.of("Cache-Control", "max-age=60"));
		doFilter(new CacheControlFilter(), Map.of("Cache-Control", "no-cache, no-store"), responseHeaders);
		Assertions.assertEquals("max-age=60", responseHeaders.get("Cache-Control"));
	}

	/** The headers of the request don't change the headers set on the response. */
	@Test
	public void testHeaderControlWithRequestHeader() throws Exception {
		final Map<String, String> responseHeaders = new HashMap<>();
		doFilter(new HeaderControlFilter(), Map.of("X-Frame-Options", "DENY"), responseHeaders);
		Assertions.assertEquals("DENY", responseHeaders.get("X-Frame-Options"));
	}

	/** A header already set on the response (by a previous filter) is kept (without force-override). */
	@Test
	public void testHeaderControlAlreadySetOnResponse() throws Exception {
		final Map<String, String> responseHeaders = new HashMap<>(Map.of("X-Frame-Options", "SAMEORIGIN"));
		doFilter(new HeaderControlFilter(), Map.of("X-Frame-Options", "DENY", "Referrer-Policy", "no-referrer"), responseHeaders);
		Assertions.assertEquals("SAMEORIGIN", responseHeaders.get("X-Frame-Options"));
		Assertions.assertEquals("no-referrer", responseHeaders.get("Referrer-Policy"));
	}

	private void doFilter(final Filter filter, final Map<String, String> filterParams, final Map<String, String> responseHeaders) throws Exception {
		filter.init((FilterConfig) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[] { FilterConfig.class },
				(proxy, method, args) -> switch (method.getName()) {
					case "getInitParameterNames" -> Collections.enumeration(filterParams.keySet());
					case "getInitParameter" -> filterParams.get(args[0]);
					default -> null;
				}));
		//the browser sends the same header names (for instance Cache-Control on a reload)
		final Map<String, String> requestHeaders = Map.of("Cache-Control", "max-age=0", "X-Frame-Options", "SAMEORIGIN");
		final HttpServletRequest request = (HttpServletRequest) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[] { HttpServletRequest.class },
				(proxy, method, args) -> switch (method.getName()) {
					case "getMethod" -> "GET";
					case "getHeaderNames" -> Collections.enumeration(requestHeaders.keySet());
					case "getHeader" -> requestHeaders.get(args[0]);
					case "getContextPath" -> "/testFilter";
					case "getServletPath" -> "/";
					case "getPathInfo" -> null;
					case "getRequestURI" -> "/testFilter/page.html";
					default -> null;
				});
		final HttpServletResponse response = (HttpServletResponse) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[] { HttpServletResponse.class },
				(proxy, method, args) -> switch (method.getName()) {
					case "containsHeader" -> responseHeaders.containsKey(args[0]);
					case "setHeader" -> responseHeaders.put((String) args[0], (String) args[1]);
					default -> null;
				});
		filter.doFilter(request, response, (req, res) -> {
			//nothing
		});
	}
}
