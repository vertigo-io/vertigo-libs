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
package io.vertigo.stella.impl.work;

import io.vertigo.core.lang.Assertion;
import io.vertigo.stella.work.WorkEngine;

/**
 * A work to do, with the node that waits for its result.
 *
 * @author pchretien
 * @param <W> work
 * @param <R> result
 * @param callerNodeId the id of the node that waits for the result
 * @param work null accepted
 */
public record WorkItem<W, R>(
		String callerNodeId,
		String id,
		W work,
		Class<? extends WorkEngine<W, R>> workEngineClass) {

	public WorkItem {
		Assertion.check()
				.isNotNull(id)
				.isNotNull(workEngineClass);
	}

	/**
	 * @return the name of the engine class
	 */
	public String workType() {
		return workEngineClass.getName();
	}
}
