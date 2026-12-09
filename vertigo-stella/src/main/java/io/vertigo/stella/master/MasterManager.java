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
package io.vertigo.stella.master;

import io.vertigo.core.node.component.Manager;
import io.vertigo.stella.work.WorkEngine;

/**
 * Puts works in a queue, for the worker nodes.
 * - a worker node executes each work with a {@link WorkEngine}
 * - the work and its result travel between the nodes: they must be serializable
 *
 * @author pchretien
 */
public interface MasterManager extends Manager {
	/**
	 * Puts the work in the queue, and returns at once.
	 * If the worker node dies, another worker node can execute the work again.
	 * Cancel on the promise stops the wait, not the work.
	 */
	<W, R> WorkPromise<R> submit(final W work, final Class<? extends WorkEngine<W, R>> workEngineClass);
}
