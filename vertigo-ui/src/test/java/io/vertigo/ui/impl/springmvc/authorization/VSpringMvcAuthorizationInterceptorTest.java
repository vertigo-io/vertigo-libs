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
package io.vertigo.ui.impl.springmvc.authorization;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;
import org.springframework.web.method.HandlerMethod;

import io.vertigo.account.authorization.annotations.Secured;

/**
 * The @Secured checked for a handler of a controller : the closest one applies, on the method (or the method it overrides),
 * else on the class of the called controller (or its closest parent class), also for a handler inherited from a parent class.
 */
class VSpringMvcAuthorizationInterceptorTest {

	public static class ParentController {
		@Secured("ParentMethod")
		public void securedMethod() {
			//handler
		}

		public void handler() {
			//handler
		}

		@Secured("ParentMethod")
		public void securedInParent() {
			//handler
		}

		@Secured("ParentMethod")
		public void securedInBoth() {
			//handler
		}
	}

	@Secured("ChildClass")
	public static class ChildController extends ParentController {
		@Override
		public void securedInParent() {
			//handler
		}

		@Override
		@Secured("ChildMethod")
		public void securedInBoth() {
			//handler
		}
	}

	@Secured("ParentClass")
	public static class SecuredParentController {
		public void handler() {
			//handler
		}

		public void overridden() {
			//handler
		}
	}

	public static class InheritingController extends SecuredParentController {
		@Override
		public void overridden() {
			//handler
		}
	}

	@Secured("ChildClass")
	public static class SecuredChildController extends SecuredParentController {
		@Override
		public void overridden() {
			//handler
		}
	}

	private static String securedFor(final Object controller, final String methodName) throws NoSuchMethodException {
		final Secured secured = VSpringMvcAuthorizationInterceptor.findSecured(new HandlerMethod(controller, controller.getClass().getMethod(methodName)));
		return secured == null ? null : String.join(",", secured.value());
	}

	@Test
	void testInheritedHandler() throws NoSuchMethodException {
		// method annotated in the parent
		assertEquals("ParentMethod", securedFor(new ChildController(), "securedMethod"));
		// called controller annotated only : its class applies (nothing was checked)
		assertEquals("ChildClass", securedFor(new ChildController(), "handler"));
		// parent class annotated only : inherited
		assertEquals("ParentClass", securedFor(new InheritingController(), "handler"));
		// parent and called controller annotated : the called controller applies (the parent applied)
		assertEquals("ChildClass", securedFor(new SecuredChildController(), "handler"));
		// nothing annotated
		assertNull(securedFor(new ParentController(), "handler"));
	}

	@Test
	void testOverriddenHandler() throws NoSuchMethodException {
		// the method annotation wins over the class one
		assertEquals("ChildMethod", securedFor(new ChildController(), "securedInBoth"));
		assertEquals("ParentMethod", securedFor(new ChildController(), "securedInParent"));
		// no method annotation : the class of the called controller, else its parent class
		assertEquals("ChildClass", securedFor(new SecuredChildController(), "overridden"));
		assertEquals("ParentClass", securedFor(new InheritingController(), "overridden"));
	}
}
