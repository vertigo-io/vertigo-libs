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
package io.vertigo.vega.plugins.authentication.oidc;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Proxy;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.nimbusds.openid.connect.sdk.AuthenticationRequest;

import io.vertigo.account.security.VSecurityManager;
import io.vertigo.connectors.oidc.IOIDCDeploymentConnector;
import io.vertigo.connectors.oidc.OIDCClient;
import io.vertigo.connectors.oidc.OIDCParameters;
import io.vertigo.core.node.AutoCloseableNode;
import io.vertigo.core.node.config.BootConfig;
import io.vertigo.core.node.config.NodeConfig;
import io.vertigo.core.plugins.resource.classpath.ClassPathResourceResolverPlugin;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

/**
 * OIDC login round trip, without OpenID provider : the redirection to the provider, then its callback as a servlet
 * container gives it (a request uri relative to the server, and a query string).
 */
class OIDCWebAuthenticationPluginTest {
	private static final String ISSUER = "https://sso.test/realms/test";

	private static AutoCloseableNode node;

	@TempDir
	static Path tempDir;

	@BeforeAll
	static void setUp() {
		//the OIDC client gets its components from the current node
		node = new AutoCloseableNode(NodeConfig.builder()
				.withBoot(BootConfig.builder()
						.addPlugin(ClassPathResourceResolverPlugin.class)
						.build())
				.build());
	}

	@AfterAll
	static void tearDown() {
		if (node != null) {
			node.close();
		}
	}

	@Test
	void testRequestedUriAfterCallback() throws Exception {
		final var plugin = plugin();
		final var session = session();
		final var location = new String[1];
		final var response = (HttpServletResponse) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] { HttpServletResponse.class },
				(proxy, method, args) -> {
					if ("sendRedirect".equals(method.getName())) {
						location[0] = (String) args[0];
					}
					return null;
				});
		plugin.doRedirectToSso(request("/app/home", "tab=2", session), response);

		final var state = AuthenticationRequest.parse(URI.create(location[0])).getState().getValue();
		assertEquals(Optional.of("/home?tab=2"), plugin.getRequestedUri(request("/app/OIDC/callback", "code=abc&state=" + state, session)));
	}

	private static OIDCWebAuthenticationPlugin plugin() throws Exception {
		final var client = new OIDCClient(new OIDCParameters(
				"myApp", Optional.empty(), ISSUER, Optional.empty(),
				1000, 1000,
				Optional.of(metadataFile()), "RS256", Boolean.FALSE, Boolean.TRUE,
				Optional.empty(), Optional.empty(), Optional.empty(),
				false,
				Optional.empty(), Optional.empty(),
				Optional.empty(), 3128));
		final IOIDCDeploymentConnector connector = () -> client;
		final var securityManager = (VSecurityManager) Proxy.newProxyInstance(OIDCWebAuthenticationPluginTest.class.getClassLoader(), new Class<?>[] { VSecurityManager.class },
				(proxy, method, args) -> "getCurrentUserSession".equals(method.getName()) ? Optional.empty() : null);
		return new OIDCWebAuthenticationPlugin(securityManager, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), List.of(connector));
	}

	/** A GET request on https://app.test/app (the context path of the application), as a servlet container gives it. */
	private static HttpServletRequest request(final String requestUri, final String queryString, final HttpSession session) {
		return (HttpServletRequest) Proxy.newProxyInstance(OIDCWebAuthenticationPluginTest.class.getClassLoader(), new Class<?>[] { HttpServletRequest.class },
				(proxy, method, args) -> switch (method.getName()) {
					case "getMethod" -> "GET";
					case "getScheme" -> "https";
					case "getServerName" -> "app.test";
					case "getServerPort" -> 443;
					case "getContextPath" -> "/app";
					case "getRequestURI" -> requestUri;
					case "getQueryString" -> queryString;
					case "getSession" -> session;
					default -> null;
				});
	}

	private static HttpSession session() {
		final Map<String, Object> attributes = new HashMap<>();
		return (HttpSession) Proxy.newProxyInstance(OIDCWebAuthenticationPluginTest.class.getClassLoader(), new Class<?>[] { HttpSession.class },
				(proxy, method, args) -> switch (method.getName()) {
					case "getAttribute" -> attributes.get(args[0]);
					case "setAttribute" -> attributes.put((String) args[0], args[1]);
					default -> null;
				});
	}

	private static URL metadataFile() throws Exception {
		final var metadata = """
				{
					"issuer": "%1$s",
					"authorization_endpoint": "%1$s/auth",
					"token_endpoint": "%1$s/token",
					"jwks_uri": "%1$s/certs",
					"end_session_endpoint": "%1$s/logout",
					"response_types_supported": ["code"],
					"subject_types_supported": ["public"],
					"id_token_signing_alg_values_supported": ["RS256"]
				}
				""".formatted(ISSUER);
		final var file = tempDir.resolve("openid-configuration.json");
		Files.writeString(file, metadata, StandardCharsets.UTF_8);
		return file.toUri().toURL();
	}
}
