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
package io.vertigo.stella.work;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

import io.vertigo.core.node.AutoCloseableNode;
import io.vertigo.core.node.component.di.DIInjector;
import io.vertigo.core.node.config.NodeConfig;
import io.vertigo.stella.master.MasterManager;
import io.vertigo.stella.master.WorkPromise;
import io.vertigo.stella.work.mock.DivideWork;
import io.vertigo.stella.work.mock.DivideWorkEngine;
import io.vertigo.stella.work.mock.SlowWork;
import io.vertigo.stella.work.mock.SlowWorkEngine;
import io.vertigo.stella.work.mock.ThreadLocalWork;
import io.vertigo.stella.work.mock.ThreadLocalWorkEngine;

/**
 * @author pchretien
 */
public abstract class AbstractWorkManagerTest {
	private final long warmupTime = 10000; //en fonction du mode de distribution la prise en compte d'une tache est plus ou moins longue. Pour les TU on estime à 2s
	private static final int WORKER_COUNT = 5; //Doit correspondre au workerCount déclaré dans managers.xlm

	@Inject
	private MasterManager workManager;
	private AutoCloseableNode node;

	@BeforeEach
	public final void setUp() throws Exception {
		node = new AutoCloseableNode(buildNodeConfig());
		DIInjector.injectMembers(this, node.getComponentSpace());
		//---
		doSetUp();
		Thread.sleep(1000);
	}

	protected void doSetUp() throws Exception {
		//
	}

	@AfterEach
	public final void tearDown() throws Exception {
		if (node != null) {
			try {
				doTearDown();
			} finally {
				node.close();
			}
		}
	}

	protected void doTearDown() throws Exception {
		//
	}

	protected abstract NodeConfig buildNodeConfig();

	protected final void nop(final Object o) {
		//nada
	}

	// Waits until the count of done promises reaches expected, and checks every 100 ms.
	protected static boolean waitDone(final List<? extends Future<?>> promises, final int expected, final long timeoutMs) throws InterruptedException {
		final long deadline = System.currentTimeMillis() + timeoutMs;
		while (promises.stream().filter(Future::isDone).count() < expected) {
			if (System.currentTimeMillis() > deadline) {
				return false;
			}
			Thread.sleep(100);
		}
		return true;
	}

	//=========================================================================
	//===========================SUBMIT========================================
	//=========================================================================
	@Test
	public void testSubmit() {
		final DivideWork work = new DivideWork(10, 5);
		final long div = workManager.submit(work, DivideWorkEngine.class).join();
		Assertions.assertEquals(10L / 5L, div);
	}

	@Test
	public void testSubmitChain() {
		final Function<Long, Long> square = work -> workManager.submit(work, SquareWorkEngine.class).join();

		final Function<String, Long> length = work -> workManager.submit(work, LengthWorkEngine.class).join();

		final long result = length
				.andThen(square)
				.andThen(square)
				.apply("aa");
		Assertions.assertEquals(2 * 2 * 2 * 2L, result);
	}

	public static final class LengthWorkEngine implements WorkEngine<String, Long> {
		/** {@inheritDoc} */
		@Override
		public Long process(final String work) {
			return work.length() * 1L;
		}
	}

	public static final class SquareWorkEngine implements WorkEngine<Long, Long> {
		/** {@inheritDoc} */
		@Override
		public Long process(final Long work) {
			return work.longValue() * work.longValue();
		}
	}

	@Test
	public void testSubmitWithNull() {
		Assertions.assertThrows(NullPointerException.class, () -> {
			final DivideWork work = null;
			final long div = workManager.submit(work, DivideWorkEngine.class).join();
			nop(div);
		});
	}

	@Test
	public void testSubmitWithError() {
		Assertions.assertThrows(ArithmeticException.class, () -> {
			final DivideWork work = new DivideWork(10, 0);
			final long div = workManager.submit(work, DivideWorkEngine.class).join();
			nop(div);
		});
	}

	/**
	 * Teste l'exécution asynchrone d'une tache avec une durée de timeOut trop courte.
	 */
	@Test
	public void testSubmitWithTimeOut() {
		final int workTime = 5 * 1000; //5s temps d'exécution d'un work
		final WorkPromise<Boolean> promise = workManager.submit(new SlowWork(workTime), SlowWorkEngine.class);
		//-----
		//We are expecting a time out if we are waiting less than execution's time.
		Assertions.assertThrows(TimeoutException.class, () -> promise.get(workTime - 1000L, TimeUnit.MILLISECONDS));
	}

	//=========================================================================
	//=========================================================================
	//=========================================================================

	/**
	 * Teste l'exécution asynchrone de très nombreuses taches.
	 * - On démarre 50 (10 fois le nombre de workerCount) Travaux qui ne font rien qu'attendre 2s.
	 * On vérifie que les taches sont toutes prise en charge avant la fin.
	 * On vérifie que si on attend 10*2s + marge alors toutes les taches sont exécutées.
	 */
	@Test
	public void testWaitForAllMassWork() throws InterruptedException {
		final int workToCreate = 10 * WORKER_COUNT;
		final int workTime = 2 * 1000; //2s temps d'exécution d'un work
		final long start = System.currentTimeMillis();
		final List<WorkPromise<Boolean>> promises = createWorkItems(workToCreate, workTime);
		final long timeout = Math.round(10 * 1.2 * workTime + warmupTime); //*1.2 because some lag on our PIC
		Assertions.assertTrue(System.currentTimeMillis() - start < timeout, "Schedule de " + workToCreate + " work trop long : " + (System.currentTimeMillis() - start) + "ms");

		final boolean finished = waitDone(promises, workToCreate, timeout);
		//On estime que la durée max n'excéde pas le workTime + 1000ms
		//-----
		Assertions.assertTrue(finished, "Les " + workToCreate + " works n'ont pas terminés dans les temps, le timeout à " + timeout + "ms s'est déclenché");
	}

	/**
	 * Teste les Work qui vident correctement leur threadLocal.
	 */
	@Test
	public void testThreadLocalWorkReset() throws InterruptedException {
		final int workToCreate = 20 * WORKER_COUNT;
		final int workTime = 500; //200ms temps d'exécution d'un work
		final List<WorkPromise<Integer>> promises = createThreadLocalWorkItems(workToCreate, workTime, true);

		final boolean finished = waitDone(promises, workToCreate, workTime * workToCreate);
		//-----
		Assertions.assertTrue(finished, "Les works n'ont pas terminés dans les temps, le timeout à " + workTime * workToCreate + "ms s'est déclenché");
		promises.forEach(promise -> Assertions.assertEquals(Integer.valueOf(1), promise.join(), "ThreadLocal conservé entre deux exécutions "));
	}

	/**
	 * Teste les Work qui NE vident PAS leur threadLocal.
	 */
	@Test
	@Disabled // we cannot make the test, waiting for virtual threads
	public void testThreadLocalWorkNotReset() throws InterruptedException {
		final int workToCreate = 20 * WORKER_COUNT;
		final int workTime = 200; //200ms temps d'exécution d'un work
		final List<WorkPromise<Integer>> promises = createThreadLocalWorkItems(workToCreate, workTime, false);

		final boolean finished = waitDone(promises, workToCreate, 50L * workTime * workToCreate);
		//-----
		Assertions.assertTrue(finished, "Les works n'ont pas terminés dans les temps, le timeout à " + workTime * workToCreate + "ms s'est déclanché");
		promises.forEach(promise -> Assertions.assertEquals(Integer.valueOf(1), promise.join(), "ThreadLocal conservé entre deux exécutions "));
	}

	private List<WorkPromise<Boolean>> createWorkItems(final int workToCreate, final int workTime) {
		final List<WorkPromise<Boolean>> promises = new ArrayList<>();
		for (int i = 0; i < workToCreate; i++) {
			promises.add(workManager.submit(new SlowWork(workTime), SlowWorkEngine.class));
		}
		return promises;
	}

	private List<WorkPromise<Integer>> createThreadLocalWorkItems(final int workToCreate, final int workTime, final boolean clearThreadLocal) {
		final List<WorkPromise<Integer>> promises = new ArrayList<>();
		for (int i = 0; i < workToCreate; i++) {
			promises.add(workManager.submit(new ThreadLocalWork(workTime, clearThreadLocal), ThreadLocalWorkEngine.class));
		}
		return promises;
	}
}
