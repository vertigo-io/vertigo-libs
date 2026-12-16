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
package io.vertigo.datastore.impl.entitystore.cache;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.vertigo.commons.CommonsFeatures;
import io.vertigo.core.node.AutoCloseableNode;
import io.vertigo.core.node.config.NodeConfig;
import io.vertigo.datamodel.criteria.Criteria;
import io.vertigo.datamodel.criteria.Criterions;
import io.vertigo.datamodel.data.definitions.DataDefinition;
import io.vertigo.datamodel.data.model.DtListState;
import io.vertigo.datamodel.data.model.Entity;

/**
 * Test of the urn of a list loaded by criteria.
 */
public final class DtListURIForCriteriaTest {
	private final DataDefinition dataDefinition = DataDefinition.builder("DtCountry").build();
	private AutoCloseableNode node;

	@BeforeEach
	public void setUp() {
		//the digest of the urn is computed by the CodecManager of the node
		node = new AutoCloseableNode(NodeConfig.builder()
				.addModule(new CommonsFeatures().build())
				.build());
	}

	@AfterEach
	public void tearDown() {
		if (node != null) {
			node.close();
		}
	}

	@Test
	public void testSameCriteriaSameUrn() {
		final String urn1 = urn(Criterions.isEqualTo(() -> "code", "FR"), DtListState.of(null));
		final String urn2 = urn(Criterions.isEqualTo(() -> "code", "FR"), DtListState.of(null));
		Assertions.assertEquals(urn1, urn2);
	}

	@Test
	public void testDifferentValues() {
		final String urnFr = urn(Criterions.isEqualTo(() -> "code", "FR"), DtListState.of(null));
		final String urnEq = urn(Criterions.isEqualTo(() -> "code", "Eq"), DtListState.of(null));
		Assertions.assertNotEquals(urnFr, urnEq);
	}

	@Test
	public void testValuesOfOtherTypes() {
		final String urnString = urn(Criterions.isEqualTo(() -> "code", "1"), DtListState.of(null));
		final String urnLong = urn(Criterions.isEqualTo(() -> "code", 1L), DtListState.of(null));
		final String urnNull = urn(Criterions.isNull(() -> "code"), DtListState.of(null));
		Assertions.assertNotEquals(urnString, urnLong);
		Assertions.assertNotEquals(urnString, urnNull);
	}

	@Test
	public void testSizeAndSort() {
		final String urnAll = urn(Criterions.isEqualTo(() -> "code", "FR"), DtListState.of(null));
		final String urn10 = urn(Criterions.isEqualTo(() -> "code", "FR"), DtListState.of(10));
		final String urnSortAsc = urn(Criterions.isEqualTo(() -> "code", "FR"), DtListState.of(null, 0, "aVeryLongSortFieldNameForTheCountriesOfTheWorld", false));
		final String urnSortDesc = urn(Criterions.isEqualTo(() -> "code", "FR"), DtListState.of(null, 0, "aVeryLongSortFieldNameForTheCountriesOfTheWorld", true));
		Assertions.assertNotEquals(urnAll, urn10);
		Assertions.assertNotEquals(urnAll, urnSortAsc);
		Assertions.assertNotEquals(urnSortAsc, urnSortDesc);
		//same length whatever the size and the sort
		Assertions.assertEquals(urnAll.length(), urnSortDesc.length());
	}

	private <E extends Entity> String urn(final Criteria<E> criteria, final DtListState dtListState) {
		return new DtListURIForCriteria<>(dataDefinition, criteria, dtListState).urn();
	}
}
