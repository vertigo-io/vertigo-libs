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
package io.vertigo.datamodel.data.model;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.vertigo.core.node.AutoCloseableNode;
import io.vertigo.core.node.config.BootConfig;
import io.vertigo.core.node.config.DefinitionProviderConfig;
import io.vertigo.core.node.config.ModuleConfig;
import io.vertigo.core.node.config.NodeConfig;
import io.vertigo.core.plugins.resource.classpath.ClassPathResourceResolverPlugin;
import io.vertigo.datamodel.DataModelFeatures;
import io.vertigo.datamodel.impl.smarttype.ModelDefinitionProvider;
import io.vertigo.datamodel.smarttype.data.DtDefinitions;
import io.vertigo.datamodel.smarttype.data.TestSmartTypes;
import io.vertigo.datamodel.smarttype.data.domain.Artist;

/**
 * Test of the UID parsed from its URN.
 */
public final class UIDTest {
	private AutoCloseableNode node;

	@BeforeEach
	public void setUp() {
		node = new AutoCloseableNode(NodeConfig.builder()
				.withBoot(BootConfig.builder()
						.addPlugin(ClassPathResourceResolverPlugin.class)
						.withLocales("fr_FR")
						.build())
				.addModule(new DataModelFeatures().build())
				.addModule(ModuleConfig.builder("myApp")
						.addDefinitionProvider(DefinitionProviderConfig.builder(ModelDefinitionProvider.class)
								.addDefinitionResource("smarttypes", TestSmartTypes.class.getName())
								.addDefinitionResource("dtobjects", DtDefinitions.class.getName())
								.build())
						.build())
				.build());
	}

	@AfterEach
	public void tearDown() {
		if (node != null) {
			node.close();
		}
	}

	@Test
	public void testFromURN() {
		final UID<Artist> uid = UID.fromURN("DtArtist@l-42", Artist.class);
		Assertions.assertEquals(UID.of(Artist.class, 42L), uid);
		Assertions.assertEquals(42L, (Long) uid.getId());
	}

	@Test
	public void testFromURNUntyped() {
		final UID<Artist> uid = UID.fromURN("DtArtist@l-42");
		Assertions.assertEquals(UID.of(Artist.class, 42L), uid);
		Assertions.assertThrows(IllegalArgumentException.class, () -> UID.fromURN("42"));
		Assertions.assertThrows(IllegalArgumentException.class, () -> UID.fromURN("DtArtist@s-abc"));
	}

	@Test
	public void testFromURNOfAnotherEntity() {
		Assertions.assertThrows(IllegalArgumentException.class, () -> UID.fromURN("DtGeosector@l-42", Artist.class));
		Assertions.assertThrows(IllegalArgumentException.class, () -> UID.fromURN("DtArtistDetail@l-42", Artist.class));
		Assertions.assertThrows(IllegalArgumentException.class, () -> UID.fromURN("42", Artist.class));
	}

	@Test
	public void testFromURNWithAnotherIdType() {
		Assertions.assertThrows(IllegalArgumentException.class, () -> UID.fromURN("DtArtist@s-abc", Artist.class));
		Assertions.assertThrows(IllegalArgumentException.class, () -> UID.fromURN("DtArtist@i-42", Artist.class));
	}
}
