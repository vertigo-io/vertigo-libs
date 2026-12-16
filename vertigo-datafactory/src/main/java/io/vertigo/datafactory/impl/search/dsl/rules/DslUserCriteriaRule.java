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
package io.vertigo.datafactory.impl.search.dsl.rules;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;

import io.vertigo.core.lang.VUserException;
import io.vertigo.datafactory.impl.search.SearchResource;
import io.vertigo.datafactory.impl.search.dsl.model.DslUserCriteria;

/**
 * The criteria of a user, read from left to right with a white list of the syntax of the search engine (ElasticSearch query_string) :
 * <ul>
 * <li>a word : its wildcards (* ?), its inner + -, a final ~N or ^N ; its other reserved chars are a text</li>
 * <li>a phrase "...", then ~N or ^N</li>
 * <li>a group (...), then ^N</li>
 * <li>a sign + - ! before a word, a phrase or a group</li>
 * <li>an operator AND, OR between two elements, NOT before an element</li>
 * <li>a field, out of any group : field:value, with one word, one phrase, one group of words or one range [a TO b]</li>
 * </ul>
 * A phrase or a group is separated from the text around it by spaces (or a sign, a field before ; a ~N, ^N after).
 * An element out of this white list is a text (its reserved chars are escaped) : the others stay interpreted.
 * A user query is many DslUserCriteria.
 * @author npiedeloup
 */
final class DslUserCriteriaRule {
	private static final String SIGNS = "+-!";
	private static final String NOT_IN_PHRASE = "(){}[]"; //a text in a phrase : the quotes of a query pattern may reverse what is quoted
	private static final String NOT_IN_WORD = "!=&|(){}[]\"~^:/"; //a text in a word (but its final ~N ^N)

	private DslUserCriteriaRule() {
		//private
	}

	/**
	 * @param userString User string (its white spaces are single spaces)
	 * @return Parsed list of DslUserCriteria
	 */
	static List<DslUserCriteria> parse(final String userString) {
		return split(escapeOutOfWhiteList(userString));
	}

	/**
	 * Escapes each element out of the white list, in linear passes.
	 * @param value the user string
	 * @return the user string, its reserved chars not interpreted escaped
	 */
	static String escapeOutOfWhiteList(final String value) {
		final int length = value.length();
		final boolean[] escaped = new boolean[length]; //escaped by the user
		for (int i = 0; i < length - 1; i++) {
			//a final space may be trimmed : a backslash before it escapes nothing
			if (value.charAt(i) == '\\' && !escaped[i] && !(i + 2 == length && value.charAt(i + 1) == ' ')) {
				escaped[i + 1] = true;
			}
		}
		final boolean[] text = new boolean[length]; //a reserved char which is a text
		final int[] match = new int[length]; //the other quote or bracket of a pair
		Arrays.fill(match, -1);
		pairQuotesAndBrackets(value, escaped, text, match);
		separatePairs(value, escaped, text, match);
		checkTokens(value, escaped, text, match);

		final StringBuilder result = new StringBuilder(length + 16);
		for (int i = 0; i < length; i++) {
			if (text[i]) {
				result.append('\\');
			}
			result.append(value.charAt(i));
		}
		return result.toString();
	}

	/** Pairs the quotes, then the brackets out of the phrases ; a quote or a bracket not paired (or around nothing) is a text. */
	private static void pairQuotesAndBrackets(final String value, final boolean[] escaped, final boolean[] text, final int[] match) {
		final int length = value.length();
		final int[] openBrackets = new int[length];
		int openCount = 0;
		for (int i = 0; i < length; i++) {
			final char c = value.charAt(i);
			if (escaped[i]) {
				continue;
			} else if (c == '\\') {
				if (i + 1 == length || !escaped[i + 1]) {
					text[i] = true; //escapes nothing
				} else if (value.charAt(i + 1) == '\\' && i + 2 < length && value.charAt(i + 2) == ':') {
					throw new VUserException(SearchResource.DATAFACTORY_SEARCH_QUERY_SYNTAX_ERROR); //\\: a field named \ ?
				}
			} else if (c == '"') {
				final int close = indexOfQuote(value, escaped, i + 1);
				if (close < 0) {
					text[i] = true;
				} else if (isBlank(value, i + 1, close)) {
					text[i] = true;
					text[close] = true;
					i = close;
				} else {
					pair(match, i, close);
					for (int k = i + 1; k < close; k++) {
						text[k] = !escaped[k] && NOT_IN_PHRASE.indexOf(value.charAt(k)) >= 0;
					}
					i = close;
				}
			} else if (c == '(') {
				openBrackets[openCount++] = i;
			} else if (c == ')') {
				if (openCount == 0) {
					text[i] = true;
				} else {
					final int open = openBrackets[--openCount];
					if (isBlank(value, open + 1, i)) {
						text[open] = true;
						text[i] = true;
					} else {
						pair(match, open, i);
					}
				}
			}
		}
		for (int k = 0; k < openCount; k++) {
			text[openBrackets[k]] = true;
		}
	}

	/** A phrase or a group glued to the text around it is a text : the elements it separated are checked again. */
	private static void separatePairs(final String value, final boolean[] escaped, final boolean[] text, final int[] match) {
		final Deque<Integer> toCheck = new ArrayDeque<>();
		for (int i = 0; i < value.length(); i++) {
			if (match[i] > i) {
				toCheck.add(i);
			}
		}
		while (!toCheck.isEmpty()) {
			final int open = toCheck.poll();
			final int close = match[open];
			if (close > open && !(isSeparatedBefore(value, escaped, match, open) && isSeparatedAfter(value, match, close))) {
				text[open] = true;
				text[close] = true;
				match[open] = -1;
				match[close] = -1;
				//the elements which were separated by it
				addOpenAt(match, open + 1, toCheck);
				if (open + 1 < value.length() && SIGNS.indexOf(value.charAt(open + 1)) >= 0) {
					addOpenAt(match, open + 2, toCheck);
				}
				int before = close - 1;
				while (before > open && "0123456789.~^".indexOf(value.charAt(before)) >= 0) {
					before--;
				}
				if (match[before] >= 0 && match[before] < before) {
					toCheck.add(match[before]);
				}
			}
		}
	}

	private static void addOpenAt(final int[] match, final int index, final Deque<Integer> toCheck) {
		if (index < match.length && match[index] > index) {
			toCheck.add(index);
		}
	}

	private static boolean isSeparatedBefore(final String value, final boolean[] escaped, final int[] match, final int open) {
		int before = open - 1;
		if (before >= 0 && !escaped[before] && value.charAt(before) == ':') {
			return isFieldColon(value, escaped, before); //a field value
		} else if (before >= 0 && !escaped[before] && SIGNS.indexOf(value.charAt(before)) >= 0) {
			before--; //a sign
		}
		return isStart(value, match, before);
	}

	/** @return if the index is before the start of an element : the start of the string, a space, an open bracket */
	private static boolean isStart(final String value, final int[] match, final int before) {
		return before < 0 || value.charAt(before) == ' ' || value.charAt(before) == '(' && match[before] > before;
	}

	private static boolean isSeparatedAfter(final String value, final int[] match, final int close) {
		final int after = suffixEnd(value, close + 1, value.charAt(close) == '"');
		return after == value.length() || value.charAt(after) == ' ' || value.charAt(after) == ')' && match[after] >= 0 && match[after] < after;
	}

	/** @return the end of the suffix of an element : ~N and ^N after a word or a phrase, ^N after a group (N optional after ~) */
	private static int suffixEnd(final String value, final int from, final boolean slop) {
		int end = from;
		boolean slopDone = !slop;
		boolean boostDone = false;
		while (end < value.length()) {
			final char c = value.charAt(end);
			if (c == '~' && !slopDone) {
				slopDone = true;
				end = numberEnd(value, end + 1, false); //a fuzziness is an integer
			} else if (c == '^' && !boostDone && numberEnd(value, end + 1, true) > end + 1) {
				boostDone = true;
				end = numberEnd(value, end + 1, true);
			} else {
				break;
			}
		}
		return end;
	}

	private static int numberEnd(final String value, final int from, final boolean decimals) {
		int end = from;
		while (end < value.length() && Character.isDigit(value.charAt(end))) {
			end++;
		}
		if (decimals && end > from && end + 1 < value.length() && value.charAt(end) == '.' && Character.isDigit(value.charAt(end + 1))) {
			end++;
			while (end < value.length() && Character.isDigit(value.charAt(end))) {
				end++;
			}
		}
		return end;
	}

	/** @return if this ':' ends a field name at the start of an element (with its sign) : letters, digits, _ and ., or * */
	private static boolean isFieldColon(final String value, final boolean[] escaped, final int colon) {
		int start = colon;
		while (start > 0 && isFieldNameChar(value.charAt(start - 1)) && !escaped[start - 1]) {
			start--;
		}
		if (start == colon && colon > 0 && value.charAt(colon - 1) == '*' && !escaped[colon - 1]) {
			start--; //all the fields
		}
		if (start == colon) {
			return false;
		} else if (start > 0 && SIGNS.indexOf(value.charAt(start - 1)) >= 0 && !escaped[start - 1]) {
			start--;
		}
		return start == 0 || value.charAt(start - 1) == ' ' && !escaped[start - 1];
	}

	private static boolean isFieldNameChar(final char c) {
		return c < 128 && (Character.isLetterOrDigit(c) || c == '_' || c == '.');
	}

	/** Checks each token out of the phrases : its signs, its operator, its field, its reserved chars. */
	private static void checkTokens(final String value, final boolean[] escaped, final boolean[] text, final int[] match) {
		final int length = value.length();
		int depth = 0;
		boolean afterOperand = false;
		int i = 0;
		while (i < length) {
			final char c = value.charAt(i);
			if (c == ' ') {
				i++;
			} else if (c == '"' && match[i] > i) {
				i = suffixEnd(value, match[i] + 1, true);
				afterOperand = true;
			} else if (c == '(' && match[i] > i) {
				depth++;
				afterOperand = false;
				i++;
			} else if (c == ')' && match[i] >= 0 && match[i] < i) {
				depth--;
				afterOperand = true;
				i = suffixEnd(value, i + 1, false);
			} else {
				final int end = Math.max(i + 1, tokenEnd(value, escaped, match, i));
				final String token = value.substring(i, end);
				if ("AND".equals(token) || "OR".equals(token) || "NOT".equals(token)) {
					final boolean valid = ("NOT".equals(token) || afterOperand) && hasRightOperand(value, escaped, match, end, !"NOT".equals(token));
					if (valid && "NOT".equals(token) && end + 1 < value.length() && SIGNS.indexOf(value.charAt(end + 1)) >= 0) {
						throw new VUserException(SearchResource.DATAFACTORY_SEARCH_QUERY_SYNTAX_ERROR); //NOT +a : excluded and mandatory ?
					}
					text[i] = !valid;
					afterOperand = !valid;
				} else {
					i = checkWord(value, escaped, text, match, i, end, depth);
					afterOperand = true;
					continue;
				}
				i = end;
			}
		}
	}

	/** @return the end of the token : before a space or a phrase, a bracket which are paired */
	private static int tokenEnd(final String value, final boolean[] escaped, final int[] match, final int from) {
		int end = from;
		while (end < value.length() && (escaped[end] || value.charAt(end) != ' ' && !("\"()".indexOf(value.charAt(end)) >= 0 && match[end] >= 0))) {
			end++;
		}
		return end;
	}

	private static boolean hasRightOperand(final String value, final boolean[] escaped, final int[] match, final int from, final boolean notAllowed) {
		int next = from;
		while (next < value.length() && value.charAt(next) == ' ') {
			next++;
		}
		if (next == value.length() || value.charAt(next) == ')' && match[next] >= 0) {
			return false;
		}
		final String token = value.substring(next, tokenEnd(value, escaped, match, next));
		return !("AND".equals(token) || "OR".equals(token) || "NOT".equals(token) && !notAllowed);
	}

	/** Checks a word (or a field and its value) ; @return the index after it */
	private static int checkWord(final String value, final boolean[] escaped, final boolean[] text, final int[] match, final int start, final int end,
			final int depth) {
		int i = start;
		if (SIGNS.indexOf(value.charAt(i)) >= 0 && !escaped[i]) {
			//a sign before an element : not alone, not before another sign
			final boolean beforeElement = i + 1 < end ? SIGNS.indexOf(value.charAt(i + 1)) < 0 || escaped[i + 1] : end < value.length() && match[end] > end;
			text[i] = !(beforeElement && isStart(value, match, i - 1));
			i++;
		}
		final int colon = indexOfColon(value, escaped, i, end);
		if (colon >= 0 && depth == 0 && isFieldColon(value, escaped, colon) && hasFieldValue(value, escaped, match, colon + 1, end)) {
			final char first = colon + 1 < value.length() ? value.charAt(colon + 1) : ' ';
			if (first == '[' || first == '{') {
				return rangeEnd(value, colon + 1); //checked by hasFieldValue
			}
			i = colon + 1; //its value is checked as a word (or a phrase, a group)
			if (i == end) {
				return end;
			}
		}
		final int wordStart = i;
		int wordEnd = end;
		for (; i < end; i++) {
			final char c = value.charAt(i);
			if (escaped[i] || c == '\\' || c == '*' || c == '?') {
				continue;
			} else if ((c == '~' || c == '^') && i > wordStart && suffixEnd(value, i, true) == end) {
				wordEnd = i; //its final ~N ^N
				break;
			} else if (NOT_IN_WORD.indexOf(c) >= 0 || (c == '+' || c == '-') && i == wordStart) {
				text[i] = true;
			}
		}
		//an operator used as a word (with a sign, a suffix, as a field value) is a text
		final String word = value.substring(wordStart, wordEnd);
		if (wordStart < end && ("AND".equals(word) || "OR".equals(word) || "NOT".equals(word))) {
			text[wordStart] = true;
		}
		return end;
	}

	private static int indexOfColon(final String value, final boolean[] escaped, final int from, final int end) {
		for (int i = from; i < end; i++) {
			if (value.charAt(i) == ':' && !escaped[i]) {
				return i;
			}
		}
		return -1;
	}

	/** @return if a field value starts here : one word, one phrase, one group of words, one range [a TO b] */
	private static boolean hasFieldValue(final String value, final boolean[] escaped, final int[] match, final int from, final int end) {
		if (from < end) {
			return value.charAt(from) != '[' && value.charAt(from) != '{' || rangeEnd(value, from) > from;
		} else if (from >= value.length() || match[from] <= from) {
			return false;
		} else if (value.charAt(from) == '"') {
			return true;
		}
		for (int i = from + 1; i < match[from]; i++) {
			if (match[i] >= 0) {
				return false; //a group of words
			}
		}
		return true;
	}

	/** @return the end of the range [a TO b] (or {a TO b}) starting here, separated after it, else the start */
	private static int rangeEnd(final String value, final int from) {
		int i = boundEnd(value, from + 1);
		if (i == from + 1 || !value.startsWith(" TO ", i)) {
			return from;
		}
		final int end = boundEnd(value, i + 4);
		if (end == i + 4 || end == value.length() || value.charAt(end) != ']' && value.charAt(end) != '}') {
			return from;
		}
		i = end + 1;
		return i == value.length() || value.charAt(i) == ' ' ? i : from;
	}

	private static int boundEnd(final String value, final int from) {
		int end = from;
		while (end < value.length() && (isFieldNameChar(value.charAt(end)) || value.charAt(end) == '-' || value.charAt(end) == '*')) {
			end++;
		}
		return end;
	}

	private static void pair(final int[] match, final int open, final int close) {
		match[open] = close;
		match[close] = open;
	}

	private static boolean isBlank(final String value, final int from, final int to) {
		for (int i = from; i < to; i++) {
			if (value.charAt(i) != ' ') {
				return false;
			}
		}
		return true;
	}

	private static int indexOfQuote(final String value, final boolean[] escaped, final int from) {
		return indexOf(value, escaped, '"', from);
	}

	private static int indexOf(final String value, final boolean[] escaped, final char c, final int from) {
		for (int i = from; i < value.length(); i++) {
			if (value.charAt(i) == c && !escaped[i]) {
				return i;
			}
		}
		return -1;
	}

	/**
	 * Splits the user string, its reserved chars out of the white list escaped, in criteria.
	 * @param value the escaped user string
	 * @return the criteria
	 */
	private static List<DslUserCriteria> split(final String value) {
		final int length = value.length();
		final boolean[] escaped = new boolean[length];
		for (int i = 0; i < length - 1; i++) {
			if (value.charAt(i) == '\\' && !escaped[i]) {
				escaped[i + 1] = true;
			}
		}
		final List<DslUserCriteria> criteria = new ArrayList<>();
		final StringBuilder structure = new StringBuilder(); //spaces, brackets and signs of the groups before the next criteria
		int i = 0;
		while (i < length) {
			final char c = value.charAt(i);
			final char next = i + 1 < length ? value.charAt(i + 1) : ' ';
			if (c == ' ' || c == '(' || SIGNS.indexOf(c) >= 0 && (next == '(' || next == '"')) {
				structure.append(c);
				i++;
			} else if (c == ')') {
				final int end = suffixEnd(value, i + 1, false);
				addToLast(criteria, structure + value.substring(i, end));
				structure.setLength(0);
				i = end;
			} else if (c == '"') {
				final int close = indexOfQuote(value, escaped, i + 1);
				final int end = suffixEnd(value, close + 1, true);
				//its ~N ^N with it
				criteria.add(new DslUserCriteria(structure.toString(), "", "\"", value.substring(i + 1, close), value.substring(close, end), ""));
				structure.setLength(0);
				i = end;
			} else {
				i = splitWord(value, escaped, i, structure, criteria);
			}
		}
		if (structure.length() > 0) {
			addToLast(criteria, structure.toString());
		}
		return criteria;
	}

	/** Splits a word or a field and its value ; @return the index after it */
	private static int splitWord(final String value, final boolean[] escaped, final int start, final StringBuilder structure, final List<DslUserCriteria> criteria) {
		int end = start;
		while (end < value.length() && (escaped[end] || " ()\"".indexOf(value.charAt(end)) < 0)) {
			end++;
		}
		final int colon = indexOfColon(value, escaped, start, end);
		if (colon >= 0) {
			final String field = value.substring(start, colon + 1);
			final char first = colon + 1 < value.length() ? value.charAt(colon + 1) : ' ';
			if (first == '(' || first == '"' || first == '[' || first == '{') {
				final int close = first == '(' ? indexOf(value, escaped, ')', colon + 2) : first == '"' ? indexOf(value, escaped, '"', colon + 2) : rangeEnd(value, colon + 1) - 1;
				final int after = first == '[' || first == '{' ? close + 1 : suffixEnd(value, close + 1, first == '"');
				criteria.add(new DslUserCriteria(structure.toString(), field, String.valueOf(first), value.substring(colon + 2, close), value.substring(close, after), ""));
				structure.setLength(0);
				return after;
			}
			addWord(structure, field, value.substring(colon + 1, end), criteria);
		} else {
			addWord(structure, "", value.substring(start, end), criteria);
		}
		return end;
	}

	/** Adds a word, with its modifiers : a sign and wildcards before, wildcards and ~N ^N after (its punctuation is read by the analyzer of the field). */
	private static void addWord(final StringBuilder structure, final String field, final String word, final List<DslUserCriteria> criteria) {
		final int length = word.length();
		final boolean[] escaped = new boolean[length];
		int suffix = length; //its final ~N ^N
		for (int i = 0; i < length; i++) {
			final char c = word.charAt(i);
			if (escaped[i]) {
				continue;
			} else if (c == '\\' && i + 1 < length) {
				escaped[i + 1] = true;
			} else if ((c == '~' || c == '^') && i > 0 && suffix == length) {
				suffix = i;
			}
		}
		int coreStart = 0;
		while (coreStart < length && "+-!*?".indexOf(word.charAt(coreStart)) >= 0) {
			coreStart++;
		}
		int coreEnd = suffix;
		while (coreEnd > coreStart && "+-*?".indexOf(word.charAt(coreEnd - 1)) >= 0 && !escaped[coreEnd - 1]) {
			coreEnd--;
		}
		if (coreEnd <= coreStart) {
			//only modifiers (*) : the sign only is a modifier
			final int sign = SIGNS.indexOf(word.charAt(0)) >= 0 && length > 1 ? 1 : 0;
			criteria.add(new DslUserCriteria(structure.toString(), field, word.substring(0, sign), word.substring(sign), "", ""));
		} else {
			criteria.add(new DslUserCriteria(structure.toString(), field, word.substring(0, coreStart), word.substring(coreStart, coreEnd), word.substring(coreEnd), ""));
		}
		structure.setLength(0);
	}

	private static void addToLast(final List<DslUserCriteria> criteria, final String text) {
		if (criteria.isEmpty()) {
			return; //only spaces
		}
		final DslUserCriteria last = criteria.remove(criteria.size() - 1);
		criteria.add(new DslUserCriteria(last.getPreMissingPart(), last.getOverridedFieldName(), last.getOverridedPreModifier(), last.getCriteriaWord(),
				last.getOverridedPostModifier(), last.getPostMissingPart() + text));
	}
}
