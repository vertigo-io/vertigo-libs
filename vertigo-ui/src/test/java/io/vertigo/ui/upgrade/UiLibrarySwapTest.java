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
package io.vertigo.ui.upgrade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * Library swap of the upgrade comparison : which libraries are swapped, and how their urls are rewritten.
 */
class UiLibrarySwapTest {
	private static final String NPM = "http://localhost:18080/test/vertigo-ui/static/3rdParty/cdn.jsdelivr.net/npm/";
	private static final Path THIRD_PARTY = Path.of("src/main/resources/io/vertigo/ui/static/3rdParty");
	private static final Path HEAD = Path.of("src/main/resources/io/vertigo/ui/components/common/layout/head.html");

	@Test
	void fromProperties() {
		final var properties = new Properties();
		assertEquals(List.of(), UiLibrarySwap.fromProperties(properties));

		properties.setProperty("quasar.candidate", "2.36.0");
		assertEquals(List.of(new UiLibrarySwap("quasar", "Quasar.version", "2.35.6", "2.36.0")), UiLibrarySwap.fromProperties(properties));

		properties.setProperty("vue.candidate", "3.5.47");
		properties.setProperty("vue.baseline", "3.5.39");
		assertEquals(List.of(
				new UiLibrarySwap("quasar", "Quasar.version", "2.35.6", "2.36.0"),
				new UiLibrarySwap("vue", "Vue.version", "3.5.39", "3.5.47")),
				UiLibrarySwap.fromProperties(properties));
	}

	@Test
	void missingBaselineIsTheDefaultVersion() {
		final var properties = new Properties();
		properties.setProperty("axios.candidate", "1.18.1");
		assertEquals(List.of(new UiLibrarySwap("axios", "axios.VERSION", "1.22.0", "1.18.1")), UiLibrarySwap.fromProperties(properties));
	}

	/**
	 * The swappable versions follow static/3rdParty and head.html : the default version is vendored, it is the last version
	 * of UiLibrarySwap, and the default baseline of every vendored candidate is vendored.
	 */
	@Test
	void defaultBaselinesAreVendored() throws IOException {
		final String head = Files.readString(HEAD);
		for (final String[] library : new String[][] {
				{ "quasar", "quasarVersion", "cdn.jsdelivr.net/npm" },
				{ "vue", "vueJsVersion", "cdn.jsdelivr.net/npm" },
				{ "axios", "axiosVersion", "cdn.jsdelivr.net/npm" },
				{ "vue-dsfr", "vueDsfrVersion", "dsfr" } }) {
			final Matcher defaultVersion = Pattern.compile("\\$\\{" + library[1] + "\\?:'([^']+)'\\}").matcher(head);
			assertTrue(defaultVersion.find(), library[1]);
			final Path folder = THIRD_PARTY.resolve(library[2]);
			final List<String> candidates;
			try (Stream<Path> paths = Files.list(folder)) {
				candidates = paths.map(path -> path.getFileName().toString())
						.filter(name -> name.startsWith(library[0] + "@"))
						.map(name -> name.substring(library[0].length() + 1))
						.toList();
			}
			assertTrue(candidates.contains(defaultVersion.group(1)), library[0] + " " + defaultVersion.group(1));
			//the last version of UiLibrarySwap is the head.html default : the baseline of a candidate which is not vendored
			final var notVendored = new Properties();
			notVendored.setProperty(library[0] + ".candidate", "0.0.0");
			assertEquals(defaultVersion.group(1), UiLibrarySwap.fromProperties(notVendored).get(0).baseline(), library[0]);
			for (final String candidate : candidates) {
				final var properties = new Properties();
				properties.setProperty(library[0] + ".candidate", candidate);
				final UiLibrarySwap swap = UiLibrarySwap.fromProperties(properties).get(0);
				assertTrue(candidates.contains(swap.baseline()) && !swap.baseline().equals(candidate), library[0] + " " + candidate + " : baseline " + swap.baseline());
			}
		}
	}

	@Test
	void rewritesAnyVendoredVersion() {
		final var quasar = new UiLibrarySwap("quasar", "Quasar.version", "2.35.6", "2.36.0");
		assertEquals(NPM + "quasar@2.36.0/dist/quasar.umd.prod.js", quasar.rewrite(NPM + "quasar@2.21.1/dist/quasar.umd.prod.js", "2.36.0"));
		assertEquals(NPM + "quasar@2.35.6/dist/quasar.css", quasar.rewrite(NPM + "quasar@2.36.0/dist/quasar.css", "2.35.6"));
		assertEquals(NPM + "vue@3.5.39/dist/vue.global.prod.js", quasar.rewrite(NPM + "vue@3.5.39/dist/vue.global.prod.js", "2.36.0"));
	}

	@Test
	void vueDsfr() {
		final var properties = new Properties();
		properties.setProperty("vue-dsfr.candidate", "8.22.0");
		properties.setProperty("vue-dsfr.baseline", "8.21.0");
		final var vueDsfr = new UiLibrarySwap("vue-dsfr", UiLibrarySwap.VUE_DSFR_VERSION_EXPRESSION, "8.21.0", "8.22.0");
		assertEquals(List.of(vueDsfr), UiLibrarySwap.fromProperties(properties));
		final String bundle = "http://localhost:18080/test/vertigo-ui/static/3rdParty/dsfr/vue-dsfr@8.21.0/vertigo-dsfr.umd.js?v=4.6.0";
		assertEquals(bundle.replace("8.21.0", "8.22.0"), vueDsfr.rewrite(bundle, "8.22.0"));
		// the vue swap leaves the vue-dsfr bundle
		assertEquals(bundle, new UiLibrarySwap("vue", "Vue.version", "3.5.46", "3.5.47").rewrite(bundle, "3.5.46"));
		// the bundle doesn't hold its vue-dsfr version : loaded (true) means the rewritten url was served
		assertEquals(Optional.empty(), vueDsfr.versionMismatch("dsfr", "8.22.0", Boolean.TRUE, true));
		assertEquals(Optional.of("dsfr : vue-dsfr not loaded instead of 8.22.0"), vueDsfr.versionMismatch("dsfr", "8.22.0", null, true));
	}

	@Test
	void versionMismatch() {
		final var quasar = new UiLibrarySwap("quasar", "Quasar.version", "2.35.6", "2.36.0");
		assertEquals(Optional.empty(), quasar.versionMismatch("movies", "2.36.0", "2.36.0", true));
		assertEquals(Optional.of("movies : quasar 2.35.6 instead of 2.36.0"), quasar.versionMismatch("movies", "2.36.0", "2.35.6", true));
		// requested but not loaded (the rewritten url answered 404 : version not vendored, or typo in the property)
		assertEquals(Optional.of("movies : quasar not loaded instead of 2.36.0"), quasar.versionMismatch("movies", "2.36.0", null, true));
		// not used by the page
		assertEquals(Optional.empty(), quasar.versionMismatch("my", "2.36.0", null, false));
	}

	@Test
	void externalUrls() {
		assertFalse(UiLibrarySwap.isExternal("http://localhost:18080/test/movies/"));
		assertFalse(UiLibrarySwap.isExternal(NPM + "quasar@2.36.0/dist/quasar.css"));
		assertTrue(UiLibrarySwap.isExternal("https://cdn.jsdelivr.net/npm/ol@10.4.0/dist/ol.js"));
		assertTrue(UiLibrarySwap.isExternal("https://m.media-amazon.com/images/x.jpg"));
		assertFalse(UiLibrarySwap.isExternal("data:image/png;base64,AAAA"));
	}
}
