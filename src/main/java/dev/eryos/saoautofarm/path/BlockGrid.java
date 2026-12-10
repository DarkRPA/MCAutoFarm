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

	/** ¿El chunk está cargado? Fuera de lo cargado el pathfinder devuelve un camino parcial. */
	boolean loaded(int x, int z);
}
