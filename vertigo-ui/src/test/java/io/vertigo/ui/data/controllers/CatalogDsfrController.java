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

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import javax.inject.Inject;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import io.vertigo.datafactory.collections.model.FacetedQueryResult;
import io.vertigo.datafactory.collections.model.SelectedFacetValues;
import io.vertigo.datafactory.search.model.SearchQuery;
import io.vertigo.datamodel.data.model.DtList;
import io.vertigo.datamodel.data.model.DtListState;
import io.vertigo.datastore.impl.filestore.model.FSFile;
import io.vertigo.ui.core.ViewContext;
import io.vertigo.ui.core.ViewContextKey;
import io.vertigo.ui.data.domain.DtDefinitions.MovieIndexFields;
import io.vertigo.ui.data.domain.catalog.CatalogForm;
import io.vertigo.ui.data.domain.catalog.CatalogNode;
import io.vertigo.ui.data.domain.movies.Movie;
import io.vertigo.ui.data.domain.movies.MovieIndex;
import io.vertigo.ui.data.services.movies.MovieServices;
import io.vertigo.ui.data.services.support.SupportServices;
import io.vertigo.ui.impl.springmvc.argumentresolvers.ViewAttribute;
import io.vertigo.ui.impl.springmvc.controller.AbstractVSpringMvcController;

/**
 * Catalog of the DSFR components componentsDemoDsfr doesn't show (upgrade tests).
 */
@Controller
@RequestMapping("/catalogDsfr")
public class CatalogDsfrController extends AbstractVSpringMvcController {

	private static final ViewContextKey<Movie> MOVIE = ViewContextKey.of("movie");
	private static final ViewContextKey<CatalogForm> FORM = ViewContextKey.of("form");
	private static final ViewContextKey<CatalogNode> NODES = ViewContextKey.of("nodes");
	private static final ViewContextKey<String> CRITERIA = ViewContextKey.of("criteria");
	private static final ViewContextKey<FacetedQueryResult<MovieIndex, SearchQuery>> RESULT = ViewContextKey.of("result");

	@Inject
	private MovieServices movieServices;
	@Inject
	private SupportServices supportServices;

	@GetMapping("/")
	public void initContext(final ViewContext viewContext) throws URISyntaxException, IOException {
		final var movie = new Movie();
		movie.setTitle("Catalog movie");
		movie.setPictures(new ArrayList<>());
		// a file shown read only
		movie.setMainPicture(supportServices.saveFile(new FSFile("locked.csv", "text/csv", Paths.get(getClass().getResource("/data/insee.csv").toURI()))).getURI());
		final var form = new CatalogForm();
		form.setNodeIds(List.of(2L, 3L, 5L));
		final var result = movieServices.searchMovies("", SelectedFacetValues.empty().build(), DtListState.defaultOf(Movie.class), Optional.empty());
		viewContext.publishDto(MOVIE, movie)
				.publishDto(FORM, form)
				.publishDtList(NODES, DtList.of(
						CatalogNode.of(2, "France", null),
						CatalogNode.of(3, "Italia", null),
						CatalogNode.of(5, "Notation {{ 1+1 }}", null))) // a label written with double braces
				.publishRef(CRITERIA, "")
				.publishFacetedQueryResult(RESULT, MovieIndexFields.movId, result, CRITERIA)
				.toModeEdit();
	}

	@PostMapping("/_search")
	public ViewContext doSearch(
			final ViewContext viewContext,
			@ViewAttribute("criteria") final String criteria,
			@ViewAttribute("result") final SelectedFacetValues selectedFacetValues,
			final DtListState dtListState) {
		final var result = movieServices.searchMovies(criteria, selectedFacetValues, dtListState, Optional.empty());
		viewContext.publishFacetedQueryResult(RESULT, MovieIndexFields.movId, result, CRITERIA);
		return viewContext;
	}

	@PostMapping("/_save")
	public void doSave(final ViewContext viewContext, @ViewAttribute("movie") final Movie movie, @ViewAttribute("form") final CatalogForm form) {
		viewContext.publishDto(MOVIE, movie)
				.publishDto(FORM, form);
	}
}
