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
package io.vertigo.datamodel.criteria;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import io.vertigo.datamodel.data.definitions.DataFieldName;

/**
 * Test of the names of the parameters of a criteria.
 */
public final class CriteriaCtxTest {
	private static final DataFieldName CODE = () -> "code";
	private static final DataFieldName CODE1 = () -> "code1";
	private static final DataFieldName CODE_POSTAL = () -> "codePostal";

	@Test
	public void testSameFieldAndValue() {
		final CriteriaCtx ctx = new CriteriaCtx();
		final String name1 = ctx.attributeName(CODE, "75");
		final String name2 = ctx.attributeName(CODE, "75");
		Assertions.assertEquals("code0", name1);
		Assertions.assertEquals(name1, name2);
		Assertions.assertEquals(1, ctx.getAttributeNames().size());
	}

	@Test
	public void testFieldAndValueNotShared() {
		final CriteriaCtx ctx = new CriteriaCtx();
		final String codeName = ctx.attributeName(CODE, "Postal75");
		final String codePostalName = ctx.attributeName(CODE_POSTAL, "75");
		Assertions.assertNotEquals(codeName, codePostalName);
		Assertions.assertEquals("Postal75", ctx.getAttributeValue(codeName));
		Assertions.assertEquals("75", ctx.getAttributeValue(codePostalName));
		Assertions.assertEquals(CODE.name(), ctx.getDataFieldName(codeName).name());
		Assertions.assertEquals(CODE_POSTAL.name(), ctx.getDataFieldName(codePostalName).name());
	}

	@Test
	public void testNamesNotShared() {
		final CriteriaCtx ctx = new CriteriaCtx();
		final List<String> names = new ArrayList<>();
		names.add(ctx.attributeName(CODE, "value0"));
		final String code1Name = ctx.attributeName(CODE1, "other");
		names.add(code1Name);
		for (int i = 2; i <= 12; i++) {
			names.add(ctx.attributeName(CODE, "value" + i));
		}
		//usual names
		Assertions.assertEquals("code0", names.get(0));
		Assertions.assertEquals("code11", code1Name);
		//each value has its own name
		Assertions.assertEquals(names.size(), new HashSet<>(names).size());
		Assertions.assertEquals(names.size(), ctx.getAttributeNames().size());
		Assertions.assertEquals("other", ctx.getAttributeValue(code1Name));
		Assertions.assertEquals(CODE1.name(), ctx.getDataFieldName(code1Name).name());
		for (int i = 2; i <= 12; i++) {
			Assertions.assertEquals("value" + i, ctx.getAttributeValue(names.get(i)));
		}
	}
}
