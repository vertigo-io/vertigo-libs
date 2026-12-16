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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.URL;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.config.Configurator;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.Keys;
import org.openqa.selenium.NoSuchElementException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.firefox.FirefoxDriver;
import org.openqa.selenium.firefox.FirefoxOptions;
import org.openqa.selenium.interactions.Actions;
import org.openqa.selenium.remote.RemoteWebDriver;

import io.vertigo.core.node.Node;
import io.vertigo.ui.boot.JettyBoot;
import io.vertigo.ui.boot.JettyBootParams;
import io.vertigo.ui.data.controllers.TextEditorDemoController;
import io.vertigo.ui.data.domain.movies.Movie;
import io.vertigo.ui.data.services.movies.MovieServices;
import io.vertigo.vega.webservice.model.UiObject;

//@Disabled("Disabled because it requires a local Firefox installation and a local Firefox driver installation")
public class TestUi {

	private static final int port = 18080;
	/** A text holding a quote (Saint-Jean-d'Angély) in the urls of the test pages */
	private static final String CITY_IN_URL = "Saint-Jean-d'Ang%C3%A9ly";
	private static final Path THIRD_PARTY = Path.of("src/main/resources/io/vertigo/ui/static/3rdParty");
	/** url(...) of a stylesheet, but a data: url */
	private static final Pattern CSS_URL = Pattern.compile("url\\(['\"]?(?!data:)([^'\")]+)['\"]?\\)");
	/**
	 * Async script : waits for the fonts of the page, loads the sampled ones, and returns the problems found (empty if the
	 * three fonts are rendered).
	 */
	private static final String FONTS_SCRIPT = """
			const done = arguments[arguments.length - 1];
			const samples = [
				{ name: 'Roboto', font: '400 32px Roboto', text: 'Roboto text 0123456789' },
				{ name: 'Material Icons', font: '400 48px "Material Icons"', text: 'home' },
				{ name: 'Font Awesome', font: '900 48px "Font Awesome 6 Free"', text: '\\uf015' }];
			const context = document.createElement('canvas').getContext('2d');
			const measure = (font, text) => { context.font = font; return context.measureText(text).width; };
			const loaded = sample => document.fonts.load(sample.font, sample.text)
				.then(faces => faces.length === 0 ? 'no font face declared' : faces.filter(face => face.status !== 'loaded').map(face => 'font face ' + face.status).join(', '),
					error => 'load failed : ' + error);
			document.fonts.ready.then(() => Promise.all(samples.map(loaded))).then(loads => {
				const problems = [];
				samples.forEach((sample, index) => {
					if (loads[index]) {
						problems.push(sample.name + ' : ' + loads[index]);
					}
					const fallback = sample.font.replace(/(\\d+px) .*/, '$1 monospace');
					if (measure(sample.font + ', monospace', sample.text) === measure(fallback, sample.text)) {
						problems.push(sample.name + ' : rendered with the fallback font');
					}
				});
				document.fonts.forEach(face => {
					if (face.status === 'error') {
						problems.push('font face ' + face.family + ' ' + face.weight + ' ' + face.style + ' in error');
					}
				});
				const fontFamily = (id, pseudoElement) => getComputedStyle(document.getElementById(id), pseudoElement).fontFamily;
				if (!fontFamily('robotoText').includes('Roboto')) {
					problems.push('the text is not in Roboto : ' + fontFamily('robotoText'));
				}
				if (!fontFamily('materialIcon').includes('Material Icons')) {
					problems.push('the Quasar icon is not in Material Icons : ' + fontFamily('materialIcon'));
				}
				if (!fontFamily('fontAwesomeIcon', '::before').includes('Font Awesome 6 Free')) {
					problems.push('the Font Awesome icon is not in Font Awesome 6 Free : ' + fontFamily('fontAwesomeIcon', '::before'));
				}
				done(problems);
			});
			""";
	private static String baseUrl = "http://localhost:" + port;
	private static WebDriver driver;

	@BeforeAll
	public static void setUp() throws Exception {
		// Configure boot.active-flags: skip embeddedES if external ES is available
		final String esHost = System.getenv("ES_HOST");
		if (esHost != null && isPortOpen(esHost, 9200)) {
			System.setProperty("boot.active-flags", "providedEs");
			System.out.println("TestUi: External ES available on " + esHost + ":9200, skipping embeddedES");
		}
		startServer(false);

		/*driver = new JBrowserDriver(Settings.builder()
				.timezone(Timezone.EUROPE_PARIS)
				.headless(true) //use false for debug purpose
				.build());*/
		// Connect to Selenium Grid (CI) or local Firefox (dev)
		final String seleniumHost = System.getenv("SELENIUM_HOST");
		if (seleniumHost != null) {
			System.out.println("TestUi: Using Selenium remote at " + seleniumHost + ":4444");
			driver = new RemoteWebDriver(
					new URL("http://" + seleniumHost + ":4444/wd/hub"),
					new FirefoxOptions());
			// Remote Selenium container can't see our localhost — use Docker network IP
			try {
				InetAddress hostAddress = InetAddress.getLocalHost();
				String hostIp = hostAddress.getHostAddress();
				baseUrl = "http://" + hostIp + ":" + port;
				System.out.println("TestUi: Using baseUrl=" + baseUrl + " for remote Selenium");
			} catch (Exception e) {
				System.out.println("TestUi: Failed to get host IP, keeping localhost");
			}
		} else {
			final FirefoxOptions options = new FirefoxOptions();
			options.addArguments("-headless");
			driver = new FirefoxDriver(options);
		}
		//driver = new HtmlUnitDriver(BrowserVersion.FIREFOX, true);
		Thread.sleep(1000);
	}

	private static boolean isPortOpen(final String host, final int port) {
		try (Socket socket = new Socket()) {
			socket.connect(new InetSocketAddress(host, port), 500);
			return true;
		} catch (final Exception e) {
			return false;
		}
	}

	private static void startServer(final boolean join) throws IOException, Exception {
		// Manually set log levels independently of "normal" test logs
		Configurator.setLevel("sql", Level.INFO);
		Configurator.setLevel("io.vertigo", Level.INFO);

		final var jettyBootParamsBuilder = JettyBootParams.builder("testWebApp/", TestVSpringWebApplicationInitializer.class)
				.withContextPath("/test")
				.noSsl()
				.withPort(port);
		if (!join) {
			jettyBootParamsBuilder.noJoin();
		}
		final var jettyBootParams = jettyBootParamsBuilder.build();

		JettyBoot.startServer(jettyBootParams, context -> {
			final var multipartConfigInjectionHandler = new MultipartConfigInjectionHandler();
			multipartConfigInjectionHandler.setHandler(context);
			return List.of(multipartConfigInjectionHandler);
		});
	}

	@AfterAll
	public static void tearDown() throws Exception {
		if (driver != null) {
			driver.quit();
		}
		JettyBoot.stop();
	}

	public static void main(final String[] args) throws Exception {
		startServer(true);
	}

	@Test
	public void testLoadLoginPage() {
		driver.get(baseUrl + "/test/");
		Assertions.assertEquals(baseUrl + "/test/", driver.getCurrentUrl());
	}

	@Test
	public void testMovies() throws InterruptedException {
		driver.get(baseUrl + "/test/movies/");
		Assertions.assertEquals(baseUrl + "/test/movies/", driver.getCurrentUrl());
		assertEquals("Home", waitElement(By.xpath("/html/body//div[1]//div[3]"), 5000).getText());
	}

	@Test
	public void testMovieDetail() throws InterruptedException {
		driver.get(baseUrl + "/test/movie/1000");
		Assertions.assertEquals(baseUrl + "/test/movie/1000", driver.getCurrentUrl());
		assertEquals("Home", waitElement(By.xpath("/html/body//div[1]//div[3]"), 5000).getText());
	}

	@Test
	public void testMovieDetailEdit() throws InterruptedException {
		driver.get(baseUrl + "/test/movie/1000");
		Assertions.assertEquals(baseUrl + "/test/movie/1000", driver.getCurrentUrl());
		assertEquals("Home", waitElement(By.xpath("/html/body//div[1]//div[3]"), 5000).getText());
		findElement(By.id("editAction")).click();
		Assertions.assertEquals(baseUrl + "/test/movie/_edit", driver.getCurrentUrl());
		assertEquals("Home", waitElement(By.xpath("/html/body//div[1]//div[3]"), 5000).getText());
	}

	@Test
	public void testMovieDetailEditExpired() throws InterruptedException {
		driver.get(baseUrl + "/test/movie/1000");
		Assertions.assertEquals(baseUrl + "/test/movie/1000", driver.getCurrentUrl());
		assertEquals("Home", waitElement(By.xpath("/html/body//div[1]//div[3]"), 5000).getText());
		// Corrupt the CTX hidden input to simulate ViewContext expiration
		final var ctxInput = findElement(By.name("CTX"));
		final var validCtx = ctxInput.getAttribute("value");
		System.out.println("Valid CTX before: " + validCtx);
		// Keep ctxInit (before $) intact so redirect URL can be resolved, but corrupt ctxUid
		((JavascriptExecutor) driver).executeScript(
				"arguments[0].value = arguments[0].value.split('$')[0] + '$expired_uid_corrupted';",
				ctxInput);
		System.out.println("Corrupted CTX: " + ctxInput.getAttribute("value"));
		findElement(By.id("editAction")).click();
		Assertions.assertEquals(baseUrl + "/test/movie/1000", driver.getCurrentUrl());
		assertEquals("Home", waitElement(By.xpath("/html/body//div[1]//div[3]"), 5000).getText());
		assertTrue(driver.getPageSource().contains("Due to technical reasons, your last action has been lost"));
	}

	@Test
	public void testFormFieldIsUpdated() throws Exception {
		final var http = new ViewContextHttpTestSupport(httpBaseUrl());
		final String ctx = openMovieInEditMode(http);
		final HttpResponse<String> response = http.post("/test/movie/_save", Map.of("CTX", ctx, "vContext[movie][title]", "Title updated by the form"));
		assertTrue(response.statusCode() < 400, "status " + response.statusCode());
		assertEquals("Title updated by the form", getMovieServices().get(1000L).getTitle());
	}

	@Test
	public void testFormFieldIsUpdatedByAPatch() throws Exception {
		final var http = new ViewContextHttpTestSupport(httpBaseUrl());
		final String ctx = openMovieInEditMode(http);
		http.patch("/test/movie/_save", Map.of("CTX", ctx, "vContext[movie][title]", "Title updated by a patch"));
		assertEquals("Title updated by a patch", getMovieServices().get(1000L).getTitle());
	}

	@Test
	public void testMultipleValuesFieldIsUpdated() throws Exception {
		final var http = new ViewContextHttpTestSupport(httpBaseUrl());
		final String ctx = openMovieInEditMode(http);
		final HttpResponse<String> response = http.post("/test/movie/_save", List.of(
				Map.entry("CTX", ctx),
				Map.entry("vContext[movie][tags]", "1001"),
				Map.entry("vContext[movie][tags]", "1002")));
		assertTrue(response.statusCode() < 400, "status " + response.statusCode());
		assertEquals("1001;1002", getMovieServices().get(1000L).getTags());
	}

	@Test
	public void testFieldNotInTheFormIsNotUpdated() throws Exception {
		final String initialRated = getMovieServices().get(1000L).getRated();
		final var http = new ViewContextHttpTestSupport(httpBaseUrl());
		final String ctx = openMovieInEditMode(http);
		http.post("/test/movie/_save", Map.of("CTX", ctx, "vContext[movie][rated]", "NC-17"));
		assertEquals(initialRated, getMovieServices().get(1000L).getRated());
	}

	@Test
	public void testSessionIdRenewedAtTheLogin() throws Exception {
		final var http = new ViewContextHttpTestSupport(httpBaseUrl());
		final String ctx = ViewContextHttpTestSupport.extractCtx(http.get("/test/sessionLogin/").body());
		final String anonymousSessionId = http.sessionId();

		final HttpResponse<String> response = http.post("/test/sessionLogin/_login", Map.of("CTX", ctx));
		assertTrue(response.statusCode() < 400, "status " + response.statusCode());
		//the redirect answering the login gives the new session id, with the session content
		final var loginResponse = response.previousResponse().orElseThrow();
		assertTrue(loginResponse.headers().allValues("set-cookie").stream().anyMatch(cookie -> cookie.startsWith("JSESSIONID=")), "no new session id in the login response");
		final String loggedSessionId = http.sessionId();
		Assertions.assertNotEquals(anonymousSessionId, loggedSessionId);

		assertEquals("true", http.get("/test/sessionLogin/_status").body());
		//the previous session id is not authenticated
		assertEquals("false", http.getWithSessionId("/test/sessionLogin/_status", anonymousSessionId).body());
	}

	@Test
	public void testViewContextOfThePageRenderedByTheLogin() throws Exception {
		final var http = new ViewContextHttpTestSupport(httpBaseUrl());
		final String ctx = ViewContextHttpTestSupport.extractCtx(http.get("/test/sessionLogin/").body());
		final String anonymousSessionId = http.sessionId();

		final HttpResponse<String> loginResponse = http.post("/test/sessionLogin/_loginAndStay", Map.of("CTX", ctx));
		assertTrue(loginResponse.statusCode() < 400, "status " + loginResponse.statusCode());
		Assertions.assertNotEquals(anonymousSessionId, http.sessionId());

		//the page rendered by the login keeps its context
		final HttpResponse<String> nextResponse = http.post("/test/sessionLogin/_next", Map.of("CTX", ViewContextHttpTestSupport.extractCtx(loginResponse.body())));
		assertTrue(nextResponse.statusCode() < 400, "status " + nextResponse.statusCode());
		assertTrue(nextResponse.body().contains("next after logged"), "context lost");
	}

	@Test
	public void testGetDoesNotUpdateTheViewContext() throws Exception {
		final var http = new ViewContextHttpTestSupport(httpBaseUrl());
		final HttpResponse<String> response = http.get("/test/movie/1000?" + URLEncoder.encode("vContext[movie][title]", StandardCharsets.UTF_8) + "=" + URLEncoder.encode("Title from a link", StandardCharsets.UTF_8));
		assertEquals(403, response.statusCode());
	}

	@Test
	public void testGetWithAnOtherParameterIsAccepted() throws Exception {
		final var http = new ViewContextHttpTestSupport(httpBaseUrl());
		final HttpResponse<String> response = http.get("/test/movie/1000?prevContext=list");
		assertEquals(200, response.statusCode());
	}

	@Test
	public void testFormFieldOfListRowIsUpdated() throws Exception {
		final var http = new ViewContextHttpTestSupport(httpBaseUrl());
		final String ctx = ViewContextHttpTestSupport.extractCtx(http.get("/test/modifiableTableDemo/").body());
		final HttpResponse<String> response = http.post("/test/modifiableTableDemo/_saveList", Map.of("CTX", ctx, "vContext[moviesModifiable][0][title]", "Row title updated by the form"));
		assertEquals(200, response.statusCode());
		assertEquals("Row title updated by the form", readStoredRow(http, response, 0).getTitle());
	}

	@Test
	public void testFieldOfListRowNotInTheFormIsNotUpdated() throws Exception {
		final var http = new ViewContextHttpTestSupport(httpBaseUrl());
		final String ctx = ViewContextHttpTestSupport.extractCtx(http.get("/test/modifiableTableDemo/").body());
		final HttpResponse<String> response = http.post("/test/modifiableTableDemo/_saveList", Map.of("CTX", ctx, "vContext[moviesModifiable][0][rated]", "NC-17"));
		assertRowsNotUpdated(http, response, Movie::getRated);
	}

	@Test
	public void testFormFieldOfListRowIsUpdatedAfterAValidationError() throws Exception {
		final var http = new ViewContextHttpTestSupport(httpBaseUrl());
		final String ctx = ViewContextHttpTestSupport.extractCtx(http.get("/test/modifiableTableDemo/").body());
		final HttpResponse<String> errorPage = http.post("/test/modifiableTableDemo/_saveList", Map.of("CTX", ctx, "vContext[moviesModifiable][0][title]", "Title with an error"));
		assertEquals(422, errorPage.statusCode()); // the form is displayed again with its validation error
		final HttpResponse<String> response = http.post("/test/modifiableTableDemo/_saveList", Map.of("CTX", ViewContextHttpTestSupport.extractCtx(errorPage.body()), "vContext[moviesModifiable][0][title]", "Title corrected"));
		assertEquals(200, response.statusCode());
		assertEquals("Title corrected", readStoredRow(http, response, 0).getTitle());
	}

	@Test
	public void testFieldIsNotUpdatedAfterBackToReadMode() throws Exception {
		final var http = new ViewContextHttpTestSupport(httpBaseUrl());
		final String ctx = ViewContextHttpTestSupport.extractCtx(http.get("/test/modifiableTableDemo/").body());
		final HttpResponse<String> readPage = http.post("/test/modifiableTableDemo/_read", Map.of("CTX", ctx));
		final HttpResponse<String> response = http.post("/test/modifiableTableDemo/_saveList", Map.of("CTX", ViewContextHttpTestSupport.extractCtx(readPage.body()), "vContext[moviesModifiable][0][title]", "NC-17"));
		assertRowsNotUpdated(http, response, Movie::getTitle);
	}

	@Test
	public void testObjectOutsideTheViewContextIsNotBoundByDefault() throws Exception {
		final var http = new ViewContextHttpTestSupport(httpBaseUrl());
		final HttpResponse<String> response = http.get("/test/requestBindingDemo/criteria?title=Title&year=2000");
		assertEquals(200, response.statusCode());
		assertEquals("null/null", response.body());
	}

	@Test
	public void testObjectOutsideTheViewContextIsBoundOnItsAllowedFields() throws Exception {
		final var http = new ViewContextHttpTestSupport(httpBaseUrl());
		final HttpResponse<String> response = http.get("/test/requestBindingDemo/allowedCriteria?title=Title&year=2000");
		assertEquals(200, response.statusCode());
		assertEquals("Title/null", response.body());
	}

	@Test
	public void testSessionIsKeptByACookieOnly() throws Exception {
		// the first page of a session : its urls are written before the browser sends the session cookie
		final var http = new ViewContextHttpTestSupport(httpBaseUrl());
		final HttpResponse<String> response = http.get("/test/fileUploadDemo/");
		assertEquals(200, response.statusCode());
		assertTrue(response.headers().allValues("Set-Cookie").stream().anyMatch(cookie -> cookie.startsWith("JSESSIONID=")), "no session cookie");
		assertFalse(response.body().contains(";jsessionid="), "the session is written in the urls of the page");
	}

	private static String httpBaseUrl() {
		return "http://localhost:" + port;
	}

	private static MovieServices getMovieServices() {
		return Node.getNode().getComponentSpace().resolve(MovieServices.class);
	}

	private static String openMovieInEditMode(final ViewContextHttpTestSupport http) throws Exception {
		final HttpResponse<String> page = http.get("/test/movie/1000");
		final HttpResponse<String> editPage = http.post("/test/movie/_edit", Map.of("CTX", ViewContextHttpTestSupport.extractCtx(page.body())));
		return ViewContextHttpTestSupport.extractCtx(editPage.body());
	}

	private static List<UiObject<Movie>> readStoredRows(final ViewContextHttpTestSupport http, final HttpResponse<String> response) {
		final var storedContext = http.readStoredContext(ViewContextHttpTestSupport.extractCtx(response.body())).orElseThrow();
		return (List<UiObject<Movie>>) storedContext.get("moviesModifiable");
	}

	private static Movie readStoredRow(final ViewContextHttpTestSupport http, final HttpResponse<String> response, final int index) {
		return readStoredRows(http, response).get(index).getServerSideObject();
	}

	/** The request is refused, or the stored rows keep their value. */
	private static void assertRowsNotUpdated(final ViewContextHttpTestSupport http, final HttpResponse<String> response, final Function<Movie, String> field) {
		if (response.statusCode() != 200) {
			assertEquals(403, response.statusCode());
			return;
		}
		readStoredRows(http, response).forEach(row -> Assertions.assertNotEquals("NC-17", field.apply(row.getServerSideObject())));
	}

	@Test
	public void testDemo() throws InterruptedException {
		driver.get(baseUrl + "/test/componentsDemo/");
		Assertions.assertEquals(baseUrl + "/test/componentsDemo/", driver.getCurrentUrl());
		assertEquals("Home", waitElement(By.xpath("/html/body//div[1]//div[3]")).getText());
	}

	@Test
	public void testModifiableTableDemo() throws InterruptedException {
		driver.get(baseUrl + "/test/modifiableTableDemo/");
		Assertions.assertEquals(baseUrl + "/test/modifiableTableDemo/", driver.getCurrentUrl());
		assertEquals("Home", waitElement(By.xpath("/html/body//div[1]//div[3]")).getText());
	}

	@Test
	public void testModifiableTableSaveDemo() throws InterruptedException {
		driver.get(baseUrl + "/test/modifiableTableDemo/");
		Assertions.assertEquals(baseUrl + "/test/modifiableTableDemo/", driver.getCurrentUrl());
		assertEquals("Home", waitElement(By.xpath("/html/body//div[1]//div[3]")).getText());
		findElement(By.id("saveActionList")).click();
		Assertions.assertEquals(baseUrl + "/test/modifiableTableDemo/_saveList", driver.getCurrentUrl());
		assertEquals("Home", waitElement(By.xpath("/html/body//div[1]//div[3]")).getText());
	}

	@Test
	public void testModifiableTableReadDemo() throws InterruptedException {
		driver.get(baseUrl + "/test/modifiableTableDemo/");
		Assertions.assertEquals(baseUrl + "/test/modifiableTableDemo/", driver.getCurrentUrl());
		assertEquals("Home", waitElement(By.xpath("/html/body//div[1]//div[3]")).getText());
		findElement(By.id("readActionList")).click();
		Assertions.assertEquals(baseUrl + "/test/modifiableTableDemo/_read", driver.getCurrentUrl());
		assertEquals("Home", waitElement(By.xpath("/html/body//div[1]//div[3]")).getText());
		findElement(By.id("editActionList")).click();
		Assertions.assertEquals(baseUrl + "/test/modifiableTableDemo/_edit", driver.getCurrentUrl());
		assertEquals("Home", waitElement(By.xpath("/html/body//div[1]//div[3]")).getText());
	}

	@Test
	public void testFileUploadDemo() throws InterruptedException {
		driver.get(baseUrl + "/test/fileUploadDemo/");
		Assertions.assertEquals(baseUrl + "/test/fileUploadDemo/", driver.getCurrentUrl());
		assertEquals("Home", waitElement(By.xpath("/html/body//div[1]//div[3]")).getText());
	}

	@Test
	public void testFileUploadSaveDemo() throws InterruptedException {
		driver.get(baseUrl + "/test/fileUploadDemo/");
		Assertions.assertEquals(baseUrl + "/test/fileUploadDemo/", driver.getCurrentUrl());
		assertEquals("Home", waitElement(By.xpath("/html/body//div[1]//div[3]")).getText());
		waitElement(By.id("saveFilesAction")).click();
		Assertions.assertEquals(baseUrl + "/test/fileUploadDemo/_saveFilesOnly", driver.getCurrentUrl());
		assertEquals("Home", waitElement(By.xpath("/html/body//div[1]//div[3]")).getText());
	}

	@Test
	public void testFileUploadReadDemo() throws InterruptedException {
		driver.get(baseUrl + "/test/fileUploadDemo/");
		Assertions.assertEquals(baseUrl + "/test/fileUploadDemo/", driver.getCurrentUrl());
		assertEquals("Home", waitElement(By.xpath("/html/body//div[1]//div[3]")).getText());
		waitElement(By.id("readActionList")).click();
		Assertions.assertEquals(baseUrl + "/test/fileUploadDemo/_read", driver.getCurrentUrl());
		assertEquals("Home", waitElement(By.xpath("/html/body//div[1]//div[3]")).getText());
		waitElement(By.id("editActionList")).click();
		Assertions.assertEquals(baseUrl + "/test/fileUploadDemo/_edit", driver.getCurrentUrl());
		assertEquals("Home", waitElement(By.xpath("/html/body//div[1]//div[3]")).getText());
	}

	@Test
	public void testSomeTags() throws InterruptedException {
		driver.get(baseUrl + "/test/someTags/");
		Assertions.assertEquals(baseUrl + "/test/someTags/", driver.getCurrentUrl());
		assertEquals("Home", waitElement(By.xpath("/html/body//div[1]//div[3]")).getText());
	}

	@Test
	public void testPassingAttributes() throws InterruptedException {
		driver.get(baseUrl + "/test/passingAttributes/");
		Assertions.assertEquals(baseUrl + "/test/passingAttributes/", driver.getCurrentUrl());
		assertEquals("Home", waitElement(By.xpath("/html/body//div[1]//div[3]")).getText());
	}

	@Test
	public void testPostSimpleForm() throws InterruptedException {
		driver.get(baseUrl + "/test/componentsDemo/");
		Assertions.assertEquals(baseUrl + "/test/componentsDemo/", driver.getCurrentUrl());

		assertEquals("Détails du film", waitElement(By.className("text-h6")).getText());
		waitElement(By.name("vContext[movie][title]")).clear();
		sendKeysJs(By.name("vContext[movie][title]"), "Test 1");

		waitElement(By.name("vContext[movie][year]")).clear();
		sendKeysJs(By.name("vContext[movie][year]"), "2020");
		waitElement(By.id("saveAction")).click();
		Assertions.assertEquals(baseUrl + "/test/componentsDemo/_save", driver.getCurrentUrl());
		assertEquals("Test 1", waitElement(By.name("vContext[movie][title]")).getAttribute("value"));
		assertEquals("2020", waitElement(By.name("vContext[movie][year]")).getAttribute("value"));

		waitElement(By.name("vContext[movie][title]")).clear();
		sendKeysJs(By.name("vContext[movie][title]"),
				"""
						aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa \
						aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa \
						aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\s""");
		waitElement(By.id("saveAction")).click();
		Assertions.assertEquals(baseUrl + "/test/componentsDemo/_save", driver.getCurrentUrl());
		assertTrue(waitElement(By.cssSelector(".fieldTitle")).getAttribute("class").contains("q-field--error"));
		assertTrue(waitElement(By.cssSelector(".fieldTitle .q-field__messages")).getText().contains("250"));
	}

	@Test
	public void testPostSimpleErrorForm() throws InterruptedException {
		driver.get(baseUrl + "/test/componentsDemo/");

		assertEquals("Détails du film", waitElement(By.className("text-h6")).getText());

		waitElement(By.name("vContext[movie][movId]")).clear();
		sendKeysJs(By.name("vContext[movie][movId]"), "1003");

		waitElement(By.name("vContext[movie][title]")).clear();
		waitElement(By.id("saveActionDtCheck")).click();

		assertTrue(waitElement(By.cssSelector(".fieldTitle")).getAttribute("class").contains("q-field--error"));
		assertTrue(waitElement(By.cssSelector(".fieldTitle .q-field__messages")).getText().contains("Test uiMessageStack error on Dt field"));

		waitElement(By.id("saveActionUiCheck")).click();

		assertTrue(waitElement(By.cssSelector(".fieldTitle")).getAttribute("class").contains("q-field--error"));
		assertTrue(waitElement(By.cssSelector(".fieldTitle .q-field__messages")).getText().contains("Test uiMessageStack error on Ui field"));
	}

	@Test
	public void testDownload() throws Exception {
		driver.get(baseUrl + "/test/componentsDemo/");

		final FileDownloader4Tests fileDownloader4Tests = new FileDownloader4Tests(driver);
		final WebElement downloadLink = waitElement(By.linkText("insee.csv"));
		final String downloadedFileAbsoluteLocation = fileDownloader4Tests.downloadFile(downloadLink);

		assertTrue(new File(downloadedFileAbsoluteLocation).exists());
		assertEquals(fileDownloader4Tests.getHTTPStatusOfLastDownloadAttempt(), 200);
	}

	@Test
	public void testUploadedFileIsSavedWithTheForm() throws Exception {
		final var http = new ViewContextHttpTestSupport(httpBaseUrl());
		final String ctx = ViewContextHttpTestSupport.extractCtx(http.get("/test/componentsDemo/").body());
		final HttpResponse<String> upload = http.postFile("/test/commons/upload", "file", "uploaded.txt", "uploaded by the tests".getBytes(StandardCharsets.UTF_8));
		assertEquals(200, upload.statusCode());
		final String uploadedFile = upload.body().replace("\"", "");
		final HttpResponse<String> response = http.post("/test/componentsDemo/_saveFilesOnly", Map.of("CTX", ctx, "vContext[myFilesUris1]", uploadedFile));
		assertEquals(200, response.statusCode());
		final var storedContext = http.readStoredContext(ViewContextHttpTestSupport.extractCtx(response.body())).orElseThrow();
		final String storedFiles = storedContext.entrySet().stream() //the raw stored value, as sent by the form
				.filter(entry -> "myFilesUris1".equals(entry.getKey()))
				.map(entry -> entry.getValue() instanceof final String[] values ? String.join(",", values) : String.valueOf(entry.getValue()))
				.findFirst().orElseThrow();
		assertTrue(storedFiles.contains(uploadedFile), "stored : " + storedFiles);
	}

	@Test
	public void testUploadedFileIsSavedInAnObjectField() throws Exception {
		final var http = new ViewContextHttpTestSupport(httpBaseUrl());
		final String ctx = ViewContextHttpTestSupport.extractCtx(http.get("/test/fileUploadDemo/").body());
		final String uploadedFile = uploadFile(http, "main-picture.txt");
		final HttpResponse<String> response = http.post("/test/fileUploadDemo/_save", Map.of("CTX", ctx, "vContext[movie][mainPicture]", uploadedFile));
		assertEquals(200, response.statusCode(), response.body());
		assertNotNull(readStoredMovie(http, response).getMainPicture(), "the uploaded file is not saved");
	}

	@Test
	public void testFileOfAnObjectFieldIsKeptWhenSavedAgain() throws Exception {
		final var http = new ViewContextHttpTestSupport(httpBaseUrl());
		final String ctx = ViewContextHttpTestSupport.extractCtx(http.get("/test/fileUploadDemo/").body());
		final String uploadedFile = uploadFile(http, "kept-picture.txt");
		final HttpResponse<String> firstSave = http.post("/test/fileUploadDemo/_save", Map.of("CTX", ctx, "vContext[movie][mainPicture]", uploadedFile));
		final var saved = readStoredMovie(http, firstSave).getMainPicture();
		final HttpResponse<String> secondSave = http.post("/test/fileUploadDemo/_save",
				Map.of("CTX", ViewContextHttpTestSupport.extractCtx(firstSave.body()), "vContext[movie][mainPicture]", uploadedFile));
		assertEquals(200, secondSave.statusCode(), secondSave.body());
		assertEquals(saved, readStoredMovie(http, secondSave).getMainPicture());
	}

	@Test
	public void testReadOnlyFileFieldIsNotUpdated() throws Exception {
		final var http = new ViewContextHttpTestSupport(httpBaseUrl());
		final String ctx = ViewContextHttpTestSupport.extractCtx(http.get("/test/catalogDsfr/").body());
		final HttpResponse<String> response = http.post("/test/catalogDsfr/_save", Map.of("CTX", ctx, "vContext[movie][mainPicture]", ""));
		assertEquals(403, response.statusCode());
		final var storedContext = http.readStoredContext(ctx).orElseThrow();
		assertNotNull(((UiObject<Movie>) storedContext.get("movie")).getServerSideObject().getMainPicture(), "the file shown read only is kept");
	}

	@Test
	public void testSelectMultipleReadShowsItsLabelsAsText() throws Exception {
		final var http = new ViewContextHttpTestSupport(httpBaseUrl());
		// a label written with double braces : a static attribute of its chip (quasar), in a v-pre span with the other labels (dsfr)
		assertRendered("label=\"Notation {{ 1+1 }}\"></q-chip>", http.get("/test/catalogInputs/").body());
		assertRendered(Pattern.compile("<span v-pre>\\s*France, \\s*Italia, \\s*Notation \\{\\{ 1\\+1 \\}\\}\\s*</span>"), http.get("/test/catalogDsfr/").body());
	}

	@Test
	public void testChipsAutocompleteSendsItsListByDefault() throws Exception {
		final var http = new ViewContextHttpTestSupport(httpBaseUrl());
		final String ctx = ViewContextHttpTestSupport.extractCtx(http.get("/test/catalogInputs/").body());
		final String editPage = http.post("/test/catalogInputs/_edit", Map.of("CTX", ctx)).body();
		// chips-autocomplete without staticData : its keywords (no other component of the page uses them) are sent with the page
		assertRendered(Pattern.compile("\"keywords\": \\[\\s*\\{\\s*\"label\": \"Mountain\"\\s*\\},\\s*\\{\\s*\"label\": \"Sea\"\\s*\\},\\s*\\{\\s*\"label\": \"Countryside\"\\s*\\}\\s*\\]"), editPage);
	}

	@Test
	public void testLinksWriteTheirUrlAsAJavascriptString() throws Exception {
		final var http = new ViewContextHttpTestSupport(httpBaseUrl());
		final String quasarPage = http.get("/test/componentsDemo/").body();
		// button-link, button-link-confirm : the url holds a quote, escaped in its javascript string (and the id of the confirm dialog built with it)
		assertRendered(":href=\"null?null:" + jsString("/test/movies/?city=" + CITY_IN_URL) + "\"", quasarPage);
		assertRendered("_/test/movies/?city=" + escapedInJs(CITY_IN_URL) + "__&#39; + (props?.rowIndex || ``)\"", quasarPage);
		final String dsfrPage = http.get("/test/catalogDsfr/").body();
		// dsfr-button-link, dsfr-tab, dsfr-tabnav
		assertRendered(":href=\"null?null:" + jsString("/test/componentsDemo/myFiles?city=" + CITY_IN_URL) + "\"", dsfrPage);
		final String tabHref = ":href=\"null?null:" + jsString("/test/catalogDsfr/?city=" + CITY_IN_URL) + "\"";
		assertRendered(Pattern.compile("fr-tabs__tab--active\\s*\"\\s*" + Pattern.quote(tabHref)), dsfrPage);
		assertRendered("<a " + tabHref, dsfrPage);
	}

	@Test
	public void testSubmitButtonsWriteTheirActionAsAJavascriptString() throws Exception {
		final var http = new ViewContextHttpTestSupport(httpBaseUrl());
		final String quasarPage = http.get("/test/componentsDemo/").body();
		// button-submit, button-submit-confirm (the id of its dialog is built with the action)
		assertRendered("@click=\"pushPendingAction(" + jsString("_read?city=" + CITY_IN_URL) + ")\"", quasarPage);
		assertRendered(":loading=\"isPendingAction(" + jsString("_read?city=" + CITY_IN_URL) + ")\"", quasarPage);
		assertRendered("_notUsed?city=" + escapedInJs(CITY_IN_URL) + "__&#39; + (props?.rowIndex || ``)\"", quasarPage);
		final String dsfrPage = http.get("/test/catalogDsfr/").body();
		// dsfr-button-submit, dsfr-button-submit-confirm (its component state named by the action)
		assertRendered("pushPendingAction(" + jsString("_save?city=" + CITY_IN_URL) + ")", dsfrPage);
		assertRendered("_save?city=" + escapedInJs(CITY_IN_URL) + "__&#39;].confirm = true}\"", dsfrPage);
	}

	@Test
	public void testUploadersWriteTheirDownloadUrlAsAJavascriptString() throws Exception {
		final var http = new ViewContextHttpTestSupport(httpBaseUrl());
		final String downloadUrl = jsString("/test/commons/upload/" + CITY_IN_URL + "/download/");
		// fileupload
		assertRendered("goTo(" + downloadUrl + " + fileUri)", http.get("/test/componentsDemo/").body());
		// v-fileupload
		assertRendered("goTo(" + downloadUrl + " + fileUri)", http.get("/test/catalogUpload/").body());
		// dsfr-v-fileupload
		assertRendered(":href=\"" + downloadUrl + " + file.fileUri\"", http.get("/test/catalogDsfr/").body());
	}

	@Test
	public void testAutocompletesWriteTheirUrlsAsJavascriptStrings() throws Exception {
		final var http = new ViewContextHttpTestSupport(httpBaseUrl());
		final String inputUrl = jsString("/test/autocomplete/_searchByValue?city=" + CITY_IN_URL);
		final String filterUrl = jsString("/test/autocomplete/_searchFullText?city=" + CITY_IN_URL);
		final String quasarPage = http.get("/test/componentsDemo/").body();
		// autocomplete
		assertRendered("&#39;autocomplete_movie_movId_moviesMdl&#39;, " + inputUrl + ",", quasarPage);
		assertRendered("&#39;autocomplete_movie_movId_moviesMdl&#39;, " + filterUrl + ",", quasarPage);
		// autocomplete-multiple
		assertRendered("&#39;autocomplete_movieDisplayInput_movIds_moviesMdl&#39;, " + inputUrl + ",", quasarPage);
		assertRendered("&#39;autocomplete_movieDisplayInput_movIds_moviesMdl&#39;, " + filterUrl + ",", quasarPage);
		// chips-autocomplete
		assertRendered("&#39;movies_movie_tags&#39;, " + filterUrl + ",", quasarPage);
		// dsfr-autocomplete
		final String dsfrPage = http.get("/test/componentsDemoDsfr/").body();
		assertRendered("&#39;movieCompletion&#39;, " + inputUrl + ",", dsfrPage);
		assertRendered("&#39;movieCompletion&#39;, " + filterUrl + ",", dsfrPage);
	}

	@Test
	public void testGeolocationReadWritesItsValuesAsJavascriptStrings() throws Exception {
		// the name of the location holds a quote : escaped in its javascript string
		final String tooltip = "&#39;tooltip&#39; : &#39;Saint-Jean-d\\&#39;Ang";
		// geolocation
		final var http = new ViewContextHttpTestSupport(httpBaseUrl());
		final String ctx = ViewContextHttpTestSupport.extractCtx(http.get("/test/componentsDemo/").body());
		assertRendered(tooltip, http.post("/test/componentsDemo/_read", Map.of("CTX", ctx)).body());
		// dsfr-geolocation
		assertRendered(tooltip, http.get("/test/componentsDemoDsfr/read").body());
	}

	@Test
	public void testAutocompleteReturnsTheFieldsDeclaredByThePage() throws Exception {
		final var http = new ViewContextHttpTestSupport(httpBaseUrl());
		final String ctx = ViewContextHttpTestSupport.extractCtx(http.get("/test/componentsDemo/").body());
		// the autocomplete of the page : list moviesMdl, its value movId and its label title
		final HttpResponse<String> response = searchFullText(http, ctx, "moviesMdl", "movId", "title", "Godf");
		assertEquals(200, response.statusCode());
		assertTrue(response.body().contains("The Godfather"), response.body());
	}

	@Test
	public void testAutocompleteRefusesAFieldNotDeclaredByThePage() throws Exception {
		final var http = new ViewContextHttpTestSupport(httpBaseUrl());
		final String ctx = ViewContextHttpTestSupport.extractCtx(http.get("/test/componentsDemo/").body());
		// the page doesn't send the year of the movies of this list
		final HttpResponse<String> response = searchFullText(http, ctx, "moviesMdl", "movId", "year", "Godf");
		assertEquals(403, response.statusCode());
		final HttpResponse<String> byValue = searchByValue(http, ctx, "moviesMdl", "year", "title", "1972");
		assertEquals(403, byValue.statusCode());
	}

	@Test
	public void testAutocompleteIgnoresAFieldDeclaredProtectedByThePage() throws Exception {
		final var http = new ViewContextHttpTestSupport(httpBaseUrl());
		final String ctx = ViewContextHttpTestSupport.extractCtx(http.get("/test/catalogCollections/").body());
		// the page sends the runtime of the movies as a protected value : it is not searchable, the result is empty
		final HttpResponse<String> response = searchFullText(http, ctx, "movies", "runtime", "title", "Godf");
		assertEquals(200, response.statusCode());
		assertEquals("[]", response.body());
		final HttpResponse<String> byValue = searchByValue(http, ctx, "movies", "movId", "runtime", "175");
		assertEquals(200, byValue.statusCode());
		assertEquals("[]", byValue.body());
		// the page sends the id of these movies as a protected value
		final HttpResponse<String> id = searchFullText(http, ctx, "protectedMovies", "movId", "title", "Godf");
		assertEquals(200, id.statusCode());
		assertEquals("[]", id.body());
	}

	@Test
	public void testAutocompleteReturnsTheFieldsAsThePageSendsThem() throws Exception {
		final var http = new ViewContextHttpTestSupport(httpBaseUrl());
		final String ctx = ViewContextHttpTestSupport.extractCtx(http.get("/test/catalogCollections/").body());
		// the page sends the label of the id of these movies (from a list) and their formatted release date
		final HttpResponse<String> display = searchByValue(http, ctx, "protectedMovies", "title", "movId_display", "The Godfather");
		assertEquals(200, display.statusCode());
		assertTrue(display.body().contains("\"movId_display\":\"The Godfather\""), display.body());
		final HttpResponse<String> formatted = searchByValue(http, ctx, "protectedMovies", "title", "released_fmt", "The Godfather");
		assertEquals(200, formatted.statusCode());
		assertTrue(formatted.body().contains("\"released_fmt\":\"01/02/1972\""), formatted.body());
	}

	@Test
	public void testAutocompleteSearchesAFieldOfTheList() throws Exception {
		final var http = new ViewContextHttpTestSupport(httpBaseUrl());
		final String ctx = ViewContextHttpTestSupport.extractCtx(http.get("/test/catalogCollections/").body());
		// the page sends the formatted release date of these movies : it is returned, it is not a field to search
		final HttpResponse<String> fullText = searchFullText(http, ctx, "protectedMovies", "title", "released_fmt", "1972");
		assertEquals(403, fullText.statusCode());
		final HttpResponse<String> byValue = searchByValue(http, ctx, "protectedMovies", "released_fmt", "title", "01/02/1972");
		assertEquals(403, byValue.statusCode());
	}

	@Test
	public void testAutocompleteOfAListDeclaredWithAllItsFields() throws Exception {
		final var http = new ViewContextHttpTestSupport(httpBaseUrl());
		final String ctx = ViewContextHttpTestSupport.extractCtx(http.get("/test/componentsDemo/").body());
		// the page sends all the fields of the movies of this list (*)
		final HttpResponse<String> response = searchFullText(http, ctx, "movies", "year", "title", "Godf");
		assertEquals(200, response.statusCode());
		assertTrue(response.body().contains("1972"), response.body());
		// a field is requested by its name : * is refused, as a name that is not a field of the list
		final HttpResponse<String> allFields = searchByValue(http, ctx, "movies", "*", "title", "1972");
		assertEquals(403, allFields.statusCode());
		final HttpResponse<String> unknownField = searchFullText(http, ctx, "movies", "movId", "unknown", "Godf");
		assertEquals(403, unknownField.statusCode());
	}

	/** @return the response of the autocomplete service searching these terms in the label field of a list of the page */
	private static HttpResponse<String> searchFullText(final ViewContextHttpTestSupport http, final String ctx, final String list, final String valueField, final String labelField, final String terms) throws Exception {
		return http.post("/test/autocomplete/_searchFullText", Map.of("CTX", ctx, "terms", terms, "list", list, "valueField", valueField, "labelField", labelField));
	}

	/** @return the response of the autocomplete service searching this value in the value field of a list of the page */
	private static HttpResponse<String> searchByValue(final ViewContextHttpTestSupport http, final String ctx, final String list, final String valueField, final String labelField, final String value) throws Exception {
		return http.post("/test/autocomplete/_searchByValue", Map.of("CTX", ctx, "value", value, "list", list, "valueField", valueField, "labelField", labelField));
	}

	/** @return the html of a javascript string written in an attribute : between quotes, its quotes escaped */
	private static String jsString(final String value) {
		return "&#39;" + escapedInJs(value) + "&#39;";
	}

	/** @return the html of a text written in a javascript string of an attribute : its quotes escaped */
	private static String escapedInJs(final String value) {
		return value.replace("'", "\\&#39;");
	}

	private static void assertRendered(final String expected, final String html) {
		assertRendered(Pattern.compile(Pattern.quote(expected)), html);
	}

	private static void assertRendered(final Pattern expected, final String html) {
		assertTrue(expected.matcher(html).find(), () -> "not rendered : " + expected + " in " + html);
	}

	@Test
	public void testUploadedFilesAreSavedInAListField() throws Exception {
		final var http = new ViewContextHttpTestSupport(httpBaseUrl());
		final String ctx = ViewContextHttpTestSupport.extractCtx(http.get("/test/fileUploadDemo/").body());
		final String firstFile = uploadFile(http, "picture-1.txt");
		final String secondFile = uploadFile(http, "picture-2.txt");
		final HttpResponse<String> response = http.post("/test/fileUploadDemo/_save", List.of(
				Map.entry("CTX", ctx),
				Map.entry("vContext[movie][pictures]", firstFile),
				Map.entry("vContext[movie][pictures]", secondFile)));
		assertEquals(200, response.statusCode(), response.body());
		assertEquals(2, readStoredMovie(http, response).getPictures().size());
	}

	@Test
	public void testPublishedFilesOfAnObjectAreKeptWhenPostedBack() throws Exception {
		final var http = new ViewContextHttpTestSupport(httpBaseUrl());
		final String page = http.get("/test/fileUploadDemo/").body();
		final List<String> pictures = ViewContextHttpTestSupport.extractFileReferences(page, "\"movie\"", "\"pictures\"");
		assertEquals(3, pictures.size(), "files of the page");
		final List<Map.Entry<String, String>> params = new ArrayList<>();
		params.add(Map.entry("CTX", ViewContextHttpTestSupport.extractCtx(page)));
		pictures.forEach(picture -> params.add(Map.entry("vContext[movie][pictures]", picture)));
		final HttpResponse<String> response = http.post("/test/fileUploadDemo/_save", params);
		assertEquals(200, response.statusCode(), response.body());
		assertEquals(3, readStoredMovie(http, response).getPictures().size());
	}

	@Test
	public void testPublishedFilesOfAContextKeyAreKeptWhenPostedBack() throws Exception {
		final var http = new ViewContextHttpTestSupport(httpBaseUrl());
		final String page = http.get("/test/componentsDemo/").body();
		final List<String> files = ViewContextHttpTestSupport.extractFileReferences(page, "\"myFilesUris1\"");
		assertEquals(2, files.size(), "files of the page");
		final List<Map.Entry<String, String>> params = new ArrayList<>();
		params.add(Map.entry("CTX", ViewContextHttpTestSupport.extractCtx(page)));
		files.forEach(file -> params.add(Map.entry("vContext[myFilesUris1]", file)));
		final HttpResponse<String> response = http.post("/test/componentsDemo/_saveFilesOnly", params);
		assertEquals(200, response.statusCode(), response.body());
	}

	private static String uploadFile(final ViewContextHttpTestSupport http, final String fileName) throws Exception {
		final HttpResponse<String> upload = http.postFile("/test/commons/upload", "file", fileName, "uploaded by the tests".getBytes(StandardCharsets.UTF_8));
		assertEquals(200, upload.statusCode());
		return upload.body().replace("\"", "");
	}

	private static Movie readStoredMovie(final ViewContextHttpTestSupport http, final HttpResponse<String> response) {
		final var storedContext = http.readStoredContext(ViewContextHttpTestSupport.extractCtx(response.body())).orElseThrow();
		return ((UiObject<Movie>) storedContext.get("movie")).getServerSideObject();
	}

	/** A page decorated by its layout (layout:decorate) : the head of both, the header of the layout and the content of the page in the section of the layout. */
	@Test
	public void testPageIsDecoratedByItsLayout() throws Exception {
		final var http = new ViewContextHttpTestSupport(httpBaseUrl());
		final String page = http.get("/test/movie/1000").body();
		assertEquals(1, Pattern.compile("<title>").matcher(page).results().count(), page);
		assertRendered("<title>Movie Detail</title>", page); // the title of the page
		assertRendered("/test/static/css/mars.css", page); // the head of the layout
		assertRendered("https://cdn.jsdelivr.net/npm/ol@v10.4.0/ol.css", page); // the head of the page
		assertRendered("Command Center", page); // the header of the layout
		// the content of the page, in the element of the layout (their attributes merged)
		assertRendered(Pattern.compile("<div class=\"col content-body\">\\s*<div style=\"width:100%\">\\s*<v-map "), page);
		assertFalse(page.contains("layout:"), page);
	}

	/** The text editor (vu:text-editor) : shows its value, formats the text with its toolbar and its bubble menu, and sends its value with the form. */
	@Test
	public void testTextEditorFormatsAndSavesItsText() throws Exception {
		driver.get(baseUrl + "/test/textEditorDemo/");
		final WebElement editor = waitElement(By.cssSelector(".demo-text-editor .tiptap"), 5000);
		assertEquals(TextEditorDemoController.DESCRIPTION, editor.getText());
		new Actions(driver).click(editor).keyDown(Keys.CONTROL).sendKeys("a").keyUp(Keys.CONTROL).sendKeys("Saved text").perform();
		assertEquals("<p>Saved text</p>", textEditorValue());
		// the whole text : bold with the toolbar, italic with the bubble menu, then a bullet list with the toolbar
		new Actions(driver).keyDown(Keys.CONTROL).sendKeys("a").keyUp(Keys.CONTROL).perform();
		findElement(By.cssSelector(".demo-text-editor .v-wysiwyg > .toolbar button.mdi-format-bold")).click();
		waitElement(By.cssSelector(".toolbar.bubble button.mdi-format-italic")).click();
		findElement(By.cssSelector(".demo-text-editor .v-wysiwyg > .toolbar button.mdi-format-list-bulleted")).click();
		assertEquals("<ul><li><p><strong><em>Saved text</em></strong></p></li></ul>", textEditorValue());
		findElement(By.id("saveAction")).click();
		assertEquals(baseUrl + "/test/textEditorDemo/_save", driver.getCurrentUrl());
		// the saved value, shown again
		assertEquals("Saved text", waitElement(By.cssSelector(".demo-text-editor .tiptap ul li strong em"), 5000).getText());
		assertEquals("<ul><li><p><strong><em>Saved text</em></strong></p></li></ul>", textEditorValue());
	}

	/** The text editor keeps the value given by the page as is (at the opening, or set by the page) : the form is not modified by its opening. */
	@Test
	public void testTextEditorKeepsTheValueOfThePage() throws Exception {
		driver.get(baseUrl + "/test/textEditorDemo/");
		final WebElement editor = waitElement(By.cssSelector(".demo-text-editor .tiptap"), 5000);
		assertEquals(TextEditorDemoController.DESCRIPTION, editor.getText());
		assertEquals(TextEditorDemoController.DESCRIPTION, textEditorValue());
		findElement(By.id("setDescription")).click();
		final long start = System.currentTimeMillis();
		while (!"A description set by the page".equals(editor.getText()) && System.currentTimeMillis() - start < 2000) {
			Thread.sleep(100);
		}
		assertEquals("A description set by the page", editor.getText());
		assertEquals("A description set by the page", textEditorValue());
	}

	/**
	 * v-alert-unsaved-updates on the save button (it watches the movie) : the page is mounted, the opening of the text
	 * editor does not modify the form, and leaving the page once the text is modified warns about the unsaved updates.
	 */
	@Test
	public void testUnsavedUpdatesAreAlertedWhenLeavingThePage() throws Exception {
		driver.get(baseUrl + "/test/textEditorDemo/");
		final WebElement editor = waitElement(By.cssSelector(".demo-text-editor .tiptap"), 5000);
		assertEquals(Boolean.TRUE, ((JavascriptExecutor) driver).executeScript("return window.VUiPage !== undefined;"));
		final String title = driver.getTitle();
		assertFalse(isLeavingThePageAlerted(), "no update at the opening");
		new Actions(driver).click(editor).keyDown(Keys.CONTROL).sendKeys(Keys.END).keyUp(Keys.CONTROL).sendKeys(" updated").perform();
		assertEquals(TextEditorDemoController.DESCRIPTION + " updated", editor.getText());
		assertTrue(isLeavingThePageAlerted(), "the text is updated");
		assertEquals("*" + title, driver.getTitle());
		// a navigation to another page
		recordLeavingThePageAlert();
		driver.get(baseUrl + "/test/textEditorDemo/");
		waitElement(By.cssSelector(".demo-text-editor .tiptap"), 5000);
		assertEquals("true", recordedLeavingThePageAlert());
		assertEquals(title, driver.getTitle());
	}

	/** v-alert-unsaved-updates on the save button : no warning when leaving the page without update, nor by the save, nor after it. */
	@Test
	public void testUnsavedUpdatesAreNotAlertedWhenSaved() throws Exception {
		driver.get(baseUrl + "/test/textEditorDemo/");
		WebElement editor = waitElement(By.cssSelector(".demo-text-editor .tiptap"), 5000);
		// a navigation without update
		recordLeavingThePageAlert();
		driver.get(baseUrl + "/test/textEditorDemo/");
		editor = waitElement(By.cssSelector(".demo-text-editor .tiptap"), 5000);
		assertEquals("false", recordedLeavingThePageAlert());
		final String title = driver.getTitle();
		// the save of an update
		new Actions(driver).click(editor).keyDown(Keys.CONTROL).sendKeys("a").keyUp(Keys.CONTROL).sendKeys("Saved text").perform();
		assertTrue(isLeavingThePageAlerted(), "the text is updated");
		recordLeavingThePageAlert();
		findElement(By.id("saveAction")).click();
		assertEquals(baseUrl + "/test/textEditorDemo/_save", driver.getCurrentUrl());
		assertEquals("Saved text", waitElement(By.cssSelector(".demo-text-editor .tiptap"), 5000).getText());
		assertEquals("false", recordedLeavingThePageAlert());
		assertFalse(isLeavingThePageAlerted(), "no update after the save");
		assertEquals(title, driver.getTitle());
	}

	/** @return if leaving the page is prevented (a beforeunload event dispatched to the page is canceled) */
	private static boolean isLeavingThePageAlerted() {
		return (Boolean) ((JavascriptExecutor) driver).executeScript("""
				const event = new Event('beforeunload', { cancelable: true });
				window.dispatchEvent(event);
				return event.defaultPrevented;
				""");
	}

	/** Records, when the page is left, if leaving it is prevented (read by recordedLeavingThePageAlert on the next page). */
	private static void recordLeavingThePageAlert() {
		((JavascriptExecutor) driver).executeScript("""
				sessionStorage.removeItem('leavingThePageAlerted');
				window.addEventListener('beforeunload', event => sessionStorage.setItem('leavingThePageAlerted', event.defaultPrevented));
				""");
	}

	/** @return if leaving the previous page was prevented ("true" or "false"), null if not recorded */
	private static String recordedLeavingThePageAlert() {
		return (String) ((JavascriptExecutor) driver).executeScript("return sessionStorage.getItem('leavingThePageAlerted');");
	}

	/** @return the value of the text editor, as the form sends it */
	private static String textEditorValue() {
		return findElement(By.name("vContext[movie][description]")).getAttribute("value");
	}

	@Test
	public void testSecuredController() throws InterruptedException {
		driver.get(baseUrl + "/test/securedMovie/");

		assertTrue(waitElement(By.xpath("/html/body/table/tbody/tr[3]/td")).getText().contains("Forbidden action"));
		assertTrue(waitElement(By.xpath("/html/body/table/tbody/tr[2]/td")).getText().contains("403"));

	}

	@Test
	public void testSecuredActionController() throws InterruptedException {
		driver.get(baseUrl + "/test/securedActionMovie/");

		assertEquals("Secured Action Movie Detail", driver.getTitle());

		findElement(By.id("saveAction")).click();

		assertTrue(waitElement(By.xpath("/html/body/table/tbody/tr[3]/td")).getText().contains("Forbidden action"));
		assertTrue(waitElement(By.xpath("/html/body/table/tbody/tr[2]/td")).getText().contains("403"));

	}

	/** Default versions of head.html : a Roboto text, a Material icon (Quasar) and a Font Awesome icon are rendered with their font. */
	@Test
	public void testFontsAndIconsOfTheCdnAreRendered() throws Exception {
		assertEquals(List.of(), fontsAndIconsProblems("/test/fontsDemo/", List.of()));
	}

	/** Every version of Roboto and Font Awesome embedded in static/3rdParty, chosen with the head.html parameters robotoVersion and fontAwesomeVersion. */
	@Test
	public void testFontsAndIconsOfTheEmbeddedVersionsAreRendered() throws Exception {
		final List<String> problems = new ArrayList<>();
		final List<String> robotoVersions = embeddedVersions(THIRD_PARTY.resolve("roboto"));
		final List<String> fontAwesomeVersions = embeddedVersions(THIRD_PARTY.resolve("use.fontawesome.com/releases"));
		assertTrue(robotoVersions.size() >= 2, "roboto " + robotoVersions);
		assertTrue(fontAwesomeVersions.size() >= 2, "font awesome " + fontAwesomeVersions);
		for (final String robotoVersion : robotoVersions) {
			problems.addAll(fontsAndIconsProblems("/test/fontsDemo/?robotoVersion=" + robotoVersion, List.of("/roboto/v" + robotoVersion + "/")));
		}
		for (final String fontAwesomeVersion : fontAwesomeVersions) {
			problems.addAll(fontsAndIconsProblems("/test/fontsDemo/?fontAwesomeVersion=" + fontAwesomeVersion, List.of("/releases/v" + fontAwesomeVersion + "/")));
		}
		assertEquals(List.of(), problems);
	}

	/** @return the versions of the folders v<version> */
	private static List<String> embeddedVersions(final Path folder) throws IOException {
		try (Stream<Path> paths = Files.list(folder)) {
			return paths.map(path -> path.getFileName().toString())
					.filter(name -> name.matches("v[0-9.]+"))
					.map(name -> name.substring(1))
					.sorted()
					.toList();
		}
	}

	/**
	 * Opens the page and checks the fonts in the browser (font faces loaded, text measured with the font differs from the
	 * fallback font, styles of the page elements) and the font files of their stylesheets (http 200).
	 *
	 * @return the problems found, empty if the fonts are rendered
	 */
	private static List<String> fontsAndIconsProblems(final String path, final List<String> expectedStylesheets) throws Exception {
		driver.get(baseUrl + path);
		waitElement(By.cssSelector("i#fontAwesomeIcon.q-icon"), 5000);
		final List<String> problems = new ArrayList<>();
		((List<?>) ((JavascriptExecutor) driver).executeAsyncScript(FONTS_SCRIPT)).forEach(problem -> problems.add(path + " : " + problem));
		final List<String> stylesheets = ((List<?>) ((JavascriptExecutor) driver).executeScript(
				"return [...document.querySelectorAll('link[rel=stylesheet]')].map(link => link.href).filter(href => /\\/3rdParty\\/(roboto|materialIcons|use\\.fontawesome\\.com)\\//.test(href));"))
				.stream().map(String::valueOf).toList();
		assertEquals(4, stylesheets.size(), path + " : " + stylesheets);
		expectedStylesheets.stream()
				.filter(expected -> stylesheets.stream().noneMatch(stylesheet -> stylesheet.contains(expected)))
				.forEach(expected -> problems.add(path + " : no stylesheet " + expected + " in " + stylesheets));
		final HttpClient httpClient = HttpClient.newHttpClient();
		for (final String stylesheet : stylesheets) {
			final HttpResponse<String> css = httpClient.send(HttpRequest.newBuilder(URI.create(stylesheet)).GET().build(), HttpResponse.BodyHandlers.ofString());
			if (css.statusCode() != 200) {
				problems.add(path + " : " + stylesheet + " answers " + css.statusCode());
				continue;
			}
			final Set<URI> fontUris = new LinkedHashSet<>();
			final Matcher fontUrl = CSS_URL.matcher(css.body());
			while (fontUrl.find()) {
				fontUris.add(URI.create(stylesheet).resolve(fontUrl.group(1)));
			}
			for (final URI fontUri : fontUris) {
				final HttpResponse<byte[]> font = httpClient.send(HttpRequest.newBuilder(fontUri).GET().build(), HttpResponse.BodyHandlers.ofByteArray());
				if (font.statusCode() != 200 || font.body().length == 0) {
					problems.add(path + " : " + fontUri + " answers " + font.statusCode() + " (" + font.body().length + " bytes)");
				}
			}
		}
		return problems;
	}

	private static void sendKeysJs(final By elementBy, final String keysToSend) {
		final WebElement element = findElement(elementBy);
		((JavascriptExecutor) driver).executeScript("document.getElementById(\"" + element.getAttribute("id") + "\").value = \"" + keysToSend + "\";\n");
	}

	private static WebElement waitElement(final By byElement) throws InterruptedException {
		return waitElement(byElement, 1000);
	}

	private static WebElement waitElement(final By byElement, final long timeout) throws InterruptedException {
		final long start = System.currentTimeMillis();
		do {
			try {
				if (isElementPresent(byElement)) {
					Thread.sleep(250);
					return driver.findElement(byElement);
				}
			} catch (final Exception e) {
				//do nothing
			}
			Thread.sleep(100);
		} while (System.currentTimeMillis() - start < timeout);
		System.out.println(driver.getPageSource());
		throw new AssertionError("Element non trouvé en " + timeout + "ms : " + byElement.toString());
	}

	private static boolean isElementPresent(final By by) {
		try {
			driver.findElement(by);
			return true;
		} catch (final org.openqa.selenium.NoSuchElementException e) {
			return false;
		}
	}

	private static WebElement findElement(final By by) {
		try {
			return driver.findElement(by);
		} catch (final org.openqa.selenium.NoSuchElementException e) {
			System.out.println(driver.getPageSource());
			throw new NoSuchElementException(by.toString(), e);
		}
	}
}
