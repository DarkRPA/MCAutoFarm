package dev.eryos.saoautofarm.path;

import java.util.List;

/**
 * Camino calculado.
 * @param nodes Puntos de paso que sigue el jugador (tramos rectos tras simplificar)
 * @param complete false si es un camino parcial (destino fuera de rango/zona no cargada)
 * @param rawNodes Camino bloque a bloque original del A* (para depuración)
 */
public record Path(List<Node> nodes, boolean complete, List<Node> rawNodes) {
	public Path(List<Node> nodes, boolean complete) {
		this(nodes, complete, nodes);
	}

	public boolean isEmpty() {
		return nodes.isEmpty();
	}

	public Node last() {
		return nodes.getLast();
	}
}
