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
package io.vertigo.vega.webservice;

import java.util.Optional;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import io.vertigo.account.AccountFeatures;
import io.vertigo.commons.CommonsFeatures;
import io.vertigo.connectors.javalin.JavalinFeatures;
import io.vertigo.core.node.AutoCloseableNode;
import io.vertigo.core.node.config.BootConfig;
import io.vertigo.core.node.config.ModuleConfig;
import io.vertigo.core.node.config.NodeConfig;
import io.vertigo.core.param.Param;
import io.vertigo.core.plugins.resource.classpath.ClassPathResourceResolverPlugin;
import io.vertigo.datamodel.DataModelFeatures;
import io.vertigo.vega.VegaFeatures;
import io.vertigo.vega.plugins.webservice.handler.ApiKeyWebServiceHandlerPlugin;
import io.vertigo.vega.webservice.data.user.TestUserSession;
import io.vertigo.vega.webservice.data.ws.ApiKeyWebServices;

/**
 * A web service with @RequireApiKey needs the api key handler.
 */
public final class RequireApiKeyTest {

	@Test
	public void testApiKeyNotEmpty() {
		Assertions.assertThrows(IllegalArgumentException.class, () -> new ApiKeyWebServiceHandlerPlugin("", Optional.empty()));
		Assertions.assertThrows(IllegalArgumentException.class, () -> new ApiKeyWebServiceHandlerPlugin(" ", Optional.empty()));
	}

	@Test
	public void testRequireApiKeyNeedsTheApiKeyHandler() {
		final NodeConfig nodeConfig = NodeConfig.builder()
				.withBoot(BootConfig.builder()
						.withLocales("fr")
						.addPlugin(ClassPathResourceResolverPlugin.class)
						.build())
				.addModule(new JavalinFeatures().withStandalone().build())
				.addModule(new CommonsFeatures().build())
				.addModule(new DataModelFeatures().build())
				.addModule(new AccountFeatures()
						.withSecurity(Param.of("userSessionClassName", TestUserSession.class.getName()))
						.build())
				.addModule(new VegaFeatures()
						.withWebServices()
						.withJavalinWebServerPlugin()
						.build())
				.addModule(ModuleConfig.builder("ws")
						.addComponent(ApiKeyWebServices.class)
						.build())
				.build();
		final Exception exception = Assertions.assertThrows(Exception.class, () -> new AutoCloseableNode(nodeConfig).close());
		Assertions.assertTrue(containsMessage(exception, "RequireApiKey"), exception.toString());
	}

	private static boolean containsMessage(final Throwable throwable, final String text) {
		for (Throwable cause = throwable; cause != null; cause = cause.getCause()) {
			if (cause.getMessage() != null && cause.getMessage().contains(text)) {
				return true;
			}
		}
		return false;
	}
}
