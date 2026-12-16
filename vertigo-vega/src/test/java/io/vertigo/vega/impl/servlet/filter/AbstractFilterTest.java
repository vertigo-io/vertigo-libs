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
import java.util.Optional;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import jakarta.servlet.FilterChain;
import jakarta.servlet.FilterConfig;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * @author npiedeloup
 */
public class AbstractFilterTest {

	/** The patterns are tested on the path of the request in the application, as resolved by the servlet container. */
	@Test
	public final void testMatchOnThePathResolvedByTheContainer() {
		final Optional<Pattern> pattern = AbstractFilter.parsePattern("/myPathMatchTest/*");
		Assertions.assertTrue(pattern.isPresent());

		final HttpServletRequest request = (HttpServletRequest) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[] { HttpServletRequest.class },
				(proxy, method, args) -> switch (method.getName()) {
					case "getContextPath" -> "/testFilter";
					case "getServletPath" -> "/myPathMatchTest";
					case "getPathInfo" -> "/andTheEnd.html";
					case "getRequestURI" -> "/testFilter/other/andTheEnd.html";
					default -> null;
				});
		Assertions.assertEquals("/myPathMatchTest/andTheEnd.html", AbstractFilter.getPathInApplication(request));
		Assertions.assertTrue(AbstractFilter.isUrlMatch(request, pattern));
	}

	/** The url paths with a '.' or '..' segment are refused. */
	@Test
	public final void testDotSegments() {
		for (final String uri : new String[] { "/ctx/a/../b", "/ctx/a/./b", "/ctx/a/.." }) {
			Assertions.assertTrue(AbstractFilter.hasDotSegment(uri), uri);
		}
		for (final String uri : new String[] { "/ctx/", "/ctx/a/b.html", "/ctx/a/.well-known/b", "/ctx/a/b..c", "/ctx/a/...", "/ctx/a/b;v=1.2", "/ctx/static/app.min.js" }) {
			Assertions.assertFalse(AbstractFilter.hasDotSegment(uri), uri);
		}
	}

	@Test
	public final void testDotSegmentsAnsweredByBadRequest() throws Exception {
		final boolean[] chainCalled = { false, false };
		final AbstractFilter filter = new AbstractFilter() {
			@Override
			protected void doInit() {
				//nothing
			}

			@Override
			protected void doMyFilter(final ServletRequest req, final ServletResponse res, final FilterChain chain) {
				chainCalled[0] = true;
			}
		};
		filter.init((FilterConfig) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[] { FilterConfig.class }, (proxy, method, args) -> null));
		final int[] status = { 0 };
		final HttpServletResponse response = (HttpServletResponse) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[] { HttpServletResponse.class },
				(proxy, method, args) -> {
					if ("sendError".equals(method.getName())) {
						status[0] = (Integer) args[0];
					}
					return null;
				});
		final FilterChain chain = (req, res) -> chainCalled[1] = true;

		filter.doFilter(requestOf("/testFilter/a/../b"), response, chain);
		Assertions.assertEquals(HttpServletResponse.SC_BAD_REQUEST, status[0]);
		Assertions.assertFalse(chainCalled[0] || chainCalled[1]);

		filter.doFilter(requestOf("/testFilter/a/1;v=2"), response, chain);
		Assertions.assertTrue(chainCalled[0]);
	}

	private HttpServletRequest requestOf(final String requestUri) {
		return (HttpServletRequest) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[] { HttpServletRequest.class },
				(proxy, method, args) -> switch (method.getName()) {
					case "getContextPath" -> "/testFilter";
					case "getServletPath" -> "/";
					case "getPathInfo" -> null;
					case "getRequestURI" -> requestUri;
					default -> null;
				});
	}

	@Test
	public final void testExactMatch() {
		final Optional<Pattern> pattern = AbstractFilter.parsePattern("/myExactMatchTest.html");
		Assertions.assertTrue(pattern.isPresent());

		final String uri = "/myExactMatchTest.html";
		final boolean result = AbstractFilter.isUrlMatch(uri, pattern.get());
		Assertions.assertTrue(result, uri + " doesn't match " + pattern.get());
	}

	@Test
	public final void testMiddleStar() {
		final Optional<Pattern> pattern = AbstractFilter.parsePattern("/my*MatchTest.html");
		Assertions.assertTrue(pattern.isPresent());

		String uri = "/myNotSeparatedStarMatchTest.html";
		boolean result = AbstractFilter.isUrlMatch(uri, pattern.get());
		Assertions.assertTrue(result, uri + " doesn't match " + pattern.get());

		uri = "/mySeparated/StarMatchTest.html";
		result = AbstractFilter.isUrlMatch(uri, pattern.get());
		Assertions.assertFalse(result, uri + " match " + pattern.get());
	}

	@Test
	public final void testTwoMiddleStar() {
		final Optional<Pattern> pattern = AbstractFilter.parsePattern("/first*Match1Test.html;/other*Match2Test.html");
		Assertions.assertTrue(pattern.isPresent());

		String uri = "/firstNotSeparatedStarMatch1Test.html";
		boolean result = AbstractFilter.isUrlMatch(uri, pattern.get());
		Assertions.assertTrue(result, uri + " doesn't match " + pattern.get());

		uri = "/otherNotSeparatedStarMatch2Test.html";
		result = AbstractFilter.isUrlMatch(uri, pattern.get());
		Assertions.assertTrue(result, uri + " doesn't match " + pattern.get());

		uri = "/firstNotSeparatedStarMatch2Test.html";
		result = AbstractFilter.isUrlMatch(uri, pattern.get());
		Assertions.assertFalse(result, uri + " match " + pattern.get());

		uri = "/otherNotSeparatedStarMatch1Test.html";
		result = AbstractFilter.isUrlMatch(uri, pattern.get());
		Assertions.assertFalse(result, uri + " match " + pattern.get());
	}

	@Test
	public final void testEndStar() {
		final Optional<Pattern> pattern = AbstractFilter.parsePattern("/myEndMatchTest.*");
		Assertions.assertTrue(pattern.isPresent());

		String uri = "/myEndMatchTest.html";
		boolean result = AbstractFilter.isUrlMatch(uri, pattern.get());
		Assertions.assertTrue(result, uri + " doesn't match " + pattern.get());

		uri = "/myEndMatchTest.xhtml";
		result = AbstractFilter.isUrlMatch(uri, pattern.get());
		Assertions.assertTrue(result, uri + " doesn't match " + pattern.get());

		uri = "/myEndMatchTest.do";
		result = AbstractFilter.isUrlMatch(uri, pattern.get());
		Assertions.assertTrue(result, uri + " doesn't match " + pattern.get());

		uri = "/myEndMatchTest.middle/orOtherpath";
		result = AbstractFilter.isUrlMatch(uri, pattern.get());
		Assertions.assertTrue(result, uri + " doesn't match " + pattern.get());
	}

	@Test
	public final void testTwoEndStar() {
		final Optional<Pattern> pattern = AbstractFilter.parsePattern("/myEndMatchTest.*;/myPathMatchTest/*");
		Assertions.assertTrue(pattern.isPresent());

		String uri = "/myEndMatchTest.html";
		boolean result = AbstractFilter.isUrlMatch(uri, pattern.get());
		Assertions.assertTrue(result, uri + " doesn't match " + pattern.get());

		uri = "/myEndMatchTest.do";
		result = AbstractFilter.isUrlMatch(uri, pattern.get());
		Assertions.assertTrue(result, uri + " doesn't match " + pattern.get());

		uri = "/myPathMatchTest/andTheEnd.html";
		result = AbstractFilter.isUrlMatch(uri, pattern.get());
		Assertions.assertTrue(result, uri + " doesn't match " + pattern.get());

		uri = "/myPathMatchTest/otherPath/andAtLast.html";
		result = AbstractFilter.isUrlMatch(uri, pattern.get());
		Assertions.assertTrue(result, uri + " doesn't match " + pattern.get());

		uri = "/myPathMatchTestCompleted/andEndIt.html";
		result = AbstractFilter.isUrlMatch(uri, pattern.get());
		Assertions.assertFalse(result, uri + " match " + pattern.get());

	}

	@Test
	public final void testPathMatch() {
		final Optional<Pattern> pattern = AbstractFilter.parsePattern("/myPathMatchTest*");
		Assertions.assertTrue(pattern.isPresent());

		String uri = "/myPathMatchTest/andTheEnd.html";
		boolean result = AbstractFilter.isUrlMatch(uri, pattern.get());
		Assertions.assertTrue(result, uri + " doesn't match " + pattern.get());

		uri = "/myPathMatchTest/otherPath/andAtLast.html";
		result = AbstractFilter.isUrlMatch(uri, pattern.get());
		Assertions.assertTrue(result, uri + " doesn't match " + pattern.get());

		uri = "/myPathMatchTestCompleted/andEndIt.html";
		result = AbstractFilter.isUrlMatch(uri, pattern.get());
		Assertions.assertTrue(result, uri + " doesn't match " + pattern.get());
	}
}
