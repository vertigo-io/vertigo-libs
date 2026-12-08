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
package io.vertigo.ui;

import java.net.CookieManager;
import java.net.HttpCookie;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Assertions;

import io.vertigo.commons.codec.CodecManager;
import io.vertigo.commons.transaction.VTransactionManager;
import io.vertigo.core.node.Node;
import io.vertigo.datastore.kvstore.KVStoreManager;
import io.vertigo.ui.core.ViewContextMap;
import io.vertigo.ui.impl.springmvc.controller.AbstractVSpringMvcController;

/**
 * Http helpers of the tests posting forms to the test webapp : a client with its session, the CTX of a page,
 * and the server side context stored for a CTX (same JVM as the webapp).
 */
final class ViewContextHttpTestSupport {

	private final String baseUrl;
	private final CookieManager cookieManager = new CookieManager();
	private final HttpClient httpClient;

	ViewContextHttpTestSupport(final String baseUrl) {
		this.baseUrl = baseUrl;
		httpClient = HttpClient.newBuilder()
				.cookieHandler(cookieManager)
				.followRedirects(HttpClient.Redirect.NORMAL)
				.build();
	}

	HttpResponse<String> get(final String path) throws Exception {
		return httpClient.send(HttpRequest.newBuilder(URI.create(baseUrl + path)).GET().build(), HttpResponse.BodyHandlers.ofString());
	}

	/** @return the id of the http session of this client (its session cookie) */
	String sessionId() {
		return cookieManager.getCookieStore().getCookies().stream()
				.filter(cookie -> "JSESSIONID".equals(cookie.getName()))
				.map(HttpCookie::getValue)
				.findFirst()
				.orElseThrow();
	}

	/** Sends a GET with the given session id, from another client (no cookie of this one). */
	HttpResponse<String> getWithSessionId(final String path, final String sessionId) throws Exception {
		return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create(baseUrl + path)).header("Cookie", "JSESSIONID=" + sessionId).GET().build(),
				HttpResponse.BodyHandlers.ofString());
	}

	/** Sends a PATCH with its parameters in the query string (the servlet container reads a form body only for a POST). */
	HttpResponse<String> patch(final String path, final Map<String, String> params) throws Exception {
		final String query = params.entrySet().stream()
				.map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
				.collect(Collectors.joining("&"));
		return httpClient.send(HttpRequest.newBuilder(URI.create(baseUrl + path + "?" + query))
				.method("PATCH", HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString());
	}

	HttpResponse<String> post(final String path, final Map<String, String> params) throws Exception {
		return post(path, List.copyOf(params.entrySet()));
	}

	/** Posts a form whose parameters may repeat a name (multiple values field). */
	HttpResponse<String> post(final String path, final List<Map.Entry<String, String>> params) throws Exception {
		final String form = params.stream()
				.map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
				.collect(Collectors.joining("&"));
		return httpClient.send(HttpRequest.newBuilder(URI.create(baseUrl + path))
				.header("Content-Type", "application/x-www-form-urlencoded")
				.POST(HttpRequest.BodyPublishers.ofString(form)).build(), HttpResponse.BodyHandlers.ofString());
	}

	/** Posts a file as a multipart form part, as the file upload component does. */
	HttpResponse<String> postFile(final String path, final String partName, final String fileName, final byte[] content) throws Exception {
		final String boundary = "----VertigoTestBoundary" + System.nanoTime();
		final byte[] head = ("--" + boundary + "\r\n"
				+ "Content-Disposition: form-data; name=\"" + partName + "\"; filename=\"" + fileName + "\"\r\n"
				+ "Content-Type: text/plain\r\n\r\n").getBytes(StandardCharsets.UTF_8);
		final byte[] tail = ("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8);
		final byte[] body = new byte[head.length + content.length + tail.length];
		System.arraycopy(head, 0, body, 0, head.length);
		System.arraycopy(content, 0, body, head.length, content.length);
		System.arraycopy(tail, 0, body, head.length + content.length, tail.length);
		return httpClient.send(HttpRequest.newBuilder(URI.create(baseUrl + path))
				.header("Content-Type", "multipart/form-data; boundary=" + boundary)
				.POST(HttpRequest.BodyPublishers.ofByteArray(body)).build(), HttpResponse.BodyHandlers.ofString());
	}

	/**
	 * @param html the page
	 * @param path the json keys to follow in the page data (an object, then its field), the last one being a list of files
	 * @return the protected references of the files of this list, as the page received them
	 */
	static List<String> extractFileReferences(final String html, final String... path) {
		int index = 0;
		for (final String key : path) {
			index = html.indexOf(key + ":", index);
			Assertions.assertTrue(index >= 0, "no " + key + " in the page");
		}
		final int start = html.indexOf('[', index);
		final int end = html.indexOf(']', start);
		final var matcher = Pattern.compile("\"([^\"]+)\"").matcher(html.substring(start, end));
		final List<String> references = new ArrayList<>();
		while (matcher.find()) {
			references.add(matcher.group(1));
		}
		return references;
	}

	static String extractCtx(final String html) {
		final var matcher = Pattern.compile("\"CTX\"\\s*:\\s*\"([^\"]+)\"").matcher(html);
		Assertions.assertTrue(matcher.find(), "no CTX in the page");
		return matcher.group(1);
	}

	/** @return the server side context stored for this CTX (as the controller stores it : bound to the session) */
	Optional<ViewContextMap> readStoredContext(final String ctx) {
		final var codecManager = Node.getNode().getComponentSpace().resolve(CodecManager.class);
		final var kvStoreManager = Node.getNode().getComponentSpace().resolve(KVStoreManager.class);
		final var transactionManager = Node.getNode().getComponentSpace().resolve(VTransactionManager.class);
		final String ctxUid = ctx.substring(ctx.indexOf('$') + 1);
		final String storedCtxId = cookieManager.getCookieStore().getCookies().stream()
				.filter(cookie -> "JSESSIONID".equals(cookie.getName()))
				.map(HttpCookie::getValue)
				.map(sessionId -> sessionId.replaceFirst("\\..*$", "")) //jetty adds the node name to the session cookie
				.map(sessionId -> codecManager.getBase64Codec().encode(codecManager.getSha256Encoder().encode(sessionId.getBytes(StandardCharsets.UTF_8))))
				.map(sessionHash -> ctxUid + "-" + sessionHash)
				.findFirst()
				.orElse(ctxUid);
		try (var transaction = transactionManager.createCurrentTransaction()) {
			return kvStoreManager.find(AbstractVSpringMvcController.CONTEXT_COLLECTION_NAME, storedCtxId, ViewContextMap.class);
		}
	}
}
