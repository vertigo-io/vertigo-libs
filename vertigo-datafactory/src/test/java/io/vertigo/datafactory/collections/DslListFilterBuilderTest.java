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
package io.vertigo.datafactory.collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.Set;

import org.apache.lucene.analysis.standard.StandardAnalyzer;
import org.apache.lucene.queryparser.classic.ParseException;
import org.apache.lucene.queryparser.classic.QueryParser;
import org.apache.lucene.search.BooleanClause;
import org.apache.lucene.search.BooleanQuery;
import org.apache.lucene.search.BoostQuery;
import org.apache.lucene.search.Query;
import org.apache.lucene.search.QueryVisitor;
import org.apache.lucene.search.TermQuery;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import io.vertigo.commons.peg.PegNoMatchFoundException;
import io.vertigo.core.lang.VUserException;
import io.vertigo.core.lang.WrappedException;
import io.vertigo.core.util.DateUtil;
import io.vertigo.datafactory.collections.definitions.ListFilterBuilder;
import io.vertigo.datafactory.impl.search.dsl.DslListFilterBuilder;

/**
 * @author npiedeloup
 */
public final class DslListFilterBuilderTest {

	//the fields a user may restrict the search on (field:value), none by default
	private Set<String> allowedFields = Set.of();

	@Test
	public void testStringQuery() {
		final String[][] testQueries = new String[][] {
				//QueryPattern, UserQuery, EspectedResult, OtherAcceptedResult ...
				{ "ALL:#query#", "Test", "ALL:(Test)" }, //0
				{ "ALL:#query#", "Test test2", "ALL:(Test test2)" }, //1
				{ "ALL:#query*#", "Test", "ALL:(Test*)" }, //2
				{ "ALL:#query*#", "Test test2", "ALL:(Test* test2*)" }, //3
				{ "ALL:#+query#", "Test", "ALL:(+Test)" }, //4
				{ "ALL:#+query#", "Test test2", "ALL:(+Test +test2)" }, //5
				{ "+ALL:#query#", "Test", "+ALL:(Test)", "+ALL:(Test)" }, //6
				{ "+ALL:#query#", "Test test2", "+ALL:(Test test2)" }, //7
				{ "+ALL:#query#", "T", "+ALL:(T)" }, //8
		};
		testStringFixedQuery(testQueries);
	}

	@Test
	public void testStringQueryBalancedBrackets() {
		//balanced brackets are kept, whatever their number or depth
		Assertions.assertEquals("ALL:((a) \\[b\\] \\{c\\} (d) (e) (f))", buildStringQuery("ALL:#query#", "(a) [b] {c} (d) (e) (f)"));
		Assertions.assertEquals("ALL:((a OR b) AND (c OR (d AND e)))", buildStringQuery("ALL:#query#", "((a OR b) AND (c OR (d AND e)))"));
		//interleaved brackets are escaped
		Assertions.assertEquals("ALL:((a \\[b ) c\\])", buildStringQuery("ALL:#query#", "(a [b ) c]"));
	}

	@Test
	public void testStringQueryLengthLimit() {
		//5000 characters are accepted
		Assertions.assertDoesNotThrow(() -> buildStringQuery("ALL:#query#", "abcd ".repeat(1000)));
		//more is refused, whatever the escape mode
		Assertions.assertThrows(VUserException.class, () -> buildStringQuery("ALL:#query#", "abcd ".repeat(1000) + "e"));
		Assertions.assertThrows(VUserException.class, () -> buildStringQuery("ALL:#query#?(escapeReserved)", "abcd ".repeat(1000) + "e"));
	}

	@Test
	public void testStringQueryEscapedBrackets() {
		//escaped brackets or backslashes are kept as is
		Assertions.assertEquals("ALL:(Test \\AND \\(test2 \\OR test3\\))", buildStringQuery("ALL:#query#", "Test \\AND \\(test2 \\OR test3\\)"));
		Assertions.assertEquals("ALL:(Test\\\\\\) test2)", buildStringQuery("ALL:#query#", "Test\\\\\\) test2"));
		Assertions.assertEquals("ALL:(Test\\\\ test2)", buildStringQuery("ALL:#query#", "Test\\\\ test2"));
		Assertions.assertEquals("ALL:(Test\\\\)", buildStringQuery("ALL:#query#", "Test\\\\"));
		Assertions.assertEquals("ALL:(Test\\) test2 \\(test3)", buildStringQuery("ALL:#query#", "Test\\) test2 (test3"));
		//a bracket after an escaped backslash is escaped
		Assertions.assertEquals("ALL:(Test\\\\\\) test2)", buildStringQuery("ALL:#query#", "Test\\\\) test2"));
		Assertions.assertEquals("ALL:(Test\\\\\\] test2)", buildStringQuery("ALL:#query#", "Test\\\\] test2"));
		Assertions.assertEquals("ALL:(Test\\\\\\\\\\) test2)", buildStringQuery("ALL:#query#", "Test\\\\\\\\) test2"));
		Assertions.assertEquals("+(F1:(Test\\\\\\)\\(test2\\)) +F2:fixedValue)", buildStringQuery("+(F1:#query# +F2:fixedValue)", "Test\\\\)(test2\\)"));
		//an escaped bracket is not the pair of another one
		Assertions.assertEquals("+(F1:(\\(Test\\)\\(test2\\)) +F2:fixedValue)", buildStringQuery("+(F1:#query# +F2:fixedValue)", "\\(Test)(test2\\)"));
		//a backslash escaping nothing is escaped
		Assertions.assertEquals("ALL:(Test\\\\)", buildStringQuery("ALL:#query#", "Test\\"));
		Assertions.assertEquals("ALL:(Test\\\\ )", buildStringQuery("ALL:#query#", "Test\\ "));
		Assertions.assertEquals("ALL:(\\\"Test\\\"\\\\) +F2:fixedValue", buildStringQuery("ALL:#query# +F2:fixedValue", "\"Test\"\\"));
	}

	@Test
	public void testStringQueryQuotes() {
		//in a quoted text, the brackets are escaped (the quotes of the query pattern may reverse what is quoted) and OR / AND are checked
		Assertions.assertEquals("ALL:(\"Test \\(test2\\)\" test3)", buildStringQuery("ALL:#query#", "\"Test (test2)\" test3"));
		Assertions.assertEquals("+(F1:(\\\"\\(Test\\\"test2\\)\\(test3\\\"test4\\)\\\") +F2:fixedValue)", buildStringQuery("+(F1:#query# +F2:fixedValue)", "\"(Test\"test2)(test3\"test4)\""));
		Assertions.assertEquals("+(F1:(\"Test\\)\\(test2\") +F2:fixedValue)", buildStringQuery("+(F1:\"#query#\" +F2:fixedValue)", "Test\")(\"test2"));
		Assertions.assertEquals("ALL:(Test \"OR\" test2)", buildStringQuery("ALL:#query#", "Test \"OR\" test2"));
		//a quote not closed, empty quotes or empty brackets are escaped
		Assertions.assertEquals("ALL:(Test \\\"test2)", buildStringQuery("ALL:#query#", "Test \"test2"));
		Assertions.assertEquals("ALL:(\\\"\\\")", buildStringQuery("ALL:#query#", "\"\""));
		Assertions.assertEquals("ALL:(Test \\(\\) test2)", buildStringQuery("ALL:#query#", "Test () test2"));
	}

	@Test
	public void testStringRestrictionKeepsTheOperators() {
		allowedFields = Set.of("F3");
		Assertions.assertEquals("+(F2:fixedValue) +F3:(Test)", buildStringQuery("F1:#query# AND F2:fixedValue", "F3:(Test)"));
		Assertions.assertEquals("+(F2:fixedValue) +F3:(\"Test\")", buildStringQuery("F1:#query# AND F2:fixedValue", "F3:\"Test\""));
		Assertions.assertEquals("+(F1:(a) AND F2:fixedValue) +F3:(Test)", buildStringQuery("F1:#query# AND F2:fixedValue", "a F3:Test"));
		Assertions.assertEquals("+(F2:fixedValue AND F1:(a)) +F3:(Test)", buildStringQuery("F2:fixedValue AND F1:#query#", "a F3:(Test)"));
		Assertions.assertEquals("+(F2:fixedValue AND F1:(a) AND F4:other) +F3:(Test)", buildStringQuery("F2:fixedValue AND F1:#query# AND F4:other", "a F3:(Test)"));
	}

	@Test
	public void testStringQueryMultiFieldAfterOperator() {
		Assertions.assertEquals("F2:fixedValue AND (F1:(a) F3:(a))", buildStringQuery("F2:fixedValue AND [F1,F3]:#query#", "a"));
	}

	@Test
	public void testStringQueryRangeWithField() {
		//in a range, the user criteria is a value : a field is not changed
		Assertions.assertEquals("YEAR:[2000 TO a\\:b]", buildStringQuery("YEAR:[2000 to #query#]", "a:b"));
	}

	@Test
	public void testStringQueryFieldNameIsAWord() {
		//a field name has only letters, digits, _ and . : a quote before the ':' is a text
		allowedFields = Set.of("F3");
		Assertions.assertEquals("ALL:(\\\"F3\\:\\\"\\\"+ !\\\"or)", buildStringQuery("ALL:#query#", "\"F3:\"\"+ !\"or"));
	}

	private String buildStringQuery(final String listFilterQuery, final String criteria) {
		return createListFilterBuilder(String.class)
				.withListFilterQuery(listFilterQuery)
				.withCriteria(criteria)
				.build()
				.getFilterValue();
	}

	@Test
	public void testStringGlobalModifierQuery() {
		final String[][] testQueries = new String[][] {
				//QueryPattern, UserQuery, EspectedResult
				{ "ALL:#query#", "Test", "ALL:(Test)", "ALL:(Test)" }, //0
				{ "ALL:#query#", "Test test2", "ALL:(Test test2)" }, //1
				{ "ALL:#query#*", "Test", "ALL:(Test)*", "ALL:(Test*)" }, //2
				{ "ALL:#query#*", "Test test2", "ALL:(Test test2)*", "ALL:((Test test2)*)" }, //3
				{ "ALL:+#query#", "Test", "ALL:+(Test)", "ALL:(+Test)" }, //4
				{ "ALL:+#query#", "Test test2", "ALL:+(Test test2)", "ALL:(+(Test test2))" }, //5
				{ "-ALL:+#query#*", "Test", "-ALL:+(Test)*", "-ALL:(+Test*)" }, //6
				{ "-ALL:+#query#*", "Test test2", "-ALL:+(Test test2)*", "-ALL:(+(Test test2)*)" }, //7
				{ "-ALL:+#query#*", "Test AND (test2 OR test3)", "-ALL:+(Test AND (test2 OR test3))*", "-ALL:(+(Test AND (test2 OR test3))*)" }, //8
		};
		testStringFixedQuery(testQueries);
	}

	@Test
	public void testStringAdvancedQuery() {
		final String[][] testQueries = new String[][] {
				//QueryPattern, UserQuery, EspectedResult
				{ "ALL:#query#", "Test or test2", "ALL:(Test or test2)" }, //0
				{ "ALL:#query#", "Test and test2", "ALL:(Test and test2)" }, //1
				{ "ALL:#query#", "Test OR test2", "ALL:(Test OR test2)" }, //2
				{ "ALL:#query#", "Test AND test2", "ALL:(Test AND test2)" }, //3
				{ "ALL:#query#", "Test AND ( test2 OR test3 )", "ALL:(Test AND ( test2 OR test3 ))" }, //4
				{ "ALL:#query*#", "Test AND test2", "ALL:(Test* AND test2*)" }, //5
				{ "ALL:#query*#", "Test AND (test2 OR test3)", "ALL:(Test* AND (test2* OR test3*))" }, //6
				{ "ALL:#+query*#", "Test AND (test2 OR test3)", "ALL:(+Test* AND (+test2* OR +test3*))" }, //7
				{ "+ALL:#query#", "Test or test2", "+ALL:(Test or test2)" }, //8
				{ "ALL:#+query~#", "Test AND (test2 OR test3)", "ALL:(+Test~ AND (+test2~ OR +test3~))" }, //9
				{ "ALL:#+query~1#", "Test AND (test2 OR test3)", "ALL:(+Test~1 AND (+test2~1 OR +test3~1))" }, //10
				{ "ALL:#+query#", "Test AND (test2^2 OR test3)", "ALL:(+Test AND (+test2^2 OR +test3))" }, //11
				{ "ALL:#+query^2#", "Test AND (test2 OR test3)", "ALL:(+Test^2 AND (+test2^2 OR +test3^2))" }, //12
				{ "ALL:#+query#^2", "Test AND (test2 OR test3)", "ALL:((+Test AND (+test2 OR +test3))^2)" }, //13
				{ "ALL:#+query*#", "Test, test2, test3", "ALL:(+Test,* +test2,* +test3*)" }, //14
				{ "ALL:#query# +YEAR:[2000 to 2005]", "Test AND (test2 OR test3)", "ALL:(Test AND (test2 OR test3)) +YEAR:[2000 TO 2005]" }, //15
				{ "ALL:(#query# #query*# #Query~2#)", "Test test2", "ALL:((Test test2) Test* test2* (Test~2 test2~2))", "ALL:((Test test2) (Test* test2*) (Test~2 test2~2))" }, //16
				{ "ALL:(#query#^4 #query*#^2 #Query~2#)", "Test test2", "ALL:((Test test2)^4 (Test* test2*)^2 (Test~2 test2~2))" }, //17
				{ "+JOB_CODE:#+query*#", "00000-1111", "+JOB_CODE:(+00000-1111*)" }, //18
				{ "+JOB_CODE:#+query*#", "00000/1111", "+JOB_CODE:(+00000\\/1111*)" }, //19 slash escaped
				{ "+JOB_CODE:#+query*#", "130.IC", "+JOB_CODE:(+130.IC*)" }, //20
				{ "+JOB_CODE:+#query*#", "130.IC rouge", "+JOB_CODE:(+(130.IC* rouge*))" }, //21
				{ "PART_NUMBER:#+query*#", "130.IC rouge", "PART_NUMBER:(+130.IC* +rouge*)" }, //22
		};
		testStringFixedQuery(testQueries);
	}

	@Test
	public void testStringEscapedModeQuery() {
		final String[][] testQueries = new String[][] {

				//QueryPattern, UserQuery, EspectedResult
				{ "ALL:#query#", "Test or test2", "ALL:(Test or test2)" }, //0
				{ "ALL:#query#", "Test and test2", "ALL:(Test and test2)" }, //1
				{ "ALL:#query#", "Test Or test2", "ALL:(Test Or test2)" }, //2
				{ "ALL:#query#", "Test And test2", "ALL:(Test And test2)" }, //3
				{ "ALL:#query#", "Test OR test2", "ALL:(Test OR test2)" }, //4
				{ "ALL:#query#", "Test AND test2", "ALL:(Test AND test2)" }, //5
				{ "ALL:#query#?(escapeReserved)", "Test or test2", "ALL:(Test \\or test2)" }, //6
				{ "ALL:#query#?(escapeReserved)", "Test and test2", "ALL:(Test \\and test2)" }, //7
				{ "ALL:#query#?(escapeReserved)", "Test Or test2", "ALL:(Test \\Or test2)" }, //8
				{ "ALL:#query#?(escapeReserved)", "Test And test2", "ALL:(Test \\And test2)" }, //9
				{ "ALL:#query#?(escapeReserved)", "Test OR test2", "ALL:(Test \\OR test2)" }, //10
				{ "ALL:#query#?(escapeReserved)", "Test AND test2", "ALL:(Test \\AND test2)" }, //11
				{ "ALL:#query#?(removeReserved)", "Test or test2", "ALL:(Test test2)" }, //12
				{ "ALL:#query#?(removeReserved)", "Test and test2", "ALL:(Test test2)" }, //13
				{ "ALL:#query#?(removeReserved)", "Test OR test2", "ALL:(Test test2)" }, //14
				{ "ALL:#query#?(removeReserved)", "Test AND test2", "ALL:(Test test2)" }, //15
				{ "ALL:#query#?(removeReserved)", "Test Or test2", "ALL:(Test test2)" }, //16
				{ "ALL:#query#?(removeReserved)", "Test And test2", "ALL:(Test test2)" }, //17

				{ "ALL:#query#", "test +1 -2 =3 &&4 ||5 >6 <7 !8 (9 )a {b }c test2", "ALL:(test +1 -2 \\=3 \\&\\&4 \\|\\|5 6 7 !8 \\(9 \\)a \\{b \\}c test2)" }, //18
				{ "ALL:#query#", "test [1 ]2 ^3 \"4 ~5 *6 ?7 :8 \\9 /a test2", "ALL:(test \\[1 \\]2 \\^3 \\\"4 \\~5 *6 ?7 \\:8 \\9 \\/a test2)" }, //19 quote not closed, colon and slash : escaped
				{ "ALL:#query#?(escapeReserved)", "test +1 -2 =3 &&4 ||5 >6 <7 !8 (9 )a {b }c test2",
						"ALL:(test \\+1 \\-2 \\=3 \\&\\&4 \\|\\|5 6 7 \\!8 \\(9 \\)a \\{b \\}c test2)" }, //20
				{ "ALL:#query#?(escapeReserved)", "test [1 ]2 ^3 \"4 ~5 *6 ?7 :8 \\9 /a test2",
						"ALL:(test \\[1 \\]2 \\^3 \\\"4 \\~5 \\*6 \\?7 \\:8 \\\\9 \\/a test2)" }, //21
				{ "ALL:#query#?(removeReserved)", "test +1 -2 =3 &&4 ||5 >6 <7 !8 (9 )a {b }c test2", "ALL:(test 1 2 3 4 5 6 7 8 9 a b c test2)" }, //22
				{ "ALL:#query#?(removeReserved)", "test [1 ]2 ^3 \"4 ~5 *6 ?7 :8 \\9 /a test2", "ALL:(test 1 2 3 4 5 6 7 8 9 a test2)" }, //23

				{ "ALL:#query#?(escapeReserved)", "Test ordonance test2", "ALL:(Test ordonance test2)" }, //24
				{ "ALL:#query#?(escapeReserved)", "Test andy test2", "ALL:(Test andy test2)" }, //25

				{ "ALL:#query#?(escapeReserved)", "Test meteor test2", "ALL:(Test meteor test2)" }, //26
				{ "ALL:#query#?(escapeReserved)", "Test nand test2", "ALL:(Test nand test2)" }, //27

				{ "ALL:#query*#?(escapeReserved)^2", "Test meteor test2", "ALL:((Test* meteor* test2*)^2)" }, //28
				{ "ALL:#query*#?(escapeReserved)^2", "and", "ALL:((\\and*)^2)" }, //29
				{ "ALL:#query*#?(escapeReserved)^2", "or", "ALL:((\\or*)^2)" }, //30
		};
		testStringFixedQuery(testQueries);
	}

	@Test
	public void testStringEscapedQuery() {
		final String[][] testQueries = new String[][] {
				//QueryPattern, UserQuery, EspectedResult
				{ "ALL:#query#", "Test \\or test2", "ALL:(Test \\or test2)" }, //0
				{ "ALL:#query#", "Test \\and test2", "ALL:(Test \\and test2)" }, //1
				{ "ALL:#query#", "Test \\OR test2", "ALL:(Test \\OR test2)" }, //2
				{ "ALL:#query#", "Test \\AND test2", "ALL:(Test \\AND test2)" }, //3
				{ "ALL:#query#", "Test \\AND \\(test2 \\OR test3\\)", "ALL:(Test \\AND \\(test2 \\OR test3\\))" }, //4
				{ "ALL:#query*#", "Test \\AND test2", "ALL:(Test* \\AND* test2*)" }, //5
				{ "ALL:#query*#", "Test \\AND \\(test2 \\OR test3\\)", "ALL:(Test* \\AND* \\(test2* \\OR* test3\\)*)" }, //6
				{ "ALL:#+query*#", "Test \\AND \\(test2 \\OR test3\\)", "ALL:(+Test* +\\AND* +\\(test2* +\\OR* +test3\\)*)" }, //7
				{ "+ALL:#query#", "Test \\or test2", "+ALL:(Test \\or test2)" }, //8
				{ "ALL:#+query~#", "Test \\AND \\(test2 \\OR test3\\)", "ALL:(+Test~ +\\AND~ +\\(test2~ +\\OR~ +test3\\)~)" }, //9
				{ "ALL:#+query~1#", "Test \\AND \\(test2 \\OR test3\\)", "ALL:(+Test~1 +\\AND~1 +\\(test2~1 +\\OR~1 +test3\\)~1)" }, //10
				{ "ALL:#+query#", "Test \\AND \\(test2\\^2 \\OR test3\\)", "ALL:(+Test +\\AND +\\(test2\\^2 +\\OR +test3\\))" }, //11
				{ "ALL:#+query^2#", "Test \\AND \\(test2 \\OR test3\\)", "ALL:(+Test^2 +\\AND^2 +\\(test2^2 +\\OR^2 +test3\\)^2)" }, //12
				{ "ALL:#+query#^2", "Test \\AND \\(test2 \\OR test3\\)", "ALL:((+Test +\\AND +\\(test2 +\\OR +test3\\))^2)" }, //13
				{ "ALL:#+query*#", "Test\\, test2\\, test3", "ALL:(+Test\\,* +test2\\,* +test3*)" }, //14
				{ "ALL:#query# +YEAR:[2000 to 2005]", "Test \\AND \\(test2 \\OR test3\\)", "ALL:(Test \\AND \\(test2 \\OR test3\\)) +YEAR:[2000 TO 2005]" }, //15
				{ "+JOB_CODE:#+query*#", "00000\\-1111", "+JOB_CODE:(+00000\\-1111*)" }, //18
				{ "+JOB_CODE:#+query*#", "00000\\/1111", "+JOB_CODE:(+00000\\/1111*)" }, //19
				{ "+JOB_CODE:#+query*#", "130\\.IC", "+JOB_CODE:(+130\\.IC*)" }, //20
				{ "+JOB_CODE:+#query*#", "130\\.IC rouge", "+JOB_CODE:(+(130\\.IC* rouge*))" }, //21
				{ "PART_NUMBER:#+query*#", "130\\.IC rouge", "PART_NUMBER:(+130\\.IC* +rouge*)" }, //22
				{ "PART_NUMBER:#+query*#", "130 \\-IC \\(rouge\\)", "PART_NUMBER:(+130* +\\-IC* +\\(rouge\\)*)" }, //23
				{ "PART_NUMBER:#+query*#", "130 \\O\\R \\(rouge\\)", "PART_NUMBER:(+130* +\\O\\R* +\\(rouge\\)*)" }, //24
		};
		testStringFixedQuery(testQueries);
	}

	@Test
	public void testStringBooleanQuery() {
		final String[][] testQueries = new String[][] {
				//QueryPattern, UserQuery, EspectedResult
				{ "F1:#query# or F2:#query#", "Test", "F1:(Test) OR F2:(Test)" }, //0
				{ "F1:#query# and F2:#query#", "Test", "F1:(Test) AND F2:(Test)" }, //1
				{ "F1:#query# OR F2:#query#", "Test", "F1:(Test) OR F2:(Test)" }, //2
				{ "F1:#query# AND F2:#query#", "Test", "F1:(Test) AND F2:(Test)" }, //3
				{ "F1:#query# AND (F2:#query# OR F3:#query#)", "Test", "F1:(Test) AND (F2:(Test) OR F3:(Test))" }, //4
				{ "(F1:#query# OR F2:#query#) AND (F3:#query# OR F4:#query#)", "Test", "(F1:(Test) OR F2:(Test)) AND (F3:(Test) OR F4:(Test))" }, //5
		};
		testStringFixedQuery(testQueries);
	}

	@Test
	public void testStringBadBooleanQuery() {
		final String[][] testQueries = new String[][] {
				//QueryPattern, UserQuery, EspectedResult
				{ "ALL:#query#", "Test or ", "ALL:(Test or )" }, //0
				{ "ALL:#query#", "Test and ", "ALL:(Test and )" }, //1
				{ "ALL:#query#", "Test OR ", "ALL:(Test \\OR )" }, //2
				{ "ALL:#query#", "Test AND ", "ALL:(Test \\AND )" }, //3
				{ "ALL:#query#", "Test AND (test2 OR )", "ALL:(Test AND (test2 \\OR ))" }, //4
				{ "ALL:#query#", "Test AND (test2 OR test3", "ALL:(Test AND \\(test2 OR test3)" }, //5
				{ "ALL:#query*#", "Test AND ", "ALL:(Test* \\AND* )" }, //6
				{ "ALL:#query*#", "Test AND (test2 OR )", "ALL:(Test* AND (test2* \\OR* ))" }, //7
				{ "ALL:#+query*#", "Test AND (test2 OR )", "ALL:(+Test* AND (+test2* +\\OR* ))" }, //8
				{ "+ALL:#query#", "Test or ", "+ALL:(Test or )" }, //9
				{ "ALL:#+query~#", "Test AND (test2 OR ", "ALL:(+Test~ AND +\\(test2~ +\\OR~ )" }, //10
				{ "ALL:#+query~1#", "Test AND (test2 OR ", "ALL:(+Test~1 AND +\\(test2~1 +\\OR~1 )" }, //11
				{ "ALL:#+query#", "Test AND (test2^2 OR )", "ALL:(+Test AND (+test2^2 +\\OR ))" }, //12
				{ "ALL:#+query#", "Test AND (test2^2 OR ", "ALL:(+Test AND +\\(test2^2 +\\OR )" }, //13
				{ "ALL:#+query^2#", "Test AND (test2 OR )", "ALL:(+Test^2 AND (+test2^2 +\\OR^2 ))" }, //14
				{ "ALL:#+query#^2", "Test AND (test2 OR )", "ALL:((+Test AND (+test2 +\\OR ))^2)" }, //15
				{ "ALL:#+query^2#", "Test AND (test2 OR ", "ALL:(+Test^2 AND +\\(test2^2 +\\OR^2 )" }, //16
				{ "ALL:#+query#^2", "Test AND (test2 OR ", "ALL:((+Test AND +\\(test2 +\\OR )^2)" }, //17
				{ "ALL:#+query*#", "Test, test2, test3", "ALL:(+Test,* +test2,* +test3*)" }, //18
				{ "ALL:#query# +YEAR:[2000 to 2005]", "Test AND (test2 OR ", "ALL:(Test AND \\(test2 \\OR ) +YEAR:[2000 TO 2005]" }, //19

				{ "ALL:#query#", " or test2", "ALL:(or test2)" }, //20
				{ "ALL:#query#", " and test2", "ALL:(and test2)" }, //21
				{ "ALL:#query#", " OR test2", "ALL:(\\OR test2)" }, //22
				{ "ALL:#query#", " AND test2", "ALL:(\\AND test2)" }, //23
				{ "ALL:#query#", " AND ( OR test3)", "ALL:(\\AND ( \\OR test3))" }, //24
				{ "ALL:#query*#", " AND test2", "ALL:(\\AND* test2*)" }, //25
				{ "ALL:#query*#", " AND ( OR test3)", "ALL:(\\AND* ( \\OR* test3*))" }, //26
				{ "ALL:#+query*#", " AND OR test3)", "ALL:(+\\AND* OR +test3\\)*)" }, //27
				{ "+ALL:#query#", " or test2", "+ALL:(or test2)" }, //28
				{ "ALL:#+query~#", " AND ( OR test3)", "ALL:(+\\AND~ ( +\\OR~ +test3~))" }, //29
				{ "ALL:#+query~1#", " AND OR test3)", "ALL:(+\\AND~1 OR +test3\\)~1)" }, //30
				{ "ALL:#+query#", " AND ( OR test3)", "ALL:(+\\AND ( +\\OR +test3))" }, //31
				{ "ALL:#+query^2#", " AND ( OR test3)", "ALL:(+\\AND^2 ( +\\OR^2 +test3^2))" }, //32
				{ "ALL:#+query#^2", " AND OR test3)", "ALL:((+\\AND OR +test3\\))^2)" }, //33
				{ "ALL:#query# +YEAR:[2000 to 2005]", "Test AND test2 OR test3)", "ALL:(Test AND test2 OR test3\\)) +YEAR:[2000 TO 2005]" }, //34
		};
		testStringFixedQuery(testQueries);
	}

	@Test
	public void testNullableStringQuery() {
		final String[][] testQueries = new String[][] {
				//QueryPattern, UserQuery, EspectedResult
				{ "ALL:#query#", "", "ALL:(*)" }, //0
				{ "+YEAR:[2000 to #query#!(*)]", "", "+YEAR:[2000 TO *]" }, //1
		};
		testStringFixedQuery(testQueries);
	}

	@Test
	public void testStringOverridedFieldQuery() {
		//a field:value of the user on an allowed field is a restriction, added out of the query pattern (as Google does)
		allowedFields = Set.of("OTHER");
		final String[][] testQueries = new String[][] {
				//QueryPattern, UserQuery, EspectedResult
				{ "ALL:#query#", "OTHER:Test", "+OTHER:(Test)" }, //0
				{ "ALL:#+query*#", "OTHER:Test", "+OTHER:(Test)" }, //1
				{ "ALL:#query#", "OTHER:Test test2", "+(ALL:(test2)) +OTHER:(Test)" }, //2
				{ "ALL:#query#", "Test OTHER:test2", "+(ALL:(Test)) +OTHER:(test2)" }, //3
				{ "ALL:#query#", "OTHER:Test test2 test3", "+(ALL:(test2 test3)) +OTHER:(Test)" }, //4
				{ "ALL:#query#", "Test OTHER:test2 test3", "+(ALL:(Test test3)) +OTHER:(test2)" }, //5
				{ "ALL:#query#", "Test test2 OTHER:test3", "+(ALL:(Test test2)) +OTHER:(test3)" }, //6
				{ "ALL:#+query*#", "Test test2 OTHER:test3", "+(ALL:(+Test* +test2*)) +OTHER:(test3)" }, //7
				{ "+ALL:#query#", "Test test2 OTHER:test3", "+(+ALL:(Test test2)) +OTHER:(test3)" }, //8
				{ "ALL:#+query*#", "Test OTHER:(test2 test3)", "+(ALL:(+Test*)) +OTHER:(test2 test3)" }, //9
				{ "+ALL:#query#", "Test OTHER:(test2 test3)", "+(+ALL:(Test)) +OTHER:(test2 test3)" }, //10
				{ "ALL:#query#", "Test -OTHER:(test2 test3)", "+(ALL:(Test)) -OTHER:(test2 test3)" }, //11
				{ "ALL:#+query*#", "Test test2~", "ALL:(+Test* +test2~)" }, //12
				{ "ALL:#query#", "Test -OTHER:(test2 test3) Test4", "+(ALL:(Test Test4)) -OTHER:(test2 test3)" }, //13
				{ "ALL:#query#", "Test other:test2", "+(ALL:(Test)) +OTHER:(test2)" }, //14 the field name of the user in any case
				{ "ALL:#query# +type:fixedValue", "Test OTHER:test2 OTHER:test2", "+(ALL:(Test) +type:fixedValue) +OTHER:(test2)" }, //15 once
		};
		testStringFixedQuery(testQueries);
	}

	@Test
	public void testStringNotAllowedFieldIsText() {
		//a field:value of the user on a field not allowed is a text (a time, an url, a reference, an ipv6)
		allowedFields = Set.of("OTHER");
		final String[][] testQueries = new String[][] {
				//QueryPattern, UserQuery, EspectedResult
				{ "ALL:#query#", "meeting 10:30", "ALL:(meeting 10\\:30)" }, //0
				{ "ALL:#query#", "norm ISO:9001", "ALL:(norm ISO\\:9001)" }, //1
				{ "ALL:#query#", "fe80::1", "ALL:(fe80\\:\\:1)" }, //2
				{ "ALL:#query#", "https://site.fr/page", "ALL:(https\\:\\/\\/site.fr\\/page)" }, //3
				{ "YEAR:[2000 to #query#]", "OTHER:b", "YEAR:[2000 TO OTHER\\:b]" }, //4 in a range, a value
		};
		testStringFixedQuery(testQueries);
		allowedFields = Set.of();
		Assertions.assertEquals("ALL:(OTHER\\:Test)", buildStringQuery("ALL:#query#", "OTHER:Test")); //no allowed field
	}

	@Test
	public void testStringUserRestrictionsKeepTheQueryPattern() {
		allowedFields = Set.of("title", "commune");
		final String[][] testQueries = new String[][] {
				//QueryPattern, UserQuery, EspectedResult
				{ "+ALL:#query*# +STATUS:PUBLISHED", "vertigo", "+ALL:(vertigo*) +STATUS:PUBLISHED" }, //0 unchanged without restriction
				{ "+ALL:#query*# +STATUS:PUBLISHED", "vertigo title:framework", "+(+ALL:(vertigo*) +STATUS:PUBLISHED) +title:(framework)" }, //1
				{ "+ALL:#query*# +STATUS:PUBLISHED", "vertigo -title:draft", "+(+ALL:(vertigo*) +STATUS:PUBLISHED) -title:(draft)" }, //2
				{ "+ALL:\"#query#\"", "piscine olympique commune:Paris", "+(+ALL:(\"piscine olympique\")) +commune:(Paris)" }, //3 the phrase is kept
				{ "ALL:#query# OR TITLE:#query#^2", "piscine commune:Paris", "+(ALL:(piscine) OR TITLE:((piscine)^2)) +commune:(Paris)" }, //4
				{ "[NAME,DESCRIPTION]:#query#", "piscine commune:Paris", "+((NAME:(piscine) DESCRIPTION:(piscine))) +commune:(Paris)" }, //5 once
		};
		testStringFixedQuery(testQueries);
	}

	@Test
	public void testStringQueryWhiteSpaces() {
		//the white spaces of a user criteria only separate its words
		Assertions.assertEquals("ALL:(Test test2 test3)", buildStringQuery("ALL:#query#", "Test\ntest2\r\n\t\u2028test3"));
		//a long criteria in a block is built quickly
		Assertions.assertTimeoutPreemptively(java.time.Duration.ofSeconds(2), () -> buildStringQuery("ALL:#query#", "(" + "a ".repeat(2499) + ")"));
	}

	@Test
	public void testObjectUserRestrictionInAFormField() {
		//a restriction typed in a field of a form restricts the whole search
		allowedFields = Set.of("type");
		final TestBean criteria = new TestBean("dupont", "piscine type:olympique", null, null, null, null, null, null);
		Assertions.assertEquals("+(+NAME:(dupont) +DESCRIPTION:(piscine)) +type:(olympique)", createListFilterBuilder(TestBean.class)
				.withListFilterQuery("+NAME:#str1# +DESCRIPTION:#str2#")
				.withCriteria(criteria)
				.build()
				.getFilterValue());
	}

	@Test
	public void testStringQuotedPatternBrackets() {
		//in a quoted query pattern, the brackets of the user are a text of the phrase
		Assertions.assertEquals("ALL:(\"a \\(b\\)\")", buildStringQuery("ALL:\"#query#\"", "a (b)"));
		//its quotes too : all the criteria is already a phrase
		Assertions.assertEquals("ALL:(\"Andrey Mariette\")", buildStringQuery("ALL:\"#query#\"", "\"Andrey Mariette\""));
		Assertions.assertEquals("+NAME:(\"a x c\") +F2:fixedValue DESCRIPTION:(\"a x c\")", buildStringQuery("+NAME:\"#query#\" +F2:fixedValue DESCRIPTION:\"#query#\"", "a\" x \"c"));
	}

	@Test
	public void testMultiFieldQueryWithPhrase() {
		//a phrase of the user is a phrase in each field
		Assertions.assertEquals("((NAME:(\"a b\") DESCRIPTION:(\"a b\")) +(NAME:(c*) DESCRIPTION:(c*))) +F2:fixedValue",
				buildStringQuery("[NAME,DESCRIPTION]:#+query*# +F2:fixedValue", "\"a b\" c"));
		Assertions.assertEquals("((NAME:(\"a\") DESCRIPTION:(\"a\")) (NAME:(\"b\") DESCRIPTION:(\"b\"))) +F2:fixedValue",
				buildStringQuery("[NAME,DESCRIPTION]:#\"query\"# +F2:fixedValue", "a b"));
	}

	@Test
	public void testStringUserTextStaysInItsField() {
		//a restriction is a field directly followed by one word, one phrase, one range or one group ; any other ':' is a text
		allowedFields = Set.of("title");
		Assertions.assertEquals("+(ALL:(+(secret\\:1) (b))) +title:(a)", buildStringQuery("ALL:#query#", "title:(a) +(secret:1) (b)"));
		Assertions.assertEquals("+title:(a secret\\:1)", buildStringQuery("ALL:#query#", "title:(a secret:1)"));
		Assertions.assertEquals("ALL:(x\\:(secret\\:1))", buildStringQuery("ALL:#query#", "x:(secret:1)"));
		Assertions.assertEquals("ALL:(a\\(b\\))", buildStringQuery("ALL:#query#", "a(b)"));
		Assertions.assertEquals("ALL:(10\\:30 été OR hiver)", buildStringQuery("ALL:#query#", "10:30 été OR hiver"));
		//all the fields : only *:*
		Assertions.assertEquals("ALL:(*\\:value)", buildStringQuery("ALL:#query#", "*:value"));
		//NOT before a restriction : an exclusion
		Assertions.assertEquals("+(ALL:(c)) -title:(a)", buildStringQuery("ALL:#query#", "c OR NOT title:a"));
	}

	@Test
	public void testStringRestrictionLeavesWithItsOperator() {
		//the OR / AND linking a restriction to the text leaves with it
		allowedFields = Set.of("commune");
		Assertions.assertEquals("+(ALL:(piscine)) +commune:(Paris)", buildStringQuery("ALL:#query#", "piscine AND commune:Paris"));
		Assertions.assertEquals("+(ALL:(piscine)) +commune:(Paris)", buildStringQuery("ALL:#query#", "commune:Paris OR piscine"));
		//between two words, the words stay linked
		Assertions.assertEquals("+(ALL:(piscine AND olympique)) +commune:(Paris)", buildStringQuery("ALL:#query#", "piscine AND commune:Paris AND olympique"));
		Assertions.assertEquals("+(ALL:(piscine OR olympique)) +commune:(Paris)", buildStringQuery("ALL:#query#", "piscine OR olympique commune:Paris"));
	}

	@Test
	public void testStringCriteriaEdgeCases() {
		allowedFields = Set.of("F3");
		//quotes left empty, signs alone : a text, not a failure
		Assertions.assertEquals("ALL:(OR\\\"- \\\"\\\"-\\\")", buildStringQuery("ALL:#query#", "\nOR\"-\n\"\"-\""));
		//the value of a restriction is in a block of its field
		Assertions.assertEquals("+F3:(Test)", buildStringQuery("ALL:#query#", "F3:Test"));
		//an escaped backslash before a ':' : a syntax error ; an escaped ':' is a text
		Assertions.assertThrows(VUserException.class, () -> buildStringQuery("ALL:#query#", "a\\\\:b"));
		Assertions.assertEquals("ALL:(a\\:b)", buildStringQuery("ALL:#query#", "a\\:b"));
		//only a sign (+, -, !) applies to the group of the fields, a wildcard stays with the word
		Assertions.assertEquals("(F1:(*abc*) F2:(*abc*))", buildStringQuery("[F1,F2]:#+query*#", "*abc"));
		//quoted terms : the modifiers of the user are a text of the term
		Assertions.assertEquals("ALL:(\"jean*\" \"+jean\" \"C++\")", buildStringQuery("ALL:#\"query\"#", "jean* +jean C++"));
		//a query pattern emptied by a restriction keeps the operators around it
		Assertions.assertEquals("+(F2:fixedValue AND F4:other) +F3:(Test)", buildStringQuery("F2:fixedValue AND F1:#query# AND F4:other", "F3:Test"));
	}

	@Test
	public void testStringElementByElement() {
		//each element of the user criteria out of the syntax is a text, the others stay interpreted
		Assertions.assertEquals("ALL:(\"bassin olympique\" piscine \\(25m \"grand bain\")", buildStringQuery("ALL:#query#", "\"bassin olympique\" piscine (25m \"grand bain\""));
		Assertions.assertEquals("ALL:(REF\\(12\\) \\\"a\\\"b piscine \\OR)", buildStringQuery("ALL:#query#", "REF(12) \"a\"b piscine OR"));
		Assertions.assertEquals("ALL:(x\\[1\\] \\[urgent\\] a \\&\\& b \\|\\| c a b c)", buildStringQuery("ALL:#query#", "x[1] [urgent] a && b || c a<b>c"));
		Assertions.assertEquals("ALL:(\"a b\"~2 c^2 (d e)^3 f~ g~1^2 \\(h i\\)~2)", buildStringQuery("ALL:#query#", "\"a b\"~2 c^2 (d e)^3 f~ g~1^2 (h i)~2"));
		Assertions.assertEquals("ALL:(a AND NOT b \\NOT NOT c \\+ \\- \\! +(d e) -\"f g\" !h)", buildStringQuery("ALL:#query#", "a AND NOT b NOT NOT c + - ! +(d e) -\"f g\" !h"));
		Assertions.assertEquals("(+(F1:(a*) F2:(a*)) OR +(F1:(b*) F2:(b*)))", buildStringQuery("[F1,F2]:#+query*#", "a OR b"));
		allowedFields = Set.of("title", "year");
		Assertions.assertEquals("+title:(a b) +title:(\"c d\") +year:([2020 TO 2024]) +year:({2020 TO *]) -title:(x)",
				buildStringQuery("ALL:#query#", "title:(a b) title:\"c d\" year:[2020 TO 2024] year:{2020 TO *] -title:x"));
		Assertions.assertEquals("ALL:(title\\:(a (b)) title\\: x title\\:)", buildStringQuery("ALL:#query#", "title:(a (b)) title: x title:"));
	}

	@Test
	public void testStringOperatorsAndSuffixes() {
		allowedFields = Set.of("F3");
		//NOT excludes : the sign of the query pattern is not added ; NOT before a sign is a syntax error
		Assertions.assertEquals("ALL:(+jean* NOT pierre*)", buildStringQuery("ALL:#+query*#", "jean NOT pierre"));
		Assertions.assertThrows(VUserException.class, () -> buildStringQuery("ALL:#query#", "NOT +a"));
		//an operator used as a word is a text
		Assertions.assertEquals("+(ALL:(-\\OR)) +F3:(\\AND)", buildStringQuery("ALL:#query#", "F3:AND -OR"));
		//the modifiers and the suffix of a restriction stay with it
		Assertions.assertEquals("+(ALL:(c)) +F3:(a*~2)", buildStringQuery("ALL:#query#", "F3:a*~2 c"));
		//an escaped space glues a field to the text before it
		Assertions.assertEquals("ALL:(a\\ F3\\:x)", buildStringQuery("ALL:#query#", "a\\ F3:x"));
		//a suffix of the query pattern after the criteria
		Assertions.assertEquals("ALL:((a^2)^2)", buildStringQuery("ALL:#query#^2", "a^2"));
		Assertions.assertEquals("NAME:(jean~1)", buildStringQuery("NAME:#query#~1", "jean"));
		//a fuzziness is an integer
		Assertions.assertEquals("ALL:(jean\\~1.5 jean~1 \"a b\"~2)", buildStringQuery("ALL:#query#", "jean~1.5 jean~1 \"a b\"~2"));
		//on a word, each modifier of the user replaces the same one of the query pattern : its form (a wildcard * or a fuzziness ~N : a word is not both), its boost ^N
		Assertions.assertEquals("ALL:(+dupont*^2)", buildStringQuery("ALL:#+query*#", "dupont^2"));
		Assertions.assertEquals("ALL:(+dupont~1)", buildStringQuery("ALL:#+query*#", "dupont~1"));
		Assertions.assertEquals("(F1:(dupont*^2) F2:(dupont*^2))", buildStringQuery("[F1,F2]:#query*#", "dupont^2"));
		Assertions.assertEquals("ALL:(+dupont~1^3)", buildStringQuery("ALL:#+query~1#", "dupont^3"));
		Assertions.assertEquals("ALL:(+dupont^3)", buildStringQuery("ALL:#+query^2#", "dupont^3"));
		Assertions.assertEquals("ALL:(+dupont~1^2)", buildStringQuery("ALL:#+query^2#", "dupont~1"));
		Assertions.assertEquals("ALL:(+dupont*^2)", buildStringQuery("ALL:#+query^2#", "dupont*"));
		Assertions.assertEquals("ALL:(+dupont*^3)", buildStringQuery("ALL:#+query*^2#", "dupont^3"));
		Assertions.assertEquals("ALL:(+dupont?^3)", buildStringQuery("ALL:#+query?#", "dupont^3"));
		Assertions.assertEquals("ALL:(+dupont~1^3)", buildStringQuery("ALL:#+query*#", "dupont^3~1")); //the fuzziness before the boost
		Assertions.assertEquals("ALL:(+jean* +dupont*^2)", buildStringQuery("ALL:#+query*#", "jean dupont^2"));
		//a phrase is a form (with its slop ~N) : the boost of the query pattern stays when the user gives none
		Assertions.assertEquals("ALL:(\"a b\"^2)", buildStringQuery("ALL:#query^2#", "\"a b\""));
		Assertions.assertEquals("ALL:(\"a b\"^3)", buildStringQuery("ALL:#query^2#", "\"a b\"^3"));
		Assertions.assertEquals("ALL:(\"a b\"~1^2)", buildStringQuery("ALL:#query*^2#", "\"a b\"~1"));
		Assertions.assertEquals("ALL:(\"a b\"~1^3)", buildStringQuery("ALL:#query~2#", "\"a b\"^3~1"));
		Assertions.assertEquals("(F1:(\"a b\"^2) F2:(\"a b\"^2))", buildStringQuery("[F1,F2]:#query^2#", "\"a b\""));
		//the modifiers of the query pattern on its block (and on a field) are always kept : a group of the user is boosted inside it
		Assertions.assertEquals("(F1:(Test*^3) F2:(Test*^3)^2)", buildStringQuery("[F1,F2^2]:#query*#", "Test^3"));
		Assertions.assertEquals("(+(F1:(Test*^3) F2:(Test*^3)^2))", buildStringQuery("[F1,F2^2]:#+query*#", "Test^3"));
		Assertions.assertEquals("ALL:((+a* +b*) +c*)", buildStringQuery("ALL:#+query*#", "(a b) c"));
		Assertions.assertEquals("ALL:((+a* +b*)^3 +c*)", buildStringQuery("ALL:#+query*#", "(a b)^3 c"));
		Assertions.assertEquals("ALL:((+a^2 +b^2)^3 +c^2)", buildStringQuery("ALL:#+query^2#", "(a b)^3 c"));
		Assertions.assertEquals("ALL:(((+a* +b*)^3 +c*)^2)", buildStringQuery("ALL:#+query*#^2", "(a b)^3 c"));
	}

	@Test
	public void testStringNotAndQuotedTerms() {
		//after a NOT, only the sign of the query pattern is not added : its quotes stay ; a group keeps the sign of its words
		Assertions.assertEquals("A:(NOT \"a\")", buildStringQuery("A:#\"query\"#", "NOT a"));
		Assertions.assertEquals("ALL:(NOT (+a* +b*))", buildStringQuery("ALL:#+query*#", "NOT (a b)"));
		//the sign of a field which is not allowed stays a sign
		Assertions.assertEquals("ALL:(-10\\:30*)", buildStringQuery("ALL:#+query*#", "-10:30"));
		//quoted terms : the quotes of a text are escaped, it is searched as typed
		Assertions.assertEquals("A:(\"SEC\\:\\\"-a\\\"\")", buildStringQuery("A:#\"query\"#", "SEC:\"-a\""));
		//a bound of a range is a word or a phrase
		Assertions.assertThrows(VUserException.class, () -> buildStringQuery("YEAR:[2000 TO #query#]", "[1 TO 5]"));
	}

	@Test
	public void testStringSeveralFieldsAndRanges() {
		//the punctuation of a word stays in each field
		Assertions.assertEquals("(+(F1:(dupont,*) F2:(dupont,*)) +(F1:(jean*) F2:(jean*)))", buildStringQuery("[F1,F2]:#+query*#", "dupont, jean"));
		//all : in each field, without sign
		Assertions.assertEquals("(F1:(*) F2:(*))", buildStringQuery("[F1,F2]:#+query*#", " "));
		//the suffix of a field after its block
		Assertions.assertEquals("(T3:(Test*) T4:(Test*)^2)", buildStringQuery("[T3,T4^2]:#query*#", "Test"));
		//several words in a bound of a range : a range by word
		Assertions.assertEquals("YEAR:([2000 TO 2001] [2000 TO 2002])", buildStringQuery("YEAR:[2000 TO #query#]", "2001 2002"));
		Assertions.assertThrows(VUserException.class, () -> buildStringQuery("YEAR:[#query# TO #query#]", "2001 2002"));
	}

	@Test
	public void testStringPatternClausesStayMandatory() throws ParseException {
		//the mandatory clause of the query pattern is kept as written, the text of the user criteria is in the fields of the query pattern
		allowedFields = Set.of("title");
		final String[] patterns = { "ALL:#query# +type:fixedValue", "+NAME:\"#query#\" +type:fixedValue DESCRIPTION:\"#query#\"",
				"[NAME,DESCRIPTION]:#+query*# +type:fixedValue [TAGS,CODE]:#+query*#", "+(ALL:#\"query\"# OR NAME:#query#^2) +type:fixedValue" };
		final String[] criterias = { "a\" x \"c", "\"a b\" c", "a(b) \"c\"d", "(a \"b) c", "x:(y:1) title:(a) +(b)", "a OR", "OR a", "a AND NOT title:b", "\\",
				"a\\ b\\ title:x", "[1 TO 5] {a}", "a~2^3 \"b c\"~2 (d e)^2", "+ - ! && ||", "été OR hiver", "title:\"a b\" title:[1 TO 5]", "*abc ?b* C++ \"jean*\"" };
		final Set<String> fields = Set.of("ALL", "NAME", "DESCRIPTION", "TAGS", "CODE", "type", "title");
		for (final String pattern : patterns) {
			for (final String criteria : criterias) {
				final String query = buildStringQuery(pattern, criteria);
				final QueryParser parser = new QueryParser("DEFAULT", new StandardAnalyzer());
				parser.setAllowLeadingWildcard(true);
				final Query parsed = parser.parse(query);
				assertTrue(isMandatory(parsed, "type"), pattern + " with " + criteria + " : " + query);
				final Set<String> queryFields = new HashSet<>();
				parsed.visit(new QueryVisitor() {
					@Override
					public boolean acceptField(final String field) {
						queryFields.add(field);
						return true;
					}
				});
				assertTrue(fields.containsAll(queryFields), pattern + " with " + criteria + " : " + query);
			}
		}
	}

	private static boolean isMandatory(final Query query, final String field) {
		if (query instanceof final BoostQuery boostQuery) {
			return isMandatory(boostQuery.getQuery(), field);
		} else if (query instanceof final TermQuery termQuery) {
			return field.equals(termQuery.getTerm().field());
		} else if (query instanceof final BooleanQuery booleanQuery) {
			return booleanQuery.clauses().stream()
					.anyMatch(clause -> (clause.getOccur() == BooleanClause.Occur.MUST || clause.getOccur() == BooleanClause.Occur.FILTER) && isMandatory(clause.getQuery(), field));
		}
		return false;
	}

	@Test
	public void testStringRestrictionSyntaxErrors() {
		allowedFields = Set.of("G");
		//a group glued to a text is a text
		Assertions.assertEquals("+(ALL:(\\(a)) +G:(x\\)y)", buildStringQuery("ALL:#query#", "(a G:x)y"));
		//an escaped space glues the words : a text
		Assertions.assertEquals("ALL:(a\\ b\\ G\\:x)", buildStringQuery("ALL:#query#", "a\\ b\\ G:x"));
		//the text around a criteria never sets a field
		Assertions.assertEquals("ALL:(\\\"a\\\"G\\:x)", buildStringQuery("ALL:#query#", "\"a\"G:x"));
		//only unicode spaces : all
		Assertions.assertEquals("ALL:(*)", buildStringQuery("ALL:#query#", "  "));
	}

	@Test
	public void testStringOverridedModifierQuery() {
		final String[][] testQueries = new String[][] {
				//QueryPattern, UserQuery, EspectedResult
				{ "ALL:#query#", "+Test", "ALL:(+Test)" }, //0
				{ "ALL:#query#", "+Test test2", "ALL:(+Test test2)" }, //1
				{ "ALL:#query#", "Test*", "ALL:(Test*)" }, //2
				{ "ALL:#query#", "Test* test2", "ALL:(Test* test2)" }, //3
				{ "ALL:#+query#", "-Test", "ALL:(-Test)" }, //4
				{ "ALL:#+query#", "-Test test2", "ALL:(-Test +test2)" }, //5
				{ "+ALL:#query#", "-Test", "+ALL:(-Test)" }, //6
				{ "+ALL:#query#", "-Test test2", "+ALL:(-Test test2)" }, //7
				{ "ALL:#+query*#", "-Test", "ALL:(-Test*)" }, //8
				{ "ALL:#+query*#", "-Test test2", "ALL:(-Test* +test2*)" }, //9
		};
		testStringFixedQuery(testQueries);
	}

	@Test
	public void testStringFixedQuery() {
		final String[][] testQueries = new String[][] {
				//QueryPattern, UserQuery, EspectedResult
				{ "ALL:fixedValue", "Test", "ALL:fixedValue" },
				{ "ALL:fixedValue", "Test test2", "ALL:fixedValue" },
		};
		testStringFixedQuery(testQueries);
	}

	@Test
	public void testStringEmptyQuery() {
		allowedFields = Set.of("YEAR");
		final String[][] testQueries = new String[][] {
				//QueryPattern, UserQuery, EspectedResult
				{ "ALL:#+query*# +security:fixedValue", "Test", "ALL:(+Test*) +security:fixedValue" }, //0
				{ "ALL:#+query*# +security:fixedValue", "*", "ALL:(*) +security:fixedValue" }, //1
				{ "ALL:#+query*# +security:fixedValue", "*:*", "+(+security:fixedValue) +*:*" }, //2
				{ "ALL:#+query*# +security:fixedValue", " ", "ALL:(*) +security:fixedValue" }, //3
				{ "ALL:#+query*# +security:fixedValue", "", "ALL:(*) +security:fixedValue" }, //4
				{ "ALL:#+query*# +security:fixedValue", "YEAR:*", "+(+security:fixedValue) +YEAR:(*)" }, //5
		};
		testStringFixedQuery(testQueries);
	}

	@Test
	public void testStringSpecialCharQuery() {
		//ElasticSearch reserved characters are: + - = && || > < ! ( ) { } [ ] ^ " ~ * ? : \ /
		final String[][] testQueries = new String[][] {
				//QueryPattern, UserQuery, EspectedResult
				{ "ALL:#+query*#", "-Test", "ALL:(-Test*)" }, //0
				{ "ALL:#+query*#", "Test-", "ALL:(+Test-)" }, //1
				{ "ALL:#+query*#", "-Test-", "ALL:(-Test-)" }, //2
				{ "ALL:#+query*#", "+Test+", "ALL:(+Test+)" }, //3
				{ "ALL:#+query*#", "=Test=", "ALL:(+\\=Test\\=*)" }, //4
				//{ "ALL:#+query*#", "&Test&", "ALL:(&Test&)" },
				//{ "ALL:#+query*#", "|Test|", "ALL:(|Test|)" },
				{ "ALL:#+query*#", ">Test>", "ALL:(+Test* )" }, //5
				{ "ALL:#+query*#", "<Test<", "ALL:(+Test* )" }, //6
				{ "ALL:#+query*#", "!Test!", "ALL:(!Test\\!*)" }, //7
				{ "ALL:#+query*#", "^Test^", "ALL:(+\\^Test\\^*)" }, //8
				{ "ALL:#+query*#", "\"Test\"", "ALL:(\"Test\")", "ALL:(\"Test\")" }, //9
				{ "ALL:#+query*#", "~Test~", "ALL:(+\\~Test~)" }, //10
				{ "ALL:#+query*#", "*Test*", "ALL:(*Test*)" }, //11
				{ "ALL:#+query*#", "?Test?", "ALL:(?Test?)" }, //12
				//{ "ALL:#+query*#", ":Test:", "ALL:(:Test:)" },
				//{ "ALL:#+query*#", "\\Test\\", "ALL:(\\Test\\)" },
				//{ "ALL:#+query*#", "/Test/", "ALL:(/Test/)" },
				{ "ALL:#+query*#", ",Test,", "ALL:(+,Test,*)" }, //13
				{ "ALL:#+query*#", ";Test;", "ALL:(+;Test;*)" }, //14
				{ "ALL:#+query*#", "(Test)", "ALL:((+Test*))", "ALL:(+Test*)" }, //15
				{ "ALL:#+query*#", "[Test]", "ALL:(+\\[Test\\]*)", "ALL:(+\\[Test\\]*)" }, //16
				{ "ALL:#+query*#", "l'avion n'est pas là", "ALL:(+l'avion* +n'est* +pas* +là*)" }, //17
				{ "ALL:#\"query\"#", "Andrey Mariette", "ALL:(\"Andrey\" \"Mariette\")" }, //18
				{ "ALL:\"#query#\"", "Andrey Mariette", "ALL:(\"Andrey Mariette\")" }, //19
				{ "ALL:\"#query#\"", "\"Andrey Mariette\"", "ALL:(\"Andrey Mariette\")" }, //20
				{ "ALL:\"#query#\"", "\"Andrey Mariette", "ALL:(\"Andrey Mariette\")" }, //21 quote not closed : escaped
				{ "ALL:\"#query#\"", "\"Andrey Mariette\" Test", "ALL:(\"Andrey Mariette Test\")" }, //22
				{ "ALL:#\"query\"#", "\"Andrey Mariette\" Test", "ALL:(\"Andrey Mariette\" \"Test\")" }, //23
				{ "ALL:+\"#query#\"", "Andrey Mariette", "ALL:(+\"Andrey Mariette\")" }, //24
				{ "ALL:(\"#query#\")", "Andrey Mariette", "ALL:(\"Andrey Mariette\")" }, //25
				{ "ALL:(#query# #query#)", "Andrey Mariette", "ALL:((Andrey Mariette) (Andrey Mariette))" }, //26
				{ "ALL:#query#", "Noisy\\ Le\\ Sec*", "ALL:(Noisy\\ Le\\ Sec*)" }, //27

		};
		testStringFixedQuery(testQueries);
	}

	@Test
	public void testStringWithSpaceQuery() {
		//ElasticSearch reserved characters are: ' ' \n \t \r
		final String[][] testQueries = new String[][] {
				//QueryPattern, UserQuery, EspectedResult
				{ " ALL:#query# ", "Andrey Mariette", "ALL:(Andrey Mariette)" },
				{ "ALL:(#query# )", "Andrey Mariette", "ALL:(Andrey Mariette)" },
				{ "(ALL:(#query#) ALL:(#query#) ) ", "Andrey Mariette", "(ALL:(Andrey Mariette) ALL:(Andrey Mariette))" },
		};
		testStringFixedQuery(testQueries);
	}

	@Test
	public void testStringQueryWithOperators() {
		final String[][] testQueries = new String[][] {
				//QueryPattern, UserQuery, EspectedResult
				{ "ALL:#query# +security:fixedValue", "Test OR 1=1", "ALL:(Test OR 1\\=1) +security:fixedValue" },
				{ "ALL:#query# +security:\"fixedValue\"", "Test OR 1=1", "ALL:(Test OR 1\\=1) +security:\"fixedValue\"" },
				{ "ALL:#query# +security:fixedValue", "Test) OR (1=1", "ALL:(Test\\) OR \\(1\\=1) +security:fixedValue" },
				{ "ALL:#query# +security:fixedValue", "*) OR ", "ALL:(*\\) \\OR ) +security:fixedValue" },
		};
		testStringFixedQuery(testQueries);
	}

	@Test
	public void testBeanQuery() {
		final LocalDate dateTest1 = DateUtil.parseToLocalDate("230715", "ddMMyy");
		final LocalDate dateTest2 = DateUtil.parseToLocalDate("230715", "ddMMyy");
		final Instant instantTest1 = LocalDateTime.of(2015, 07, 23, 12, 30, 00).toInstant(ZoneOffset.UTC);
		final Instant instantTest2 = LocalDateTime.of(2015, 07, 23, 16, 45, 00).toInstant(ZoneOffset.UTC);

		final TestBean testBean = new TestBean("Test", "Test test2", dateTest1, dateTest2, instantTest1, instantTest2, 5, 10);
		final Object[][] testQueries = new Object[][] {
				//QueryPattern, UserQuery, EspectedResult
				{ "ALL:#str1#", testBean, "ALL:(Test)", "ALL:(Test)" }, //0
				{ "ALL:#str2#", testBean, "ALL:(Test test2)" }, //1
				{ "ALL:#date1#", testBean, "ALL:(\"2015-07-23\")" }, //2
				{ "ALL:#date2#", testBean, "ALL:(\"2015-07-23\")" }, //3
				{ "ALL:#int1#", testBean, "ALL:(5)" }, //4
				{ "ALL:#int2#", testBean, "ALL:(10)" }, //5
				{ "ALL:[#int1# to #int2#]", testBean, "ALL:[5 TO 10]" }, //6
				{ "ALL:[#int1# TO #int2#]", testBean, "ALL:[5 TO 10]" }, //7
				{ "ALL:[#date1# to #date2#]", testBean, "ALL:[\"2015-07-23\" TO \"2015-07-23\"]" }, //8
				{ "ALL:[#instant1# to #instant2#]", testBean, "ALL:[\"2015-07-23T12:30:00Z\" TO \"2015-07-23T16:45:00Z\"]" }, //9
				{ "ALL:[#int1# to #null#]", testBean, "ALL:[5 TO *]" }, //10
				{ "ALL:[#int1# to #null#!(*)]", testBean, "ALL:[5 TO *]" }, //11
				{ "ALL:[#null#!(*) to #int2#]", testBean, "ALL:[* TO 10]" }, //12
				{ "ALL:[#null# to #null#]", testBean, "" }, //13
				{ "ALL:[ #null# to #null# ]", testBean, "ALL:[  ]", "" }, //14
				{ "ALL:[#date1# to #null#!(*)]", testBean, "ALL:[\"2015-07-23\" TO *]" }, //15
				{ "ALL:[#instant1# to #null#!(*)]", testBean, "ALL:[\"2015-07-23T12:30:00Z\" TO *]" }, //16
				{ "ALL:[#null#!(*) to #null#!(*)]", testBean, "ALL:[* TO *]", "" }, //17
				{ "ALL:{#int1# TO #int2#]", testBean, "ALL:{5 TO 10]" }, //18
				{ "ALL:[#int1# TO #int2#}", testBean, "ALL:[5 TO 10}" }, //19
				{ "ALL:{#int1# TO #int2#}", testBean, "ALL:{5 TO 10}" }, //20
				{ "+DATE_SESSION:[* to #date1#}", testBean, "+DATE_SESSION:[* TO \"2015-07-23\"}" }, //21
				{ "+DATE_SESSION:[* to #instant1#}", testBean, "+DATE_SESSION:[* TO \"2015-07-23T12:30:00Z\"}" }, //22
				{ "+DATE_SESSION:[#date1# to *}", testBean, "+DATE_SESSION:[\"2015-07-23\" TO *}" }, //23
				{ "+DATE_SESSION:[#instant1# to *}", testBean, "+DATE_SESSION:[\"2015-07-23T12:30:00Z\" TO *}" }, //24
				{ "+(NOM_NAISSANCE:#+str1# OR NOM:#+str1#) +PRENOM:#+str2# +DATE_MODIFICATION_DEPUIS:[#instant1#!(*) TO *] +DATE_NAISSANCE:#instant2#!(*)", testBean,
						"+(NOM_NAISSANCE:(+Test) OR NOM:(+Test)) +PRENOM:(+Test +test2) +DATE_MODIFICATION_DEPUIS:[\"2015-07-23T12:30:00Z\" TO *] +DATE_NAISSANCE:(\"2015-07-23T16:45:00Z\")" }, //25
				{ "+(NOM_NAISSANCE:#+str1# OR NOM:#+str1#) +PRENOM:#+str2# +DATE_MODIFICATION_DEPUIS:[#date1#!(*) TO *] +DATE_NAISSANCE:#date2#!(*)", testBean,
						"+(NOM_NAISSANCE:(+Test) OR NOM:(+Test)) +PRENOM:(+Test +test2) +DATE_MODIFICATION_DEPUIS:[\"2015-07-23\" TO *] +DATE_NAISSANCE:(\"2015-07-23\")" }, //26

		};
		testObjectFixedQuery(testQueries);
	}

	@Test
	public void testBeanWithNullQuery() {
		final LocalDate dateTest1 = DateUtil.parseToLocalDate("230715", "ddMMyy");
		final LocalDate dateTest2 = DateUtil.parseToLocalDate("230715", "ddMMyy");
		final Instant instantTest1 = LocalDateTime.of(2015, 07, 23, 12, 30, 00).toInstant(ZoneOffset.UTC);
		final Instant instantTest2 = LocalDateTime.of(2015, 07, 23, 16, 45, 00).toInstant(ZoneOffset.UTC);

		final TestBean testBean = new TestBean("Test", "Test test2", dateTest1, dateTest2, instantTest1, instantTest2, 5, 10);
		final Object[][] testQueries = new Object[][] {
				//QueryPattern, UserQuery, EspectedResult
				{ "+(NOM_NAISSANCE:#+null# NOM:#+str1#) +PRENOM:#+str2#", testBean, "+(NOM:(+Test)) +PRENOM:(+Test +test2)" }, //0
				{ "+(NOM_NAISSANCE:#+str1# OR NOM:#+null#) +PRENOM:#+str2#", testBean, "+(NOM_NAISSANCE:(+Test)) +PRENOM:(+Test +test2)" }, //1
				{ "+(NOM_NAISSANCE:#+str1# OR NOM:#+str1#) +PRENOM:#+null#", testBean, "+(NOM_NAISSANCE:(+Test) OR NOM:(+Test))" }, //2
				{ "+(NOM_NAISSANCE:#+null# OR NOM:#+str1#) +PRENOM:#+null#", testBean, "+(NOM:(+Test))" }, //3
				{ "+(NOM_NAISSANCE:#+str1# OR NOM:#+null#) +PRENOM:#+null#", testBean, "+(NOM_NAISSANCE:(+Test))" }, //4
				{ "+(NOM_NAISSANCE:#+null# OR NOM:#+null#) +PRENOM:#+null#", testBean, "" }, //5
				{ "(dateFin:#null#) and nitCd:#str1#", testBean, "nitCd:(Test)" },
				{ "(dateFin:#null#) and (nitCd:#str1#)", testBean, "(nitCd:(Test))" },

		};
		testObjectFixedQuery(testQueries);
	}

	@Test
	public void testFailQuery() {
		final LocalDate dateTest1 = DateUtil.parseToLocalDate("230715", "ddMMyy");
		final LocalDate dateTest2 = DateUtil.parseToLocalDate("230715", "ddMMyy");
		final Instant instantTest1 = LocalDateTime.of(2015, 07, 23, 12, 30, 00).toInstant(ZoneOffset.UTC);
		final Instant instantTest2 = LocalDateTime.of(2015, 07, 23, 16, 45, 00).toInstant(ZoneOffset.UTC);

		final TestBean testBean = new TestBean("Test", "Test test2", dateTest1, dateTest2, instantTest1, instantTest2, 5, 10);
		final Object[][] testQueries = new Object[][] {
				//QueryPattern, UserQuery, EspectedResult
				{ "NOM_NAISSANCE:#str1# NOM=#str1#", testBean, 24, "Terminal ':' is expected" }, //0
				{ "NOM_NAISSANCE:#str1# NOM:#str1# (NOM_NAISSANCE:#str1# NOM=#str1#) NOM_NAISSANCE:#str1# NOM:#str1# ", testBean, 57, "Terminal ':' is expected" }, //1
		};
		testErrorObjectFixedQuery(testQueries);
	}

	private PegNoMatchFoundException rootCause(final WrappedException e) {
		return rootCause((PegNoMatchFoundException) e.getCause());
	}

	private PegNoMatchFoundException rootCause(final PegNoMatchFoundException e) {
		PegNoMatchFoundException root = e;
		while (root.getCause() instanceof PegNoMatchFoundException) {
			root = (PegNoMatchFoundException) root.getCause();
		}
		return root;
	}

	@Test
	public void testMultiQuery() {
		final LocalDate dateTest1 = DateUtil.parseToLocalDate("230715", "ddMMyy");
		final Instant instantTest1 = LocalDateTime.of(2015, 07, 23, 12, 30, 00).toInstant(ZoneOffset.UTC);
		final TestBean testBeanNull = new TestBean(null, "Test test2", null, dateTest1, null, instantTest1, null, 5);
		final TestBean testBeanEmpty = new TestBean("", "Test test2", null, dateTest1, null, instantTest1, null, 5);
		final TestBean testBeanOne = new TestBean("12", "Test test2", null, null, null, null, null, null);
		final TestBean testBeanMultiple = new TestBean("12 13", "Test test2", null, null, null, null, null, null);
		final TestBean testBeanMultipleCode = new TestBean("CODE_1 CODE_3", "Test test2", null, null, null, null, null, null);
		final TestBean testBeanMultipleTrackIt = new TestBean(null, "item", null, null, null, null, null, null);
		final Object[][] testQueries = new Object[][] {
				//QueryPattern, UserQuery, EspectedResult
				{ "+PRO_ID:#str1# +ALL:#str2#", testBeanNull, " +ALL:(Test test2)", "+ALL:(Test test2)" }, //0
				{ "+PRO_ID:#str1# +ALL:#str2#", testBeanEmpty, "+PRO_ID:(*) +ALL:(Test test2)" }, //1
				{ "+PRO_ID:#str1# +ALL:#str2#", testBeanOne, "+PRO_ID:(12) +ALL:(Test test2)", "+PRO_ID:(12) +ALL:(Test test2)" }, //2
				{ "+PRO_ID:#str1# +ALL:#str2#", testBeanMultiple, "+PRO_ID:(12 13) +ALL:(Test test2)" }, //3
				{ "+PRO_ID:#+str1# +ALL:#str2#", testBeanMultiple, "+PRO_ID:(+12 +13) +ALL:(Test test2)" }, //4
				{ "+PRO_ID:#str1# +ALL:#str2#", testBeanMultipleCode, "+PRO_ID:(CODE_1 CODE_3) +ALL:(Test test2)" }, //5
				{ "+PRO_ID:#+str1# +ALL:#str2#", testBeanMultipleCode, "+PRO_ID:(+CODE_1 +CODE_3) +ALL:(Test test2)" }, //6
				{ "+(PRO_ID:#str1#) +ALL:#str2#", testBeanNull, "+ALL:(Test test2)" }, //7
				{ "+(NOM_NAISSANCE:#+str1# OR NOM:#+str1#) +PRENOM:#+str1# +DATE_MODIFICATION_DEPUIS:[#date2#!(*) TO *] +DATE_NAISSANCE:#date1#!(*)", testBeanNull,
						"+DATE_MODIFICATION_DEPUIS:[\"2015-07-23\" TO *] +DATE_NAISSANCE:(*)" }, //8
				{ "+(NOM_NAISSANCE:#+str1# OR NOM:#+str1#) +PRENOM:#+str1# +DATE_MODIFICATION_DEPUIS:[#date2#!(*) TO *] +DATE_NAISSANCE:#date1#!(*)", testBeanEmpty,
						"+(NOM_NAISSANCE:(*) OR NOM:(*)) +PRENOM:(*) +DATE_MODIFICATION_DEPUIS:[\"2015-07-23\" TO *] +DATE_NAISSANCE:(*)" }, //9
				{ "+(NOM_NAISSANCE:#+str1# OR NOM:#+str1#) +PRENOM:#+str1# +DATE_MODIFICATION_DEPUIS:[#date2#!(*) TO *] +DATE_NAISSANCE:#date1#!(*)", testBeanNull,
						"+DATE_MODIFICATION_DEPUIS:[\"2015-07-23\" TO *] +DATE_NAISSANCE:(*)" }, //10
				{ "+(NOM_NAISSANCE:#+str1# OR NOM:#+str1#) +PRENOM:#+str1# +DATE_MODIFICATION_DEPUIS:[#instant2#!(*) TO *] +DATE_NAISSANCE:#instant1#!(*)", testBeanNull,
						"+DATE_MODIFICATION_DEPUIS:[\"2015-07-23T12:30:00Z\" TO *] +DATE_NAISSANCE:(*)" }, //11
				{ "+(NOM_NAISSANCE:#+str1# OR NOM:#+str1#) +PRENOM:#+str1# +DATE_MODIFICATION_DEPUIS:[#instant2#!(*) TO *] +DATE_NAISSANCE:#instant1#!(*)", testBeanEmpty,
						"+(NOM_NAISSANCE:(*) OR NOM:(*)) +PRENOM:(*) +DATE_MODIFICATION_DEPUIS:[\"2015-07-23T12:30:00Z\" TO *] +DATE_NAISSANCE:(*)" }, //12
				{ "+(NOM_NAISSANCE:#+str1# OR NOM:#+str1#) +PRENOM:#+str1# +DATE_MODIFICATION_DEPUIS:[#instant2#!(*) TO *] +DATE_NAISSANCE:#instant1#!(*)", testBeanNull,
						"+DATE_MODIFICATION_DEPUIS:[\"2015-07-23T12:30:00Z\" TO *] +DATE_NAISSANCE:(*)" }, //13
				{ "+ITM_ID:#int1# +OPE_STATUS_CODE_NOT_ANALYZED:#str2# PART_NUMBER:#str1#^10 +[PART_NUMBER^10,DESCRIPTION_TRACKIT,COLLECTIONS,FAMILY]:#+str2*#", testBeanMultipleTrackIt,
						"+OPE_STATUS_CODE_NOT_ANALYZED:(item) +(+(PART_NUMBER:(item*)^10 DESCRIPTION_TRACKIT:(item*) COLLECTIONS:(item*) FAMILY:(item*)))" }, //14
				{ "+COM_ID:#str1# +INC_AGENTS_ACTIFS:#str1# +QUA_ID:#str1# +COR_ID:#str1# +COG_ID:#str1# +STR_ID:#str1# +MCL_ID_1:#str1# +MCL_ID_2:#str1# +MCL_ID_3:#str1# +MCL_ID_4:#str1# +MCL_ID_5:#str1# +(LISTE_MCL_ID:#str2#) +MOT_CLE_SUP:#str2# +(DATE_SEANCE:[#date1#!(*) to #date1#!(*)] INC_SEANCES_NULL:#booTrue#)",
						testBeanNull, "+MOT_CLE_SUP:(Test test2) +(LISTE_MCL_ID:(Test test2)) +(INC_SEANCES_NULL:(true))" //15
				}
		};
		//testObjectFixedQuery(testQueries[12]);
		testObjectFixedQuery(testQueries);
	}

	@Test
	public void testMultiFieldQuery() {
		allowedFields = Set.of("ALL");
		final String[][] testQueries = new String[][] {
				//QueryPattern, UserQuery, EspectedResult
				{ "+FIELD_1:#query*#", "Test test2", "+FIELD_1:(Test* test2*)" }, //0
				{ "[FIELD_1,FIELD_2]:#query*#", "Test test2", "(FIELD_1:(Test* test2*) FIELD_2:(Test* test2*))" }, //1
				{ "+[FIELD_1,FIELD_2]:#query*#", "Test test2", "+(FIELD_1:(Test* test2*) FIELD_2:(Test* test2*))" }, //2
				{ "+([FIELD_1,FIELD_2]:#query*#)", "Test test2", "+(FIELD_1:(Test* test2*) FIELD_2:(Test* test2*))" }, //3
				{ "[FIELD_1,FIELD_2]:#+query*#", "Test test2", "(+(FIELD_1:(Test*) FIELD_2:(Test*)) +(FIELD_1:(test2*) FIELD_2:(test2*)))" }, //4
				{ "[FIELD_1,FIELD_2]:#+query*#^2", "Test test2", "((+(FIELD_1:(Test*) FIELD_2:(Test*)) +(FIELD_1:(test2*) FIELD_2:(test2*)))^2)" }, //5
				{ "[FIELD_1,FIELD_2^2]:#+query*#", "Test test2", "(+(FIELD_1:(Test*) FIELD_2:(Test*)^2) +(FIELD_1:(test2*) FIELD_2:(test2*)^2))" }, //6
				{ "[FIELD_1,FIELD_2^2]:#+query*#", "Test ALL:test2", "+((+(FIELD_1:(Test*) FIELD_2:(Test*)^2))) +ALL:(test2)" }, //7
				{ "[FIELD_1,FIELD_2^2]:#+query*#", "ALL:test2 Test", "+((+(FIELD_1:(Test*) FIELD_2:(Test*)^2))) +ALL:(test2)" }, //8
				{ "+[FIELD_1,FIELD_2]:(#query#^4 #+query*#^2 #query~2#)", "Test test2",
						"+((FIELD_1:((Test test2)^4) FIELD_2:((Test test2)^4)) ((+(FIELD_1:(Test*) FIELD_2:(Test*)) +(FIELD_1:(test2*) FIELD_2:(test2*)))^2) (FIELD_1:(Test~2 test2~2) FIELD_2:(Test~2 test2~2)))" }, //9
				{ "+[FIELD_1 \n\r\t  , \n\r\t  FIELD_2]:(#query#^4 #query*#^2 #query~2#)", "Test test2",
						"+((FIELD_1:((Test test2)^4) FIELD_2:((Test test2)^4)) (FIELD_1:((Test* test2*)^2) FIELD_2:((Test* test2*)^2)) (FIELD_1:(Test~2 test2~2) FIELD_2:(Test~2 test2~2)))" }, //10
				{ "+[FIELD_1,FIELD_2]:(#query#^4 #query*#^2 #query~2#)", "Test test2",
						"+((FIELD_1:((Test test2)^4) FIELD_2:((Test test2)^4)) (FIELD_1:((Test* test2*)^2) FIELD_2:((Test* test2*)^2)) (FIELD_1:(Test~2 test2~2) FIELD_2:(Test~2 test2~2)))" }, //11
				{ "+[FIELD_1,FIELD_2]:#+query*#", "Test test2", "+(+(FIELD_1:(Test*) FIELD_2:(Test*)) +(FIELD_1:(test2*) FIELD_2:(test2*)))" }, //12
				{ "+[FIELD_1,FIELD_2*]:#+query#", "Test test2", "+(+(FIELD_1:(Test) FIELD_2:(Test*)) +(FIELD_1:(test2) FIELD_2:(test2*)))" }, //13
				{ "+[FIELD_1,FIELD_2]:(#query#^4 #query#^2)", "Test test2",
						"+((FIELD_1:((Test test2)^4) FIELD_2:((Test test2)^4)) (FIELD_1:((Test test2)^2) FIELD_2:((Test test2)^2)))" },

				{ "[FIELD_1,FIELD_2]:(#query#^4 #query#^2)", "Test test2",
						"((FIELD_1:((Test test2)^4) FIELD_2:((Test test2)^4)) (FIELD_1:((Test test2)^2) FIELD_2:((Test test2)^2)))" },

		};
		testStringFixedQuery(testQueries);
	}

	@Test
	public void testMultiFieldQueryBean() {

		final LocalDate dateTest1 = DateUtil.parseToLocalDate("230715", "ddMMyy");
		final LocalDate dateTest2 = DateUtil.parseToLocalDate("230715", "ddMMyy");
		final Instant instantTest1 = LocalDateTime.of(2015, 07, 23, 12, 30, 00).toInstant(ZoneOffset.UTC);
		final Instant instantTest2 = LocalDateTime.of(2015, 07, 23, 16, 45, 00).toInstant(ZoneOffset.UTC);

		final TestBean testBean = new TestBean("Test", "Test test2", dateTest1, dateTest2, instantTest1, instantTest2, 5, 10);
		final Object[][] testQueries = new Object[][] {
				//QueryPattern, UserQuery, EspectedResult
				{ "+([FIELD_1,FIELD_2]:#+str1*# \n\r\t+FIELD_2:#str1# \n\r\t+DATE_MODIFICATION_DEPUIS:[#date1# TO #date2#])", testBean,
						"+((+(FIELD_1:(Test*) FIELD_2:(Test*))) +FIELD_2:(Test) +DATE_MODIFICATION_DEPUIS:[\"2015-07-23\" TO \"2015-07-23\"])" }, //0
		};
		testObjectFixedQuery(testQueries);
	}

	private <O> ListFilterBuilder<O> createListFilterBuilder(final Class<O> criteriaType) {
		return ((ListFilterBuilder<O>) new DslListFilterBuilder<>()).withAllowedFields(allowedFields);
	}

	int getPreferedResult() {
		return 3;
	}

	private void testStringFixedQuery(final String[]... testData) {
		int i = 0;
		for (final String[] testParam : testData) {
			final ListFilter listFilter = createListFilterBuilder(String.class)
					.withListFilterQuery(testParam[0])
					.withCriteria(testParam[1])
					.build();
			final String result = listFilter.getFilterValue();
			final String expectedResult = testParam[Math.min(getPreferedResult(), testParam.length - 1)];
			Assertions.assertEquals(expectedResult, result, "Built query #" + i + " incorrect");
			i++;
		}
	}

	private void testObjectFixedQuery(final Object[]... testData) {
		int i = 0;
		for (final Object[] testParam : testData) {
			final ListFilter listFilter = createListFilterBuilder(Object.class)
					.withListFilterQuery((String) testParam[0])
					.withCriteria(testParam[1])
					.build();
			final String result = listFilter.getFilterValue();
			final Object expectedResult = testParam[Math.min(getPreferedResult(), testParam.length - 1)];
			Assertions.assertEquals(expectedResult, result, "Built query #" + i + " incorrect");
			i++;
		}
	}

	private void testErrorObjectFixedQuery(final Object[]... testData) {
		int i = 0;
		for (final Object[] testParam : testData) {
			final PegNoMatchFoundException e = rootCause(
					Assertions.assertThrows(WrappedException.class, () -> {
						final ListFilter listFilter = createListFilterBuilder(Object.class)
								.withListFilterQuery((String) testParam[0])
								.withCriteria(testParam[1])
								.build();
						listFilter.getFilterValue();
					}));
			assertEquals(testParam[2], e.getIndex(), "Error query #" + i + " incorrect\n" + e.getMessage());
			assertTrue(e.getMessage().contains((String) testParam[3]), "Error query #" + i + " incorrect\n" + e.getMessage());
			i++;
		}
	}

	public static class TestBean {

		private final String str1;
		private final String str2;
		private final LocalDate date1;
		private final LocalDate date2;
		private final Instant instant1;
		private final Instant instant2;
		private final Integer int1;
		private final Integer int2;

		TestBean(
				final String str1,
				final String str2,
				final LocalDate date1,
				final LocalDate date2,
				final Instant instant1,
				final Instant instant2,
				final Integer int1,
				final Integer int2) {
			this.str1 = str1;
			this.str2 = str2;
			this.date1 = date1;
			this.date2 = date2;
			this.instant1 = instant1;
			this.instant2 = instant2;
			this.int1 = int1;
			this.int2 = int2;
		}

		public String getStr1() {
			return str1;
		}

		public String getStr2() {
			return str2;
		}

		public LocalDate getDate1() {
			return date1;
		}

		public LocalDate getDate2() {
			return date2;
		}

		public Instant getInstant1() {
			return instant1;
		}

		public Instant getInstant2() {
			return instant2;
		}

		public Integer getInt1() {
			return int1;
		}

		public Integer getInt2() {
			return int2;
		}

		public Boolean getBooNull() {
			return null;
		}

		public boolean getBooTrue() {
			return true;
		}

		public Object getNull() {
			return null;
		}

	}

}
