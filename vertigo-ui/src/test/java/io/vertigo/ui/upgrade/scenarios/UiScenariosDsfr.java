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

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Assertions;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.FilePayload;
import com.microsoft.playwright.options.AriaRole;

import io.vertigo.ui.upgrade.UiScenario;

/**
 * The DSFR components : the ones componentsDemoDsfr didn't show (page catalogDsfr), and the interactions on componentsDemoDsfr.
 */
public final class UiScenariosDsfr {
	private static final String FAMILY = "dsfr";
	private static final String CATALOG = "/catalogDsfr/";
	private static final String DEMO = "/componentsDemoDsfr/";
	private static final String TABLE_DEMO = "/dsfrTableDemo/";
	/** The year of the catalog movie, a text field */
	private static final String YEAR = "input[name='vContext[movie][year]']";
	private static final String ACCEPTED = "input[type=checkbox][name='vContext[form][accepted]']";
	/** The DSFR inputs are styled : their native input may be covered by its label */
	private static final Locator.CheckOptions FORCE = new Locator.CheckOptions().setForce(true);

	/** A text holding a quote (Saint-Jean-d'Angély), in the urls of the catalog : as written in the url */
	private static final Pattern CITY_PARAM = Pattern.compile(".*city=Saint-Jean-d'Ang%C3%A9ly$");

	private UiScenariosDsfr() {
		//util
	}

	private static void checkReadOnlyFile(final Page page) {
		final var readOnly = page.locator(".catalog-dsfr-upload-readonly");
		assertThat(readOnly.getByText("locked.csv").first()).isVisible();
		assertThat(readOnly.locator("input[type=file]")).isDisabled();
		assertThat(readOnly.locator("input[type=hidden]")).hasCount(0);
		// its download url holds a quote
		assertThat(readOnly.locator("a.fr-link--download")).hasAttribute("href", Pattern.compile(".*/commons/upload/Saint-Jean-d'Ang%C3%A9ly/download/.+"));
	}

	/** @return a pattern matching a class attribute holding this class (no Pattern.quote : the regex runs in javascript, without \Q \E) */
	private static Pattern cssClass(final String className) {
		return Pattern.compile("(^|\\s)" + className + "(\\s|$)");
	}

	public static List<UiScenario> scenarios() {
		return List.of(
				UiScenario.page("dsfr-catalog", FAMILY, CATALOG)
						.withChecks(page -> {
							assertThat(page.getByText("Catalog block").first()).isVisible(); // dsfr-block
							assertThat(page.locator(".fr-card").first()).containsText("Card content"); // dsfr-card
							assertThat(page.getByRole(AriaRole.LINK, new Page.GetByRoleOptions().setName("Second tab"))).isVisible(); // dsfr-tabnav
							assertThat(page.locator(".fr-unhidden-md a", new Page.LocatorOptions().setHasText("Anchor tab"))).hasAttribute("href", "#catalog-anchor");
							// dsfr-button-link : a link shown as a button, with a label or an icon only (its title is the accessible name)
							assertThat(page.getByRole(AriaRole.LINK, new Page.GetByRoleOptions().setName("Download").setExact(true))).hasClass(cssClass("fr-btn"));
							assertThat(page.getByRole(AriaRole.LINK, new Page.GetByRoleOptions().setName("Download the file"))).hasClass(cssClass("fr-icon-download-line"));
							assertThat(page.locator(".catalog-dsfr-label").first()).containsText("TITLE"); // dsfr-label
							// dsfr-select-multiple read : the labels of the selected values, as written (double braces included)
							assertThat(page.locator(".catalog-dsfr-select-multiple-read")).containsText("France, Italia, Notation {{ 1+1 }}");
							assertThat(page.locator(".catalog-dsfr-facets").getByText("Par type")).isVisible(); // dsfr-facets (values collapsed)
							// dsfr-tabnav, dsfr-tab, dsfr-button-link : their url holds a quote
							assertThat(page.locator(".fr-unhidden-md a", new Page.LocatorOptions().setHasText("City tab"))).hasAttribute("href", CITY_PARAM);
							assertThat(page.locator(".catalog-dsfr-tabs a.fr-tabs__tab")).hasAttribute("href", CITY_PARAM);
							assertThat(page.getByRole(AriaRole.LINK, new Page.GetByRoleOptions().setName("Download").setExact(true))).hasAttribute("href", CITY_PARAM);
						}),
				UiScenario.page("dsfr-dropzone-upload", FAMILY, CATALOG)
						.withActions(page -> page.locator(".catalog-dsfr-dropzone input[type=file]").first()
								.setInputFiles(new FilePayload("dsfr-upload.txt", "text/plain", "uploaded by the upgrade tests".getBytes(StandardCharsets.UTF_8))))
						.withChecks(page -> assertThat(page.locator(".catalog-dsfr-dropzone").getByText("dsfr-upload.txt").first()).isVisible()),
				// dsfr-v-fileupload read only : its file is listed, its input disabled, nothing posted for it ; kept by a save of the page
				UiScenario.page("dsfr-upload-readonly", FAMILY, CATALOG)
						.withActions(page -> {
							checkReadOnlyFile(page);
							submit(page, "#saveAction");
						})
						.withChecks(UiScenariosDsfr::checkReadOnlyFile),
				// dsfr-button-submit-confirm : its click asks the confirmation (a component state named with the action, holding a quote)
				// (its modal is not shown, as without a quote in the action : a known component bug)
				UiScenario.page("dsfr-submit-confirm", FAMILY, CATALOG)
						.withActions(page -> page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Save after confirmation")).click())
						.withChecks(page -> Assertions.assertEquals(Boolean.TRUE, page.evaluate("() => Object.entries(VUiPage.componentStates)"
								+ ".some(([key, state]) => key.includes(\"city=Saint-Jean-d'Ang\") && state.confirm === true)"))),
				// dsfr-autocomplete calls its service (urls holding a quote)
				UiScenario.page("dsfr-autocomplete", FAMILY, DEMO).withOverlay()
						.withActions(page -> {
							final Locator input = page.locator("#movieCompletion");
							centerAndClick(input);
							input.fill("Godf");
						})
						.withChecks(page -> assertThat(page.locator(".autocomplete-result", new Page.LocatorOptions().setHasText("The Godfather")).first()).isVisible()),
				UiScenario.page("dsfr-links", FAMILY, DEMO)
						.withChecks(page -> {
							// dsfr-link (vue component, used directly) : a download link with its detail, a simple link, a disabled one
							final var download = page.locator("a.fr-link--download", new Page.LocatorOptions().setHasText("Fichier CSV"));
							assertThat(download).hasClass(cssClass("fr-link"));
							assertThat(download).hasAttribute("download", Pattern.compile(".*")); // present, empty value
							assertThat(download).hasAttribute("href", Pattern.compile("componentsDemo/myFiles"));
							assertThat(download.locator(".fr-link__detail")).hasText("Fichier CSV");
							final var link = page.getByRole(AriaRole.LINK, new Page.GetByRoleOptions().setName("insee.csv").setExact(true));
							assertThat(link).hasClass(cssClass("fr-link"));
							assertThat(link).not().hasClass(cssClass("fr-btn"));
							assertThat(page.locator("a:not([href])", new Page.LocatorOptions().setHasText("Coucou n°3"))).hasClass(cssClass("fr-btn--secondary"));
							// vu:dsfr-button-link : the same vue component, as a button
							assertThat(page.getByRole(AriaRole.LINK, new Page.GetByRoleOptions().setName("Download insee.csv"))).hasClass(cssClass("fr-btn"));
						}),
				UiScenario.page("dsfr-select-multiple-open", FAMILY, DEMO).withOverlay()
						.withActions(page -> {
							centerAndClick(page.locator(".fr-select--menu[role=combobox]").first());
							final var menu = page.locator(".fr-select__menu").first();
							menu.locator("[role=option]").nth(0).click();
							menu.locator("[role=option]").nth(1).click();
						})
						.withChecks(page -> {
							final var combobox = page.locator(".fr-select--menu[role=combobox]").first();
							final var options = page.locator(".fr-select__menu").first().locator("[role=option]");
							assertThat(combobox).hasAttribute("aria-expanded", "true");
							assertThat(options.nth(0)).hasAttribute("aria-selected", "true");
							assertThat(options.nth(1)).hasAttribute("aria-selected", "true");
							assertThat(options.nth(2)).hasAttribute("aria-selected", "false");
							// two options selected : their labels are shown in the field
							assertThat(combobox).containsText(options.nth(0).textContent().trim() + ", " + options.nth(1).textContent().trim());
						}),
				UiScenario.page("dsfr-select-multiple-filter-all", FAMILY, DEMO).withOverlay()
						.withActions(page -> {
							centerAndClick(page.locator(".fr-select--menu[role=combobox]").first());
							final var menu = page.locator(".fr-select__menu").first();
							final var filter = menu.getByRole(AriaRole.TEXTBOX, new Locator.GetByRoleOptions().setName("Rechercher une option"));
							final String firstOption = menu.locator("[role=option]").nth(0).textContent().trim(); // not innerText : empty while the menu opens
							filter.fill(firstOption);
							assertThat(menu.locator("[role=option]")).hasCount(1);
							assertThat(menu.locator("[role=option]").first()).hasText(firstOption);
							filter.fill("");
							menu.getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Tout sélectionner")).click();
						})
						.withChecks(page -> {
							final var menu = page.locator(".fr-select__menu").first();
							assertThat(menu.locator("[role=option][aria-selected=false]")).hasCount(0);
							assertThat(menu.getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName("Tout désélectionner"))).isVisible();
							// more than two options selected : their count is shown
							assertThat(page.locator(".fr-select--menu[role=combobox]").first()).containsText(Pattern.compile("\\d+ options sélectionnées"));
						}),
				// read mode : dsfr-geolocation-read (a name holding a quote)
				UiScenario.page("dsfr-demo-read", FAMILY, DEMO + "read")
						.withChecks(page -> {
							assertThat(page.locator("#page").first()).isVisible();
							assertThat(page.locator("body")).not().containsText("{{");
						}),
				UiScenario.page("dsfr-dialog", FAMILY, DEMO).withOverlay()
						.withActions(page -> {
							page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Ouvre-moi")).first().click();
							page.getByRole(AriaRole.DIALOG).first().waitFor(); // a native dialog : no role attribute
						})
						.withChecks(page -> assertThat(page.getByRole(AriaRole.DIALOG).first()).isVisible()),
				UiScenario.page("dsfr-accordion", FAMILY, DEMO)
						.withActions(page -> page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Accordéon n°1")).first().click())
						.withChecks(page -> assertThat(page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Accordéon n°1")).first()).hasAttribute("aria-expanded", "true")),
				UiScenario.page("dsfr-date", FAMILY, DEMO)
						.withActions(page -> page.locator("input[type=date]").first().fill("2024-05-01"))
						.withChecks(page -> assertThat(page.locator("input[type=date]").first()).hasValue("2024-05-01")),
				// dsfr-text-field, dsfr-select, dsfr-radio, dsfr-checkbox : their values are saved with the page
				UiScenario.page("dsfr-inputs-save", FAMILY, CATALOG)
						.withActions(page -> {
							final var inputs = page.locator(".catalog-dsfr-inputs");
							inputs.locator(YEAR).fill("1999");
							inputs.locator("input[type=radio][value='3']").check(FORCE);
							inputs.locator(ACCEPTED).check(FORCE);
							assertThat(inputs.locator("select")).hasValue("3"); // the select shows the field of the radio
							submit(page, "#saveAction");
						})
						.withChecks(page -> {
							final var inputs = page.locator(".catalog-dsfr-inputs");
							assertThat(inputs.locator(YEAR)).hasValue("1999");
							assertThat(inputs.locator("select")).hasValue("3");
							assertThat(inputs.locator("input[type=radio][value='3']")).isChecked();
							assertThat(inputs.locator(ACCEPTED)).isChecked();
						}),
				// a value refused by its field : the field shows the error
				UiScenario.page("dsfr-input-error", FAMILY, CATALOG)
						.withActions(page -> {
							page.locator(".catalog-dsfr-inputs " + YEAR).fill("not a year");
							submit(page, "#saveAction");
						})
						.withChecks(page -> {
							assertThat(page.locator(".catalog-dsfr-inputs .fr-input-group--error")).isVisible();
							assertThat(page.locator(".catalog-dsfr-inputs .fr-input-group--error")).containsText("Ce champ doit contenir un nombre valide");
						}),
				// dsfr-table : its rows, its pagination, the selection of a row
				UiScenario.page("dsfr-table-select", FAMILY, DEMO)
						.withActions(page -> page.locator(".fr-table tbody tr").first().locator("input[type=checkbox]").check(FORCE))
						.withChecks(page -> {
							final var rows = page.locator(".fr-table tbody tr");
							assertThat(rows).hasCount(7);
							assertThat(rows.first().locator("td").first()).hasText("1003");
							assertThat(page.locator(".fr-pagination [aria-current=page]")).hasText("1");
							assertThat(rows.first().locator("input[type=checkbox]")).isChecked();
							assertThat(page.locator("main")).containsText(Pattern.compile("selection : \\[\\s*\"?1003"));
						}),
				// dsfr-table : its footer has the zones of the DSFR, the display actions next to the rows per page select, also without pagination
				UiScenario.page("dsfr-table-display-actions", FAMILY, TABLE_DEMO)
						.withChecks(page -> {
							final var footers = page.locator(".fr-table__footer");
							assertThat(footers).hasCount(3);
							final var paginated = footers.nth(0);
							assertThat(paginated.locator(":scope > div")).hasCount(2);
							assertThat(paginated.locator(".fr-table__footer--start select")).isVisible();
							assertThat(paginated.locator(".fr-table__footer--start").getByText("Columns")).isVisible();
							assertThat(paginated.locator(".fr-table__footer--middle .fr-pagination")).isVisible();
							final var notPaginated = footers.nth(1);
							assertThat(notPaginated.locator(".fr-pagination")).hasCount(0);
							assertThat(notPaginated.locator(".fr-table__footer--start").getByText("Columns")).isVisible();
							assertThat(footers.nth(2).getByText("Columns")).hasCount(0);
							// the rows per page select of each paginated table has its own id
							assertThat(page.locator("select[id$='-pagination-options']")).hasCount(2);
							assertThat(page.locator("#pagination-options")).hasCount(0);
						}),
				// dsfr-header : its navigation menu and its user menu open ; the footer of the layout
				UiScenario.page("dsfr-header-menus", FAMILY, DEMO).withOverlay()
						.withActions(page -> {
							final var navigationMenu = page.locator("header .fr-nav__btn", new Page.LocatorOptions().setHasText("Menu"));
							navigationMenu.click();
							assertThat(navigationMenu).hasAttribute("aria-expanded", "true");
							assertThat(page.locator("header .fr-nav .fr-menu").first()).isVisible();
							page.locator("header .fr-menu-header button.fr-menu__btn").click();
						})
						.withChecks(page -> {
							assertThat(page.locator("header .fr-menu-header button.fr-menu__btn")).hasAttribute("aria-expanded", "true");
							assertThat(page.locator("header .fr-menu-header").getByText("joenathang@pm.me")).isVisible();
							assertThat(page.locator("footer.fr-footer .fr-logo")).containsText("Vertigo");
						}));
	}
}
