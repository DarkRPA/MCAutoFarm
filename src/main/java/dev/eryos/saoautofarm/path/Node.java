package dev.eryos.saoautofarm.path;

/** Posición de los pies del jugador. */
public record Node(int x, int y, int z) {
	public double dist(Node o) {
		double dx = x - o.x, dy = y - o.y, dz = z - o.z;
		return Math.sqrt(dx * dx + dy * dy + dz * dz);
	}

	public long key() {
		return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFF);
	}
}
