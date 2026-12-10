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
package io.vertigo.stella.workers;

import io.vertigo.core.node.component.Manager;
import io.vertigo.stella.work.WorkEngine;

/**
 * Executes the works of the queue, on a worker node.
 * - the param workTypes gives the work types that the node executes
 * - a new {@link WorkEngine} executes each work, on one of the workersCount threads
 * - the node sends a heartbeat. If the node dies, the master puts its works back in the queue
 * - the manager has no method: it starts and stops with the node
 *
 * @author pchretien
 */
public interface WorkersManager extends Manager {
	// nothing
}
