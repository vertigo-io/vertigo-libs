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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;

import io.vertigo.account.security.UserSession;
import io.vertigo.account.security.VSecurityManager;
import io.vertigo.vega.impl.webservice.WebServiceHandlerPlugin;
import io.vertigo.vega.webservice.data.user.TestUserSession;
import io.vertigo.vega.webservice.exception.TooManyRequestException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

/**
 * Session of a request refused by the rate limiting : not kept when this request created it.
 */
public final class SessionWebServiceHandlerPluginTest {

	@Test
	public void testNewSessionOfARefusedRequestNotKept() {
		//a request without session cookie
		assertTrue(handleRefusedRequest(true, new TestUserSession()));
	}

	@Test
	public void testExistingSessionOfARefusedRequestKept() {
		//a request of an authenticated user over the limit
		final UserSession userSession = new TestUserSession();
		userSession.authenticate();
		assertFalse(handleRefusedRequest(false, userSession));
	}

	/** @return if the session was invalidated */
	private static boolean handleRefusedRequest(final boolean newSession, final UserSession userSession) {
		final AtomicBoolean invalidated = new AtomicBoolean();
		final HttpSession session = proxy(HttpSession.class, (proxy, method, args) -> switch (method.getName()) {
			case "isNew" -> newSession;
			case "getAttribute" -> userSession;
			case "invalidate" -> {
				invalidated.set(true);
				yield null;
			}
			default -> null;
		});
		final HttpServletRequest request = proxy(HttpServletRequest.class, (proxy, method, args) -> "getSession".equals(method.getName()) ? session : null);
		final HttpServletResponse response = proxy(HttpServletResponse.class, (proxy, method, args) -> null);
		final WebServiceContext webServiceContext = proxy(WebServiceContext.class, (proxy, method, args) -> switch (method.getName()) {
			case "getRequest" -> request;
			case "getResponse" -> response;
			default -> null;
		});
		//the next handler of the chain refuses the request, as the rate limiting does over the limit
		final WebServiceHandlerPlugin rateLimitingHandler = proxy(WebServiceHandlerPlugin.class, (proxy, method, args) -> switch (method.getName()) {
			case "accept" -> true;
			case "getStackIndex" -> RateLimitingWebServiceHandlerPlugin.STACK_INDEX;
			default -> throw new TooManyRequestException("Rate limit exceeded");
		});
		final SessionWebServiceHandlerPlugin sessionPlugin = new SessionWebServiceHandlerPlugin(proxy(VSecurityManager.class, (proxy, method, args) -> null));
		assertThrows(TooManyRequestException.class,
				() -> sessionPlugin.handle(request, response, new WebServiceCallContext(webServiceContext, null), new HandlerChain(List.of(rateLimitingHandler))));
		return invalidated.get();
	}

	private static <T> T proxy(final Class<T> type, final InvocationHandler invocationHandler) {
		return type.cast(Proxy.newProxyInstance(SessionWebServiceHandlerPluginTest.class.getClassLoader(), new Class<?>[] { type }, invocationHandler));
	}
}
