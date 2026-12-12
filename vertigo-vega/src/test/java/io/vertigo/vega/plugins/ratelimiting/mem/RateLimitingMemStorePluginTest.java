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
package io.vertigo.vega.plugins.ratelimiting.mem;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

import io.vertigo.core.daemon.definitions.DaemonDefinition;

/**
 * Rate limiting counting in memory : the counters are purged every window (at least 15s),
 * a key counted with a longer window keeps its own deadline.
 */
public final class RateLimitingMemStorePluginTest {

	@Test
	public void testPurgePeriodIsTheWindow() {
		assertEquals(900, purgeDaemon(new RateLimitingMemStorePlugin(Optional.of(900), Optional.empty())).getPeriodInSeconds());
		assertEquals(300, purgeDaemon(new RateLimitingMemStorePlugin(Optional.empty(), Optional.empty())).getPeriodInSeconds());
		assertEquals(15, purgeDaemon(new RateLimitingMemStorePlugin(Optional.of(2), Optional.empty())).getPeriodInSeconds()); //at least 15s
	}

	@Test
	public void testCountsUntilThePurge() {
		final RateLimitingMemStorePlugin memStorePlugin = new RateLimitingMemStorePlugin(Optional.of(2), Optional.empty());
		assertEquals(1, memStorePlugin.touch("203.0.113.5", 1, 2));
		assertEquals(2, memStorePlugin.touch("203.0.113.5", 1, 2));
		assertEquals(1, memStorePlugin.touch("203.0.113.6", 1, 2));
		purge(memStorePlugin);
		assertEquals(1, memStorePlugin.touch("203.0.113.5", 1, 2));
	}

	@Test
	public void testLongerWindowKeptAcrossThePurge() throws InterruptedException {
		final RateLimitingMemStorePlugin memStorePlugin = new RateLimitingMemStorePlugin(Optional.of(2), Optional.empty()); //purged every 15s
		assertEquals(5, memStorePlugin.touch("203.0.113.5Daily", 5, 30));
		assertEquals(1, memStorePlugin.touch("203.0.113.5", 1, 2));
		purge(memStorePlugin);
		assertEquals(6, memStorePlugin.touch("203.0.113.5Daily", 1, 30)); //its window is not over
		assertEquals(1, memStorePlugin.touch("203.0.113.5", 1, 2));
		final long remainingSeconds = memStorePlugin.remainingSeconds("203.0.113.5Daily");
		assertTrue(remainingSeconds > 25 && remainingSeconds <= 30, "remainingSeconds " + remainingSeconds);

		memStorePlugin.extendsWindow("203.0.113.5Daily", 1); //its window ends in 1s
		Thread.sleep(1_500);
		purge(memStorePlugin);
		assertEquals(1, memStorePlugin.touch("203.0.113.5Daily", 1, 30)); //purged at the end of its window
	}

	@Test
	public void testLongerWindowRestartsAtItsDeadline() throws InterruptedException {
		final RateLimitingMemStorePlugin memStorePlugin = new RateLimitingMemStorePlugin(Optional.of(2), Optional.empty()); //purged every 15s
		assertEquals(5, memStorePlugin.touch("203.0.113.5Daily", 5, 30));
		memStorePlugin.extendsWindow("203.0.113.5Daily", 1); //its window ends in 1s
		Thread.sleep(2_200);
		assertEquals(0, memStorePlugin.remainingSeconds("203.0.113.5Daily")); //its window is over
		assertEquals(1, memStorePlugin.touch("203.0.113.5Daily", 1, 30)); //a new window, before the purge
		assertEquals(2, memStorePlugin.touch("203.0.113.5Daily", 1, 30));
		final long remainingSeconds = memStorePlugin.remainingSeconds("203.0.113.5Daily");
		assertTrue(remainingSeconds > 25 && remainingSeconds <= 30, "remainingSeconds " + remainingSeconds);
		assertTrue(memStorePlugin.getFirstHitAgeSecond("203.0.113.5Daily") <= 1);
	}

	@Test
	public void testNewBanishmentReplacesThePrevious() {
		final RateLimitingMemStorePlugin memStorePlugin = new RateLimitingMemStorePlugin(Optional.empty(), Optional.empty());
		final Instant firstBanishUntil = Instant.now().plusSeconds(60);
		final Instant secondBanishUntil = Instant.now().plusSeconds(3600);
		memStorePlugin.banishUntil("203.0.113.5", firstBanishUntil);
		memStorePlugin.banishUntil("203.0.113.5", secondBanishUntil);
		assertEquals(secondBanishUntil, memStorePlugin.getBanishInstant("203.0.113.5"));
		assertEquals(secondBanishUntil, memStorePlugin.getBanishments().get("203.0.113.5"));
	}

	@Test
	public void testBanishmentsInProgressOnly() throws InterruptedException {
		final RateLimitingMemStorePlugin memStorePlugin = new RateLimitingMemStorePlugin(Optional.empty(), Optional.empty());
		memStorePlugin.banishUntil("203.0.113.5", Instant.now().plusSeconds(60));
		memStorePlugin.banishUntil("203.0.113.6", Instant.now().plusMillis(500));
		Thread.sleep(1_000);
		assertEquals(Set.of("203.0.113.5"), memStorePlugin.getBanishments().keySet());
	}

	private static DaemonDefinition purgeDaemon(final RateLimitingMemStorePlugin memStorePlugin) {
		return (DaemonDefinition) memStorePlugin.provideDefinitions(null).get(0);
	}

	private static void purge(final RateLimitingMemStorePlugin memStorePlugin) {
		purgeDaemon(memStorePlugin).getDaemonSupplier().get().run();
	}
}
