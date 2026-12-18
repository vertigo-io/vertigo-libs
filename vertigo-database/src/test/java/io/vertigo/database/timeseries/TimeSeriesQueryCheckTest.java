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
package io.vertigo.database.timeseries;

import java.util.Arrays;
import java.util.List;

import javax.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.vertigo.commons.CommonsFeatures;
import io.vertigo.core.node.AutoCloseableNode;
import io.vertigo.core.node.component.di.DIInjector;
import io.vertigo.core.node.config.BootConfig;
import io.vertigo.core.node.config.NodeConfig;
import io.vertigo.database.DatabaseFeatures;

/**
 * Test of the checks of the queries of the time series (names, functions and times), without time series database.
 */
public final class TimeSeriesQueryCheckTest {
	private static final String DB_NAME = "vertigo-test";

	@Inject
	private TimeSeriesManager timeSeriesManager;

	private AutoCloseableNode node;

	@BeforeEach
	public void setUp() {
		node = new AutoCloseableNode(NodeConfig.builder()
				.withBoot(BootConfig.builder()
						.withLocales("fr_FR")
						.build())
				.addModule(new CommonsFeatures()
						.build())
				.addModule(new DatabaseFeatures()
						.withTimeSeriesDataBase()
						.withFakeTimeseries()
						.build())
				.build());
		DIInjector.injectMembers(this, node.getComponentSpace());
	}

	@AfterEach
	public void tearDown() {
		if (node != null) {
			node.close();
		}
	}

	@Test
	public void testUsualQueries() {
		final DataFilter dataFilter = DataFilter.builder("temperature").addFilter("equipment", "ms01").addFilter("site", "Saint-Jean-d'Angély \"North\"").build();
		for (final String from : List.of("-1h", "- 1h", "-365d", "now() - 3d", "now()-1w", "2026-12-01", "2026-12-01T08:00:00Z", "2026-12-01T08:00:00.500+01:00")) {
			final TimeFilter timeFilter = TimeFilter.builder(from, "now() + 1h").withTimeDim("6m").build();
			timeSeriesManager.getTimeSeries(DB_NAME, List.of("value:mean", "value:MAX", "duration:quantile__q_0.9", "duration:QUANTILE__Q_0.9"), dataFilter, timeFilter);
		}
		final TimeFilter timeFilter = TimeFilter.builder("-3d", "now()").withTimeDim("1h").build();
		timeSeriesManager.getClusteredTimeSeries(DB_NAME, new ClusteredMeasure("value:count", Arrays.asList(10, 20)), dataFilter, timeFilter);
		timeSeriesManager.getTabularData(DB_NAME, List.of("sql_count:mean", "duration:median"), dataFilter, timeFilter, "name", "feature.type");
		timeSeriesManager.getLastTabularDatas(DB_NAME, List.of("value", "equipment"), dataFilter, timeFilter, "name");
		timeSeriesManager.getTops(DB_NAME, "duration:sum", dataFilter, timeFilter, "name", 10);
	}

	@Test
	public void testUnsupportedNames() {
		final TimeFilter timeFilter = TimeFilter.builder("-3d", "now()").withTimeDim("1h").build();
		final DataFilter dataFilter = DataFilter.builder("temperature").build();
		Assertions.assertThrows(IllegalArgumentException.class,
				() -> timeSeriesManager.getTimeSeries(DB_NAME, List.of("temperature (C):mean"), dataFilter, timeFilter));
		Assertions.assertThrows(IllegalArgumentException.class,
				() -> timeSeriesManager.getTimeSeries(DB_NAME, List.of("value:mean"), DataFilter.builder("temperature").addFilter("equipment name", "ms01").build(), timeFilter));
		Assertions.assertThrows(IllegalArgumentException.class,
				() -> timeSeriesManager.getTabularData(DB_NAME, List.of("value:mean"), dataFilter, timeFilter, "site name"));
		Assertions.assertThrows(IllegalArgumentException.class,
				() -> timeSeriesManager.getTops(DB_NAME, "value:mean", dataFilter, timeFilter, "site name", 10));
	}

	@Test
	public void testUnsupportedFunctions() {
		final TimeFilter timeFilter = TimeFilter.builder("-3d", "now()").withTimeDim("1h").build();
		final DataFilter dataFilter = DataFilter.builder("temperature").build();
		Assertions.assertThrows(IllegalArgumentException.class,
				() -> timeSeriesManager.getTimeSeries(DB_NAME, List.of("value:average"), dataFilter, timeFilter));
		Assertions.assertThrows(IllegalArgumentException.class,
				() -> timeSeriesManager.getTimeSeries(DB_NAME, List.of("value:quantile__q_high"), dataFilter, timeFilter));
		Assertions.assertThrows(IllegalArgumentException.class,
				() -> timeSeriesManager.getClusteredTimeSeries(DB_NAME, new ClusteredMeasure("value:average", Arrays.asList(10, 20)), dataFilter, timeFilter));
	}

	@Test
	public void testUnsupportedTimes() {
		final DataFilter dataFilter = DataFilter.builder("temperature").build();
		Assertions.assertThrows(IllegalArgumentException.class,
				() -> timeSeriesManager.getTimeSeries(DB_NAME, List.of("value:mean"), dataFilter, TimeFilter.builder("yesterday", "now()").withTimeDim("1h").build()));
		Assertions.assertThrows(IllegalArgumentException.class,
				() -> timeSeriesManager.getTimeSeries(DB_NAME, List.of("value:mean"), dataFilter, TimeFilter.builder("-3d", "today").withTimeDim("1h").build()));
		Assertions.assertThrows(IllegalArgumentException.class,
				() -> timeSeriesManager.getTimeSeries(DB_NAME, List.of("value:mean"), dataFilter, TimeFilter.builder("-3d", "now()").withTimeDim("one hour").build()));
	}

	@Test
	public void testTooLongValues() {
		final TimeFilter timeFilter = TimeFilter.builder("-3d", "now()").withTimeDim("1h").build();
		final DataFilter dataFilter = DataFilter.builder("temperature").build();
		Assertions.assertThrows(IllegalArgumentException.class,
				() -> timeSeriesManager.getTimeSeries(DB_NAME, List.of("value:max" + "__q_1".repeat(5_000)), dataFilter, timeFilter));
		Assertions.assertThrows(IllegalArgumentException.class,
				() -> timeSeriesManager.getTimeSeries(DB_NAME, List.of("value:mean"), dataFilter, TimeFilter.builder("-3d", "now()").withTimeDim("1h".repeat(10_000)).build()));
		Assertions.assertThrows(IllegalArgumentException.class,
				() -> timeSeriesManager.getTimeSeries(DB_NAME, List.of("value:mean"), dataFilter, TimeFilter.builder("-" + "1h".repeat(10_000), "now()").withTimeDim("1h").build()));
	}
}
