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
package io.vertigo.datafactory.plugins.search.elasticsearch.rest;

import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * The fields a user may restrict a search on (field:value) : the fields of the index, or the ones of the param userRestrictionFields.
 */
public final class UserRestrictionFieldsTest {

	@Test
	public void testUserRestrictionFieldsParam() {
		Assertions.assertEquals(Optional.empty(), RestClientESSearchServicesPlugin.parseUserRestrictionFields(Optional.empty()));
		Assertions.assertEquals(Optional.of(Set.of("TITLE", "CITY")), RestClientESSearchServicesPlugin.parseUserRestrictionFields(Optional.of(" TITLE, CITY ")));
		Assertions.assertEquals(Optional.of(Set.of()), RestClientESSearchServicesPlugin.parseUserRestrictionFields(Optional.of("")));
	}
}
