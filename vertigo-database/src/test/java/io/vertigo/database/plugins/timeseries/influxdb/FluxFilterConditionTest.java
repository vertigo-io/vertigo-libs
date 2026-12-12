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
package io.vertigo.database.plugins.timeseries.influxdb;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import io.vertigo.database.timeseries.DataFilter;
import io.vertigo.database.timeseries.TimeFilter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests for Flux query filter condition building.
 * Prevents regression of the empty filter bug that produced "and ( or  or )" in Flux queries.
 *
 * @author AEL
 */
public final class FluxFilterConditionTest {

	@Test
	public void testDataFilterCondition_WithNullFilter_ReturnsEmpty() {
		// No filter defined for "temperature"
		final DataFilter dataFilter = DataFilter.builder("test-measurement").build();

		final String condition = FluxInfluxDbTimeSeriesPlugin.buildDataFilterCondition(dataFilter, "temperature");

		assertTrue(condition.isEmpty());
	}

	@Test
	public void testDataFilterCondition_WithWildcardFilter_ReturnsFieldEquals() {
		final DataFilter dataFilter = DataFilter.builder("test-measurement").addFilter("temperature", "*").build();

		final String condition = FluxInfluxDbTimeSeriesPlugin.buildDataFilterCondition(dataFilter, "temperature");

		assertEquals("(r._field ==\"temperature\")", condition);
	}

	@Test
	public void testDataFilterCondition_WithValueFilter_ReturnsFieldAndValueEquals() {
		final DataFilter dataFilter = DataFilter.builder("test-measurement").addFilter("temperature", "25").build();

		final String condition = FluxInfluxDbTimeSeriesPlugin.buildDataFilterCondition(dataFilter, "temperature");

		assertEquals("(r._field ==\"temperature\" and r._value =\"25\")", condition);
	}

	@Test
	public void testStreamWithNullFilters_JoinProducesValidFlux() {
		// Simulates what buildGlobalDataVariable does: multiple fields, some without filters
		final DataFilter dataFilter = DataFilter.builder("test-measurement").addFilter("humidity", "80").build();

		final String joinedCondition = Stream.of("temperature", "humidity", "pressure")
				.map(field -> FluxInfluxDbTimeSeriesPlugin.buildDataFilterCondition(dataFilter, field))
				.filter(condition -> !condition.isEmpty())
				.collect(Collectors.joining(" or "));

		// Only humidity should appear, no leading/trailing "or"
		assertEquals("(r._field ==\"humidity\" and r._value =\"80\")", joinedCondition);
	}

	@Test
	public void testStreamWithAllNullFilters_JoinProducesEmpty() {
		// Regression test: empty filter produced "and ( or  or  or )" before fix
		final DataFilter dataFilter = DataFilter.builder("test-measurement").build();

		final String joinedCondition = Stream.of("temperature", "humidity", "pressure")
				.map(field -> FluxInfluxDbTimeSeriesPlugin.buildDataFilterCondition(dataFilter, field))
				.filter(condition -> !condition.isEmpty())
				.collect(Collectors.joining(" or "));

		// Must be empty, NOT " or  or  or "
		assertEquals("", joinedCondition);
	}

	@Test
	public void testStreamWithMixedFilters_JoinProducesValidFlux() {
		final DataFilter dataFilter = DataFilter.builder("test-measurement")
				.addFilter("temperature", "*")
				.addFilter("pressure", "1013")
				.build();

		final String joinedCondition = Stream.of("temperature", "humidity", "pressure")
				.map(field -> FluxInfluxDbTimeSeriesPlugin.buildDataFilterCondition(dataFilter, field))
				.filter(condition -> !condition.isEmpty())
				.collect(Collectors.joining(" or "));

		assertEquals("(r._field ==\"temperature\") or (r._field ==\"pressure\" and r._value =\"1013\")", joinedCondition);
	}

	@Test
	public void testDataFilterConditionValueEscaped() {
		final DataFilter dataFilter = DataFilter.builder("test-measurement").addFilter("screen", "15.6\" ${size}").build();

		final String condition = FluxInfluxDbTimeSeriesPlugin.buildDataFilterCondition(dataFilter, "screen");

		assertEquals("(r._field ==\"screen\" and r._value =\"15.6\\\" \\${size}\")", condition);
	}

	@Test
	public void testGlobalDataVariableValuesEscaped() {
		final DataFilter dataFilter = DataFilter.builder("disk \"C\"")
				.addFilter("path", "C:\\data")
				.build();
		final TimeFilter timeFilter = TimeFilter.builder("-1h", "now()").build();

		final String dataVariable = FluxInfluxDbTimeSeriesPlugin.buildGlobalDataVariable("vertigo-test", List.of("used:mean"), dataFilter, timeFilter);

		assertTrue(dataVariable.contains("r._measurement == \"disk \\\"C\\\"\""), dataVariable);
		assertTrue(dataVariable.contains(" and r.path==\"C:\\\\data\""), dataVariable);
	}

}
