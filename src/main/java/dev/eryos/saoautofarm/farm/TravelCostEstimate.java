package dev.eryos.saoautofarm.farm;

/**
 * Estimación barata de lo que cuesta llegar a un objetivo, para elegir entre varios sin calcular un camino a cada
 * uno (lógica pura, testeable). La distancia en línea recta trata igual un mob 20 bloques más arriba que uno a 20
 * bloques en llano, pero llegar arriba suele exigir rodear y escalar: el bot elegía el de la montaña por estar "al
 * lado". Aquí cada bloque de subida cuenta como {@code climbWeight} bloques de recorrido y cada bloque de bajada como
 * {@code descentWeight}.
 */
public final class TravelCostEstimate {
	private TravelCostEstimate() {
	}

	/**
	 * @param fromX X del jugador
	 * @param fromY Y de los pies del jugador
	 * @param fromZ Z del jugador
	 * @param toX X del objetivo
	 * @param toY Y del objetivo
	 * @param toZ Z del objetivo
	 * @param climbWeight Bloques de recorrido equivalentes a subir un bloque
	 * @param descentWeight Bloques de recorrido equivalentes a bajar un bloque
	 * @return Coste estimado en bloques de recorrido
	 */
	public static double estimate(double fromX, double fromY, double fromZ, double toX, double toY, double toZ,
								  double climbWeight, double descentWeight) {
		double horizontal = Math.hypot(toX - fromX, toZ - fromZ);
		double rise = toY - fromY;
		double verticalCost = rise > 0 ? rise * climbWeight : -rise * descentWeight;
		return horizontal + verticalCost;
	}
}
