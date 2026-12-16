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
package io.vertigo.database.sql.vendor;

import java.sql.SQLException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.vertigo.commons.CommonsFeatures;
import io.vertigo.core.lang.VUserException;
import io.vertigo.core.lang.WrappedException;
import io.vertigo.core.locale.LocaleMessageText;
import io.vertigo.core.node.AutoCloseableNode;
import io.vertigo.core.node.config.BootConfig;
import io.vertigo.core.node.config.NodeConfig;
import io.vertigo.core.param.Param;
import io.vertigo.database.DatabaseFeatures;
import io.vertigo.database.impl.sql.Resources;
import io.vertigo.database.impl.sql.vendor.h2.H2DataBase;
import io.vertigo.database.impl.sql.vendor.oracle.OracleDataBase;
import io.vertigo.database.impl.sql.vendor.postgresql.PostgreSqlDataBase;
import io.vertigo.database.impl.sql.vendor.sqlserver.SqlServerDataBase;

/**
 * Test of the classification of the SQL exceptions : user error or technical error.
 */
public final class SqlExceptionHandlerTest {
	private static final String STATEMENT_INFOS = "update movie set fps = #fps#";

	private AutoCloseableNode node;

	@BeforeEach
	public final void setUp() {
		node = new AutoCloseableNode(NodeConfig.builder()
				.withBoot(BootConfig.builder()
						.withLocales("fr_FR")
						.build())
				.addModule(new CommonsFeatures()
						.build())
				.addModule(new DatabaseFeatures()
						.withSqlDataBase()
						.withC3p0(
								Param.of("dataBaseClass", H2DataBase.class.getName()),
								Param.of("jdbcDriver", "org.h2.Driver"),
								Param.of("jdbcUrl", "jdbc:h2:mem:database"))
						.build())
				.build());
	}

	@AfterEach
	public final void tearDown() {
		if (node != null) {
			node.close();
		}
	}

	@Test
	public void testPostgreSqlUserMessage() {
		final SqlExceptionHandler handler = new PostgreSqlDataBase().getSqlExceptionHandler();
		final SQLException sqle = new SQLException("ERROR: <text>The period is closed</text>\n  Where: PL/pgSQL function check_period()", "P0001");
		assertUserError(handler.handleSQLException(sqle, STATEMENT_INFOS), "The period is closed");
	}

	@Test
	public void testPostgreSqlCheckConstraint() {
		final SqlExceptionHandler handler = new PostgreSqlDataBase().getSqlExceptionHandler();
		final SQLException sqle = new SQLException("ERROR: new row for relation \"movie\" violates check constraint \"ck_movie_fps\"\n  Detail: Failing row contains (1, Star Wars, -1).", "23514");
		assertTechnicalError(handler, sqle);
	}

	@Test
	public void testPostgreSqlUserMessageOnFirstLineOnly() {
		final SqlExceptionHandler handler = new PostgreSqlDataBase().getSqlExceptionHandler();
		final SQLException sqle = new SQLException("ERROR: new row for relation \"movie\" violates check constraint \"ck_movie_title\"\n  Detail: Failing row contains (1, <text>Star Wars</text>, 24).", "23514");
		assertTechnicalError(handler, sqle);
	}

	@Test
	public void testPostgreSqlUserMessageFromProcedureOnly() {
		final SqlExceptionHandler handler = new PostgreSqlDataBase().getSqlExceptionHandler();
		final SQLException sqle = new SQLException("ERROR: invalid input syntax for type integer: \"<text>Star Wars</text>\"", "22P02");
		assertTechnicalError(handler, sqle);
	}

	@Test
	public void testOracleUserMessageOnFirstLineOnly() {
		final SqlExceptionHandler handler = new OracleDataBase().getSqlExceptionHandler();
		final SQLException sqle = new SQLException("ORA-20001: The period is closed\nORA-06512: at line 5, <text>Star Wars</text>", "72000", 20_001);
		assertUserError(handler.handleSQLException(sqle, STATEMENT_INFOS), LocaleMessageText.of(Resources.DYNAMO_SQL_USER_ERROR).getDisplay());
	}

	@Test
	public void testPostgreSqlNotNullConstraint() {
		final SqlExceptionHandler handler = new PostgreSqlDataBase().getSqlExceptionHandler();
		final SQLException sqle = new SQLException("ERROR: null value in column \"title\" of relation \"movie\" violates not-null constraint", "23502");
		assertTechnicalError(handler, sqle);
	}

	@Test
	public void testPostgreSqlOtherClasses() {
		final SqlExceptionHandler handler = new PostgreSqlDataBase().getSqlExceptionHandler();
		for (final String sqlState : new String[] { "01000", "02000", "08006", "22P02", "22012" }) {
			final SQLException sqle = new SQLException("ERROR: database message", sqlState);
			assertTechnicalError(handler, sqle);
		}
	}

	@Test
	public void testPostgreSqlWithoutSqlState() {
		final SqlExceptionHandler handler = new PostgreSqlDataBase().getSqlExceptionHandler();
		final SQLException sqle = new SQLException("ERROR: <text>The period is closed</text>");
		assertTechnicalError(handler, sqle);
	}

	@Test
	public void testPostgreSqlTooLargeValue() {
		final SqlExceptionHandler handler = new PostgreSqlDataBase().getSqlExceptionHandler();
		final SQLException sqle = new SQLException("ERROR: value too long for type character varying(5)", "22001");
		assertUserError(handler.handleSQLException(sqle, STATEMENT_INFOS), LocaleMessageText.of(Resources.DYNAMO_SQL_CONSTRAINT_TOO_BIG_VALUE).getDisplay());
	}

	@Test
	public void testPostgreSqlUniqueConstraint() {
		final SqlExceptionHandler handler = new PostgreSqlDataBase().getSqlExceptionHandler();
		final SQLException sqle = new SQLException("ERROR: duplicate key value violates unique constraint \"uk_movie_title\"", "23505");
		assertUserError(handler.handleSQLException(sqle, STATEMENT_INFOS), LocaleMessageText.of(Resources.DYNAMO_SQL_CONSTRAINT_ALREADY_REGISTERED).getDisplay());
	}

	@Test
	public void testOracleUserMessage() {
		final SqlExceptionHandler handler = new OracleDataBase().getSqlExceptionHandler();
		final SQLException sqle = new SQLException("ORA-20001: <text>The period is closed</text>\nORA-06512: at line 5", "72000", 20_001);
		assertUserError(handler.handleSQLException(sqle, STATEMENT_INFOS), "The period is closed");
	}

	@Test
	public void testOracleUserErrorWithoutUserMessage() {
		final SqlExceptionHandler handler = new OracleDataBase().getSqlExceptionHandler();
		final SQLException sqle = new SQLException("ORA-20001: The period is closed\nORA-06512: at line 5", "72000", 20_001);
		assertUserError(handler.handleSQLException(sqle, STATEMENT_INFOS), LocaleMessageText.of(Resources.DYNAMO_SQL_USER_ERROR).getDisplay());
	}

	@Test
	public void testOracleOtherErrors() {
		final SqlExceptionHandler handler = new OracleDataBase().getSqlExceptionHandler();
		final SQLException sqle = new SQLException("ORA-25000: database message", "72000", 25_000);
		assertTechnicalError(handler, sqle);
	}

	@Test
	public void testSqlServerUserMessage() {
		final SqlExceptionHandler handler = new SqlServerDataBase().getSqlExceptionHandler();
		final SQLException sqle = new SQLException("<text>The period is closed</text>", "S0001", 50_001);
		assertUserError(handler.handleSQLException(sqle, STATEMENT_INFOS), "The period is closed");
	}

	@Test
	public void testSqlServerOtherErrors() {
		final SqlExceptionHandler handler = new SqlServerDataBase().getSqlExceptionHandler();
		final SQLException sqle = new SQLException("database message", "S0001", 20_001);
		assertTechnicalError(handler, sqle);
	}

	private static void assertUserError(final RuntimeException exception, final String expectedMessage) {
		Assertions.assertInstanceOf(VUserException.class, exception);
		Assertions.assertEquals(expectedMessage, exception.getMessage());
	}

	private static void assertTechnicalError(final SqlExceptionHandler handler, final SQLException sqle) {
		final WrappedException exception = Assertions.assertThrows(WrappedException.class, () -> handler.handleSQLException(sqle, STATEMENT_INFOS));
		Assertions.assertSame(sqle, exception.getCause());
	}
}
