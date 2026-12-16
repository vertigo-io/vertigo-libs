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
package io.vertigo.vega.plugins.ratelimiting.redis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import io.vertigo.commons.impl.codec.CodecManagerImpl;
import io.vertigo.connectors.redis.RedisConnector;
import io.vertigo.connectors.redis.RedisFeatures;
import io.vertigo.core.node.AutoCloseableNode;
import io.vertigo.core.node.config.BootConfig;
import io.vertigo.core.node.config.NodeConfig;
import io.vertigo.core.param.Param;
import io.vertigo.core.plugins.resource.classpath.ClassPathResourceResolverPlugin;

/**
 * Rate limiting counting in redis : a counter has the window of its first hit, the list of the banishments holds the banishments in progress.
 */
public final class RateLimitingRedisStorePluginTest {
	private static final String REDIS_HOST = System.getenv("REDIS_HOST") != null ? System.getenv("REDIS_HOST") : "docker-vertigo.part.klee.lan.net";

	private static AutoCloseableNode node;
	private static RateLimitingRedisStorePlugin redisStorePlugin;

	@BeforeAll
	public static void setUp() {
		node = new AutoCloseableNode(NodeConfig.builder()
				.withBoot(BootConfig.builder()
						.addPlugin(ClassPathResourceResolverPlugin.class)
						.build())
				.addModule(new RedisFeatures()
						.withJedis(
								Param.of("host", REDIS_HOST),
								Param.of("port", "6379"),
								Param.of("ssl", "false"),
								Param.of("database", "15"))
						.build())
				.build());
		redisStorePlugin = new RateLimitingRedisStorePlugin(Optional.empty(), List.of(node.getComponentSpace().resolve(RedisConnector.class)), new CodecManagerImpl());
	}

	@AfterEach
	public void cleanUp() {
		final var jedis = node.getComponentSpace().resolve(RedisConnector.class).getClient();
		jedis.keys(RateLimitingRedisStorePlugin.PREFIX_REDIS_KEY + "*").forEach(jedis::del);
	}

	@AfterAll
	public static void tearDown() {
		if (node != null) {
			node.close();
		}
	}

	@Test
	public void testCountsUntilTheEndOfTheWindow() throws InterruptedException {
		assertEquals(1, redisStorePlugin.touch("203.0.113.5", 1, 2));
		assertEquals(2, redisStorePlugin.touch("203.0.113.5", 1, 2));
		assertEquals(1, redisStorePlugin.touch("203.0.113.6", 1, 2)); //another key has its own counter
		final long remainingSeconds = redisStorePlugin.remainingSeconds("203.0.113.5");
		assertTrue(remainingSeconds >= 0 && remainingSeconds <= 2, "remainingSeconds " + remainingSeconds);
		Thread.sleep(3_000);
		assertEquals(1, redisStorePlugin.touch("203.0.113.5", 1, 2));
	}

	@Test
	public void testKeyNotWrittenInClear() {
		redisStorePlugin.touch("2001:db8:1:2:0:0:0:0/64", 1, 10);
		final var jedis = node.getComponentSpace().resolve(RedisConnector.class).getClient();
		final var keys = jedis.keys(RateLimitingRedisStorePlugin.PREFIX_REDIS_KEY + RateLimitingRedisStorePlugin.HITS_COUNTER_KEY + ":*");
		assertEquals(1, keys.size());
		assertFalse(keys.iterator().next().contains("2001:db8"), "key " + keys);
	}

	@Test
	public void testNewBanishmentReplacesThePrevious() {
		final Instant secondBanishUntil = Instant.now().plusSeconds(3600);
		redisStorePlugin.banishUntil("203.0.113.5", Instant.now().plusSeconds(60));
		redisStorePlugin.banishUntil("203.0.113.5", secondBanishUntil);
		assertEquals(secondBanishUntil.getEpochSecond(), redisStorePlugin.getBanishInstant("203.0.113.5").getEpochSecond());
	}

	@Test
	public void testBanishmentsInProgressKeptInTheList() throws InterruptedException {
		redisStorePlugin.banishUntil("203.0.113.5", Instant.now().plusSeconds(60));
		redisStorePlugin.banishUntil("203.0.113.6", Instant.now().plusSeconds(2)); //the expiry of the Redis key is in whole seconds : at least 1
		Thread.sleep(3_500);
		assertEquals(List.of("203.0.113.5"), List.copyOf(redisStorePlugin.getBanishments().keySet()));
	}
}
