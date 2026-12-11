package dev.eryos.saoautofarm.path;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Estado en vivo de una búsqueda A* que se está calculando en otro hilo, para dibujarla mientras se calcula
 * ({@code /saf verpath}). El hilo de cálculo publica cada cierto número de expansiones; el hilo del juego lee una
 * copia. Todos los accesos están sincronizados.
 */
public final class SearchMonitor {
	/** Máximo de nodos explorados recientes que se conservan para dibujar la frontera de la búsqueda. */
	private static final int MAX_RECENT_NODES = 600;

	private final long startedAtMs = System.currentTimeMillis();
	private final Node start;
	private final Node goal;
	private final ArrayDeque<Node> recentlyExpanded = new ArrayDeque<>();
	private List<Node> bestPartialPath = List.of();
	private int expandedNodes;
	private boolean finished;
	private long finishedAtMs;

	/**
	 * @param start Nodo de salida de la búsqueda
	 * @param goal Nodo destino
	 */
	public SearchMonitor(Node start, Node goal) {
		this.start = start;
		this.goal = goal;
	}

	/** Copia inmutable del estado para dibujarlo. */
	public record Snapshot(Node start, Node goal, List<Node> recentlyExpanded, List<Node> bestPartialPath,
						   int expandedNodes, boolean finished, long elapsedMs) {
	}

	/**
	 * Registra un nodo expandido (lo llama el A* en cada expansión).
	 * @param node Nodo cerrado
	 */
	synchronized void onExpanded(Node node) {
		expandedNodes++;
		recentlyExpanded.addLast(node);
		if (recentlyExpanded.size() > MAX_RECENT_NODES) recentlyExpanded.removeFirst();
	}

	/**
	 * Publica el mejor camino parcial encontrado hasta ahora (el que más se acerca al destino).
	 * @param nodes Camino desde la salida hasta el mejor nodo
	 */
	synchronized void publishBestPartialPath(List<Node> nodes) {
		bestPartialPath = List.copyOf(nodes);
	}

	/** Marca la búsqueda como terminada (con o sin camino). */
	synchronized void markFinished() {
		finished = true;
		finishedAtMs = System.currentTimeMillis();
	}

	public synchronized Snapshot snapshot() {
		long end = finished ? finishedAtMs : System.currentTimeMillis();
		return new Snapshot(start, goal, new ArrayList<>(recentlyExpanded), bestPartialPath, expandedNodes, finished,
				end - startedAtMs);
	}
}
