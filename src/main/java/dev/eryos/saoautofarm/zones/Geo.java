package dev.eryos.saoautofarm.zones;

import java.util.ArrayList;
import java.util.List;

/** Utilidades geométricas 2D (plano XZ). */
public final class Geo {
	private Geo() {
	}

	public record P(double x, double z) {
	}

	public static P centroid(List<P> pts) {
		double x = 0, z = 0;
		for (P p : pts) {
			x += p.x;
			z += p.z;
		}
		return new P(x / Math.max(1, pts.size()), z / Math.max(1, pts.size()));
	}

	/** Polígono regular que aproxima un círculo (para dibujar el radio de un spot). */
	public static List<P> circle(double cx, double cz, double r, int sides) {
		List<P> l = new ArrayList<>(sides);
		for (int i = 0; i < sides; i++) {
			double a = 2 * Math.PI * i / sides;
			l.add(new P(cx + Math.cos(a) * r, cz + Math.sin(a) * r));
		}
		return l;
	}
}
