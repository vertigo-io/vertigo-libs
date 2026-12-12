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
package io.vertigo.database.impl.sql.vendor.postgresql;

import java.sql.SQLException;
import java.util.Locale;

import io.vertigo.database.impl.sql.vendor.core.AbstractSqlExceptionHandler;

/**
 * Handler des exceptions SQL qui peuvent survenir dans une tache.
 * Cette implémentation est adaptée pour PostgreSQL.
 *
 * @author pforhan
 */
final class PostgreSqlExceptionHandler extends AbstractSqlExceptionHandler {
	/**
	 * Constructor.
	 */
	PostgreSqlExceptionHandler() {
		super();
	}

	@Override
	public RuntimeException handleSQLException(final SQLException sqle, final String statementInfos) {
		final String errCode = sqle.getSQLState();
		//some database return null at getSQLState (@see http://stackoverflow.com/questions/26383624/postgres-exceptions-and-java)
		if (errCode == null) {
			return handleOtherSQLException(sqle, statementInfos);
		}
		switch (errCode) {
			case "22001":
			case "22003":
				//the value is too large for this column
				return handleTooLargeValueSqlException(sqle);
			case "23503":
				// Violation de contrainte d'intégrité référentielle
				return handleForeignConstraintSQLException(sqle);
			case "23505":
				// Violation de contrainte d'unicité
				return handleUniqueConstraintSQLException(sqle);
			default:
				if (errCode.startsWith("P0") && hasUserMessage(sqle)) {
					// User error raised by a procedure (class P0 : RAISE EXCEPTION), message between <text> and </text>
					// the message of the other errors is not read : its first line may hold values of the statement
					return handleUserSQLException(sqle);
				}
				// Default error message
		}
		return handleOtherSQLException(sqle, statementInfos);
	}

	/** {@inheritDoc} */
	@Override
	protected String extractConstraintName(final String msg) {
		String constraintName = extractConstraintName(msg, "constraint", '"', '"');
		if (constraintName == null) {
			constraintName = extractConstraintName(msg, "contrainte", '«', '»');
		}
		return constraintName;
	}

	private static String extractConstraintName(
			final String msg,
			final String constraintName,
			final char constraintNameStart,
			final char constraintNameEnd) {
		final int i1 = msg.indexOf(constraintNameStart, msg.indexOf(constraintName));
		final int i2 = msg.indexOf(constraintNameEnd, i1 + 1);
		if (i1 > -1 && i2 > -1 && i2 > i1) {
			return msg.substring(i1 + 1, i2).toUpperCase(Locale.ENGLISH).trim();
		}
		return null;
	}

}
