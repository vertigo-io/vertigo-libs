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

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import javax.inject.Inject;

import io.vertigo.commons.codec.CodecManager;
import io.vertigo.connectors.redis.RedisConnector;
import io.vertigo.core.lang.Assertion;
import io.vertigo.core.param.ParamValue;
import io.vertigo.vega.impl.ratelimiting.RateLimitingStorePlugin;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.Response;
import redis.clients.jedis.Transaction;
import redis.clients.jedis.params.SetParams;

/**
 * Rate limiting counting redis storage.
 * @author npiedeloup
 */
public final class RateLimitingRedisStorePlugin implements RateLimitingStorePlugin {

	static final String PREFIX_REDIS_KEY = "rateLimiting:";
	static final String BANISHED_KEY = PREFIX_REDIS_KEY + "banishedKeys";
	static final String BANISH_COUNTER_KEY = "banishCounter";
	static final String BANISH_INSTANT_KEY = "banishInstant";
	static final String HITS_COUNTER_KEY = "hits";
	static final String FIRST_HIT_INSTANT_KEY = "time";

	private final RedisConnector redisConnector;
	private final CodecManager codecManager;

	@Inject
	public RateLimitingRedisStorePlugin(
			@ParamValue("connectorName") final Optional<String> connectorNameOpt,
			final List<RedisConnector> redisConnectors,
			final CodecManager codecManager) {
		Assertion.check()
				.isNotNull(connectorNameOpt)
				.isNotNull(redisConnectors)
				.isNotNull(codecManager);
		//-----
		this.codecManager = codecManager;
		final var connectorName = connectorNameOpt.orElse("main");
		redisConnector = redisConnectors.stream()
				.filter(connector -> connectorName.equals(connector.getName()))
				.findFirst().get();
	}

	/**
	 * The redis key of a user key : named by a SHA-256 digest of the user key (128 first bits) : the user key is written in clear only in the list of the banishments in progress.
	 * The digest is the hash tag of the key : all the keys of a user key are in the same slot of a redis cluster.
	 */
	private String getPrefixKey(final String type, final String userKey) {
		return PREFIX_REDIS_KEY + type + ":{" + PREFIX_REDIS_KEY + digest(userKey) + "}";
	}

	private String digest(final String userKey) {
		final byte[] sha256 = codecManager.getSha256Encoder().encode(userKey.getBytes(StandardCharsets.UTF_8));
		return codecManager.getHexEncoder().encode(sha256).substring(0, 32); //32 hex chars
	}

	@Override
	public long touch(final String userKey, final long incrBy, final long windowSeconds) {
		final var hitsCounterKey = getPrefixKey(HITS_COUNTER_KEY, userKey);
		try (final Jedis jedis = redisConnector.getClient(hitsCounterKey)) {
			try (final Transaction tx = jedis.multi()) {
				//we initialize with the expire if not present, and increment in the same transaction
				tx.set(hitsCounterKey, "0", new SetParams().nx().ex(windowSeconds));
				tx.set(getPrefixKey(FIRST_HIT_INSTANT_KEY, userKey), String.valueOf(Instant.now().getEpochSecond()), new SetParams().nx().ex(windowSeconds));
				final Response<Long> hits = tx.incrBy(hitsCounterKey, incrBy);
				tx.exec();
				return hits.get();
			}
		}
	}

	@Override
	public void extendsWindow(final String userKey, final long newWindowSeconds) {
		final var jedis = redisConnector.getClient();
		//we extends with the expire
		jedis.expire(getPrefixKey(HITS_COUNTER_KEY, userKey), newWindowSeconds);
		jedis.expire(getPrefixKey(FIRST_HIT_INSTANT_KEY, userKey), newWindowSeconds);
	}

	@Override
	public long getFirstHitAgeSecond(final String userKey) {
		final var jedis = redisConnector.getClient();
		final var firstHitInstantStr = jedis.get(getPrefixKey(FIRST_HIT_INSTANT_KEY, userKey));
		if (firstHitInstantStr != null) {
			return Instant.now().getEpochSecond() - Long.parseLong(firstHitInstantStr);
		}
		return 0;
	}

	@Override
	public long remainingSeconds(final String userKey) {
		final var jedis = redisConnector.getClient();
		final var expireTime = jedis.ttl(getPrefixKey(HITS_COUNTER_KEY, userKey));
		if (expireTime < 0) { //key exist but no expire
			jedis.expire(getPrefixKey(HITS_COUNTER_KEY, userKey), 60); //repair missing expire : fix default 60s
			return 60;
		}
		return Math.max(0, expireTime);
	}

	@Override
	public int incrementBanishCounter(final String userKey, final long maxBanishSeconds) {
		final var jedis = redisConnector.getClient();
		final int currentValue;
		final var banishInstantStr = jedis.get(getPrefixKey(BANISH_INSTANT_KEY, userKey));
		if (banishInstantStr == null) {
			//main case
			currentValue = (int) jedis.incr(getPrefixKey(BANISH_COUNTER_KEY, userKey));
		} else {
			//reenter case : we keep the previous counter (but > 0)
			final var currentValueStr = jedis.get(getPrefixKey(BANISH_COUNTER_KEY, userKey));
			if (currentValueStr == null || "0".equals(currentValueStr)) {
				currentValue = (int) jedis.incr(getPrefixKey(BANISH_COUNTER_KEY, userKey));
			} else {
				currentValue = Integer.parseInt(currentValueStr);
			}
		}
		jedis.expire(getPrefixKey(BANISH_COUNTER_KEY, userKey), maxBanishSeconds * 2);
		//at each banish, it starts again for the maxBanishSeconds *2 to continue monitoring even after the max banish.
		return currentValue;
	}

	@Override
	public void banishUntil(final String userKey, final Instant banishUntil) {
		final var jedis = redisConnector.getClient();
		final var banishInstantStr = String.valueOf(banishUntil.getEpochSecond());
		final long banishInterval = ChronoUnit.SECONDS.between(Instant.now(), banishUntil);
		jedis.set(getPrefixKey(BANISH_INSTANT_KEY, userKey), banishInstantStr,
				new SetParams().ex(banishInterval));
		jedis.hset(BANISHED_KEY, userKey, banishInstantStr); //the list of the banishments in progress, cleaned at each banishment and each read
		cleanBanishedKeys();
	}

	@Override
	public Instant getBanishInstant(final String userKey) {
		final var jedis = redisConnector.getClient();
		final var banishInstantStr = jedis.get(getPrefixKey(BANISH_INSTANT_KEY, userKey));
		if (banishInstantStr != null) {
			final var banishInstant = Instant.ofEpochSecond(Long.parseLong(banishInstantStr));
			if (banishInstant.isBefore(Instant.now())) {
				//in case there's a problem with expiration
				jedis.del(getPrefixKey(BANISH_INSTANT_KEY, userKey));
				jedis.hdel(BANISHED_KEY, userKey);
			}
			return banishInstant;
		}
		return null;
	}

	@Override
	public void cancelBanishment(final String userKey) {
		final var jedis = redisConnector.getClient();
		jedis.del(getPrefixKey(BANISH_COUNTER_KEY, userKey));
		jedis.del(getPrefixKey(BANISH_INSTANT_KEY, userKey));
	}

	@Override
	public void cancelAllBanishments() {
		final var jedis = redisConnector.getClient();
		final var banishedUserKeys = jedis.hkeys(BANISHED_KEY);
		banishedUserKeys.forEach(this::cancelBanishment);
		jedis.del(BANISHED_KEY);
	}

	@Override
	public Map<String, Instant> getBanishments() {
		cleanBanishedKeys();
		final var jedis = redisConnector.getClient();
		return jedis.hgetAll(BANISHED_KEY).entrySet().stream()
				.map(e -> Map.entry(e.getKey(), Instant.ofEpochSecond(Long.parseLong(e.getValue()))))
				.collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
	}

	private void cleanBanishedKeys() {
		final var jedis = redisConnector.getClient();
		final var storeBanishedUserKeys = jedis.hkeys(BANISHED_KEY);
		for (final String userKey : storeBanishedUserKeys) {
			if (getBanishInstant(userKey) == null) {
				jedis.hdel(BANISHED_KEY, userKey);
			}
		}
	}

}
