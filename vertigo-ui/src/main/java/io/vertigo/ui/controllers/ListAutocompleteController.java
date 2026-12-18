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
package io.vertigo.ui.controllers;

import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.function.UnaryOperator;

import javax.inject.Inject;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

import io.vertigo.account.authorization.VSecurityException;
import io.vertigo.commons.transaction.VTransactionManager;
import io.vertigo.commons.transaction.VTransactionWritable;
import io.vertigo.core.locale.LocaleMessageText;
import io.vertigo.datafactory.collections.CollectionsManager;
import io.vertigo.datamodel.data.definitions.DataDefinition;
import io.vertigo.datamodel.data.definitions.DataField;
import io.vertigo.datamodel.data.model.DataObject;
import io.vertigo.datamodel.data.model.DtList;
import io.vertigo.ui.core.ViewContext;
import io.vertigo.ui.impl.springmvc.controller.AbstractVSpringMvcController;

/**
 * Service web de l'autocomplete des listes.
 * @author npiedeloup
 */
@Controller
@RequestMapping("/autocomplete")
public final class ListAutocompleteController extends AbstractVSpringMvcController {
	private static final String FIELD_NOT_ALLOWED_MESSAGE = "Field not allowed";

	@Inject
	private CollectionsManager collectionsManager;
	@Inject
	private VTransactionManager transactionManager; //used for search in linked masterdatalist

	@PostMapping("/_searchFullText")
	@ResponseBody
	public List searchFullText(
			final ViewContext viewContext,
			@RequestParam("terms") final String terms,
			@RequestParam("list") final String list,
			@RequestParam("valueField") final String valueField,
			@RequestParam("labelField") final String labelField) {

		final DataDefinition dtDefinition = checkSearchedField(viewContext, list, labelField);
		final Collection<DataField> searchedFields = Collections.singletonList(dtDefinition.getField(labelField));
		//-----
		final UnaryOperator<DtList<DataObject>> fullTextFilter = collectionsManager.createIndexDtListFunctionBuilder()
				.filter(terms != null ? terms : "", 20, searchedFields)
				.build();
		return loadList(viewContext, list, fullTextFilter, valueField, labelField);
	}

	@PostMapping("/_searchByValue")
	@ResponseBody
	public List searchByValue(
			final ViewContext viewContext,
			@RequestParam("value") final String value,
			@RequestParam("list") final String list,
			@RequestParam("valueField") final String valueField,
			@RequestParam("labelField") final String labelField) {
		checkSearchedField(viewContext, list, valueField);
		//-----
		final UnaryOperator<DtList<DataObject>> byValueFilter = collectionsManager.createIndexDtListFunctionBuilder()
				.filterByValue(valueField, value)
				.build();
		return loadList(viewContext, list, byValueFilter, valueField, labelField);
	}

	/**
	 * Checks the searched field on the definition of a list of the context : the list is not read here.
	 * The searched field must be a field of the list ; a field with a modifier (_fmt, _display) is only returned.
	 * @return the definition of the list
	 */
	private static DataDefinition checkSearchedField(final ViewContext viewContext, final String list, final String searchedField) {
		final DataDefinition dataDefinition = viewContext.getUiList(() -> list).getDtDefinition();
		if (!dataDefinition.contains(searchedField)) {
			throw new VSecurityException(LocaleMessageText.of(FIELD_NOT_ALLOWED_MESSAGE));
		}
		return dataDefinition;
	}

	/**
	 * The results are sent as the page sends this list (same transformers), only the fields the page sends to the client
	 * (checked by listForClient before reading the list) ; a field the page sends as a protected value is not searched :
	 * the result is empty and the list is not read.
	 */
	private List loadList(final ViewContext viewContext, final String list, final UnaryOperator<DtList<DataObject>> listFilter,
			final String valueField, final String labelField) {
		final HashSet<String> fieldsForClient = new HashSet<>();
		fieldsForClient.add(valueField);
		fieldsForClient.add(labelField);
		return viewContext.asMap().listForClient(list, fieldsForClient, () -> {
			try (final VTransactionWritable transaction = transactionManager.createCurrentTransaction()) { //Open a transaction because all fields are indexed. If there is a MDL it is loaded too.
				final DtList dtList = viewContext.getUiList(() -> list).mergeAndCheckInput(Collections.emptyList(), getUiMessageStack());
				return listFilter.apply(dtList);
			}
		});
	}

}
