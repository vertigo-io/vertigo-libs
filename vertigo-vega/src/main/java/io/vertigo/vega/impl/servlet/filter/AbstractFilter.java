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

import java.io.IOException;
import java.io.Serializable;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.vertigo.core.lang.Assertion;
import io.vertigo.core.node.Node;
import io.vertigo.core.param.ParamEnvUtil;
import io.vertigo.core.param.ParamManager;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.FilterConfig;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * @author npiedeloup
 */
public abstract class AbstractFilter implements Filter {

	private static final Pattern EXCLUDE_1_PATTERN = Pattern.compile("\\.");
	private static final Pattern EXCLUDE_2_PATTERN = Pattern.compile("\\*([^;])");
	private static final Pattern EXCLUDE_3_PATTERN = Pattern.compile("\\*(;|$)");
	private static final Pattern EXCLUDE_4_PATTERN = Pattern.compile(";");

	/** Filter parameter name for exclude some url. */
	protected static final String EXCLUDE_PATTERN_PARAM_NAME = "url-exclude-pattern";
	protected static final String INCLUDE_PATTERN_PARAM_NAME = "url-include-pattern";

	/** Error message of an url with a '.' or '..' path segment. */
	private static final String DOT_SEGMENT_ERROR = "Invalid url : the path segments '.' and '..' are not allowed";

	protected static final Set<String> DEFAULT_RESERVED_PARAM_NAME = new HashSet<>(Arrays.asList(EXCLUDE_PATTERN_PARAM_NAME, INCLUDE_PATTERN_PARAM_NAME));

	private FilterConfig config;
	private Optional<Pattern> patternExcludeOpt;
	private Optional<Pattern> patternIncludeOpt;

	/** {@inheritDoc} */
	@Override
	public final void init(final FilterConfig filterConfig) {
		config = filterConfig;
		//includePattern is useful to restrict filter with pattern, webapp url-pattern is not limited, and use on baseRequest only (not wrapped request)
		patternIncludeOpt = parsePattern(config.getInitParameter(INCLUDE_PATTERN_PARAM_NAME)); //empty pattern means all url are included
		patternExcludeOpt = parsePattern(config.getInitParameter(EXCLUDE_PATTERN_PARAM_NAME)); //exclude pattern override include pattern
		doInit();
	}

	/** {@inheritDoc} */
	@Override
	public final void doFilter(final ServletRequest req, final ServletResponse res, final FilterChain chain) throws IOException, ServletException {
		if (req instanceof final HttpServletRequest httpRequest && refuseDotSegment(httpRequest, (HttpServletResponse) res)) {
			return;
		}
		if (patternIncludeOpt.isPresent() && !isUrlMatch(req, patternIncludeOpt) || isUrlMatch(req, patternExcludeOpt)) {
			chain.doFilter(req, res);
			return;
		}
		doMyFilter(req, res, chain);
	}

	/**
	 * @param urlExcludePattern Chaine d'exclusion du filtre à traduire en regExp.
	 * @return Pattern compilé
	 */
	protected static final Optional<Pattern> parsePattern(final String urlExcludePattern) {
		if (urlExcludePattern != null) {
			String urlExcludePatternParamNormalized = EXCLUDE_1_PATTERN.matcher(urlExcludePattern).replaceAll("\\\\."); // . devient \\. (pour matcher un .)
			urlExcludePatternParamNormalized = EXCLUDE_2_PATTERN.matcher(urlExcludePatternParamNormalized).replaceAll("[^\\/]*$1"); //* en milieu de pattern devient tous char sauf /
			urlExcludePatternParamNormalized = EXCLUDE_3_PATTERN.matcher(urlExcludePatternParamNormalized).replaceAll(".*$1"); //* en fin de pattern devient tous char
			urlExcludePatternParamNormalized = EXCLUDE_4_PATTERN.matcher(urlExcludePatternParamNormalized).replaceAll(")|(^"); //; devient un OR
			urlExcludePatternParamNormalized = "(^" + urlExcludePatternParamNormalized + ")";
			return Optional.of(Pattern.compile(urlExcludePatternParamNormalized));
		}
		return Optional.empty();
	}

	/**
	 * Test si l'url correspond au pattern.
	 *
	 * @param req Request
	 * @param pattern Pattern de test
	 * @return si l'url match le pattern, ou false si pas de pattern ou si pas httprequest.
	 */
	protected static final boolean isUrlMatch(final ServletRequest req, final Optional<Pattern> pattern) {
		if (pattern.isPresent() && req instanceof final HttpServletRequest httpRequest) {
			return isUrlMatch(getPathInApplication(httpRequest), pattern.get());
		}
		return false;
	}

	/**
	 * A request with a '.' or '..' path segment is refused : the error 400 is sent.
	 *
	 * @param request the request
	 * @param response the response
	 * @return if the request is refused
	 * @throws IOException if the error can't be sent
	 */
	private static boolean refuseDotSegment(final HttpServletRequest request, final HttpServletResponse response) throws IOException {
		if (hasDotSegment(request.getRequestURI())) {
			response.sendError(HttpServletResponse.SC_BAD_REQUEST, DOT_SEGMENT_ERROR);
			return true;
		}
		return false;
	}

	/**
	 * A '.' or '..' path segment (even encoded as %2e, or followed by ;params) : a browser never sends it, it is refused.
	 *
	 * @param requestUri the raw request uri
	 * @return if the uri has a '.' or '..' path segment
	 */
	static boolean hasDotSegment(final String requestUri) {
		Assertion.check().isNotNull(requestUri);
		//---
		int segmentStart = 0;
		for (int i = 0; i <= requestUri.length(); i++) {
			if (i == requestUri.length() || requestUri.charAt(i) == '/') {
				if (isDotSegment(requestUri, segmentStart, i)) {
					return true;
				}
				segmentStart = i + 1;
			}
		}
		return false;
	}

	private static boolean isDotSegment(final String uri, final int start, final int end) {
		int dots = 0;
		int i = start;
		while (i < end && uri.charAt(i) != ';') {
			if (uri.charAt(i) == '.') {
				i++;
			} else if (uri.startsWith("%2e", i) || uri.startsWith("%2E", i)) {
				i += 3;
			} else {
				return false;
			}
			dots++;
		}
		return dots == 1 || dots == 2;
	}

	/**
	 * @param httpRequest Request
	 * @return the path of the request in the application (without context), as resolved by the servlet container :
	 * decoded, normalized, without path parameters (as ;jsessionid)
	 */
	protected static final String getPathInApplication(final HttpServletRequest httpRequest) {
		final String pathInfo = httpRequest.getPathInfo();
		return (pathInfo == null) ? httpRequest.getServletPath() : (httpRequest.getServletPath() + pathInfo);
	}

	/**
	 * Test si le chemin de la request dans l'application correspond au pattern.
	 *
	 * @param path chemin de la request dans l'application (hors domain et context)
	 * @param pattern Pattern de test
	 * @return si le chemin match le pattern
	 */
	protected static final boolean isUrlMatch(final String path, final Pattern pattern) {
		final Matcher matcher = pattern.matcher(path);
		return matcher.matches();
	}

	protected final FilterConfig getFilterConfig() {
		return config;
	}

	protected final <P extends Serializable> P parseParam(final String paramName, final Class<P> paramClass, final P defaultValue) {
		final String paramStrValue = config.getInitParameter(paramName);
		if (paramStrValue != null) {
			final var param = ParamEnvUtil.getParam(paramName, paramStrValue, Optional.of(Node.getNode().getComponentSpace().resolve(ParamManager.class)));
			if (param.isPresent()) {
				if (Long.class.equals(paramClass)) {
					return (P) Long.valueOf(param.get().getValueAsLong());
				}
				if (Integer.class.equals(paramClass)) {
					return (P) Integer.valueOf(param.get().getValueAsInt());
				}
				if (Double.class.equals(paramClass)) {
					return (P) Double.valueOf(paramStrValue);
				}
				if (Boolean.class.equals(paramClass)) {
					return (P) Boolean.valueOf(param.get().getValueAsBoolean());
				}
				if (String.class.equals(paramClass)) {
					return (P) param.get().getValueAsString();
				}
				throw new IllegalArgumentException("Support Long, Integer, Double, Boolean and String parameters (not : " + paramClass.getSimpleName() + ")");
			}
		}
		return defaultValue;
	}

	protected abstract void doInit();

	protected abstract void doMyFilter(ServletRequest req, ServletResponse res, FilterChain chain) throws IOException, ServletException;

	/** {@inheritDoc} */
	@Override
	public final void destroy() {
		config = null;
	}
}
