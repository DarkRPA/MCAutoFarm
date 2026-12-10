package dev.eryos.saoautofarm.path;

import java.util.List;

/** @param complete false si es un camino parcial (destino fuera de rango/zona no cargada). */
public record Path(List<Node> nodes, boolean complete) {
	public boolean isEmpty() {
		return nodes.isEmpty();
	}

	public Node last() {
		return nodes.getLast();
	}
}
