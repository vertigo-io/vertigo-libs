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
package io.vertigo.ui.upgrade.scenarios;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static io.vertigo.ui.upgrade.UiActions.centerAndClick;
import static io.vertigo.ui.upgrade.UiActions.submit;
import static io.vertigo.ui.upgrade.UiActions.waitVisible;

import java.util.List;
import java.util.regex.Pattern;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;
import com.microsoft.playwright.options.LoadState;

import io.vertigo.ui.data.controllers.TextEditorDemoController;
import io.vertigo.ui.upgrade.UiScenario;

/**
 * The demo pages of the test webapp, and the interactions on the components a Quasar changelog often touches.
 */
public final class UiScenariosPages {
	private static final String FAMILY = "pages";
	/** A text holding a quote (Saint-Jean-d'Angély), in the urls of the components demo : as written in the url */
	private static final Pattern CITY_PARAM = Pattern.compile(".*city=Saint-Jean-d'Ang%C3%A9ly$");
	/** The ajax notification is shown by vu:messages (a q-card), not as a Quasar notification. */
	private static final String AJAX_MESSAGE = ".q-card .q-item-label:has-text('Notif ajax')";
	/** The value of the text editor, as the form sends it */
	private static final String TEXT_EDITOR_VALUE = "input[name='vContext[movie][description]']";

	private UiScenariosPages() {
		//util
	}

	public static List<UiScenario> scenarios() {
		return List.of(
				UiScenario.page("movies", FAMILY, "/movies/")
						.withChecks(page -> assertThat(page.locator(".q-table tbody tr").first()).isVisible()),
				UiScenario.page("movie-read", FAMILY, "/movie/1000"),
				UiScenario.page("components-demo", FAMILY, "/componentsDemo/")
						.withChecks(page -> {
							// button-link : its url holds a quote
							assertThat(page.locator("a.q-btn", new Page.LocatorOptions().setHasText("go to movies")).first()).hasAttribute("href", CITY_PARAM);
							assertThat(page.locator("body")).not().containsText("{{");
						}),
				// button-link-confirm, button-submit-confirm : their dialog (named with the url or the action, holding a quote) opens
				UiScenario.page("components-confirm-link", FAMILY, "/componentsDemo/").withOverlay()
						.withActions(page -> {
							page.locator(".q-btn:not(a)", new Page.LocatorOptions().setHasText("go to movies")).first().click();
							waitVisible(page, ".q-dialog");
						})
						.withChecks(page -> assertThat(page.locator(".q-dialog a.q-btn", new Page.LocatorOptions().setHasText("let's go"))).hasAttribute("href", CITY_PARAM)),
				UiScenario.page("components-confirm-custom-actions", FAMILY, "/componentsDemo/").withOverlay()
						.withActions(page -> {
							page.locator(".q-btn:has-text('Save (confirm with custom actions)')").click();
							waitVisible(page, ".q-dialog");
						})
						.withChecks(page -> assertThat(page.locator(".q-dialog").first()).isVisible()),
				// button-submit : its action holds a quote ; the read mode shows geolocation-read (a name holding a quote)
				UiScenario.page("components-demo-read", FAMILY, "/componentsDemo/")
						.withActions(page -> submit(page, ".q-btn:has-text('Read')"))
						.withChecks(page -> {
							assertThat(page.locator(".q-btn:has-text('Edit')").first()).isVisible();
							assertThat(page.locator("body")).not().containsText("{{");
						}),
				// the autocompletes call their services (urls holding a quote)
				autocomplete("components-autocomplete", "MOV_ID"),
				autocomplete("components-autocomplete-multiple", "movIds"),
				autocomplete("components-chips-autocomplete", "Tags"),
				// values passed to the components : expressions evaluated, texts as they are
				UiScenario.page("passing-attributes", FAMILY, "/passingAttributes/")
						.withChecks(page -> {
							assertThat(page.getByText("Case #12 (contact@example.com, 100$)")).isVisible();
							assertThat(page.getByText("Link #first")).isVisible();
						}),
				UiScenario.page("modifiable-table", FAMILY, "/modifiableTableDemo/"),
				UiScenario.page("my", FAMILY, "/my/")
						.withChecks(page -> assertThat(page.locator("input[type=submit]")).isVisible()),
				UiScenario.page("components-demo-dsfr", FAMILY, "/componentsDemoDsfr/")
						.withChecks(page -> assertThat(page.getByRole(AriaRole.LINK, new Page.GetByRoleOptions().setName("insee.csv")).first()).isVisible()),
				UiScenario.page("file-upload", FAMILY, "/fileUploadDemo/"),
				UiScenario.page("movies-table-sorted", FAMILY, "/movies/")
						.withActions(page -> page.locator(".q-table th.sortable").first().click()),
				UiScenario.page("movie-edit", FAMILY, "/movie/1000")
						.withActions(UiScenariosPages::edit)
						.withChecks(page -> assertThat(page.locator("#saveAction")).isVisible()),
				UiScenario.page("movie-edit-select-open", FAMILY, "/movie/1000").withOverlay()
						.withActions(page -> {
							edit(page);
							centerAndClick(page.locator(".q-select .q-field__control").first());
							waitVisible(page, ".q-menu");
						})
						.withChecks(page -> assertThat(page.getByRole(AriaRole.OPTION).first()).isVisible()),
				UiScenario.page("movie-edit-date-popup", FAMILY, "/movie/1000").withOverlay()
						.withActions(page -> {
							edit(page);
							centerAndClick(page.locator(".q-icon:has-text('event')").first());
							waitVisible(page, ".q-date");
						})
						.withChecks(page -> assertThat(page.locator(".q-date").first()).isVisible()),
				UiScenario.page("movie-edit-time-popup", FAMILY, "/movie/1000").withOverlay()
						.withActions(page -> {
							edit(page);
							centerAndClick(page.locator(".q-icon:has-text('access_time')").first());
							waitVisible(page, ".q-time");
						})
						.withChecks(page -> assertThat(page.locator(".q-time").first()).isVisible()),
				UiScenario.page("movie-edit-autocomplete", FAMILY, "/movie/1000").withOverlay()
						.withActions(page -> {
							edit(page);
							final Locator autocomplete = page.locator(".q-select input.q-field__input >> visible=true").first();
							centerAndClick(autocomplete);
							autocomplete.fill("1");
							page.waitForTimeout(500);
						}),
				UiScenario.page("movie-edit-keyboard-focus", FAMILY, "/movie/1000")
						.withActions(page -> {
							edit(page);
							for (int i = 0; i < 4; i++) {
								page.keyboard().press("Tab");
							}
						}),
				UiScenario.page("movie-modal", FAMILY, "/movie/1000").withOverlay()
						.withActions(page -> {
							page.locator(".q-btn:has-text('OpenModal')").click();
							waitVisible(page, ".q-dialog");
						})
						.withChecks(page -> assertThat(page.locator(".q-dialog").first()).isVisible()),
				UiScenario.page("components-confirm-dialog", FAMILY, "/componentsDemo/").withOverlay()
						.withActions(page -> {
							page.locator(".q-btn:has-text('Save (confirm with attr)')").click();
							waitVisible(page, ".q-dialog");
						})
						.withChecks(page -> assertThat(page.locator(".q-dialog").first()).isVisible()),
				UiScenario.page("components-editor-focus", FAMILY, "/componentsDemo/") // vu:text-editor (TipTap)
						.withActions(page -> page.locator("[contenteditable=true] >> visible=true").first().click()),
				// vu:text-editor : the value of the page is kept at the opening (a plain text, shown in a paragraph)
				UiScenario.page("text-editor", FAMILY, "/textEditorDemo/")
						.withChecks(page -> {
							assertThat(page.locator(".demo-text-editor .tiptap p")).hasText(TextEditorDemoController.DESCRIPTION);
							assertThat(page.locator(TEXT_EDITOR_VALUE)).hasValue(TextEditorDemoController.DESCRIPTION);
						}),
				// vu:text-editor : the text formatted with the toolbar and the bubble menu, then saved
				UiScenario.page("text-editor-save", FAMILY, "/textEditorDemo/")
						.withActions(page -> {
							page.locator(".demo-text-editor .tiptap").click();
							page.keyboard().press("Control+A");
							page.keyboard().type("Saved text");
							page.keyboard().press("Control+A");
							page.locator(".demo-text-editor .v-wysiwyg > .toolbar button.mdi-format-bold").click();
							page.locator(".toolbar.bubble button.mdi-format-italic").click();
							page.locator(".demo-text-editor .v-wysiwyg > .toolbar button.mdi-format-list-bulleted").click();
							submit(page, "#saveAction");
						})
						.withChecks(page -> {
							assertThat(page.locator(".demo-text-editor .tiptap ul li strong em")).hasText("Saved text");
							assertThat(page.locator(TEXT_EDITOR_VALUE)).hasValue("<ul><li><p><strong><em>Saved text</em></strong></p></li></ul>");
						}),
				UiScenario.page("components-form-errors", FAMILY, "/componentsDemo/")
						.withActions(page -> {
							page.locator(".q-btn:has-text('Save (with DtObj Check)')").click();
							page.waitForLoadState(LoadState.NETWORKIDLE);
						})
						.withChecks(page -> assertThat(page.locator(".q-field--error").first()).isVisible()),
				UiScenario.page("notif", FAMILY, "/notifDemo/").withOverlay()
						.withActions(page -> {
							page.locator(".q-btn:has-text('Notif ajax')").click();
							waitVisible(page, AJAX_MESSAGE);
						})
						.withChecks(page -> assertThat(page.locator(AJAX_MESSAGE).first()).isVisible()),
				// drawer breakpoint (measured without the scrollbar since Quasar 2.28)
				UiScenario.page("movies-1040px", FAMILY, "/movies/").withWidth(1040),
				UiScenario.page("movies-1000px", FAMILY, "/movies/").withWidth(1000));
	}

	private static UiScenario autocomplete(final String name, final String label) {
		return UiScenario.page(name, FAMILY, "/componentsDemo/").withOverlay()
				.withActions(page -> {
					final Locator input = page.locator(".q-select", new Page.LocatorOptions().setHasText(label)).locator("input.q-field__input").first();
					centerAndClick(input);
					input.fill("Godf");
					waitVisible(page, ".q-menu");
				})
				.withChecks(page -> assertThat(page.getByRole(AriaRole.OPTION, new Page.GetByRoleOptions().setName("The Godfather"))).isVisible());
	}

	private static void edit(final Page page) {
		submit(page, "#editAction");
	}
}
