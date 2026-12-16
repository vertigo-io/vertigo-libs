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
package io.vertigo.ui.impl.thymeleaf.components;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.thymeleaf.IEngineConfiguration;
import org.thymeleaf.context.Context;
import org.thymeleaf.dialect.AbstractProcessorDialect;
import org.thymeleaf.processor.IProcessor;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.AbstractConfigurableTemplateResolver;
import org.thymeleaf.templateresolver.StringTemplateResolver;
import org.thymeleaf.templateresource.ITemplateResource;
import org.thymeleaf.templateresource.StringTemplateResource;

import io.vertigo.ui.impl.thymeleaf.VUiPreDialect;

/**
 * The slot given to a component : present or not (th:if, th:unless, vu:authz), its other attributes evaluated where it is inserted.
 * The component shows a container only when its slot is present (as actions_slot != null).
 */
class NamedComponentSlotTest {
	private static final Map<String, String> COMPONENTS = Map.of(
			"panel.html", "<div th:fragment=\"panel(actions_slot)\"><i th:if=\"${actions_slot != null}\" vu:slot=\"actions_slot\"></i></div>");
	private static final String EMPTY_PANEL = "<div></div>";
	private static final String PANEL_WITH_ACTION = "<div><i><b>Action</b></i></div>";

	private static String render(final String slotAttributes, final boolean authzDevMode) {
		final var engine = new SpringTemplateEngine(); // SpEL, as vertigo-ui
		final var componentResolver = new AbstractConfigurableTemplateResolver() {
			@Override
			protected ITemplateResource computeTemplateResource(final IEngineConfiguration configuration, final String ownerTemplate, final String template,
					final String resourceName, final String characterEncoding, final Map<String, Object> templateResolutionAttributes) {
				return new StringTemplateResource(COMPONENTS.get(template));
			}
		};
		componentResolver.setResolvablePatterns(COMPONENTS.keySet());
		componentResolver.setOrder(1);
		final var pageResolver = new StringTemplateResolver();
		pageResolver.setOrder(2);
		engine.addTemplateResolver(componentResolver);
		engine.addTemplateResolver(pageResolver);
		engine.addDialect("vu", new VUiPreDialect()); // as VSpringWebConfig
		final var panel = new NamedComponentDefinition("panel", "panel.html", Optional.of("actions_slot"), "panel");
		engine.addDialect(new AbstractProcessorDialect("test", "vu", 2000) { // as VUiStandardDialect : after the th: standard dialect (1000)
			@Override
			public Set<IProcessor> getProcessors(final String dialectPrefix) {
				return Set.of(new NamedComponentElementProcessor(dialectPrefix, panel), new SlotAttributeTagProcessor(dialectPrefix),
						new AuthzAttributeTagProcessor(dialectPrefix));
			}
		});
		final var context = new Context();
		context.setVariable("label", "Action");
		if (authzDevMode) {
			context.setVariable(AuthzAttributeTagProcessor.AUTHZ_DEV_MODE_NAME, true);
		}
		return engine.process("<vu:panel><vu:slot name=\"actions_slot\"" + slotAttributes + "><b th:text=\"${label}\"></b></vu:slot></vu:panel>", context);
	}

	private static String render(final String slotAttributes) {
		return render(slotAttributes, false);
	}

	@Test
	void testSlotPresent() {
		assertEquals(PANEL_WITH_ACTION, render(""));
	}

	@Test
	void testSlotIf() {
		assertEquals(PANEL_WITH_ACTION, render(" th:if=\"${true}\""));
		assertEquals(EMPTY_PANEL, render(" th:if=\"${false}\""));
	}

	@Test
	void testSlotUnless() {
		assertEquals(PANEL_WITH_ACTION, render(" th:unless=\"${false}\""));
		assertEquals(EMPTY_PANEL, render(" th:unless=\"${true}\""));
	}

	@Test
	void testSlotAuthz() {
		assertEquals(PANEL_WITH_ACTION, render(" vu:authz=\"${true}\""));
		assertEquals(EMPTY_PANEL, render(" vu:authz=\"${false}\""));
		// the authz dev mode keeps the slot
		assertEquals(PANEL_WITH_ACTION, render(" vu:authz=\"${false}\"", true));
		// with th:if
		assertEquals(EMPTY_PANEL, render(" th:if=\"${false}\" vu:authz=\"${true}\""));
		assertEquals(EMPTY_PANEL, render(" th:if=\"${true}\" vu:authz=\"${false}\""));
	}

	@Test
	void testSlotOtherAttributesEvaluatedWhereInserted() {
		assertEquals("<div><i><b>Other action</b></i></div>", render(" th:with=\"label='Other action'\""));
		// an attribute written for the browser has no tag to go to : not written, as before
		assertEquals(PANEL_WITH_ACTION, render(" class=\"actions\""));
	}
}
