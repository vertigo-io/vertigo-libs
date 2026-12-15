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
package io.vertigo.vega.plugins.webservice.handler;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import io.vertigo.account.security.UserSession;
import io.vertigo.account.security.VSecurityManager;
import io.vertigo.core.daemon.DaemonManager;
import io.vertigo.vega.impl.webservice.WebServiceHandlerPlugin;
import io.vertigo.vega.webservice.data.user.TestUserSession;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Rate limiting of the web services : counted by session for an authenticated user, else by address of the client, an IPv6 address by its /64 prefix.
 */
public final class RateLimitingWebServiceHandlerPluginTest {
	private final Map<String, String> headers = new HashMap<>();

	@Test
	public void testIpv6AddressesOfSamePrefixShareACounter() throws Exception {
		final RateLimitingWebServiceHandlerPlugin rateLimitingPlugin = new RateLimitingWebServiceHandlerPlugin(stub(VSecurityManager.class), stub(DaemonManager.class),
				Optional.empty(), Optional.empty());
		assertEquals("149", handle(rateLimitingPlugin, "2001:db8:1:2::5"));
		assertEquals("148", handle(rateLimitingPlugin, "2001:db8:1:2:aaaa:bbbb:cccc:dddd")); //same /64 : same counter
		assertEquals("149", handle(rateLimitingPlugin, "2001:db8:1:3::5")); //another /64 : its own counter
		assertEquals("149", handle(rateLimitingPlugin, "203.0.113.5")); //an IPv4 address by itself
		assertEquals("149", handle(rateLimitingPlugin, "203.0.113.6"));
	}

	@Test
	public void testAuthenticatedUserHasItsOwnCounter() throws Exception {
		final UserSession anonymousSession = new TestUserSession();
		final UserSession userSession = new TestUserSession();
		userSession.authenticate();
		final UserSession otherUserSession = new TestUserSession();
		otherUserSession.authenticate();
		final UserSession[] currentSession = { anonymousSession };
		final VSecurityManager securityManager = (VSecurityManager) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] { VSecurityManager.class },
				(proxy, method, args) -> "getCurrentUserSession".equals(method.getName()) ? Optional.of(currentSession[0]) : null);
		final RateLimitingWebServiceHandlerPlugin rateLimitingPlugin = new RateLimitingWebServiceHandlerPlugin(securityManager, stub(DaemonManager.class),
				Optional.empty(), Optional.empty());
		assertEquals("149", handle(rateLimitingPlugin, "203.0.113.5")); //not authenticated (the login) : counted by address
		currentSession[0] = userSession;
		assertEquals("149", handle(rateLimitingPlugin, "203.0.113.5")); //authenticated : its own counter, not the one of its address
		assertEquals("148", handle(rateLimitingPlugin, "203.0.113.5"));
		currentSession[0] = otherUserSession;
		assertEquals("149", handle(rateLimitingPlugin, "203.0.113.5")); //another user behind the same address : its own counter
		currentSession[0] = new TestUserSession();
		assertEquals("148", handle(rateLimitingPlugin, "203.0.113.5")); //another anonymous session : the counter of the address
	}

	/** @return the remaining requests of the client */
	private String handle(final RateLimitingWebServiceHandlerPlugin rateLimitingPlugin, final String remoteAddr) throws Exception {
		final HttpServletRequest request = (HttpServletRequest) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] { HttpServletRequest.class },
				(proxy, method, args) -> "getRemoteAddr".equals(method.getName()) ? remoteAddr : null);
		final HttpServletResponse response = (HttpServletResponse) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] { HttpServletResponse.class },
				(proxy, method, args) -> {
					if ("addHeader".equals(method.getName())) {
						headers.put((String) args[0], (String) args[1]);
					}
					return null;
				});
		final WebServiceContext webServiceContext = (WebServiceContext) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] { WebServiceContext.class },
				(proxy, method, args) -> switch (method.getName()) {
					case "getRequest" -> request;
					case "getResponse" -> response;
					default -> null;
				});
		//the next handler of the chain gives the result
		final WebServiceHandlerPlugin resultHandler = (WebServiceHandlerPlugin) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] { WebServiceHandlerPlugin.class },
				(proxy, method, args) -> switch (method.getName()) {
					case "accept" -> true;
					case "getStackIndex" -> 0;
					default -> "ok";
				});
		rateLimitingPlugin.handle(request, response, new WebServiceCallContext(webServiceContext, null), new HandlerChain(List.of(resultHandler)));
		return headers.get("X-Rate-Limit-Remaining");
	}

	/** A stub returning an empty Optional (no user session), else null. */
	private static <T> T stub(final Class<T> type) {
		return type.cast(Proxy.newProxyInstance(RateLimitingWebServiceHandlerPluginTest.class.getClassLoader(), new Class<?>[] { type },
				(proxy, method, args) -> method.getReturnType() == Optional.class ? Optional.empty() : null));
	}
}
