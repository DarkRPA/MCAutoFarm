package dev.eryos.saoautofarm.path;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;

/**
 * Calcula caminos A* fuera del hilo del juego para que no haya tirones. Hay dos hilos: uno para los caminos que se
 * necesitan ya (moverse ahora) y otro para los precalculados (siguiente spot), así un precálculo largo nunca retrasa
 * un movimiento inmediato.
 */
public final class AsyncPathfinder {
	private static final ExecutorService IMMEDIATE = Executors.newSingleThreadExecutor(new DaemonThreads("saf-path"));
	private static final ExecutorService BACKGROUND = Executors.newSingleThreadExecutor(new DaemonThreads("saf-path-bg"));

	private AsyncPathfinder() {
	}

	/**
	 * Petición de cálculo de un camino.
	 * @param goalMaxLevelDifference Niveles de altura respecto al destino con los que se considera llegado
	 * @param maxDrop Caída máxima admitida en bloques (más de {@link AStarPathfinder#MAX_DROP} = modo escape)
	 * @param monitor Observador del progreso para dibujar la búsqueda en vivo, o null
	 */
	public record Request(BlockGrid grid, int maxNodes, double heuristicWeight, Node start, Node goal, double goalRadius,
						  double goalX, double goalZ, int goalMaxLevelDifference, int maxDrop, SearchMonitor monitor) {
	}

	/**
	 * Lanza el cálculo de un camino.
	 * @param request Datos de la búsqueda
	 * @param background true para precálculos (hilo de baja prioridad)
	 * @return Futuro con el camino (vacío si no hay ninguno o si falló la lectura del mundo)
	 */
	public static Future<Path> submit(Request request, boolean background) {
		ExecutorService executor = background ? BACKGROUND : IMMEDIATE;
		return executor.submit(new PathTask(request));
	}

	private static final class PathTask implements Callable<Path> {
		private final Request request;

		PathTask(Request request) {
			this.request = request;
		}

		@Override
		public Path call() {
			try {
				AStarPathfinder pathfinder = new AStarPathfinder(request.grid(), request.maxNodes(), request.heuristicWeight());
				pathfinder.setMonitor(request.monitor());
				pathfinder.setGoalMaxLevelDifference(request.goalMaxLevelDifference());
				pathfinder.setMaxDrop(request.maxDrop());
				Path blockByBlock = pathfinder.find(request.start(), request.goal(), request.goalRadius(), request.goalX(), request.goalZ());
				// tramos rectos largos en lugar de bloque a bloque
				return new Path(PathSmoothing.simplify(request.grid(), blockByBlock.nodes()), blockByBlock.complete(),
						blockByBlock.nodes());
			} catch (RuntimeException worldChangedWhileReading) {
				// el mundo se modificó mientras se leía (chunk descargado, etc.): se reintentará
				return new Path(java.util.List.of(), false);
			}
		}
	}

	private static final class DaemonThreads implements ThreadFactory {
		private final String name;

		DaemonThreads(String name) {
			this.name = name;
		}

		@Override
		public Thread newThread(Runnable runnable) {
			Thread thread = new Thread(runnable, name);
			thread.setDaemon(true);
			thread.setPriority(Thread.MIN_PRIORITY + 1);
			return thread;
		}
	}
}
