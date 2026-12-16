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
package io.vertigo.datafactory.impl.search.dsl;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import io.vertigo.core.lang.Assertion;
import io.vertigo.core.lang.VSystemException;
import io.vertigo.core.lang.VUserException;
import io.vertigo.core.util.BeanUtil;
import io.vertigo.datafactory.collections.ListFilter;
import io.vertigo.datafactory.collections.definitions.ListFilterBuilder;
import io.vertigo.datafactory.impl.search.SearchResource;
import io.vertigo.datafactory.impl.search.dsl.model.DslBlockQuery;
import io.vertigo.datafactory.impl.search.dsl.model.DslExpression;
import io.vertigo.datafactory.impl.search.dsl.model.DslField;
import io.vertigo.datafactory.impl.search.dsl.model.DslFixedQuery;
import io.vertigo.datafactory.impl.search.dsl.model.DslMultiExpression;
import io.vertigo.datafactory.impl.search.dsl.model.DslMultiField;
import io.vertigo.datafactory.impl.search.dsl.model.DslQuery;
import io.vertigo.datafactory.impl.search.dsl.model.DslRangeQuery;
import io.vertigo.datafactory.impl.search.dsl.model.DslTermQuery;
import io.vertigo.datafactory.impl.search.dsl.model.DslTermQuery.EscapeMode;
import io.vertigo.datafactory.impl.search.dsl.model.DslUserCriteria;
import io.vertigo.datafactory.impl.search.dsl.rules.DslParserUtil;

/**
 * Default builder from Criteria to ListFilter with a query pattern with DSL.
 * Pattern syntax is easy :
 * #QUERY# : criteria.toString() : use this when Criteria is a user string
 * #MY_FIELD# : criteria.myField
 * #MY_FIELD#!(myDefault) : criteria.myField!=null?criteria.myField:myDefault
 * QueryString modifier must be add into the ## and will be repeated for all word (separated by regexp \p{White_Space})
 *
 * example:
 * "" // all result
 * #QUERY# //directly use user's query as is
 * code:"#code#" //CODE equals strictly
 * comment:#comment*# //COMMENT contains words prefixed with criteria's comment words (all words)
 * comment:#+comment*# //COMMENT MUST contains all words prefixed with criteria's comment words (all words)
 * year:[#yearMin# TO #yearMax#] //YEAR between crieteria's year_min and year_max
 * +(addr1:#address# addr2:#address#) //criteria ADDRESS field should be in ADDR1 or ADDR2 index's fields
 * For more info, look for ElasctiSearch QueryString Syntax
 *
 * @see "https://www.elastic.co/guide/en/elasticsearch/reference/current/query-dsl-query-string-query.html#query-string-syntax"
 *
 *      The syntax of a user criteria is read with a white list (see DslUserCriteriaRule) : what is out of it is a text.
 *      The text of a user criteria is always in a block of its field : field:(text).
 *      If a user criteria contains XXX:yyyy on an allowed field (withAllowedFields), it is a restriction of the user, added out of
 *      the query pattern (+(pattern) +XXX:(yyyy)) ; on another field, it is a text (XXX\:yyyy)
 *
 * @author npiedeloup
 * @param <C> Criteria type
 */
public final class DslListFilterBuilder<C> implements ListFilterBuilder<C> {

	private static final String USER_QUERY_KEYWORD = "query";

	private static final Set<String> RESERVED_QUERY_KEYWORDS = Set.of("AND", "OR", "NOT", "*");
	private static final String QUERY_RESERVERD_PATTERN_STR = "(?i)([\\+\\-\\=\\&\\|\\>\\<\\!\\(\\)\\{\\}\\[\\]\\^\"\\~\\*\\?\\:\\\\\\/])|((?<=\\s|^)(OR|AND)(?=\\s|$))";
	private static final Pattern QUERY_RESERVERD_PATTERN = Pattern.compile(QUERY_RESERVERD_PATTERN_STR);
	private static final int MAX_CRITERIA_LENGTH = 5000; //characters of a user criteria
	private static final String OPEN_BRACKETS = "([{";
	private static final String CLOSE_BRACKETS = ")]}";
	//all the white spaces of a user criteria (line breaks, tabs, unicode spaces) only separate its words
	private static final Pattern WHITE_SPACES_PATTERN = Pattern.compile("(?U)\\s+");
	//after a word or a phrase : a form (the quote of a phrase, wildcards * ? or a fuzziness ~N) and a boost (^N), in any order
	private static final Pattern WORD_MODIFIERS_PATTERN = Pattern.compile("(\"?)([*?]+|~\\d*)?(\\^\\d+(?:\\.\\d+)?)?([*?]+|~\\d*)?");
	//a bound of a range : a phrase without escape, or a word without space, quote (unless escaped) or end of range (even escaped)
	private static final Pattern RANGE_BOUND_PATTERN = Pattern.compile(" ?(?:\"[^\"\\\\]+\"|(?:\\\\[^ \\]}]|[^ \\]}\"\\\\])++) ?");


	private List<DslMultiExpression> myBuildQuery;
	private C myCriteria;
	private Map<String, String> myAllowedFields = Map.of(); //by lower case name
	//the restrictions of the user (field:value on an allowed field), added out of the query pattern, as Google does
	private final Set<String> myRestrictions = new LinkedHashSet<>();

	/**
	 * Fix query pattern.
	 *
	 * @param buildQuery Pattern (not null, could be empty)
	 * @return this builder
	 */
	@Override
	public ListFilterBuilder<C> withListFilterQuery(final String listFilterBuilderQuery) {
		Assertion.check().isNotBlank(listFilterBuilderQuery);
		//-----
		//this ListFilterBuilder use a query parsed by DSL
		withDslQuery(DslParserUtil.parseMultiExpression(listFilterBuilderQuery));
		return this;
	}

	/**
	 * Fix query pattern.
	 *
	 * @param buildQuery Pattern (not null, could be empty)
	 * @return this builder
	 */
	public ListFilterBuilder<C> withDslQuery(final List<DslMultiExpression> dslQuery) {
		Assertion.check()
				.isNotNull(dslQuery)
				.isNull(myBuildQuery, "query was already set : {0}", dslQuery);
		//-----
		myBuildQuery = dslQuery;
		return this;
	}

	/**
	 * Fix criteria.
	 *
	 * @param criteria Criteria
	 * @return this builder
	 */
	@Override
	public ListFilterBuilder<C> withCriteria(final C criteria) {
		Assertion.check()
				.isNotNull(criteria)
				.isNull(myCriteria, "criteria was already set : {0}", myCriteria);
		//-----
		myCriteria = criteria;
		return this;

	}

	/** {@inheritDoc} */
	@Override
	public ListFilterBuilder<C> withAllowedFields(final Set<String> allowedFields) {
		Assertion.check().isNotNull(allowedFields);
		//-----
		myAllowedFields = allowedFields.stream()
				.collect(Collectors.toMap(fieldName -> fieldName.toLowerCase(Locale.ROOT), fieldName -> fieldName, (first, second) -> first));
		return this;
	}

	/** {@inheritDoc} */
	@Override
	public ListFilter build() {
		myRestrictions.clear();
		final String query = buildQueryString();
		if (myRestrictions.isEmpty()) {
			return ListFilter.of(query);
		}
		//the restrictions of the user only reduce the result of the query pattern, kept whole
		final String restrictions = String.join(" ", myRestrictions);
		return ListFilter.of(query.isEmpty() ? restrictions : "+(" + query + ") " + restrictions);
	}

	private static final Pattern BEGINNING_LINE_PATTERN = Pattern.compile("^\\s+");
	private static final Pattern END_LINE_PATTERN = Pattern.compile("\\s+$");

	private String buildQueryString() {
		final StringBuilder query = new StringBuilder();
		boolean previousNotNull = false;
		for (final DslMultiExpression multiExpressionDefinition : myBuildQuery) {
			previousNotNull |= appendMultiExpression(query, multiExpressionDefinition, previousNotNull);
		}
		return cleanQuery(query.toString());
	}

	protected static String cleanQuery(final String query) {
		String queryString = BEGINNING_LINE_PATTERN.matcher(query).replaceAll("");//replace whitespaces at beginning of a line
		queryString = END_LINE_PATTERN.matcher(queryString).replaceAll("");//replace whitespaces at end of a line
		queryString = WHITE_SPACES_PATTERN.matcher(queryString).replaceAll(" ");// replace multiple whitespaces by space
		return queryString;
	}

	private boolean appendMultiExpression(final StringBuilder query, final DslMultiExpression multiExpressionDefinition, final boolean previousNotNull) {
		boolean appendOperator = previousNotNull;
		final StringBuilder multiExpressionQuery = new StringBuilder();
		for (final DslExpression expression : multiExpressionDefinition.getExpressions()) {
			appendOperator |= appendExpression(multiExpressionQuery, expression, appendOperator); //an expression left empty does not lose the operator of the next one
		}
		for (final DslMultiExpression multiExpression : multiExpressionDefinition.getMultiExpressions()) {
			appendOperator |= appendMultiExpression(multiExpressionQuery, multiExpression, appendOperator);
		}
		return flushSubQueryToQuery(query, (previousNotNull ? multiExpressionDefinition.getOperator() : "") + multiExpressionDefinition.getPreBody(), multiExpressionDefinition.getPostBody(),
				multiExpressionDefinition.isBlock(), multiExpressionQuery);
	}

	private boolean appendExpression(final StringBuilder query, final DslExpression expressionDefinition, final boolean appendOperator) {
		final StringBuilder expressionQuery = new StringBuilder();
		appendQuery(expressionDefinition, expressionQuery, expressionDefinition.getQuery(), appendOperator);
		return flushExpressionToQuery(query, expressionDefinition, expressionQuery, appendOperator);
	}

	private static boolean flushExpressionToQuery(final StringBuilder query, final DslExpression expressionDefinition, final StringBuilder expressionQuery, final boolean appendOperator) {
		if (expressionQuery.length() > 0) {
			final String[] trimedExpression = splitTrimedSubQueryToQuery(expressionQuery.toString());
			query.append(trimedExpression[0]);
			if (appendOperator) {
				query.append(expressionDefinition.getOperator());
			}
			query.append(expressionDefinition.getPreBody());
			if (expressionDefinition.getField().isPresent()) {
				appendField(query, expressionDefinition.getField().get());
			}
			//the text is always in a block : field:(text) ; a fixed text or a range of the query pattern is kept as is
			final boolean useBlock = !(expressionDefinition.getQuery() instanceof DslFixedQuery || expressionDefinition.getQuery() instanceof DslRangeQuery)
					&& !isOneBlock(trimedExpression[1]);

			query.append(useBlock ? "(" : "")
					.append(trimedExpression[1])
					.append(useBlock ? ")" : "")
					.append(expressionDefinition.getPostBody());
			expressionQuery.setLength(0);
			return true;
		}
		return false;
	}

	/** @return if the expression is one block : (...) */
	private static boolean isOneBlock(final String expression) {
		if (!expression.startsWith("(")) {
			return false;
		}
		int level = 0;
		for (int i = 0; i < expression.length(); i++) {
			final char c = expression.charAt(i);
			if (c == '\\') {
				i++; //escaped char
			} else if (c == '(') {
				level++;
			} else if (c == ')' && --level == 0) {
				return i == expression.length() - 1;
			}
		}
		return false;
	}

	private static boolean flushSubQueryToQuery(final StringBuilder query, final String preExpression, final String postExpression, final boolean forcedUseBlock, final StringBuilder subQuery) {
		if (subQuery.length() > 0) {
			final String[] trimedQuery = splitTrimedSubQueryToQuery(subQuery.toString());
			final boolean isAlreadyBlock = preExpression.endsWith("\"") && postExpression.startsWith("\"")
					|| preExpression.endsWith("(") && postExpression.startsWith(")");
			final boolean useBlock = !isAlreadyBlock && !isOneBlock(trimedQuery[1]);
			query.append(trimedQuery[0]) //[0] contient les caractères du trim : on les place avant
					.append(preExpression)
					.append(useBlock && forcedUseBlock ? "(" : "")
					.append(trimedQuery[1])
					.append(useBlock && forcedUseBlock ? ")" : "")
					.append(postExpression);
			subQuery.setLength(0);
			return true;
		}
		return false;
	}

	private static String[] splitTrimedSubQueryToQuery(final String subQueryStr) {
		final String[] result = new String[2];
		if (!subQueryStr.isEmpty()) {
			final String trimSubQueryStr = BEGINNING_LINE_PATTERN.matcher(subQueryStr).replaceFirst("");
			final String preTrimSubQueryStr = subQueryStr.substring(0, subQueryStr.length() - trimSubQueryStr.length());
			result[0] = preTrimSubQueryStr;
			result[1] = trimSubQueryStr;
		}
		return result;
	}

	private static void appendField(final StringBuilder query, final DslField dslField) {
		query.append(dslField.getPreBody())
				.append(dslField.getFieldName())
				.append(dslField.getPostBody())
				.append(':');
	}

	private void appendMultiQuery(final StringBuilder query, final DslBlockQuery dslMultiQueryDefinition, final DslExpression expressionDefinition, final boolean appendOperator) {
		final boolean flushEveryQuery = expressionDefinition.getMultiField().isPresent();
		final StringBuilder expressionMultiQuery = new StringBuilder();
		for (final DslQuery dslQuery : dslMultiQueryDefinition.getQueries()) {
			appendQuery(expressionDefinition, expressionMultiQuery, dslQuery, appendOperator);
			if (flushEveryQuery) {
				flushSubQueryToQuery(query, dslMultiQueryDefinition.getPreBody(), dslMultiQueryDefinition.getPostBody(), true, expressionMultiQuery);
			}
		}
		if (!flushEveryQuery) {
			flushSubQueryToQuery(query, dslMultiQueryDefinition.getPreBody(), dslMultiQueryDefinition.getPostBody(), true, expressionMultiQuery);
		} else {
			flushSubQueryToQuery(query, expressionDefinition.getPreBody(), expressionDefinition.getPostBody(), true, expressionMultiQuery);
		}
	}

	private void appendQuery(final DslExpression expressionDefinition, final StringBuilder expressionQuery, final DslQuery dslQuery, final boolean appendOperator) {
		if (dslQuery instanceof DslTermQuery) {
			if (expressionDefinition.getMultiField().isPresent() && ((DslTermQuery) dslQuery).getPreTerm().isEmpty()) {
				//recherche compact (multifield et terms optionnels) => on boucle les fields puis les user terms
				appendCompactFields(expressionQuery, expressionDefinition, dslQuery);
			} else {
				//recherche multifield => on boucle les users terms puis les fields
				appendTermQuery(expressionQuery, (DslTermQuery) dslQuery, expressionDefinition, true, appendOperator);
			}
		} else if (dslQuery instanceof DslBlockQuery) {
			appendMultiQuery(expressionQuery, (DslBlockQuery) dslQuery, expressionDefinition, appendOperator);
		} else if (dslQuery instanceof DslRangeQuery) {
			appendRangeQuery(expressionQuery, (DslRangeQuery) dslQuery, expressionDefinition, appendOperator);
		} else if (dslQuery instanceof DslFixedQuery) {
			appendFixedQuery(expressionQuery, (DslFixedQuery) dslQuery);
		} else {
			throw new VSystemException("dslQuery of type '{0}' is not supported is query", dslQuery.getClass());
		}
	}

	private void appendCompactFields(final StringBuilder query, final DslExpression expressionDefinition, final DslQuery dslQuery) {
		String expressionSep = "";
		final DslMultiField dslMultiField = expressionDefinition.getMultiField().get();
		for (final DslField dslField : dslMultiField.getFields()) {
			//the suffix of the field (^2) after its block : field:(text)^2
			final DslField monoFieldDefinition = new DslField(
					firstNotEmpty(dslField.getPreBody(), dslMultiField.getPreBody()),
					dslField.getFieldName(),
					"");
			final DslExpression monoFieldExpressionDefinition = new DslExpression(
					expressionDefinition.getOperator(),
					expressionSep,
					Optional.of(monoFieldDefinition), Optional.empty(),
					dslQuery,
					firstNotEmpty(dslField.getPostBody(), dslMultiField.getPostBody()) + expressionDefinition.getPostBody());
			//the operator of the expression is written once, before all the fields
			final StringBuilder fieldQuery = new StringBuilder();
			appendTermQuery(fieldQuery, (DslTermQuery) dslQuery, monoFieldExpressionDefinition, true, false);
			flushExpressionToQuery(query, monoFieldExpressionDefinition, fieldQuery, false);
			expressionSep = " ";
		}
	}

	private void appendTermQuery(final StringBuilder query, final DslTermQuery dslQuery, final DslExpression expressionDefinition, final boolean restrictionsAllowed,
			final boolean appendOperator) {
		final String fieldName = dslQuery.getTermField();
		final Object value;
		if (USER_QUERY_KEYWORD.equalsIgnoreCase(fieldName)) {
			value = cleanUserCriteria(myCriteria.toString(), dslQuery.getEscapeMode());
		} else {
			value = cleanUserCriteria(BeanUtil.getValue(myCriteria, fieldName), dslQuery.getEscapeMode());
		}
		appendTermQueryWithValue(value, query, dslQuery, expressionDefinition, restrictionsAllowed, appendOperator);
	}

	private static <O> O cleanUserCriteria(final O value, final EscapeMode escapeMode) {
		if (value instanceof final String rawValue) {
			if (rawValue.isBlank()) { //so not null too
				return (O) "*";
			} else if (rawValue.length() > MAX_CRITERIA_LENGTH) {
				throw new VUserException(SearchResource.DATAFACTORY_SEARCH_QUERY_TOO_LONG, MAX_CRITERIA_LENGTH);
			}
			//< and > can't be escaped (ElasticSearch) : they separate the words
			final String strValue = WHITE_SPACES_PATTERN.matcher(rawValue.replace('<', ' ').replace('>', ' ')).replaceAll(" ");
			if (strValue.isBlank()) { //only unicode spaces
				return (O) "*";
			}
			if (escapeMode == EscapeMode.escape) {
				return (O) QUERY_RESERVERD_PATTERN.matcher(strValue).replaceAll("\\\\$0");
			} else if (escapeMode == EscapeMode.remove) {
				return (O) QUERY_RESERVERD_PATTERN.matcher(strValue).replaceAll(""); //par on retire le deuxième espace
			}
			return (O) strValue; //its syntax is read by DslUserCriteriaRule
		}
		return value;
	}

	private void appendTermQueryWithValue(
			final Object value,
			final StringBuilder query,
			final DslTermQuery dslQuery,
			final DslExpression expressionDefinition,
			final boolean restrictionsAllowed, final boolean appendOperator) {
		final boolean useBlock;
		final StringBuilder queryPart = new StringBuilder();
		if (value instanceof String) { //so not null too
			useBlock = appendUserStringCriteria(queryPart, dslQuery, expressionDefinition, (String) value, restrictionsAllowed, appendOperator);
		} else if (value instanceof Instant) { //so not null too
			useBlock = appendSimpleCriteria(queryPart, dslQuery, formatInstant((Instant) value));
		} else if (value instanceof LocalDate) { //so not null too
			useBlock = appendSimpleCriteria(queryPart, dslQuery, formatDate((LocalDate) value));
		} else if (value != null) {
			useBlock = appendSimpleCriteria(queryPart, dslQuery, value.toString());
		} else if (dslQuery.getDefaultValue().isPresent()) { //if value null => defaultValue
			useBlock = appendSimpleCriteria(queryPart, dslQuery, dslQuery.getDefaultValue().get());
		} else {
			//if defaultValue null => no criteria
			useBlock = false;
		}
		final int start = query.length();
		//a suffix of the query pattern after the criteria (#query#^2) : the criteria in a block
		final boolean suffix = dslQuery.getPostBody().startsWith("^"); //a boost of a block ; a fuzziness applies to a word
		flushSubQueryToQuery(query, dslQuery.getPreBody(), dslQuery.getPostBody(), useBlock || suffix, queryPart);
		if (value instanceof String && !isSelfContained(query.substring(start))) {
			//safety net : the text of a user criteria never changes the query pattern around it
			throw new VUserException(SearchResource.DATAFACTORY_SEARCH_QUERY_SYNTAX_ERROR);
		}

	}

	private void appendRangeQuery(final StringBuilder query, final DslRangeQuery dslQuery, final DslExpression expressionDefinition, final boolean appendOperator) {
		final DslQuery startQueryDefinition = dslQuery.getStartQueryDefinitions();
		final DslQuery endQueryDefinition = dslQuery.getEndQueryDefinitions();
		final StringBuilder startRangeQuery = new StringBuilder();
		if (startQueryDefinition instanceof DslTermQuery) {
			appendTermQuery(startRangeQuery, (DslTermQuery) startQueryDefinition, expressionDefinition, false, appendOperator); //no restriction in a range
		} else if (startQueryDefinition instanceof DslFixedQuery) {
			appendFixedQuery(startRangeQuery, (DslFixedQuery) startQueryDefinition);
		} else {
			throw new IllegalArgumentException(
					"can't parse query \\\"\"+startQueryDefinition+\"\\\" of type " + startQueryDefinition.getClass().getSimpleName() + " (expected DslTermQuery or DslFixedQuery)");
		}
		final StringBuilder endRangeQuery = new StringBuilder();
		if (endQueryDefinition instanceof DslTermQuery) {
			appendTermQuery(endRangeQuery, (DslTermQuery) endQueryDefinition, expressionDefinition, false, appendOperator); //no restriction in a range
		} else if (endQueryDefinition instanceof DslFixedQuery) {
			appendFixedQuery(endRangeQuery, (DslFixedQuery) endQueryDefinition);
		} else {
			throw new IllegalArgumentException(
					"can't parse query \"" + endQueryDefinition + "\" of type " + endQueryDefinition.getClass().getSimpleName() + " (expected DslTermQuery or DslFixedQuery)");
		}

		//flush Range Query
		final String startRangeStr = startRangeQuery.length() > 0 ? startRangeQuery.toString() : "*";
		final String endRangeStr = endRangeQuery.length() > 0 ? endRangeQuery.toString() : "*";

		if (!"*".equals(startRangeStr) || !"*".equals(endRangeStr)) {
			//several words in a bound : a range by word
			final List<String> starts = wordsOf(startRangeStr);
			final List<String> ends = wordsOf(endRangeStr);
			if (starts.size() > 1 && ends.size() > 1) {
				throw new VUserException(SearchResource.DATAFACTORY_SEARCH_QUERY_SYNTAX_ERROR);
			}
			starts.forEach(DslListFilterBuilder::checkRangeBound);
			ends.forEach(DslListFilterBuilder::checkRangeBound);
			final List<String> ranges = new ArrayList<>();
			for (final String start : starts) {
				for (final String end : ends) {
					ranges.add(dslQuery.getPreBody() + dslQuery.getStartRange() + start + " TO " + end + dslQuery.getEndRange() + dslQuery.getPostBody());
				}
			}
			query.append(ranges.size() > 1 ? "(" + String.join(" ", ranges) + ")" : ranges.get(0));
		}
	}

	/** A bound of a range is a word or a phrase : neither a space nor an end of range (even escaped). */
	private static void checkRangeBound(final String bound) {
		if (!RANGE_BOUND_PATTERN.matcher(bound).matches()) {
			throw new VUserException(SearchResource.DATAFACTORY_SEARCH_QUERY_SYNTAX_ERROR);
		}
	}

	/** @return the words of a bound of a range : (a b) is a and b */
	private static List<String> wordsOf(final String bound) {
		if (!isOneBlock(bound)) {
			return List.of(bound);
		}
		final List<String> words = new ArrayList<>();
		final String content = bound.substring(1, bound.length() - 1);
		int start = 0;
		boolean inQuote = false;
		for (int i = 0; i < content.length(); i++) {
			final char c = content.charAt(i);
			if (c == '\\') {
				i++; //escaped char
			} else if (c == '"') {
				inQuote = !inQuote;
			} else if (c == ' ' && !inQuote) {
				if (i > start) {
					words.add(content.substring(start, i));
				}
				start = i + 1;
			}
		}
		if (start < content.length()) {
			words.add(content.substring(start));
		}
		return words.isEmpty() ? List.of(bound) : words;
	}

	private static void appendFixedQuery(final StringBuilder query, final DslFixedQuery dslQuery) {
		query.append(dslQuery.getFixedQuery());
	}

	private static boolean appendSimpleCriteria(final StringBuilder query, final DslTermQuery dslTermDefinition, final String value) {
		query.append(dslTermDefinition.getPreTerm())
				.append(value)
				.append(dslTermDefinition.getPostTerm());
		return false; //never use block
	}

	private boolean appendUserStringCriteria(
			final StringBuilder query,
			final DslTermQuery dslTermDefinition,
			final DslExpression expressionDefinition,
			final String userString,
			final boolean restrictionsAllowed, final boolean appendOperator) {
		//in a quoted query pattern, the user criteria is a phrase : its quotes are removed, its brackets are a text (in a phrase, it means the same)
		final boolean quotedPattern = dslTermDefinition.getPreBody().contains("\"");
		final boolean quotedTerms = dslTermDefinition.getPreTerm().contains("\"");
		final List<DslUserCriteria> userCriteriaList = DslParserUtil.parseUserCriteria(quotedPattern || quotedTerms ? escapeChars(userString, OPEN_BRACKETS + CLOSE_BRACKETS, quotedPattern ? "\"" : "") : userString);

		//field:value : a restriction of the user on an allowed field (not in a range), else a text
		final List<Optional<String>> restrictions = new ArrayList<>();
		for (int i = 0; i < userCriteriaList.size(); i++) {
			final DslUserCriteria criteria = userCriteriaList.get(i);
			final boolean afterNot = i > 0 && "NOT".equals(bareWord(userCriteriaList.get(i - 1))); //NOT field:value : -field:value
			restrictions.add(!restrictionsAllowed || criteria.getOverridedFieldName().isEmpty() ? Optional.empty() : toRestriction(criteria, afterNot));
		}
		for (int i = 0; i < userCriteriaList.size() - 1; i++) {
			if ("NOT".equals(bareWord(userCriteriaList.get(i))) && restrictions.get(i + 1).isPresent()) {
				restrictions.set(i, Optional.of("")); //the NOT leaves with its restriction
			}
		}
		int criteriaOnDefinitionField = 0; //On compte les fields sur le field de la definition. Si >1 on mettra des ( )
		boolean afterNotOperator = false; //NOT a : the NOT excludes, the sign of the query pattern is not added (NOT +a)
		boolean afterOperand = false; //the last criteria kept in the query pattern is not an operator
		boolean operatorLeft = false; //an operator left before the restrictions, after an operand
		for (int i = 0; i < userCriteriaList.size(); i++) {
			final DslUserCriteria rawCriteria = userCriteriaList.get(i);
			final String bareWord = bareWord(rawCriteria);
			if ("OR".equals(bareWord) || "AND".equals(bareWord)) {
				//the OR / AND linking a restriction leaves with it ; a AND field:value AND b : only the first one leaves (a AND b)
				if (isRestriction(restrictions, i + 1)) {
					operatorLeft |= afterOperand;
					continue;
				} else if (isRestriction(restrictions, i - 1) && !operatorLeft) {
					continue;
				}
				operatorLeft = false;
				afterOperand = false;
			} else if (restrictions.get(i).isEmpty()) {
				afterOperand = true;
			}
			//the text around a criteria never sets a field
			final DslUserCriteria parsedCriteria = new DslUserCriteria(escapeChars(rawCriteria.getPreMissingPart(), ":", ""), rawCriteria.getOverridedFieldName(),
					rawCriteria.getOverridedPreModifier(), escapeChars(rawCriteria.getCriteriaWord(), ":", ""), rawCriteria.getOverridedPostModifier(), escapeChars(rawCriteria.getPostMissingPart(), ":", ""));
			//after an escaped space, the field is glued to the text before : a text
			if (restrictions.get(i).isPresent() && !endsWithEscape(query)) {
				appendIfNotBlank(myRestrictions, restrictions.get(i).get());
				//the text around it stays in the query pattern
				appendIfNotBlank(query, parsedCriteria.getPreMissingPart());
				appendIfNotBlank(query, parsedCriteria.getPostMissingPart());
				continue;
			}
			final DslUserCriteria textCriteria = parsedCriteria.getOverridedFieldName().isEmpty() ? parsedCriteria : asText(parsedCriteria);
			//quoted terms : the modifiers of the user (+, -, *, ~...) are a text of the term, which keeps its quotes
			final DslUserCriteria userCriteria = quotedTerms && !textCriteria.getOverridedPreModifier().equals("\"")
					? new DslUserCriteria(textCriteria.getPreMissingPart(), "", "",
							escapeChars(textCriteria.getOverridedPreModifier() + textCriteria.getCriteriaWord() + textCriteria.getOverridedPostModifier(), "\"", ""), "",
							textCriteria.getPostMissingPart())
					: textCriteria;
			final String criteriaValue = userCriteria.getCriteriaWord();
			criteriaOnDefinitionField++;
			query.append(userCriteria.getPreMissingPart());
			final boolean bare = userCriteria.getOverridedPreModifier().isEmpty() && userCriteria.getOverridedPostModifier().isEmpty();
			final boolean all = bare && "*".equals(criteriaValue); //no constraint : no sign, no modifier
			final String patternPreTerm = dslTermDefinition.getPreTerm();
			final boolean patternSign = !patternPreTerm.isEmpty() && "+-!".indexOf(patternPreTerm.charAt(0)) >= 0;
			final String preTerm = all ? "" : afterNotOperator && patternSign && userCriteria.getPreMissingPart().isBlank() ? patternPreTerm.substring(1) : patternPreTerm;
			afterNotOperator = bare && "NOT".equals(criteriaValue);
			if (bare && RESERVED_QUERY_KEYWORDS.contains(criteriaValue) && !(all && expressionDefinition.getMultiField().isPresent())) {
				query.append(criteriaValue); //an operator (or *), not a phrase
			} else if (expressionDefinition.getMultiField().isPresent()) {
				final DslMultiField dslMultiField = expressionDefinition.getMultiField().get();
				//only a sign (+, -, !) applies to the group of the fields : another modifier stays with the word, a phrase is a phrase in each field
				final String preModifier = firstNotEmpty(userCriteria.getOverridedPreModifier(), preTerm);
				final String quote = preModifier.endsWith("\"") ? "\"" : "";
				final String sign = preModifier.substring(0, preModifier.length() - quote.length());
				final boolean groupSign = "+".equals(sign) || "-".equals(sign) || "!".equals(sign);
				final String postModifier = all ? "" : postModifierOf(userCriteria.getOverridedPostModifier(), dslTermDefinition.getPostTerm());
				final List<DslExpression> monoFieldExpressionDefinitions = flattenMultiToMonoFieldExpressionDefinition(postModifier,
						(groupSign ? "" : sign) + quote + criteriaValue, dslMultiField);
				final DslMultiExpression monoFieldMultiExpressionDefinition = new DslMultiExpression(
						"",
						groupSign ? sign : "", true,
						monoFieldExpressionDefinitions, Collections.emptyList(),
						"");

				appendMultiExpression(query, monoFieldMultiExpressionDefinition, false);
			} else {
				appendStandardCriteriaValue(query, dslTermDefinition, preTerm, userCriteria, criteriaValue, quotedPattern);
			}
			query.append(userCriteria.getPostMissingPart());
		}
		return criteriaOnDefinitionField > 1; //useBlock if more than 1 criteria
	}

	private static boolean isRestriction(final List<Optional<String>> restrictions, final int index) {
		return index >= 0 && index < restrictions.size() && restrictions.get(index).isPresent();
	}

	/** @return the word of a criteria which is only a word (OR, AND, NOT...), else "" */
	private static String bareWord(final DslUserCriteria userCriteria) {
		final boolean bare = userCriteria.getOverridedFieldName().isEmpty()
				&& userCriteria.getOverridedPreModifier().isEmpty() && userCriteria.getOverridedPostModifier().isEmpty()
				&& userCriteria.getPreMissingPart().isBlank() && userCriteria.getPostMissingPart().isBlank();
		return bare ? userCriteria.getCriteriaWord() : "";
	}

	private static void appendIfNotBlank(final Set<String> restrictions, final String restriction) {
		if (!restriction.isEmpty()) {
			restrictions.add(restriction);
		}
	}

	private static void appendIfNotBlank(final StringBuilder query, final String text) {
		if (!text.isBlank()) {
			query.append(text);
		}
	}

	/**
	 * @param userCriteria a user criteria with a field (field:value, -field:value)
	 * @param afterNot if it follows a NOT
	 * @return the restriction (+field:value or -field:value) if the field is allowed
	 */
	private Optional<String> toRestriction(final DslUserCriteria userCriteria, final boolean afterNot) {
		final String overridedField = userCriteria.getOverridedFieldName(); //ends with :
		final char sign = overridedField.charAt(0);
		final boolean signed = sign == '+' || sign == '-' || sign == '!';
		final boolean exclude = afterNot || sign == '-' || sign == '!';
		final String name = overridedField.substring(signed ? 1 : 0, overridedField.length() - 1);
		//all the fields : only *:*
		final boolean all = "*".equals(name) && "*".equals(userCriteria.getCriteriaWord()) && userCriteria.getOverridedPreModifier().isEmpty();
		final String fieldName = all ? name : myAllowedFields.get(name.toLowerCase(Locale.ROOT));
		if (fieldName == null) {
			return Optional.empty();
		}
		//one value (DslUserCriteriaRule) : a ':' in it is a text
		final String value = userCriteria.getOverridedPreModifier() + escapeChars(userCriteria.getCriteriaWord(), ":", "") + userCriteria.getOverridedPostModifier();
		//the value in a block of its field, as the text of the query pattern : field:(value)
		final boolean block = all || isOneBlock(value);
		return Optional.of((exclude ? "-" : "+") + fieldName + ":" + (block ? value : "(" + value + ")"));
	}

	/** @return if the text ends with a backslash escaping what follows */
	private static boolean endsWithEscape(final CharSequence text) {
		int backslashes = 0;
		while (backslashes < text.length() && text.charAt(text.length() - 1 - backslashes) == '\\') {
			backslashes++;
		}
		return backslashes % 2 == 1;
	}

	/** @return if all the brackets and quotes of the text are paired in it */
	private static boolean isSelfContained(final String text) {
		final StringBuilder openBrackets = new StringBuilder();
		boolean inQuote = false;
		for (int i = 0; i < text.length(); i++) {
			final char c = text.charAt(i);
			if (c == '\\') {
				i++; //escaped char
			} else if (c == '"') {
				inQuote = !inQuote;
			} else if (!inQuote && OPEN_BRACKETS.indexOf(c) >= 0) {
				openBrackets.append(c);
			} else if (!inQuote && CLOSE_BRACKETS.indexOf(c) >= 0) {
				final int last = openBrackets.length() - 1;
				if (last < 0 || OPEN_BRACKETS.indexOf(openBrackets.charAt(last)) != CLOSE_BRACKETS.indexOf(c)) {
					return false;
				}
				openBrackets.setLength(last);
			}
		}
		return openBrackets.length() == 0 && !inQuote;
	}

	/**
	 * @param text a text of the user
	 * @param escapedChars the chars to escape
	 * @param removedChars the chars to remove
	 * @return the text with these chars escaped or removed, an escaped char (backslash and a char) is kept as is
	 */
	private static String escapeChars(final String text, final String escapedChars, final String removedChars) {
		final StringBuilder escaped = new StringBuilder(text.length() + 8);
		for (int i = 0; i < text.length(); i++) {
			final char c = text.charAt(i);
			if (c == '\\' && i + 1 < text.length()) {
				escaped.append(c).append(text.charAt(++i)); //escaped char
				continue;
			} else if (removedChars.indexOf(c) >= 0) {
				continue;
			} else if (escapedChars.indexOf(c) >= 0) {
				escaped.append('\\');
			}
			escaped.append(c);
		}
		return escaped.toString();
	}

	/**
	 * @param userCriteria a user criteria with a field not allowed
	 * @return the same criteria as a text : its ':' escaped
	 */
	private static DslUserCriteria asText(final DslUserCriteria userCriteria) {
		final String field = userCriteria.getOverridedFieldName();
		final int sign = "+-!".indexOf(field.charAt(0)) >= 0 ? 1 : 0; //its sign stays a sign
		final StringBuilder text = new StringBuilder(escapeChars(field.substring(sign), ":", ""));
		text.append(userCriteria.getOverridedPreModifier())
				.append(userCriteria.getCriteriaWord())
				.append(userCriteria.getOverridedPostModifier());
		return new DslUserCriteria(userCriteria.getPreMissingPart(), "", field.substring(0, sign), text.toString(), "", userCriteria.getPostMissingPart());
	}

	private static void appendStandardCriteriaValue(final StringBuilder query, final DslTermQuery dslTermDefinition, final String preTerm, final DslUserCriteria userCriteria,
			final String criteriaValue, final boolean isInsideQuote) {
		final var preModifierResolved = userCriteria.getOverridedPreModifier().isEmpty() ? preTerm : userCriteria.getOverridedPreModifier();
		final var postModifierResolved = postModifierOf(userCriteria.getOverridedPostModifier(), dslTermDefinition.getPostTerm());
		query.append(isInsideQuote && preModifierResolved.equals("\"") ? "" : preModifierResolved)
				.append(criteriaValue)
				.append(isInsideQuote && postModifierResolved.equals("\"") ? "" : postModifierResolved);
	}

	/** @return the modifiers after a word or a phrase : each one of the user (its form : the quote of a phrase and its slop ~N, wildcards * ? or a fuzziness ~N ; its boost ^N) replaces the same one of the query pattern ; the form before the boost (word~1^2) */
	private static String postModifierOf(final String userPostModifier, final String patternPostTerm) {
		final Matcher userModifiers = WORD_MODIFIERS_PATTERN.matcher(userPostModifier);
		final Matcher patternModifiers = WORD_MODIFIERS_PATTERN.matcher(patternPostTerm);
		if (!userModifiers.matches() || !patternModifiers.matches()) { //not only modifiers : as typed
			return userPostModifier.isEmpty() ? patternPostTerm : userPostModifier;
		}
		return firstNotEmpty(formOf(userModifiers), formOf(patternModifiers))
				+ firstNotEmpty(Objects.requireNonNullElse(userModifiers.group(3), ""), Objects.requireNonNullElse(patternModifiers.group(3), ""));
	}

	/** @return the form of a word or a phrase : the quote of a phrase, its wildcards * ? or its fuzziness ~N (the slop of a phrase), before or after its boost */
	private static String formOf(final Matcher modifiers) {
		return modifiers.group(1) + Objects.requireNonNullElse(modifiers.group(2), Objects.requireNonNullElse(modifiers.group(4), ""));
	}

	private static List<DslExpression> flattenMultiToMonoFieldExpressionDefinition(
			final String postModifier,
			final String criteriaValue,
			final DslMultiField dslMultiField) {
		final List<DslExpression> monoFieldExpressionDefinitions = new ArrayList<>();
		for (final DslField dslField : dslMultiField.getFields()) {
			final DslField monoFieldDefinition = new DslField(
					firstNotEmpty(dslField.getPreBody(), dslMultiField.getPreBody()),
					dslField.getFieldName(),
					"");
			final String fieldSuffix = firstNotEmpty(dslField.getPostBody(), dslMultiField.getPostBody());
			final boolean boost = fieldSuffix.startsWith("^"); //a boost of the block : field:(value)^2 ; a wildcard applies to the word
			final DslExpression monoFieldExpressionDefinition = new DslExpression(
					"",
					monoFieldExpressionDefinitions.isEmpty() ? "" : " ",
					Optional.of(monoFieldDefinition), Optional.empty(),
					//the value in a block : field:(value)
					new DslFixedQuery(concat("(", criteriaValue, postModifier, boost ? "" : fieldSuffix, ")")),
					boost ? fieldSuffix : "");
			monoFieldExpressionDefinitions.add(monoFieldExpressionDefinition);
		}
		return monoFieldExpressionDefinitions;
	}

	private static String firstNotEmpty(final String... elements) {
		return Arrays.stream(elements)
				.filter(element -> !element.isEmpty())
				.findFirst()
				.orElse("");
	}

	/**
	 * Concat string elements.
	 *
	 * @param elements Nullable elements
	 * @return Concat string
	 */
	private static String concat(final String... elements) {
		return Arrays.stream(elements)
				.collect(Collectors.joining());
	}

	/**
	 * Retourne la date UTC en string.
	 *
	 * @param date la date.
	 * @return la chaine de caractere formattée.
	 */
	private static String formatDate(final LocalDate date) {
		return "\"" + date.toString() + "\"";
	}

	/**
	 * Retourne l'Instant UTC en string.
	 *
	 * @param instant l'Instant.
	 * @return la chaine de caractere formattée.
	 */
	private static String formatInstant(final Instant instant) {
		return "\"" + instant.toString() + "\"";
	}
}
