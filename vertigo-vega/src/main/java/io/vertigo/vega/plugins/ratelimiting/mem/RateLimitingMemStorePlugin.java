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

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

import javax.inject.Inject;

import io.vertigo.core.daemon.definitions.DaemonDefinition;
import io.vertigo.core.node.definition.Definition;
import io.vertigo.core.node.definition.DefinitionSpace;
import io.vertigo.core.node.definition.SimpleDefinitionProvider;
import io.vertigo.core.param.ParamValue;
import io.vertigo.vega.impl.ratelimiting.RateLimitingManagerImpl;
import io.vertigo.vega.impl.ratelimiting.RateLimitingStorePlugin;

/**
 * Rate limiting counting in memory storage.
 * The counters are purged every windowSeconds (at least 15s) : this windowSeconds must be at most the windowSeconds
 * of the RateLimitingManager. A key counted with a longer window (the window of the manager when it is longer, the daily
 * key) keeps its own deadline ; with a longer purge period, the counters would be kept longer than the window of the manager.
 *
 * @author npiedeloup
 */
public final class RateLimitingMemStorePlugin implements RateLimitingStorePlugin, SimpleDefinitionProvider {
	private static final int MIN_PURGE_PERIOD_SECONDS = 15;

	/**
	 * Hit counter by userKey.
	 */
	private final ConcurrentMap<String, AtomicLong> hitsCounter = new ConcurrentHashMap<>();

	/**
	 * First hit by userKey.
	 */
	private final ConcurrentMap<String, Instant> firstHit = new ConcurrentHashMap<>();

	/**
	 * extended window by userKey.
	 */
	private final ConcurrentMap<String, Instant> extendedWindow = new ConcurrentHashMap<>();

	/**
	 * Banish counter by userKey.
	 */
	private final ConcurrentMap<String, AtomicInteger> banishCounter = new ConcurrentHashMap<>();

	/**
	 * Banish time by userKey.
	 */
	private final ConcurrentMap<String, Instant> banishInstant = new ConcurrentHashMap<>();

	/**
	 * Last window start time.
	 */
	private long lastRateLimitResetTime = System.currentTimeMillis();

	private final int myPurgePeriodSeconds;
	private final long myMaxBanishSeconds;

	/**
	 * Constructor.
	 *
	 * @param windowSeconds Time window for rate limiting (default: 5 minutes), at most the windowSeconds of the RateLimitingManager :
	 * the counters are purged at this period (at least 15s)
	 * @param maxBanishSeconds Maximum ban duration (default: 7 days)
	 */
	@Inject
	public RateLimitingMemStorePlugin(
			@ParamValue("windowSeconds") final Optional<Integer> windowSeconds,
			@ParamValue("maxBanishSeconds") final Optional<Long> maxBanishSeconds) {
		myMaxBanishSeconds = maxBanishSeconds.orElse(RateLimitingManagerImpl.DEFAULT_BANISH_MAX_SECONDS); //Max banish seconds
		myPurgePeriodSeconds = Math.max(MIN_PURGE_PERIOD_SECONDS, windowSeconds.orElse(RateLimitingManagerImpl.DEFAULT_WINDOW_SECONDS));
	}

	@Override
	public List<? extends Definition> provideDefinitions(final DefinitionSpace definitionSpace) {
		return Collections.singletonList(new DaemonDefinition("DmnRateLimitingMemStoreReset", () -> this::resetRateLimitWindow, myPurgePeriodSeconds, false));
	}

	@Override
	public Instant getBanishInstant(final String userKey) {
		return banishInstant.get(userKey);
	}

	@Override
	public long touch(final String userKey, final long incrBy, final long windowSeconds) {
		final var now = Instant.now();
		final var deadline = extendedWindow.get(userKey);
		if (deadline != null && now.isAfter(deadline)) {
			//its window is over : the key restarts with a new window, before the purge (as an expired key of the redis store)
			if (extendedWindow.replace(userKey, deadline, now.plusSeconds(windowSeconds))) {
				hitsCounter.remove(userKey);
				firstHit.remove(userKey);
			}
		} else if (windowSeconds > myPurgePeriodSeconds) {
			//a window longer than the purge period keeps its own deadline (as the expire of the redis store)
			extendedWindow.putIfAbsent(userKey, now.plusSeconds(windowSeconds));
		}
		final var value = new AtomicLong(0);
		final var oldValue = hitsCounter.putIfAbsent(userKey, value);
		firstHit.putIfAbsent(userKey, now);
		return (oldValue != null ? oldValue : value).addAndGet(incrBy);
	}

	@Override
	public void extendsWindow(final String userKey, final long newWindowSeconds) {
		extendedWindow.put(userKey, Instant.now().plusSeconds(newWindowSeconds));
	}

	@Override
	public long remainingSeconds(final String userKey) {
		final var deadline = extendedWindow.get(userKey);
		if (deadline != null) {
			return Math.max(0, ChronoUnit.SECONDS.between(Instant.now(), deadline));
		}
		return Math.max(0, myPurgePeriodSeconds - (System.currentTimeMillis() - lastRateLimitResetTime) / 1000);
	}

	@Override
	public int incrementBanishCounter(final String userKey, final long maxBanishSeconds) {
		final var value = new AtomicInteger(0);
		final var oldValue = banishCounter.putIfAbsent(userKey, value);
		final var newBanishCounter = (oldValue != null ? oldValue : value).incrementAndGet();
		return newBanishCounter;
	}

	@Override
	public void banishUntil(final String userKey, final Instant banishUntil) {
		banishInstant.put(userKey, banishUntil); //a new banishment replaces the previous one
	}

	private void resetRateLimitWindow() {
		extendedWindow.entrySet().removeIf(entry -> Instant.now().isAfter(entry.getValue()));
		hitsCounter.keySet().retainAll(extendedWindow.keySet());//remove hitsCounter if not in extendedWindow
		firstHit.keySet().retainAll(extendedWindow.keySet());//remove firstHit if not in extendedWindow
		lastRateLimitResetTime = System.currentTimeMillis();
		resetBanish(myMaxBanishSeconds);
	}

	@Override
	public long getFirstHitAgeSecond(final String userKey) {
		final var firstHitInstant = firstHit.get(userKey);
		if (firstHitInstant == null) {
			return -1;
		}
		return ChronoUnit.SECONDS.between(firstHitInstant, Instant.now());
	}

	private void resetBanish(final long maxBanishSeconds) {
		final var now = Instant.now();
		final List<String> forgetUserKeys = new ArrayList<>();
		for (final Entry<String, Instant> entry : banishInstant.entrySet()) {
			if (now.isAfter(entry.getValue()) && ChronoUnit.SECONDS.between(entry.getValue(), now) > maxBanishSeconds) {
				forgetUserKeys.add(entry.getKey());
			}
		}
		for (final String forgetUserKey : forgetUserKeys) {
			banishCounter.remove(forgetUserKey);
			banishInstant.remove(forgetUserKey);
		}
	}

	@Override
	public void cancelBanishment(final String userKey) {
		banishCounter.remove(userKey);
		banishInstant.remove(userKey);
	}

	@Override
	public void cancelAllBanishments() {
		banishCounter.clear();
		banishInstant.clear();
	}

	@Override
	public Map<String, Instant> getBanishments() {
		final var now = Instant.now();
		return banishInstant.entrySet().stream()
				.filter(entry -> now.isBefore(entry.getValue())) //only the banishments in progress
				.collect(Collectors.toUnmodifiableMap(Entry::getKey, Entry::getValue));
	}

}
