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
package io.vertigo.datafactory.plugins.search.elasticsearch;

import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import co.elastic.clients.elasticsearch._types.aggregations.Aggregate;
import co.elastic.clients.elasticsearch._types.aggregations.Buckets;
import co.elastic.clients.elasticsearch._types.aggregations.DoubleTermsBucket;
import co.elastic.clients.elasticsearch._types.aggregations.LongTermsBucket;
import co.elastic.clients.elasticsearch._types.aggregations.MultiBucketBase;
import co.elastic.clients.elasticsearch._types.aggregations.RangeBucket;
import co.elastic.clients.elasticsearch._types.aggregations.StringTermsBucket;
import co.elastic.clients.elasticsearch.core.SearchResponse;
import co.elastic.clients.elasticsearch.core.search.Hit;
import io.vertigo.core.lang.Assertion;
import io.vertigo.core.lang.Builder;
import io.vertigo.core.lang.VSystemException;
import io.vertigo.core.locale.LocaleMessageText;
import io.vertigo.core.util.StringUtil;
import io.vertigo.datafactory.collections.ListFilter;
import io.vertigo.datafactory.collections.definitions.FacetDefinition;
import io.vertigo.datafactory.collections.model.Facet;
import io.vertigo.datafactory.collections.model.FacetValue;
import io.vertigo.datafactory.collections.model.FacetedQueryResult;
import io.vertigo.datafactory.search.model.SearchQuery;
import io.vertigo.datamodel.data.definitions.DataDefinition;
import io.vertigo.datamodel.data.definitions.DataField;
import io.vertigo.datamodel.data.model.DataObject;
import io.vertigo.datamodel.data.model.DtList;

/**
 * Requête physique d'accès à ElasticSearch.
 * Le driver exécute les requêtes de façon synchrone dans le contexte transactionnelle de la ressource.
 * Compatible ElasticSearch 9 Java client.
 *
 * @author pchretien, npiedeloup
 * @param <I> Type de l'objet représentant l'index
 */
public final class ESFacetedQueryResultBuilder<I extends DataObject> implements Builder<FacetedQueryResult<I, SearchQuery>> {

	private static final String TOPHITS_SUBAGGREGATION_NAME = "top";

	private static final String EMPTY_TERM = "_empty_";

	private final ESDocumentCodec esDocumentCodec;
	private final DataDefinition indexDtDefinition;
	private final SearchResponse<Map> queryResponse;
	private final SearchQuery searchQuery;

	/**
	 * Constructor.
	 *
	 * @param esDocumentCodec Translation codec from Index Dto to document
	 * @param indexDtDefinition Index Dtdefinition
	 * @param queryResponse ES Query response
	 * @param searchQuery Search query
	 */
	public ESFacetedQueryResultBuilder(
			final ESDocumentCodec esDocumentCodec,
			final DataDefinition indexDtDefinition,
			final SearchResponse<Map> queryResponse,
			final SearchQuery searchQuery) {
		Assertion.check()
				.isNotNull(esDocumentCodec)
				.isNotNull(indexDtDefinition)
				.isNotNull(queryResponse)
				.isNotNull(searchQuery);
		//-----
		this.esDocumentCodec = esDocumentCodec;
		this.indexDtDefinition = indexDtDefinition;
		this.queryResponse = queryResponse;
		this.searchQuery = searchQuery;
	}

	/** {@inheritDoc} */
	@Override
	public FacetedQueryResult<I, SearchQuery> build() {
		final Map<I, Map<DataField, String>> resultHighlights = new HashMap<>();
		final Map<FacetValue, DtList<I>> resultCluster;
		final var dtc = new DtList<I>(indexDtDefinition);
		if (searchQuery.isClusteringFacet()) {
			final Map<String, I> dtcIndex = new LinkedHashMap<>();
			resultCluster = createCluster(dtcIndex, resultHighlights);
			dtc.addAll(dtcIndex.values());
		} else {
			for (final Hit<Map> hit : queryResponse.hits().hits()) {
				final var result = (I) esDocumentCodec.searchHit2DtIndex(indexDtDefinition, hit);
				dtc.add(result);
				final var highlights = createHighlight(hit, indexDtDefinition);
				resultHighlights.put(result, highlights);
			}
			resultCluster = Collections.emptyMap();
		}
		//On fabrique à la volée le résultat.
		final var facets = createFacetList(searchQuery, queryResponse);
		final var count = queryResponse.hits().total() != null ? queryResponse.hits().total().value() : 0;
		return new FacetedQueryResult<>(
				searchQuery.getFacetedQuery(),
				count,
				dtc,
				facets,
				searchQuery.isClusteringFacet() ? Optional.of(searchQuery.getClusteringFacetDefinition()) : Optional.empty(),
				resultCluster,
				resultHighlights,
				searchQuery);

	}

	private Map<FacetValue, DtList<I>> createCluster(
			final Map<String, I> dtcIndex,
			final Map<I, Map<DataField, String>> resultHighlights) {
		final Map<FacetValue, DtList<I>> resultCluster = new LinkedHashMap<>();
		final var facetDefinition = searchQuery.getClusteringFacetDefinition();
		final var facetAggregate = obtainAggregate(queryResponse, facetDefinition.getName());
		final var buckets = extractKeyedBuckets(facetAggregate);

		if (facetDefinition.isRangeFacet()) {
			for (final FacetValue facetRange : facetDefinition.getFacetRanges()) {
				final var bucket = buckets.get(facetRange.code());
				Assertion.check().isNotNull(bucket, "No bucket {0} found", facetRange.code());
				populateCluster(bucket, facetRange, resultCluster, dtcIndex, resultHighlights);
			}
		} else {
			for (final var entry : buckets.entrySet()) {
				final var facetValue = createFacetTermValue(entry.getKey(), facetDefinition);
				populateCluster(entry.getValue(), facetValue, resultCluster, dtcIndex, resultHighlights);
			}
		}
		return resultCluster;
	}

	@SuppressWarnings("unchecked")
	private void populateCluster(
			final MultiBucketBase bucket,
			final FacetValue facetValue,
			final Map<FacetValue, DtList<I>> resultCluster,
			final Map<String, I> dtcIndex,
			final Map<I, Map<DataField, String>> resultHighlights) {
		final var topHitsAggregate = bucket.aggregations().get(TOPHITS_SUBAGGREGATION_NAME);
		final var topHits = (List<Hit<Map>>) (List<?>) topHitsAggregate.topHits().hits().hits();
		final var facetDtc = new DtList<I>(indexDtDefinition);
		for (final Hit<Map> hit : topHits) {
			var result = dtcIndex.get(hit.id());
			if (result == null) {
				result = esDocumentCodec.searchHit2DtIndex(indexDtDefinition, hit);
				dtcIndex.put(hit.id(), result);
				final var highlights = createHighlight(hit, indexDtDefinition);
				resultHighlights.put(result, highlights);
			}
			facetDtc.add(result);
		}
		resultCluster.put(facetValue, facetDtc);
	}

	private static Map<DataField, String> createHighlight(final Hit<Map> hit, final DataDefinition resultDtDefinition) {
		final Map<DataField, String> highlights = new HashMap<>();
		final var highlightsMap = hit.highlight();

		if (highlightsMap != null) {
			for (final Map.Entry<String, List<String>> entry : highlightsMap.entrySet()) {
				final var fieldName = entry.getKey();
				if (resultDtDefinition.contains(fieldName)) { //We only keep highlights match on result's fields
					final var dtField = resultDtDefinition.getField(fieldName);
					final var sb = new StringBuilder();
					for (final String fragment : entry.getValue()) {
						sb.append("<hlfrag>").append(fragment).append("</hlfrag>");
					}
					highlights.put(dtField, sb.toString());
				}
			}
		}
		return highlights;
	}

	private static List<Facet> createFacetList(final SearchQuery searchQuery, final SearchResponse<Map> queryResponse) {
		final List<Facet> facets = new ArrayList<>();
		if (searchQuery.getFacetedQuery().isPresent() && queryResponse.aggregations() != null) {
			final var queryDefinition = searchQuery.getFacetedQuery().get().getDefinition();
			for (final FacetDefinition facetDefinition : queryDefinition.getFacetDefinitions()) {
				if (!searchQuery.getSkippedFacets().contains(facetDefinition.id())) {
					final var aggregate = obtainAggregate(queryResponse, facetDefinition.getName());
					if (aggregate != null) {
						final var facet = createFacet(facetDefinition, aggregate);
						facets.add(facet);
					}
				}
			}
		}
		return facets;
	}

	private static Aggregate obtainAggregate(final SearchResponse<Map> queryResponse, final String name) {
		// Check for filter wrapper first (multi-selectable facets pattern: name_filter wrapping name)
		final var filterAggregate = queryResponse.aggregations().get(name + "_filter");
		if (filterAggregate != null && filterAggregate.isFilter()) {
			return filterAggregate.filter().aggregations().get(name);
		}
		return queryResponse.aggregations().get(name);
	}

	private static Facet createFacet(final FacetDefinition facetDefinition, final Aggregate aggregate) {
		// On route selon la nature de l'agrégation ES9
		switch (aggregate._kind()) {
			// --- 1. Famille des Métriques (Single Value) ---
			case Avg:
			case Cardinality:
			case Max:
			case Min:
			case Sum:
			case ValueCount:
			case WeightedAvg:
			case SimpleValue:
			case SimpleLongValue:
				return createMetricFacet(facetDefinition, aggregate);

			// --- 2. Famille des Buckets ---
			case AdjacencyMatrix:
			case AutoDateHistogram:
			case Children:
			case Composite:
			case DateHistogram:
			case DateRange:
			case Dterms:
			case Filter:
			case Filters:
			case GeoDistance:
			case GeohashGrid:
			case GeohexGrid:
			case GeotileGrid:
			case Global:
			case Histogram:
			case IpPrefix:
			case IpRange:
			case Lrareterms:
			case Lterms:
			case Missing:
			case MultiTerms:
			case Nested:
			case Parent:
			case Range:
			case ReverseNested:
			case Sampler:
			case Siglterms:
			case Sigsterms:
			case Srareterms:
			case Sterms:
			case Umrareterms:
			case UnmappedSampler:
			case Umsigterms:
			case Umterms:
			case VariableWidthHistogram:
				if (facetDefinition.isRangeFacet()) {
					return createFacetRange(facetDefinition, aggregate);
				}
				return createTermFacet(facetDefinition, aggregate);

			// --- 3. Cas des CustomFacets (agrégations futures/inconnues) ---
			default:
				// Fallback dynamique si tu ajoutes un jour un nouveau type via JSON Custom
				if (isSingleValueMetric(aggregate)) {
					return createMetricFacet(facetDefinition, aggregate);
				}
				if (facetDefinition.isRangeFacet()) {
					return createFacetRange(facetDefinition, aggregate);
				}
				return createTermFacet(facetDefinition, aggregate);
		}
	}

	private static Facet createTermFacet(final FacetDefinition facetDefinition, final Aggregate aggregate) {
		final Map<FacetValue, Long> facetValues = new LinkedHashMap<>();
		final var buckets = extractKeyedDocCounts(aggregate);
		for (final Map.Entry<String, Long> bucket : buckets.entrySet()) {
			final var facetValue = createFacetTermValue(bucket.getKey(), facetDefinition);
			facetValues.put(facetValue, bucket.getValue());
		}
		return new Facet(facetDefinition, facetValues);
	}

	private static FacetValue createFacetTermValue(final String bucketValueAsString, final FacetDefinition facetDefinition) {
		final String label;
		final ListFilter listFilter;
		if (!StringUtil.isBlank(bucketValueAsString)) {
			label = bucketValueAsString;
		} else {
			label = EMPTY_TERM;
		}
		if (bucketValueAsString != null) {
			listFilter = ListFilter.ofTerm(facetDefinition.getDataField().name(), bucketValueAsString);
		} else {
			listFilter = ListFilter.of("!_exists_:" + facetDefinition.getDataField().name()); //only for null value, empty ones use FIELD:""
		}

		return new FacetValue(label, listFilter, LocaleMessageText.of(label));
	}

	private static Facet createFacetRange(final FacetDefinition facetDefinition, final Aggregate aggregate) {
		final Map<FacetValue, Long> rangeValues = new LinkedHashMap<>();

		final var buckets = extractKeyedDocCounts(aggregate);
		for (final FacetValue facetRange : facetDefinition.getFacetRanges()) {
			final var bucketCount = buckets.get(facetRange.code());
			Assertion.check().isNotNull(bucketCount, "No facet {0} found in result", facetRange.code());
			rangeValues.put(facetRange, bucketCount);
		}
		return new Facet(facetDefinition, rangeValues);
	}

	private static Facet createMetricFacet(final FacetDefinition facetDefinition, final Aggregate aggregate) {
		final Map<FacetValue, Long> facetValues = new LinkedHashMap<>();

		// Extraction de la valeur selon le Kind
		// ES returns null for metrics without value (avg, min, max... of no document)
		final var metricValue = switch (aggregate._kind()) {
			case Avg -> aggregate.avg().value();
			case Cardinality -> Double.valueOf(aggregate.cardinality().value()); //ES return long
			case Max -> aggregate.max().value();
			case Min -> aggregate.min().value();
			case Sum -> aggregate.sum().value();
			case ValueCount -> aggregate.valueCount().value();
			case WeightedAvg -> aggregate.weightedAvg().value();
			case SimpleValue -> aggregate.simpleValue().value();
			case SimpleLongValue -> Double.valueOf(aggregate.simpleLongValue().value());//ES return long
			default -> extractMetricValueDynamically(aggregate); // Fallback pour les _Custom ou métriques complexes qu'on essaierait d'extraire dynamiquement
		};

		if (metricValue != null) { // no value : facet without facetValue, rather than a misleading 0
			final var facetValue = new FacetValue(facetDefinition.getName(), ListFilter.of("_noOp:_"), LocaleMessageText.of(facetDefinition.getName()));

			// Application de la précision décimale
			final var decimalPrecision = Integer.parseInt(facetDefinition.getCustomParams().getOrDefault("_decimalPrecision", "0"));
			final var precisionMult = (long) Math.pow(10, decimalPrecision);

			facetValues.put(facetValue, Math.round(metricValue * precisionMult));
		}
		return new Facet(facetDefinition, facetValues);
	}

	/** Vérifie si l'agrégation possède une méthode value() (typique des SingleValueMetrics) */
	private static boolean isSingleValueMetric(final Aggregate aggregate) {
		try {
			aggregate._get().getClass().getMethod("value");
			return true;
		} catch (final NoSuchMethodException e) {
			return false;
		}
	}

	/** Extrait la valeur d'une métrique par réflexion si elle n'est pas dans les 'if' standards */
	private static Double extractMetricValueDynamically(final Aggregate aggregate) {
		try {
			final var specificAggregation = aggregate._get();
			final var valueMethod = specificAggregation.getClass().getMethod("value");
			final var value = (Number) valueMethod.invoke(specificAggregation); //may be a long, or null if no value
			return value != null ? value.doubleValue() : null;
		} catch (final Exception e) {
			throw new VSystemException(e, "Impossible d'extraire la valeur pour l'agrégation de métrique {0}", aggregate._kind());
		}
	}

	// --- Utility methods for ES9 Aggregate/Bucket extraction ---

	/**
	 * Extracts a map of (key -> docCount) from any bucket aggregate.
	 * Works for both array buckets (terms, range...) and keyed buckets (filters).
	 */
	private static Map<String, Long> extractKeyedDocCounts(final Aggregate aggregate) {
		final Map<String, Long> result = new LinkedHashMap<>();
		extractKeyedBuckets(aggregate).forEach((key, bucket) -> result.put(key, bucket.docCount()));
		return result;
	}

	private static Map<String, MultiBucketBase> extractKeyedBuckets(final Aggregate aggregate) {
		final Map<String, MultiBucketBase> result = new LinkedHashMap<>();
		final var specificAggregation = aggregate._get();

		try {
			final var bucketsMethod = specificAggregation.getClass().getMethod("buckets");
			final Buckets<?> bucketsContainer = (Buckets<?>) bucketsMethod.invoke(specificAggregation);

			if (bucketsContainer.isKeyed()) {
				bucketsContainer.keyed().forEach((key, bucket) -> result.put(key, (MultiBucketBase) bucket));
			} else {
				for (final var bucket : bucketsContainer.array()) {
					result.put(getBucketKey((MultiBucketBase) bucket), (MultiBucketBase) bucket);
				}
			}
		} catch (final ReflectiveOperationException e) {
			throw new VSystemException(e, "Cannot extract buckets from {0}", aggregate._kind());
		}
		return result;
	}

	/**
	 * Gets the key string from a bucket, regardless of its concrete bucket type.
	 */
	private static String getBucketKey(final MultiBucketBase bucket) {
		if (bucket instanceof final StringTermsBucket stb) {
			return stb.key().stringValue();
		} else if (bucket instanceof final LongTermsBucket ltb) {
			return ltb.keyAsString() != null ? ltb.keyAsString() : String.valueOf(ltb.key());
		} else if (bucket instanceof final DoubleTermsBucket dtb) {
			return dtb.keyAsString() != null ? dtb.keyAsString() : String.valueOf(dtb.key());
		} else if (bucket instanceof final RangeBucket rb) {
			return rb.key();
		}
		// Fallback
		return extractBucketKey(bucket);
	}

	/**
	 * Extrait le "code" (la clé) du bucket de manière dynamique.
	 * Indispensable car l'interface MultiBucketBase ne définit pas de méthode key().
	 */
	private static String extractBucketKey(final MultiBucketBase bucket) {
		try {
			// 1. Tente d'appeler la méthode "key()" (cas des Terms, Geohash, etc.)
			final var keyMethod = bucket.getClass().getMethod("key");
			final var keyObj = keyMethod.invoke(bucket);

			if (keyObj != null) {
				// Selon la version d'ES9, la clé peut être encapsulée dans un "FieldValue".
				// On tente d'appeler stringValue() si ça existe.
				try {
					return (String) keyObj.getClass().getMethod("stringValue").invoke(keyObj);
				} catch (final NoSuchMethodException e) {
					// Sinon (ex: String, Long, Double natif), le toString() suffit largement
					return keyObj.toString();
				}
			}
		} catch (final NoSuchMethodException | IllegalAccessException | InvocationTargetException e) {
			// 2. Fallback pour les RangeBuckets (qui n'ont pas key() mais keyAsString() ou from/to)
			try {
				final var keyAsStringMethod = bucket.getClass().getMethod("keyAsString");
				final var keyAsStringObj = keyAsStringMethod.invoke(bucket);
				if (keyAsStringObj != null) {
					return keyAsStringObj.toString();
				}
			} catch (final Exception ex) {
				// Ignoré, on gère l'erreur globale juste en dessous
			}
		}
		throw new VSystemException("Impossible de récupérer le code (clé) pour le bucket de type {0}", bucket.getClass().getSimpleName());
	}

}
