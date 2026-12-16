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
package io.vertigo.ui.data.controllers;

import javax.inject.Inject;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;

import io.vertigo.account.security.VSecurityManager;
import io.vertigo.ui.core.ViewContext;
import io.vertigo.ui.core.ViewContextKey;
import io.vertigo.ui.impl.springmvc.controller.AbstractVSpringMvcController;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Login of the user during a request, renewing the session id : with a redirect, or rendering a page.
 */
@Controller
@RequestMapping("/sessionLogin")
public class SessionLoginController extends AbstractVSpringMvcController {

	private static final ViewContextKey<String> stepKey = ViewContextKey.of("step");

	@Inject
	private VSecurityManager securityManager;

	@GetMapping("/")
	public void initContext(final ViewContext viewContext) {
		viewContext.publishRef(stepKey, "anonymous");
	}

	@PostMapping("/_login")
	public String doLogin(final HttpServletRequest request) {
		login(request);
		return "redirect:/sessionLogin/";
	}

	@PostMapping("/_loginAndStay")
	public void doLoginAndStay(final ViewContext viewContext, final HttpServletRequest request) {
		login(request);
		viewContext.publishRef(stepKey, "logged");
	}

	private void login(final HttpServletRequest request) {
		securityManager.getCurrentUserSession().get().authenticate();
		request.changeSessionId(); //renews the session id at the login
	}

	@PostMapping("/_next")
	public void doNext(final ViewContext viewContext) {
		viewContext.publishRef(stepKey, "next after " + viewContext.getString(stepKey));
	}

	@GetMapping("/_status")
	@ResponseBody
	public String status() {
		return String.valueOf(securityManager.getCurrentUserSession().get().isAuthenticated());
	}
}
