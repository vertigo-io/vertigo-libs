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

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;

import io.vertigo.ui.impl.springmvc.controller.AbstractVSpringMvcController;

/**
 * Objects bound by Spring MVC from the request, outside of the view context.
 */
@Controller
@RequestMapping("/requestBindingDemo")
public class RequestBindingDemoController extends AbstractVSpringMvcController {

	/** A search criteria bound from the request. */
	public static final class Criteria {
		private String title;
		private Integer year;

		public String getTitle() {
			return title;
		}

		public void setTitle(final String title) {
			this.title = title;
		}

		public Integer getYear() {
			return year;
		}

		public void setYear(final Integer year) {
			this.year = year;
		}

		@Override
		public String toString() {
			return title + "/" + year;
		}
	}

	/** The fields of allowedCriteria bound from the request. */
	@InitBinder("allowedCriteria")
	public void allowCriteriaFields(final WebDataBinder binder) {
		binder.setAllowedFields("title");
	}

	@GetMapping("/criteria")
	@ResponseBody
	public String criteria(@ModelAttribute("criteria") final Criteria criteria) {
		return criteria.toString();
	}

	@GetMapping("/allowedCriteria")
	@ResponseBody
	public String allowedCriteria(@ModelAttribute("allowedCriteria") final Criteria criteria) {
		return criteria.toString();
	}
}
