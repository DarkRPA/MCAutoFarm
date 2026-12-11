package dev.eryos.saoautofarm.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;

/** config/saoautofarm/config.json — se crea con los valores por defecto la primera vez. */
public final class ModConfig {
	// --- detección / zonas
	public static final int CURRENT_VERSION = 6;
	/** Versión del fichero (0 = fichero antiguo sin este campo); al subirla se migran valores por defecto. */
	public int configVersion = 0;
	public int scanIntervalTicks = 10;
	/** Lado de la cuadrícula con la que se agrupan los avistamientos en spots (bloques). */
	public int spotCellSize = 48;
	/** Avistamientos mínimos para que una celda sea un spot. */
	public int spotMinSightings = 1;
	/** Dibujar en el mapa el círculo del radio de cada spot (además del punto con iconos). */
	public boolean showSpotRadius = false;
	/** Tamaño de celda para deduplicar avistamientos (bloques). */
	public int sightingCell = 4;
	public boolean showLiveEntitiesOnMap = true;

	// --- movimiento
	public int pathMaxNodes = 40_000;
	public boolean sprint = true;
	/** Distancia al jugador a la que se buscan mobs del tipo del spot aunque estén fuera de él. */
	public double mobHuntRadius = 48;
	/** Correr saltando en tramos rectos y despejados. */
	public boolean sprintJump = true;
	/** Peso de la heurística A*: 1 = camino óptimo (lento); 1.5-2 = cálculo mucho más rápido. */
	public double pathHeuristicWeight = 1.6;

	// --- farmeo
	public double minutesPerSpot = 10;
	/** Segundos sin objetivos en un spot para darlo por agotado y rotar al siguiente (0 = inmediato). */
	public int zoneExhaustedSeconds = 0;
	public int harvestClickIntervalTicks = 5;
	public int harvestTimeoutSeconds = 30;
	/** Tras recolectar un recurso, segundos hasta volver a intentarlo si no se ha aprendido su aspecto agotado. */
	public int resourceRespawnSeconds = 300;
	public double reach = 2.8;
	/** Radio alrededor del jugador en el que se buscan objetivos al farmear un spot. */
	public double farmRadius = 24;

	// --- combate
	public double retreatHealthRatio = 0.25;
	public double resumeHealthRatio = 1.0;
	/** Longitud de cada tramo corto de huida (se recalcula cada segundo). */
	public double fleeHopDistance = 12;
	/** Estimar cada pelea y huir (o no empezarla) si se prevé acabar por debajo de retreatHealthRatio. */
	public boolean preventiveRetreat = true;
	/** Multiplicador del daño previsto en la estimación (más alto = más prudente). */
	public double fightSafetyFactor = 1.3;
	/** Zona segura: ningún mob con agro (que nos haya golpeado) a esta distancia se está acercando al jugador. */
	public double safeZoneRadius = 24;
	/** Usar objetos de curación del hotbar al huir/recuperarse con poca vida. */
	public boolean useHealingItems = true;
	/** Vida (fracción) por debajo de la que se usa un objeto de curación. */
	public double healItemHealthRatio = 0.5;
	/** Prefijos de item_model de los objetos de curación, por orden de preferencia. */
	public String[] healItemPrefixes = {"consommables:crystal/crystal_red"};
	/** Huida: segundos sin recibir daño para considerar perdido el agro del mob. */
	public int aggroLossSeconds = 8;
	/** Huida: distancia mínima al mob para considerar perdido el agro. */
	public double aggroSafeDistance = 16;
	/** Persecución: segundos sin golpear ni acercarse al mob para darlo por inalcanzable. */
	public int unreachableTargetSeconds = 20;
	/** Segundos que se ignora un mob inalcanzable. */
	public int unreachableIgnoreSeconds = 120;
	/** Lanzar skills (teclas 1-9 en modo combate). */
	public boolean useSkills = true;
	/** Ticks mínimos entre dos pulsaciones de teclas de skill (sólo para no pulsar dos en el mismo instante). */
	public int skillCastIntervalTicks = 4;
	/**
	 * Grupo de la recarga global del arma que envía el servidor tras cada golpe o skill (SAOWorld:
	 * saoworld:weapon_attack). Golpes y skills esperan a que acabe; sirve también para confirmar skills lanzadas.
	 */
	public String weaponCooldownGroup = "saoworld:weapon_attack";
	/** Ticks tras una pulsación rechazada (skill aún en recarga) antes de volver a probar. */
	public int skillRetryTicks = 4;
	/**
	 * Recarga fija de cada tecla en ticks (posición 0 = tecla 1). 0 = aprenderla sola observando los efectos de las
	 * skills; si una tecla no muestra efectos se usa {@link #skillDefaultCooldownTicks}.
	 */
	public int[] skillCooldownTicks = {0, 0, 0, 0, 0, 0, 0, 0, 0};
	/** Recarga supuesta de una tecla de la que no se puede confirmar el lanzamiento (y punto de partida al aprender). */
	public int skillDefaultCooldownTicks = 80;
	/** Slots del hotbar (0-8) que se pueden usar como skills en modo combate. */
	public int[] skillSlots = {0, 1, 2, 3, 4, 5, 6, 7, 8};
	public boolean basicAttack = true;
	/** Defenderse también cuando el bot está parado. */
	public boolean autoDefendWhenIdle = false;
	/** Segundos sin recibir daño ni ver al atacante para dar la amenaza por terminada. */
	public int threatTimeoutSeconds = 12;

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	public static ModConfig load(Path file) {
		ModConfig cfg = new ModConfig();
		cfg.configVersion = CURRENT_VERSION;
		if (Files.isRegularFile(file)) {
			try (Reader r = Files.newBufferedReader(file)) {
				ModConfig read = GSON.fromJson(r, ModConfig.class);
				if (read != null) cfg = read;
				if (cfg.configVersion < 4 && cfg.zoneExhaustedSeconds == 25) cfg.zoneExhaustedSeconds = 6; // v4: rotar spots
				if (cfg.configVersion < 5 && cfg.zoneExhaustedSeconds == 6) cfg.zoneExhaustedSeconds = 0; // v5: sin espera
				if (cfg.configVersion < 6 && cfg.skillCastIntervalTicks == 12) cfg.skillCastIntervalTicks = 4; // v6: skills sin turnos
				if (cfg.skillCooldownTicks == null || cfg.skillCooldownTicks.length != 9) cfg.skillCooldownTicks = new int[9];
				cfg.configVersion = CURRENT_VERSION;
			} catch (Exception ignored) {
			}
		}
		cfg.save(file);
		return cfg;
	}

	public void save(Path file) {
		try {
			Files.createDirectories(file.getParent());
			try (Writer w = Files.newBufferedWriter(file)) {
				GSON.toJson(this, w);
			}
		} catch (IOException ignored) {
		}
	}
}
