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
package io.vertigo.datastore.plugins.cache.memory;

import java.io.Serializable;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

import io.vertigo.core.lang.Assertion;

/**
 * Implementation d'un cache memoire.
 * La purge des éléments trop vieux se fait lors de la lecture, et lors d'un ajout pour les plus anciens.
 *
 * @author npiedeloup
 */
final class MemoryCache {
	//at most this number of expired elements removed by a put : after a long idle time, removing all of them at once would hold the lock of the cache too long (the next puts remove the others)
	private static final int MAX_EXPIRED_REMOVED_BY_PUT = 100;
	private final String name;
	private final int timeToLiveSeconds;
	private long totalHits;
	private long totalCalls;
	//insertion order = creation order : the oldest elements first
	private final Map<Serializable, MemoryCacheValue> cacheDatas = new LinkedHashMap<>();

	/**
	 * Constructor.
	 * @param name Nom du cache
	 * @param timeToLiveSeconds Durée de vie en secondes
	 */
	MemoryCache(final String name, final int timeToLiveSeconds) {
		Assertion.check().isNotBlank(name);
		//-----
		this.name = name;
		this.timeToLiveSeconds = timeToLiveSeconds;
	}

	/**
	 * @return Conf : Nom du cache
	 */
	String getName() {
		return name;
	}

	/**
	 * @return Conf : temps de vie en seconde des éléments
	 */
	int getTimeToLiveSeconds() {
		return timeToLiveSeconds;
	}

	/**
	 * @return Nombre d'élément en cache
	 */
	synchronized int getElementCount() {
		return cacheDatas.size();
	}

	/**
	 * @return Nombre de cache hit
	 */
	synchronized long getHits() {
		return totalHits;
	}

	/**
	 * @return Nombre d'appel au cache
	 */
	synchronized long getCalls() {
		return totalCalls;
	}

	/**
	 * @param key Clé de l'élément
	 * @return élément du cache, null si n'existe pas ou obsolete
	 */
	synchronized Object get(final Serializable key) {
		totalCalls++;
		final MemoryCacheValue cacheValue = cacheDatas.get(key);
		if (cacheValue != null) {
			if (isAlive(cacheValue)) {
				totalHits++;
				return cacheValue.getValue();
			}
			cacheDatas.remove(key);
		}
		return null;
	}

	private boolean isAlive(final MemoryCacheValue cacheValue) {
		//Data is alive
		// - if its age is less than than 'timeToLiveSeconds'
		return (System.currentTimeMillis() - cacheValue.getCreateTime()) < timeToLiveSeconds * 1000L;
	}

	/**
	 * @param key Clé de l'élément
	 * @param value Element
	 */
	synchronized void put(final Serializable key, final Object value) {
		cacheDatas.remove(key); //put again : at the end, as the most recent
		cacheDatas.put(key, new MemoryCacheValue(value));
		//the expired elements are the oldest ones : removed from the start, until a living one
		int removed = 0;
		for (final Iterator<MemoryCacheValue> it = cacheDatas.values().iterator(); removed < MAX_EXPIRED_REMOVED_BY_PUT && it.hasNext() && !isAlive(it.next());) {
			it.remove();
			removed++;
		}
	}

	/**
	 * Vide le cache.
	 */
	synchronized void removeAll() {
		cacheDatas.clear();
	}

	/**
	 * @param key Clé de l'élément à supprimer
	 * @return si supprimé
	 */
	synchronized boolean remove(final Serializable key) {
		return cacheDatas.remove(key) != null;
	}
}
