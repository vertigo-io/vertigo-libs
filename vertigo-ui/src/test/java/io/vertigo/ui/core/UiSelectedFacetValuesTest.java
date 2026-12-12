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
package io.vertigo.ui.core;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.vertigo.core.node.AutoCloseableNode;
import io.vertigo.core.node.config.BootConfig;
import io.vertigo.core.node.config.DefinitionProviderConfig;
import io.vertigo.core.node.config.ModuleConfig;
import io.vertigo.core.node.config.NodeConfig;
import io.vertigo.core.node.definition.DefinitionProvider;
import io.vertigo.core.node.definition.DefinitionSpace;
import io.vertigo.core.node.definition.DefinitionSupplier;
import io.vertigo.datafactory.collections.definitions.FacetDefinition.FacetOrder;
import io.vertigo.datafactory.collections.definitions.FacetTermDefinitionSupplier;
import io.vertigo.datafactory.collections.model.FacetValue;
import io.vertigo.datamodel.DataModelFeatures;
import io.vertigo.datamodel.impl.smarttype.ModelDefinitionProvider;
import io.vertigo.ui.data.VuiTestSmartTypes;

/**
 * The selected values of a term facet, read from the view context.
 */
class UiSelectedFacetValuesTest {
	private AutoCloseableNode node;

	@BeforeEach
	void setUp() {
		node = new AutoCloseableNode(NodeConfig.builder()
				.withBoot(BootConfig.builder()
						.withLocales("fr_FR")
						.build())
				.addModule(new DataModelFeatures().build())
				.addModule(ModuleConfig.builder("test")
						.addDefinitionProvider(DefinitionProviderConfig.builder(ModelDefinitionProvider.class)
								.addDefinitionResource("smarttypes", VuiTestSmartTypes.class.getName())
								.addDefinitionResource("dtobjects", "io.vertigo.ui.data.domain.DtDefinitions")
								.build())
						.addDefinitionProvider(TestFacetDefinitionProvider.class)
						.build())
				.build());
	}

	@AfterEach
	void tearDown() {
		if (node != null) {
			node.close();
		}
	}

	@Test
	void testTermFacetValueWithQuote() {
		//a value is a phrase : its double quotes are escaped in the filter, the code is the value
		final FacetValue facetValueWithQuote = toFacetValue("Le \"Grand\"");
		Assertions.assertEquals("Le \"Grand\"", facetValueWithQuote.code());
		Assertions.assertEquals("movieType:\"Le \\\"Grand\\\"\"", facetValueWithQuote.listFilter().getFilterValue());
		//a value with a slash is unchanged
		Assertions.assertEquals("movieType:\"01/02/1990\"", toFacetValue("01/02/1990").listFilter().getFilterValue());
	}

	private static FacetValue toFacetValue(final String value) {
		final UiSelectedFacetValues uiSelectedFacetValues = new UiSelectedFacetValues();
		uiSelectedFacetValues.put("FctMovieType", List.of(value));
		return uiSelectedFacetValues.toSelectedFacetValues().getFacetValues("FctMovieType").get(0);
	}

	/**
	 * Term facet of the test.
	 */
	public static final class TestFacetDefinitionProvider implements DefinitionProvider {
		/** {@inheritDoc} */
		@Override
		public List<DefinitionSupplier> get(final DefinitionSpace definitionSpace) {
			return List.of(new FacetTermDefinitionSupplier("FctMovieType")
					.withDtDefinition("DtMovieIndex")
					.withFieldName("movieType")
					.withLabel("By type")
					.withOrder(FacetOrder.count));
		}
	}
}
