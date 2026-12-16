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

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * The expired elements of a memory cache are removed when a new one is put.
 */
public final class MemoryCacheTest {

	@Test
	public void testExpiredElementsRemovedByAPut() throws InterruptedException {
		final MemoryCache memoryCache = new MemoryCache("test", 2);
		memoryCache.put("a", "a");
		memoryCache.put("b", "b");
		Thread.sleep(2500);
		memoryCache.put("c", "c");
		Assertions.assertEquals(1, memoryCache.getElementCount());
		Assertions.assertEquals("c", memoryCache.get("c"));
	}

	@Test
	public void testExpiredElementsRemovedByManyPuts() throws InterruptedException {
		final MemoryCache memoryCache = new MemoryCache("test", 2);
		for (int i = 0; i < 250; i++) {
			memoryCache.put("old" + i, "old" + i);
		}
		Thread.sleep(2500);
		memoryCache.put("a", "a"); //removes 100 expired elements
		Assertions.assertEquals(151, memoryCache.getElementCount());
		memoryCache.put("b", "b");
		memoryCache.put("c", "c"); //the others are removed by the next puts
		Assertions.assertEquals(3, memoryCache.getElementCount());
		Assertions.assertNull(memoryCache.get("old249"));
		Assertions.assertEquals("a", memoryCache.get("a"));
	}

	@Test
	public void testElementPutAgainIsRecent() throws InterruptedException {
		final MemoryCache memoryCache = new MemoryCache("test", 2);
		memoryCache.put("a", "a");
		memoryCache.put("b", "b");
		Thread.sleep(1500);
		memoryCache.put("a", "a2"); //put again : recent
		Thread.sleep(1000); //b expired since 0,5s, a alive for 1s
		memoryCache.put("c", "c");
		Assertions.assertEquals(2, memoryCache.getElementCount());
		Assertions.assertEquals("a2", memoryCache.get("a"));
		Assertions.assertNull(memoryCache.get("b"));
	}
}
