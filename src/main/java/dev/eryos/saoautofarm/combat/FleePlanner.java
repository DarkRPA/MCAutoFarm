package dev.eryos.saoautofarm.combat;

import dev.eryos.saoautofarm.path.AStarPathfinder;
import dev.eryos.saoautofarm.path.BlockGrid;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Elige hacia dónde huir: prueba varias direcciones a corta distancia y se queda con la que deja al jugador más
 * lejos de todos los mobs, alejándose del agresor y sin que el trayecto pase cerca de ningún mob (sobre todo del
 * más cercano). Lógica pura sobre {@link BlockGrid} para poder testearla.
 */
public final class FleePlanner {
	/** Direcciones que se prueban (cada 360/N grados). */
	private static final int DIRECTIONS = 16;
	/** Distancia a la que se considera que un mob "está encima" del trayecto. */
	private static final double CROSSING_DISTANCE = 6;
	/** Distancia máxima de seguridad que puntúa (más lejos ya no mejora). */
	private static final double SAFETY_CAP = 32;
	private static final double WEIGHT_SAFETY = 1.0;
	private static final double WEIGHT_AWAY_FROM_THREAT = 8.0;
	private static final double WEIGHT_KEEP_DIRECTION = 3.0;
	private static final double WEIGHT_CROSSING = 12.0;
	/** Diferencia de altura máxima (bloques) en la que se busca suelo en el punto candidato. */
	private static final int GROUND_SEARCH = 4;

	private FleePlanner() {
	}

	/**
	 * Elige el siguiente punto de huida.
	 * @param grid Vista del mundo (para descartar puntos sin suelo)
	 * @param me Posición del jugador
	 * @param feetY Nivel de los pies del jugador
	 * @param mobs Posiciones de los mobs cercanos
	 * @param threat Posición del agresor (puede ser null)
	 * @param previousDirection Dirección de la huida anterior (normalizada, puede ser null) para no zigzaguear
	 * @param hopDistance Longitud del tramo de huida
	 * @return Punto al que huir, o null si no hay ninguno con suelo
	 */
	public static Vec3 choose(BlockGrid grid, Vec3 me, int feetY, List<Vec3> mobs, Vec3 threat, Vec3 previousDirection,
							  double hopDistance) {
		Vec3 awayFromThreat = horizontalDirection(threat, me);
		Vec3 best = null;
		double bestScore = -Double.MAX_VALUE;
		for (int i = 0; i < DIRECTIONS; i++) {
			double angle = 2 * Math.PI * i / DIRECTIONS;
			Vec3 direction = new Vec3(Math.cos(angle), 0, Math.sin(angle));
			Vec3 candidate = groundedPoint(grid, me, feetY, direction, hopDistance);
			if (candidate == null) continue;
			double score = score(me, candidate, direction, mobs, awayFromThreat, previousDirection);
			if (score > bestScore) {
				bestScore = score;
				best = candidate;
			}
		}
		return best;
	}

	private static double score(Vec3 me, Vec3 candidate, Vec3 direction, List<Vec3> mobs, Vec3 awayFromThreat,
								Vec3 previousDirection) {
		double safety = SAFETY_CAP;
		double crossingPenalty = 0;
		for (Vec3 mob : mobs) {
			safety = Math.min(safety, horizontalDistance(candidate, mob));
			double toPath = distanceToSegment(mob, me, candidate);
			if (toPath < CROSSING_DISTANCE) crossingPenalty += (CROSSING_DISTANCE - toPath) * WEIGHT_CROSSING;
		}
		double score = safety * WEIGHT_SAFETY - crossingPenalty;
		if (awayFromThreat != null) score += dotHorizontal(direction, awayFromThreat) * WEIGHT_AWAY_FROM_THREAT;
		if (previousDirection != null) score += dotHorizontal(direction, previousDirection) * WEIGHT_KEEP_DIRECTION;
		return score;
	}

	/** Punto en la dirección dada con suelo transitable; si a la distancia completa no hay, se prueba a 60 %. */
	private static Vec3 groundedPoint(BlockGrid grid, Vec3 me, int feetY, Vec3 direction, double hopDistance) {
		double[] fractions = {1.0, 0.6};
		for (double fraction : fractions) {
			double x = me.x + direction.x * hopDistance * fraction;
			double z = me.z + direction.z * hopDistance * fraction;
			int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
			if (!grid.loaded(bx, bz)) continue;
			for (int offset = 0; offset <= GROUND_SEARCH; offset++) {
				if (AStarPathfinder.standable(grid, bx, feetY + offset, bz)) return new Vec3(bx + 0.5, feetY + offset, bz + 0.5);
				if (offset > 0 && AStarPathfinder.standable(grid, bx, feetY - offset, bz)) {
					return new Vec3(bx + 0.5, feetY - offset, bz + 0.5);
				}
			}
		}
		return null;
	}

	private static Vec3 horizontalDirection(Vec3 from, Vec3 to) {
		if (from == null) return null;
		Vec3 d = new Vec3(to.x - from.x, 0, to.z - from.z);
		return d.lengthSqr() < 1e-6 ? null : d.normalize();
	}

	private static double dotHorizontal(Vec3 a, Vec3 b) {
		return a.x * b.x + a.z * b.z;
	}

	private static double horizontalDistance(Vec3 a, Vec3 b) {
		return Math.hypot(a.x - b.x, a.z - b.z);
	}

	/** Distancia horizontal del punto p al segmento a-b. */
	private static double distanceToSegment(Vec3 p, Vec3 a, Vec3 b) {
		double sx = b.x - a.x, sz = b.z - a.z;
		double lengthSquared = sx * sx + sz * sz;
		double t = lengthSquared < 1e-9 ? 0 : ((p.x - a.x) * sx + (p.z - a.z) * sz) / lengthSquared;
		t = Math.max(0, Math.min(1, t));
		return Math.hypot(p.x - (a.x + sx * t), p.z - (a.z + sz * t));
	}
}
