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
package io.vertigo.database.impl.timeseries;

import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

import javax.inject.Inject;

import io.vertigo.core.analytics.AnalyticsManager;
import io.vertigo.core.lang.Assertion;
import io.vertigo.core.util.StringUtil;
import io.vertigo.database.timeseries.ClusteredMeasure;
import io.vertigo.database.timeseries.DataFilter;
import io.vertigo.database.timeseries.Measure;
import io.vertigo.database.timeseries.TabularDatas;
import io.vertigo.database.timeseries.TimeFilter;
import io.vertigo.database.timeseries.TimeSeriesManager;
import io.vertigo.database.timeseries.TimedDatas;

/**
 * @author mlaroche
 *
 */
public class TimeSeriesManagerImpl implements TimeSeriesManager {

	public static final String WILDCARD_PLUGIN = "*";

	private static final String TIMESERIES_CATEGORY = "timeseries";

	/** Max length of a checked value (a name, a function or a time), checked before its pattern. */
	private static final int MAX_VALUE_LENGTH = 256;
	/** Name of a measure, a field, a tag, a filter key or a group by. */
	private static final Pattern IDENTIFIER_PATTERN = Pattern.compile("[A-Za-z0-9_.-]+");
	/** Aggregate function, with its numeric arguments (quantile__q_0.9). */
	private static final Pattern FUNCTION_PATTERN = Pattern.compile("(count|first|last|max|mean|median|min|mode|percentile|quantile|spread|stddev|sum)(__[A-Za-z]+_-?\\d+(\\.\\d+)?)*", Pattern.CASE_INSENSITIVE);
	private static final String DURATION_REGEX = "(\\d+(ns|us|ms|s|m|h|d|w|mo|y))+";
	/** Duration (1h, 6m). */
	private static final Pattern DURATION_PATTERN = Pattern.compile(DURATION_REGEX);
	/** Time : now(), now() +/- a duration, - a duration or an ISO date. */
	private static final Pattern TIME_PATTERN = Pattern.compile("now\\(\\)(\\s*[+-]\\s*" + DURATION_REGEX + ")?"
			+ "|-?\\s*" + DURATION_REGEX
			+ "|\\d{4}-\\d{2}-\\d{2}(T\\d{2}:\\d{2}(:\\d{2}(\\.\\d{1,9})?)?(Z|[+-]\\d{2}:\\d{2})?)?");

	private final AnalyticsManager analyticsManager;
	private final Map<String, TimeSeriesPlugin> timeSeriesPluginByDb = new HashMap<>();
	private final Optional<TimeSeriesPlugin> wildcardPluginOpt;

	@Inject
	public TimeSeriesManagerImpl(
			final AnalyticsManager analyticsManager,
			final List<TimeSeriesPlugin> timeSeriesPlugins) {
		Assertion.check()
				.isNotNull(analyticsManager)
				.isNotNull(timeSeriesPlugins);
		//---
		this.analyticsManager = analyticsManager;
		timeSeriesPlugins.forEach(
				plugin -> plugin.getDbNames()
						.forEach(dbName -> {
							Assertion.check().isFalse(timeSeriesPluginByDb.containsKey(dbName), "Db '{0}' already registered ", dbName);
							//---
							timeSeriesPluginByDb.put(dbName, plugin);

						}));
		//--- we try to find a wildcard plugins if any
		wildcardPluginOpt = Optional.ofNullable(timeSeriesPluginByDb.get(WILDCARD_PLUGIN));
	}

	@Override
	public void insertMeasure(final String dbName, final Measure measure) {
		analyticsManager.trace(
				TIMESERIES_CATEGORY,
				"/insertMeasure/" + dbName,
				tracer -> {
					tracer.setMeasure("size", 1.0);
					getPluginByDb(dbName).insertMeasure(dbName, measure);
				});

	}

	@Override
	public void insertMeasures(final String dbName, final List<Measure> measures) {
		analyticsManager.trace(
				TIMESERIES_CATEGORY,
				"/insertMeasure/" + dbName,
				tracer -> {
					tracer.setMeasure("size", measures.size());
					getPluginByDb(dbName).insertMeasures(dbName, measures);
				});

	}

	@Override
	public TimedDatas getTimeSeries(final String dbName, final List<String> measures, final DataFilter dataFilter, final TimeFilter timeFilter) {
		Assertion.check()
				.isNotBlank(dbName)
				.isNotNull(measures)
				.isNotNull(dataFilter)
				.isNotNull(timeFilter.dim());// we check dim is not null because we need it
		checkQuery(measures, dataFilter, timeFilter);
		//---
		return analyticsManager.traceWithReturn(
				TIMESERIES_CATEGORY,
				"/timed/" + dbName + "/" + dataFilter.measurement(),
				tracer -> getPluginByDb(dbName).getTimeSeries(dbName, measures, dataFilter, timeFilter));

	}

	@Override
	public TimedDatas getClusteredTimeSeries(final String dbName, final ClusteredMeasure clusteredMeasure, final DataFilter dataFilter, final TimeFilter timeFilter) {
		Assertion.check()
				.isNotBlank(dbName)
				.isNotNull(dataFilter)
				.isNotNull(timeFilter)
				.isNotNull(timeFilter.dim()) // we check dim is not null because we need it
				.isNotNull(clusteredMeasure);
		//---
		Assertion.check()
				.isNotBlank(clusteredMeasure.measure())
				.isNotNull(clusteredMeasure.thresholds())
				.isFalse(clusteredMeasure.thresholds().isEmpty(), "For clustering the measure '{0}' you need to provide at least one threshold", clusteredMeasure.measure());
		checkQuery(Collections.singletonList(clusteredMeasure.measure()), dataFilter, timeFilter);
		//we use the natural order
		clusteredMeasure.thresholds().sort(Comparator.naturalOrder());
		//---
		return analyticsManager.traceWithReturn(
				TIMESERIES_CATEGORY,
				"/clusturedTimed/" + dbName + "/" + dataFilter.measurement(),
				tracer -> getPluginByDb(dbName).getClusteredTimeSeries(dbName, clusteredMeasure, dataFilter, timeFilter));
	}

	@Override
	public TimedDatas getLastTabularDatas(final String dbName, final List<String> measures, final DataFilter dataFilter, final TimeFilter timeFilter, final String... groupBy) {
		checkQuery(measures, dataFilter, timeFilter, groupBy);
		//---
		return analyticsManager.traceWithReturn(
				TIMESERIES_CATEGORY,
				"/tabularTimed/" + dbName + "/" + dataFilter.measurement(),
				tracer -> getPluginByDb(dbName).getLastTabularDatas(dbName, measures, dataFilter, timeFilter, groupBy));
	}

	@Override
	public TabularDatas getTabularData(final String dbName, final List<String> measures, final DataFilter dataFilter, final TimeFilter timeFilter, final String... groupBy) {
		checkQuery(measures, dataFilter, timeFilter, groupBy);
		//---
		return analyticsManager.traceWithReturn(
				TIMESERIES_CATEGORY,
				"/tabular/" + dbName + "/" + dataFilter.measurement(),
				tracer -> getPluginByDb(dbName).getTabularData(dbName, measures, dataFilter, timeFilter, groupBy));
	}

	@Override
	public TabularDatas getTops(final String dbName, final String measure, final DataFilter dataFilter, final TimeFilter timeFilter, final String groupBy, final int maxRows) {
		checkQuery(Collections.singletonList(measure), dataFilter, timeFilter, groupBy);
		//---
		return analyticsManager.traceWithReturn(
				TIMESERIES_CATEGORY,
				"/tops/" + dbName + "/" + dataFilter.measurement(),
				tracer -> getPluginByDb(dbName).getTops(dbName, measure, dataFilter, timeFilter, groupBy, maxRows));
	}

	@Override
	public List<String> getTagValues(final String dbName, final String measurement, final String tag) {
		return analyticsManager.traceWithReturn(
				TIMESERIES_CATEGORY,
				"/tags/" + dbName + "/" + measurement,
				tracer -> getPluginByDb(dbName).getTagValues(dbName, measurement, tag));
	}

	/**
	 * Checks the names (measures, filter keys, group by), the functions and the times of a query : they are written in the query.
	 * The values of the filters are written as strings by the plugins.
	 */
	private static void checkQuery(final List<String> measures, final DataFilter dataFilter, final TimeFilter timeFilter, final String... groupBy) {
		Assertion.check()
				.isNotNull(measures)
				.isNotNull(dataFilter)
				.isNotNull(timeFilter)
				.isNotNull(groupBy);
		//---
		measures.forEach(TimeSeriesManagerImpl::checkMeasure);
		dataFilter.filters().keySet().forEach(filterKey -> checkPattern(IDENTIFIER_PATTERN, filterKey, "filter"));
		checkPattern(TIME_PATTERN, timeFilter.from(), "time");
		checkPattern(TIME_PATTERN, timeFilter.to(), "time");
		if (timeFilter.dim() != null) {
			checkPattern(DURATION_PATTERN, timeFilter.dim(), "duration");
		}
		for (final String groupByField : groupBy) {
			checkPattern(IDENTIFIER_PATTERN, groupByField, "group by");
		}
	}

	private static void checkMeasure(final String measure) {
		final int separatorIndex = measure != null ? measure.indexOf(':') : -1;
		if (separatorIndex == -1) {
			checkPattern(IDENTIFIER_PATTERN, measure, "measure");
		} else {
			checkPattern(IDENTIFIER_PATTERN, measure.substring(0, separatorIndex), "measure");
			checkPattern(FUNCTION_PATTERN, measure.substring(separatorIndex + 1), "function");
		}
	}

	private static void checkPattern(final Pattern pattern, final String value, final String kind) {
		if (value == null || value.length() > MAX_VALUE_LENGTH || !pattern.matcher(value).matches()) {
			throw new IllegalArgumentException(StringUtil.format("Unsupported {0} : {1}", kind, value));
		}
	}

	private TimeSeriesPlugin getPluginByDb(final String dbName) {
		Assertion.check().isNotBlank(dbName);
		// ---
		final TimeSeriesPlugin adequatePlugin = timeSeriesPluginByDb.get(dbName);
		if (adequatePlugin != null) {
			return adequatePlugin;
		}
		return wildcardPluginOpt.orElseThrow(() -> new IllegalArgumentException("No timeseries plugin found for db : '" + dbName + "'"));
	}

}
