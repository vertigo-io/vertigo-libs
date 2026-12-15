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

import java.util.Optional;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import io.vertigo.core.lang.Assertion;
import io.vertigo.ui.core.ViewContext;
import io.vertigo.ui.impl.springmvc.controller.AbstractVSpringMvcController;

/**
 * A page with a Roboto text, a Material icon and a Font Awesome icon : the fonts of the embedded CDN, in the head.html
 * default versions or in the versions given (robotoVersion, fontAwesomeVersion).
 */
@Controller
@RequestMapping("/fontsDemo")
public class FontsDemoController extends AbstractVSpringMvcController {

	@GetMapping("/")
	public void initContext(final ViewContext viewContext, final Model model,
			@RequestParam("robotoVersion") final Optional<String> robotoVersion,
			@RequestParam("fontAwesomeVersion") final Optional<String> fontAwesomeVersion) {
		robotoVersion.ifPresent(version -> model.addAttribute("robotoVersion", checkVersion(version)));
		fontAwesomeVersion.ifPresent(version -> model.addAttribute("fontAwesomeVersion", checkVersion(version)));
	}

	private static String checkVersion(final String version) {
		Assertion.check().isTrue(version.matches("[0-9.]+"), "A version is made of digits and dots : {0}", version);
		//---
		return version;
	}
}
