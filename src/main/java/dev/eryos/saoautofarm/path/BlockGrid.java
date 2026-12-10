package dev.eryos.saoautofarm.path;

/** Vista abstracta del mundo para el pathfinder (permite tests sin Minecraft). */
public interface BlockGrid {
	/** ¿El bloque tiene colisión (se puede estar encima)? */
	boolean solid(int x, int y, int z);

	/** ¿Se puede ocupar el bloque (sin colisión, sin peligro)? */
	boolean passable(int x, int y, int z);

	/** Lava, fuego, cactus, etc. */
	boolean dangerous(int x, int y, int z);

	boolean water(int x, int y, int z);

	/**
	 * Altura de la parte superior de la colisión del bloque (1 = bloque completo, 0.5 = losa inferior...).
	 * Sirve para no planear saltos imposibles (desde una losa a un bloque un nivel más alto hay 1,5).
	 */
	default double collisionTop(int x, int y, int z) {
		return 1.0;
	}

	/** Coste adicional de pisar este bloque (p.ej. cerca de mobs al huir). 0 por defecto. */
	default double extraCost(int x, int y, int z) {
		return 0;
	}

	/** ¿El chunk está cargado? Fuera de lo cargado el pathfinder devuelve un camino parcial. */
	boolean loaded(int x, int z);
}
