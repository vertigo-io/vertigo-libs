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

import java.time.Instant;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import javax.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.vertigo.commons.CommonsFeatures;
import io.vertigo.connectors.influxdb.InfluxDbFeatures;
import io.vertigo.core.node.AutoCloseableNode;
import io.vertigo.core.node.component.di.DIInjector;
import io.vertigo.core.node.config.BootConfig;
import io.vertigo.core.node.config.NodeConfig;
import io.vertigo.core.param.Param;
import io.vertigo.core.plugins.resource.classpath.ClassPathResourceResolverPlugin;
import io.vertigo.core.plugins.resource.url.URLResourceResolverPlugin;
import io.vertigo.database.DatabaseFeatures;

/**
 * Test of the IoT services.
 *
 * @author mlaroche
 */
public final class TimeSeriesTest {
	private static final String INFLUX_URL = System.getenv("INFLUX_URL") != null ? System.getenv("INFLUX_URL") : "http://docker-vertigo.part.klee.lan.net:8086";
	private static final String INFLUX_TOKEN = System.getenv("INFLUX_TOKEN") != null ? System.getenv("INFLUX_TOKEN") : "rytuvFE1f5JR4CPD1cOfr-74W2rL7tu1by-6DnO6zbTxMQy6foj7qtBMYSkFGT15Y1vjJCr5OP01Uci_ZdIlIA==";

	@Inject
	private TimeSeriesManager timeSeriesManager;

	private AutoCloseableNode node;

	@BeforeEach
	public void setUp() {
		node = new AutoCloseableNode(buildNodeConfig());
		DIInjector.injectMembers(this, node.getComponentSpace());
	}

	@AfterEach
	public void tearDown() {
		if (node != null) {
			node.close();
		}
	}

	@Test
	public void testInsertMeasure() {
		final Measure measure = Measure.builder("test")
				.time(Instant.now())
				.addField("temp", 12)
				.tag("location", "home")
				.build();
		timeSeriesManager.insertMeasure("vertigo-test", measure);
	}

	@Test
	public void testInsertMeasureBatch() {
		final Measure measure1 = Measure.builder("test")
				.time(Instant.now())
				.addField("temp", 11)
				.build();
		final Measure measure2 = Measure.builder("test")
				.time(Instant.now())
				.addField("temp", 12)
				.build();
		timeSeriesManager.insertMeasures("vertigo-test", List.of(measure1, measure2));
	}

	@Test
	public void testReadMeasures() {
		timeSeriesManager.getTimeSeries(
				"vertigo-test",
				Collections.singletonList("temp:mean"),
				DataFilter.builder("test").build(),
				TimeFilter.builder("-1h", "now()").withTimeDim("1m").build());
	}

	@Test
	public void testReadMeasuresClusteredTimeSeries() {
		timeSeriesManager.getClusteredTimeSeries(
				"vertigo-test",
				new ClusteredMeasure("temp:count", Arrays.asList(10, 20)),
				DataFilter.builder("test").build(),
				TimeFilter.builder("-1h", "now()").withTimeDim("1m").build());
	}

	@Test
	public void testReadLastTabularData() {

		timeSeriesManager.getLastTabularDatas(
				"vertigo-test",
				Collections.singletonList("temp"),
				DataFilter.builder("test").build(),
				TimeFilter.builder("- 1h", "now()").withTimeDim("1m").build());
	}

	@Test
	public void testReadMeasuresTabular() {
		timeSeriesManager.getTabularData(
				"vertigo-test",
				Collections.singletonList("temp:mean"),
				DataFilter.builder("test").build(),
				TimeFilter.builder("- 1h", "now()").withTimeDim("1m").build(),
				"home");
	}

	@Test
	public void testReadMeasuresTags() {
		timeSeriesManager.getTagValues(
				"vertigo-test",
				"temp",
				"myTag");
	}

	@Test
	public void testReadMeasuresTops() {
		timeSeriesManager.getTops(
				"vertigo-test",
				"temp:mean",
				DataFilter.builder("test").build(),
				TimeFilter.builder("-1h", "now()").withTimeDim("1m").build(),
				"temp",
				10);
	}

	/**
	 * Regression test : with multiple measures and no field filters,
	 * the Flux query builder must not generate "and ( or or )".
	 * (The single-field case already worked because empty string has length 0.)
	 */
	@Test
	public void testReadMeasuresWithMultipleFieldsAndEmptyFilter() {
		timeSeriesManager.getTimeSeries(
				"vertigo-test",
				List.of("temp:mean", "temp:sum"),
				DataFilter.builder("test").build(),
				TimeFilter.builder("-1h", "now()").withTimeDim("1m").build());
	}

	/**
	 * Same regression but via the tabular query path.
	 */
	@Test
	public void testReadTabularDataWithMultipleFieldsAndEmptyFilter() {
		timeSeriesManager.getTabularData(
				"vertigo-test",
				List.of("temp:mean", "temp:sum"),
				DataFilter.builder("test").build(),
				TimeFilter.builder("-1h", "now()").withTimeDim("1m").build(),
				"home");
	}

	/**
	 * The measures inserted are read : by tag value, by time and the values of a tag.
	 */
	@Test
	public void testReadInsertedMeasures() {
		final String run = UUID.randomUUID().toString(); // the measures of this test only
		final Instant now = Instant.now();
		timeSeriesManager.insertMeasures("vertigo-test", List.of(
				Measure.builder("testRead").time(now.minusSeconds(3)).addField("temp", 11).tag("location", "home").tag("run", run).build(),
				Measure.builder("testRead").time(now.minusSeconds(2)).addField("temp", 12).tag("location", "home").tag("run", run).build(),
				Measure.builder("testRead").time(now.minusSeconds(1)).addField("temp", 5).tag("location", "office").tag("run", run).build()));
		final DataFilter dataFilter = DataFilter.builder("testRead").addFilter("run", run).build();

		final TabularDatas tabularDatas = timeSeriesManager.getTabularData(
				"vertigo-test",
				List.of("temp:sum"),
				dataFilter,
				TimeFilter.builder("-1h", "now()").build(),
				"location");
		final Map<String, Double> sumByLocation = tabularDatas.tabularDataSeries().stream()
				.collect(Collectors.toMap(
						serie -> (String) serie.getValues().get("location"),
						serie -> ((Number) serie.getValues().get("temp:sum")).doubleValue()));
		Assertions.assertEquals(Map.of("home", 23.0, "office", 5.0), sumByLocation);

		final TimedDatas timedDatas = timeSeriesManager.getTimeSeries(
				"vertigo-test",
				List.of("temp:sum"),
				dataFilter,
				TimeFilter.builder("-1h", "now()").withTimeDim("1m").build());
		Assertions.assertFalse(timedDatas.timedDataSeries().isEmpty());
		Assertions.assertEquals(28.0, timedDatas.timedDataSeries().stream()
				.mapToDouble(serie -> ((Number) serie.getValues().get("temp:sum")).doubleValue())
				.sum());

		final List<String> locations = timeSeriesManager.getTagValues("vertigo-test", "testRead", "location");
		Assertions.assertTrue(locations.containsAll(List.of("home", "office")));
	}

	private NodeConfig buildNodeConfig() {
		return NodeConfig.builder()
				.withBoot(BootConfig.builder()
						.withLocales("fr_FR")
						.addPlugin(ClassPathResourceResolverPlugin.class)
						.addPlugin(URLResourceResolverPlugin.class)
						.build())
				.addModule(new InfluxDbFeatures().withInfluxDb(
						Param.of("host", INFLUX_URL),
						Param.of("token", INFLUX_TOKEN),
						Param.of("org", "vertigo")).build())
				.addModule(new CommonsFeatures()
						.build())
				.addModule(new DatabaseFeatures()
						.withTimeSeriesDataBase()
						.withInfluxDb(Param.of("dbNames", "vertigo-test;*"))
						.build())
				.build();
	}

}
