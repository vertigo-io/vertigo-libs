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
package io.vertigo.database.sql.vendor.postgresql;

import java.sql.SQLException;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import io.vertigo.commons.CommonsFeatures;
import io.vertigo.core.lang.VUserException;
import io.vertigo.core.lang.WrappedException;
import io.vertigo.core.node.config.BootConfig;
import io.vertigo.core.node.config.NodeConfig;
import io.vertigo.core.param.Param;
import io.vertigo.database.DatabaseFeatures;
import io.vertigo.database.impl.sql.vendor.h2.H2DataBase;
import io.vertigo.database.impl.sql.vendor.postgresql.PostgreSqlDataBase;
import io.vertigo.database.sql.AbstractSqlManagerTest;
import io.vertigo.database.sql.connection.SqlConnection;
import io.vertigo.database.sql.vendor.SqlDialect;
import io.vertigo.database.sql.vendor.SqlDialect.GenerationMode;
import io.vertigo.database.sql.vendor.SqlExceptionHandler;

public final class PostgreSqlDataBaseManagerTest extends AbstractSqlManagerTest {
	private static final String PG_JDBC_URL = System.getenv("PG_JDBC_URL") != null ? System.getenv("PG_JDBC_URL") : "jdbc:postgresql://docker-vertigo.part.klee.lan.net:5432/postgres?user=postgres&password=postgres";
	@Override
	public SqlDialect getDialect() {
		return new PostgreSqlDataBase().getSqlDialect();
	}

	@Override
	protected NodeConfig buildNodeConfig() {
		return NodeConfig.builder()
				.withBoot(BootConfig.builder()
						.withLocales("fr_FR")
						.build())
				.addModule(new CommonsFeatures()
						.build())
				.addModule(new DatabaseFeatures()
						.withSqlDataBase()
						.withC3p0(
								Param.of("dataBaseClass", PostgreSqlDataBase.class.getName()),
								Param.of("jdbcDriver", "org.postgresql.Driver"),
								Param.of("jdbcUrl", PG_JDBC_URL))
						.withC3p0(
								Param.of("name", "secondary"),
								Param.of("dataBaseClass", H2DataBase.class.getName()),
								Param.of("jdbcDriver", "org.h2.Driver"),
								Param.of("jdbcUrl", "jdbc:h2:mem:secondaryDatabase"))
						.build())
				.build();
	}

	@Override
	protected String createTableMovie() {
		final String myString = "CREATE TABLE movie ( "
				+ "mov_id 						NUMERIC(6), "
				+ "title 					VARCHAR(255), "
				+ "mail 					VARCHAR(255), "
				+ "fps 						NUMERIC(6,3), "
				+ "income 					NUMERIC(6,3), "
				+ "color 					BOOLEAN, "
				+ "release_date 			TIMESTAMP, "
				+ "release_local_date 		DATE, "
				+ "release_instant 			TIMESTAMP, "
				+ "icon 					BYTEA"
				+ ")";
		return myString;
	}

	@Override
	protected String createSequenceMovie() {
		return "CREATE SEQUENCE seq_movie";
	}

	@Override
	protected GenerationMode getExpectedGenerationMode() {
		return GenerationMode.GENERATED_COLUMNS;
	}

	@Override
	protected boolean commitRequiredOnSchemaModification() {
		return true;
	}

	@Test
	@EnabledIfEnvironmentVariable(named = "PG_JDBC_URL", matches = ".+")
	public void testUserMessageOfAProcedure() throws Exception {
		final String sql = "DO $$ BEGIN RAISE EXCEPTION '<text>The file is closed</text>'; END $$";
		final RuntimeException exception = getSqlExceptionHandler().handleSQLException(executeInError(sql), sql);
		Assertions.assertInstanceOf(VUserException.class, exception);
		Assertions.assertEquals("The file is closed", exception.getMessage());
	}

	@Test
	@EnabledIfEnvironmentVariable(named = "PG_JDBC_URL", matches = ".+")
	public void testConversionErrorIsTechnical() throws Exception {
		final String sql = "SELECT 'abc'::integer";
		assertTechnicalError(executeInError(sql), sql);
	}

	@Test
	@EnabledIfEnvironmentVariable(named = "PG_JDBC_URL", matches = ".+")
	public void testCheckConstraintIsTechnical() throws Exception {
		// the failing row holds a text between <text> and </text> : it is not a user message
		final String sql = "INSERT INTO folder_check VALUES (-1, '<text>x</text>')";
		final SQLException sqle = executeInError(
				"CREATE TABLE folder_check (fol_id NUMERIC(6), label VARCHAR(50), CONSTRAINT ck_folder_check_id CHECK (fol_id > 0))",
				sql);
		assertTechnicalError(sqle, sql);
	}

	private static SqlExceptionHandler getSqlExceptionHandler() {
		return new PostgreSqlDataBase().getSqlExceptionHandler();
	}

	private static void assertTechnicalError(final SQLException sqle, final String sql) {
		final WrappedException exception = Assertions.assertThrows(WrappedException.class, () -> getSqlExceptionHandler().handleSQLException(sqle, sql));
		Assertions.assertSame(sqle, exception.getCause());
	}

	/**
	 * Executes the statements on the database, the last one in error ; nothing is kept (rollback).
	 * @return the error of the database
	 */
	private SQLException executeInError(final String... sqls) throws SQLException {
		try (final SqlConnection connection = obtainMainConnection()) {
			try {
				for (final String sql : sqls) {
					execpreparedStatement(connection, sql);
				}
			} catch (final SQLException sqle) {
				return sqle;
			} finally {
				connection.rollback();
			}
		}
		return Assertions.fail("The database gives no error");
	}

}
