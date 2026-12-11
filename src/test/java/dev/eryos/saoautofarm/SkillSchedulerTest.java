package dev.eryos.saoautofarm;

import dev.eryos.saoautofarm.combat.SkillScheduler;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SkillSchedulerTest {
	private static final int RETRY_TICKS = 4;
	private static final int CONFIRMATION_WINDOW = 10;
	private static final int LATENCY_TICKS = 3;

	private static SkillScheduler scheduler(int defaultCooldown, int[] configured) {
		return new SkillScheduler(new SkillScheduler.Settings(4, RETRY_TICKS, defaultCooldown, configured));
	}

	/**
	 * Servidor simulado: cada tecla tiene una recarga real; una pulsación lanza la skill si la recarga ha pasado y el
	 * efecto se ve {@link #LATENCY_TICKS} después.
	 */
	private static final class SimulatedServer {
		final int[] realCooldown;
		final long[] lastServerCast = new long[9];
		final boolean showsEffects;
		final List<long[]> pendingEffects = new ArrayList<>();
		final List<List<Long>> castTicks = new ArrayList<>();

		SimulatedServer(int[] realCooldown, boolean showsEffects) {
			this.realCooldown = realCooldown;
			this.showsEffects = showsEffects;
			java.util.Arrays.fill(lastServerCast, -100_000);
			for (int i = 0; i < 9; i++) castTicks.add(new ArrayList<>());
		}

		void press(int key, long tick) {
			if (tick - lastServerCast[key] < realCooldown[key]) return; // en recarga: el servidor lo ignora
			lastServerCast[key] = tick;
			castTicks.get(key).add(tick);
			if (showsEffects) pendingEffects.add(new long[]{tick + LATENCY_TICKS, key});
		}

		void deliverEffects(SkillScheduler scheduler, long tick) {
			for (int i = pendingEffects.size() - 1; i >= 0; i--) {
				if (pendingEffects.get(i)[0] == tick) {
					scheduler.onCastConfirmed(tick, LATENCY_TICKS);
					pendingEffects.remove(i);
				}
			}
		}
	}

	private static void run(SkillScheduler scheduler, SimulatedServer server, boolean[] castable, long ticks) {
		for (long tick = 0; tick < ticks; tick++) {
			server.deliverEffects(scheduler, tick);
			scheduler.expirePendingPresses(tick, CONFIRMATION_WINDOW);
			int key = scheduler.chooseKey(tick, castable);
			if (key != SkillScheduler.NO_KEY) {
				scheduler.onPressed(key, tick);
				server.press(key, tick);
			}
		}
	}

	private static boolean[] allKeysButWeapon() {
		boolean[] castable = new boolean[9];
		java.util.Arrays.fill(castable, true);
		castable[0] = false; // la tecla del arma no lanza nada
		return castable;
	}

	@Test
	void learnsTheRealCooldownAndCastsRightWhenReady() {
		int[] real = {0, 100, 60, 140, 45, 90, 120, 75, 110}; // 5 s, 3 s, 7 s...
		SimulatedServer server = new SimulatedServer(real, true);
		SkillScheduler scheduler = scheduler(80, null);
		run(scheduler, server, allKeysButWeapon(), 20 * 120);

		for (int key = 1; key < 9; key++) {
			List<Long> casts = server.castTicks.get(key);
			assertTrue(casts.size() > 5, "la tecla " + (key + 1) + " se lanza");
			// tras aprender, el intervalo entre lanzamientos no supera la recarga real + margen de reintento/turno
			for (int i = casts.size() - 4; i < casts.size(); i++) {
				long interval = casts.get(i) - casts.get(i - 1);
				assertTrue(interval <= real[key] + RETRY_TICKS + 8,
						"tecla " + (key + 1) + ": intervalo " + interval + " con recarga real " + real[key]);
			}
			int learned = scheduler.learnedCooldown(key);
			assertTrue(learned >= real[key] && learned <= real[key] + RETRY_TICKS + 8,
					"recarga aprendida " + learned + " para " + real[key]);
		}
	}

	@Test
	void fiveSecondSkillIsNotDelayedByTheOthers() {
		// caso del usuario: recarga de 5 s; antes se pulsaba cada ~96 ticks por turnos y se perdía una recarga entera
		int[] real = {0, 100, 100, 100, 100, 100, 100, 100, 100};
		SimulatedServer server = new SimulatedServer(real, true);
		SkillScheduler scheduler = scheduler(80, null);
		run(scheduler, server, allKeysButWeapon(), 20 * 90);
		List<Long> casts = server.castTicks.get(1);
		long lastInterval = casts.getLast() - casts.get(casts.size() - 2);
		assertTrue(lastInterval <= 100 + RETRY_TICKS + 8 * 4, "intervalo " + lastInterval);
	}

	@Test
	void withoutEffectsKeysRepeatEveryDefaultCooldown() {
		int[] real = {0, 60, 60, 60, 60, 60, 60, 60, 60};
		SimulatedServer server = new SimulatedServer(real, false);
		SkillScheduler scheduler = scheduler(80, null);
		run(scheduler, server, allKeysButWeapon(), 20 * 30);
		List<Long> casts = server.castTicks.get(3);
		assertTrue(casts.size() >= 6);
		for (int i = 1; i < casts.size(); i++) assertEquals(80, casts.get(i) - casts.get(i - 1), "cada recarga por defecto");
	}

	@Test
	void configuredCooldownIsUsedExactly() {
		int[] configured = new int[9];
		configured[2] = 100;
		int[] real = {0, 1000, 100, 1000, 1000, 1000, 1000, 1000, 1000};
		SimulatedServer server = new SimulatedServer(real, false);
		SkillScheduler scheduler = scheduler(80, configured);
		boolean[] onlyKey3 = new boolean[9];
		onlyKey3[2] = true;
		run(scheduler, server, onlyKey3, 20 * 30);
		List<Long> casts = server.castTicks.get(2);
		for (int i = 1; i < casts.size(); i++) assertEquals(100, casts.get(i) - casts.get(i - 1));
	}

	@Test
	void keysArePressedRespectingTheMinimumGap() {
		SkillScheduler scheduler = scheduler(80, null);
		boolean[] castable = allKeysButWeapon();
		int first = scheduler.chooseKey(0, castable);
		scheduler.onPressed(first, 0);
		assertEquals(SkillScheduler.NO_KEY, scheduler.chooseKey(2, castable), "demasiado pronto");
		int second = scheduler.chooseKey(4, castable);
		assertTrue(second != SkillScheduler.NO_KEY && second != first, "otra tecla tras la separación mínima");
	}

	@Test
	void rejectedPressIsRetriedSoonInsteadOfAFullCooldown() {
		int[] real = {0, 0, 0, 0, 0, 0, 0, 0, 0};
		SkillScheduler scheduler = scheduler(80, null);
		boolean[] onlyKey2 = new boolean[9];
		onlyKey2[1] = true;
		// primera pulsación confirmada → la tecla se puede aprender
		scheduler.onPressed(1, 0);
		scheduler.onCastConfirmed(3, 3);
		// en t = 80 se pulsa y no se confirma (seguía en recarga)
		assertEquals(1, scheduler.chooseKey(80, onlyKey2));
		scheduler.onPressed(1, 80);
		scheduler.expirePendingPresses(90, CONFIRMATION_WINDOW);
		int retryTick = -1;
		for (int tick = 90; tick < 200 && retryTick < 0; tick++) {
			if (scheduler.chooseKey(tick, onlyKey2) == 1) retryTick = tick;
		}
		assertTrue(retryTick > 0 && retryTick <= 90 + 80 / 4 + RETRY_TICKS, "reintento en " + retryTick);
		assertEquals(0, real[0]);
	}
}
