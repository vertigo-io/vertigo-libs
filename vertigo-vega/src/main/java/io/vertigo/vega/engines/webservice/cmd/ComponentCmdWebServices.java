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
package io.vertigo.vega.engines.webservice.cmd;

import java.util.Collection;
import java.util.List;
import java.util.Map;

import javax.inject.Inject;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonParser;

import io.vertigo.core.analytics.AnalyticsManager;
import io.vertigo.core.analytics.health.HealthCheck;
import io.vertigo.core.analytics.health.HealthMeasure;
import io.vertigo.core.analytics.health.HealthStatus;
import io.vertigo.core.lang.Assertion;
import io.vertigo.core.lang.VSystemException;
import io.vertigo.core.node.Node;
import io.vertigo.core.node.definition.Definition;
import io.vertigo.core.node.definition.DefinitionSpace;
import io.vertigo.vega.engines.webservice.json.JsonEngine;
import io.vertigo.vega.webservice.WebServices;
import io.vertigo.vega.webservice.stereotype.AnonymousAccessAllowed;
import io.vertigo.vega.webservice.stereotype.GET;
import io.vertigo.vega.webservice.stereotype.PathParam;
import io.vertigo.vega.webservice.stereotype.SessionLess;

public final class ComponentCmdWebServices implements WebServices {
	private static final Logger LOGGER = LogManager.getLogger(ComponentCmdWebServices.class);
	private static final String HIDDEN_VALUE = "***";
	private static final String NOT_GREEN_MESSAGE = "KO";

	@Inject
	private JsonEngine jsonEngine;

	@Inject
	private AnalyticsManager analyticsManager;

	/**
	 * Healthcheck WebService.
	 * @return the health checks of the node (a check not green has the message KO, its detail is in the logs).
	 */
	@SessionLess
	@AnonymousAccessAllowed
	@GET("/vertigo/healthcheck")
	public List<HealthCheck> healthcheck() {
		return hideNotGreenDetails(analyticsManager.getHealthChecks());
	}

	@GET("/vertigo/components")
	public JsonObject getNodeConfig() {
		return getNodeConfigWithoutParamValues();
	}

	@GET("/vertigo/components/{componentId}")
	public JsonObject getComponentConfig(@PathParam("componentId") final String componentId) {
		Assertion.check().isNotBlank(componentId);
		//-----
		final JsonArray jsonModuleConfigs = doGetModuleConfigs();
		for (int i = 0; i < jsonModuleConfigs.size(); i++) {
			final JsonObject jsonModuleConfig = (JsonObject) jsonModuleConfigs.get(i);
			final JsonArray jsonComponentConfigs = jsonModuleConfig.get("componentConfigs").getAsJsonArray();

			for (int j = 0; j < jsonComponentConfigs.size(); j++) {
				final JsonObject jsonComponentConfig = (JsonObject) jsonComponentConfigs.get(j);
				if (componentId.equalsIgnoreCase(jsonComponentConfig.get("id").getAsString())) {
					return jsonComponentConfig;
				}
			}
		}
		throw new VSystemException("NotFoundException");
	}

	@GET("/vertigo/components/modules")
	public JsonArray getModuleConfigs() {
		return doGetModuleConfigs();
	}

	private JsonArray doGetModuleConfigs() {
		return getNodeConfigWithoutParamValues().get("moduleConfigs").getAsJsonArray();
	}

	/** @return the config of the node, without the values of its params (a password, a key...) */
	private JsonObject getNodeConfigWithoutParamValues() {
		final JsonObject jsonNodeConfig = (JsonObject) JsonParser.parseString(jsonEngine.toJson(Node.getNode().getNodeConfig()));
		hideParamValues(jsonNodeConfig);
		return jsonNodeConfig;
	}

	private static void hideParamValues(final JsonElement jsonElement) {
		if (jsonElement.isJsonArray()) {
			jsonElement.getAsJsonArray().forEach(ComponentCmdWebServices::hideParamValues);
		} else if (jsonElement.isJsonObject()) {
			for (final Map.Entry<String, JsonElement> member : jsonElement.getAsJsonObject().entrySet()) {
				if ("params".equals(member.getKey())) {
					hideValues(member.getValue());
				} else {
					hideParamValues(member.getValue());
				}
			}
		}
	}

	/** Hides the values of params : a list of {name, value} (Param) or a map name -> value (DefinitionProviderConfig). */
	private static void hideValues(final JsonElement jsonParams) {
		if (jsonParams.isJsonArray()) {
			for (final JsonElement jsonParam : jsonParams.getAsJsonArray()) {
				if (jsonParam.isJsonObject() && jsonParam.getAsJsonObject().has("value")) {
					jsonParam.getAsJsonObject().addProperty("value", HIDDEN_VALUE);
				}
			}
		} else if (jsonParams.isJsonObject()) {
			jsonParams.getAsJsonObject().entrySet().forEach(param -> param.setValue(new JsonPrimitive(HIDDEN_VALUE)));
		}
	}

	@GET("/vertigo/components/modules/{moduleName}")
	public JsonObject getModuleConfig(@PathParam("moduleName") final String moduleName) {
		Assertion.check().isNotBlank(moduleName);
		//-----
		final JsonArray jsonModuleConfigs = doGetModuleConfigs();
		for (int i = 0; i < jsonModuleConfigs.size(); i++) {
			final JsonObject jsonModuleConfig = (JsonObject) jsonModuleConfigs.get(i);
			if (moduleName.equalsIgnoreCase(jsonModuleConfig.get("name").getAsString())) {
				return jsonModuleConfig;
			}
		}
		throw new VSystemException("NotFoundException");
	}

	@GET("/vertigo/definitions")
	public DefinitionSpace getDefinitionsSpace() {
		return Node.getNode().getDefinitionSpace();
	}

	@GET("/vertigo/types")
	public Collection<Class<? extends Definition>> getDefinitionTypes() {
		return Node.getNode().getDefinitionSpace().getAllTypes();
	}

	@GET("/vertigo/definitions/types/{definitionType}")
	public String getDefinitionType(@PathParam("definitionType") final String definitionType) {
		for (final Class<? extends Definition> definitionClass : Node.getNode().getDefinitionSpace().getAllTypes()) {
			if (definitionClass.getSimpleName().equals(definitionType)) {
				return jsonEngine.toJson(Node.getNode().getDefinitionSpace().getAll(definitionClass));
			}
		}
		throw new VSystemException("NotFoundException");
	}

	@GET("/vertigo/definitions/{definitionName}")
	public Definition getDefinition(@PathParam("definitionName") final String definitionName) {
		return Node.getNode().getDefinitionSpace().resolve(definitionName, Definition.class);
	}

	/**
	 * A check not green gives the fixed message KO : its detail stays in the logs.
	 * @param healthChecks the health checks of the node
	 * @return the health checks without the detail of the ones not green
	 */
	private static List<HealthCheck> hideNotGreenDetails(final List<HealthCheck> healthChecks) {
		return healthChecks.stream()
				.map(ComponentCmdWebServices::hideNotGreenDetail)
				.toList();
	}

	private static HealthCheck hideNotGreenDetail(final HealthCheck healthCheck) {
		final HealthMeasure healthMeasure = healthCheck.healthMeasure();
		if (healthMeasure.status() == HealthStatus.GREEN) {
			return healthCheck;
		}
		LOGGER.warn("Health check {} of {} is {} : {}", healthCheck.name(), healthCheck.checker(), healthMeasure.status(), healthMeasure.message());
		return new HealthCheck(healthCheck.name(), healthCheck.checker(), healthCheck.module(), healthCheck.feature(), healthCheck.checkInstant(),
				new HealthMeasure(healthMeasure.status(), NOT_GREEN_MESSAGE));
	}
}
