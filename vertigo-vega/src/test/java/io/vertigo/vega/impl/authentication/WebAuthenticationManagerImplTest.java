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
package io.vertigo.vega.impl.authentication;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

public final class WebAuthenticationManagerImplTest {

	/** The redirect url after login is kept when it is a path of the application. */
	@Test
	public void testLocalRedirectUrl() {
		for (final String redirectUrl : new String[] { "/", "/home", "/a/b?x=1" }) {
			Assertions.assertEquals(redirectUrl, WebAuthenticationManagerImpl.toLocalRedirectUrl(redirectUrl));
		}
	}

	/** An empty redirect url, or a value that is not a path of the application, gives the root of the application. */
	@Test
	public void testOtherRedirectUrlGivesRoot() {
		Assertions.assertEquals("", WebAuthenticationManagerImpl.toLocalRedirectUrl(""));
		Assertions.assertEquals("", WebAuthenticationManagerImpl.toLocalRedirectUrl("home"));
	}
}
