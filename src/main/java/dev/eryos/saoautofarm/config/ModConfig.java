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
	@Setting(category = "Detección", label = "Intervalo de escaneo (ticks)", description = "Cada cuántos ticks se buscan entidades alrededor.", min = 1, max = 200)
	public int scanIntervalTicks = 10;
	/** Lado de la cuadrícula con la que se agrupan los avistamientos en spots (bloques). */
	@Setting(category = "Detección", label = "Tamaño de celda de spot", description = "Lado de la cuadrícula con la que se agrupan los avistamientos en spots (bloques).", min = 8, max = 512)
	public int spotCellSize = 48;
	/** Avistamientos mínimos para que una celda sea un spot. */
	@Setting(category = "Detección", label = "Avistamientos mínimos por spot", description = "Avistamientos necesarios para que una celda se considere spot.", min = 1, max = 1000)
	public int spotMinSightings = 1;
	/** Dibujar en el mapa el círculo del radio de cada spot (además del punto con iconos). */
	@Setting(category = "Detección", label = "Radio de spots en el mapa", description = "Dibujar en el mapa el círculo del radio de cada spot.")
	public boolean showSpotRadius = false;
	/** Tamaño de celda para deduplicar avistamientos (bloques). */
	@Setting(category = "Detección", label = "Celda de avistamientos", description = "Tamaño de celda para no repetir avistamientos del mismo sitio (bloques).", min = 1, max = 64)
	public int sightingCell = 4;
	@Setting(category = "Detección", label = "Entidades en vivo en el mapa", description = "Mostrar en el mapa las entidades detectadas ahora.")
	public boolean showLiveEntitiesOnMap = true;

	// --- movimiento
	@Setting(category = "Movimiento", label = "Nodos máximos de A*", description = "Límite de nodos al calcular un camino (más = caminos más largos, más lento).", min = 1000, max = 500000)
	public int pathMaxNodes = 40_000;
	@Setting(category = "Movimiento", label = "Caída máxima de escape", description = "Si no hay camino (cornisa, hueco), se buscan salidas saltando abajo con daño, hasta estos bloques y sin bajar de la vida para huir. 3 = nunca.", min = 3.0, max = 64.0)
	public int escapeMaxDrop = 12;
	@Setting(category = "Movimiento", label = "Correr", description = "Correr al desplazarse.")
	public boolean sprint = true;
	/** Distancia al jugador a la que se buscan mobs del tipo del spot aunque estén fuera de él. */
	@Setting(category = "Movimiento", label = "Radio de caza de mobs", description = "Distancia al jugador a la que se buscan mobs del tipo del spot aunque estén fuera de él.", min = 4, max = 256)
	public double mobHuntRadius = 48;
	/** Correr saltando en tramos rectos y despejados. */
	@Setting(category = "Movimiento", label = "Correr saltando", description = "Correr saltando en tramos rectos y despejados.")
	public boolean sprintJump = true;
	/** Peso de la heurística A*: 1 = camino óptimo (lento); 1.5-2 = cálculo mucho más rápido. */
	@Setting(category = "Movimiento", label = "Peso de la heurística A*", description = "1 = camino óptimo (lento); 1,5-2 = cálculo mucho más rápido.", min = 1, max = 5)
	public double pathHeuristicWeight = 1.6;

	// --- farmeo
	@Setting(category = "Farmeo", label = "Minutos por spot", description = "Tiempo máximo en cada spot antes de rotar al siguiente.", min = 0.5, max = 1440)
	public double minutesPerSpot = 10;
	/** Segundos sin objetivos en un spot para darlo por agotado y rotar al siguiente (0 = inmediato). */
	@Setting(category = "Farmeo", label = "Segundos para spot agotado", description = "Segundos sin objetivos para dar el spot por agotado (0 = inmediato).", min = 0, max = 3600)
	public int zoneExhaustedSeconds = 0;
	@Setting(category = "Farmeo", label = "Intervalo de clic al recolectar", description = "Ticks entre clics al recolectar un recurso.", min = 1, max = 100)
	public int harvestClickIntervalTicks = 5;
	@Setting(category = "Farmeo", label = "Tiempo máximo de recolección", description = "Segundos máximos recolectando un mismo recurso.", min = 1, max = 600)
	public int harvestTimeoutSeconds = 30;
	/** Tras recolectar un recurso, segundos hasta volver a intentarlo si no se ha aprendido su aspecto agotado. */
	@Setting(category = "Farmeo", label = "Reaparición de recursos (s)", description = "Tras recolectar, segundos hasta volver a intentarlo si no se conoce su aspecto agotado.", min = 0, max = 86400)
	public int resourceRespawnSeconds = 300;
	@Setting(category = "Farmeo", label = "Alcance", description = "Distancia a la que se golpea o recolecta (bloques).", min = 1, max = 6)
	public double reach = 2.8;
	/** Radio alrededor del jugador en el que se buscan objetivos al farmear un spot. */
	@Setting(category = "Farmeo", label = "Radio de farmeo", description = "Radio alrededor del jugador en el que se buscan objetivos en un spot.", min = 4, max = 256)
	public double farmRadius = 24;
	@Setting(category = "Farmeo", label = "Radio de mobs decorativos junto a NPC", description = "Los mobs a esta distancia de un NPC se tratan como decorado (no se atacan ni crean spots). 0 = desactivado.", min = 0.0, max = 32.0)
	public double decorativeNpcRadius = 8;
	@Setting(category = "Farmeo", label = "Ataques sin daño para dejar un mob", description = "Si un mob no muestra daño tras estos ataques se trata como NPC o decorado y se deja. 0 = desactivado.", min = 0.0, max = 20.0)
	public int attacksWithoutDamageLimit = 2;
	@Setting(category = "Farmeo", label = "Gracia tras aparecer (s)", description = "Segundos tras aparecer un mob en los que los ataques sin daño no cuentan (animación de aparición invulnerable).", min = 0.0, max = 60.0)
	public int spawnGraceSeconds = 8;
	@Setting(category = "Farmeo", label = "Mobs que aparecen al recolectar", description = "Modelos que a veces aparecen al recolectar un recurso (p. ej. sapin_maudit al talar abetos): si están cerca se matan antes de seguir.")
	public String[] harvestSpawnMobs = {"sapin_maudit"};
	@Setting(category = "Farmeo", label = "Radio de mobs que aparecen al recolectar", description = "Distancia al recurso recolectado en la que un mob nuevo se considera invocado por recolectar y se mata primero. 0 = desactivado.", min = 0.0, max = 32.0)
	public double harvestSpawnRadius = 10;
	@Setting(category = "Farmeo", label = "Ventana de mobs que aparecen al recolectar (s)", description = "Segundos tras recolectar en los que un mob nuevo junto al recurso cuenta como invocado.", min = 1.0, max = 120.0)
	public int harvestSpawnWindowSeconds = 20;
	@Setting(category = "Farmeo", label = "Coste de subir (elegir objetivo)", description = "Al elegir el objetivo más cercano, cada bloque que esté más alto cuenta como estos bloques de recorrido (subir suele exigir rodeos).", min = 0.0, max = 20.0)
	public double targetClimbWeight = 3;
	@Setting(category = "Farmeo", label = "Coste de bajar (elegir objetivo)", description = "Al elegir el objetivo más cercano, cada bloque que esté más bajo cuenta como estos bloques de recorrido.", min = 0.0, max = 20.0)
	public double targetDescentWeight = 1;

	// --- combate
	@Setting(category = "Combate", label = "Vida para huir", description = "Fracción de vida por debajo de la que se huye (0,25 = 25 %).", min = 0, max = 1)
	public double retreatHealthRatio = 0.25;
	@Setting(category = "Combate", label = "Vida para volver", description = "Fracción de vida con la que se vuelve a farmear tras huir.", min = 0, max = 1)
	public double resumeHealthRatio = 1.0;
	/** Longitud de cada tramo corto de huida (se recalcula cada segundo). */
	@Setting(category = "Combate", label = "Tramo de huida", description = "Longitud de cada tramo corto de huida (bloques).", min = 2, max = 64)
	public double fleeHopDistance = 12;
	/** Estimar cada pelea y huir (o no empezarla) si se prevé acabar por debajo de retreatHealthRatio. */
	@Setting(category = "Combate", label = "Estimación de peleas", description = "Estimar cada pelea y huir (o no empezarla) si se prevé acabar por debajo de la vida para huir.")
	public boolean preventiveRetreat = true;
	/** Multiplicador del daño previsto en la estimación (más alto = más prudente). */
	@Setting(category = "Combate", label = "Factor de seguridad", description = "Multiplicador del daño previsto en la estimación (más alto = más prudente).", min = 0.1, max = 10)
	public double fightSafetyFactor = 1.3;
	/** Zona segura: ningún mob con agro (que nos haya golpeado) a esta distancia se está acercando al jugador. */
	@Setting(category = "Combate", label = "Radio de zona segura", description = "Ningún mob con agro a esta distancia se acerca al jugador (bloques).", min = 4, max = 128)
	public double safeZoneRadius = 24;
	/** Usar objetos de curación del hotbar al huir/recuperarse con poca vida. */
	@Setting(category = "Combate", label = "Persecución: velocidad mínima", description = "Bloques/tick que un mob debe avanzar hacia el jugador para contar como persecución (huida).", min = 0.0, max = 1.0)
	public double pursuitMinSpeed = 0.03;
	@Setting(category = "Combate", label = "Persecución: precisión de rumbo", description = "Fracción de su movimiento que debe ir directa al jugador (0-1). Más alto = una patrulla que pasa cerca no cuenta.", min = 0.0, max = 1.0)
	public double pursuitMinAlignment = 0.8;
	@Setting(category = "Combate", label = "Persecución: medidas seguidas", description = "Medidas seguidas (cada 10 ticks) dirigiéndose al jugador para considerar que lo persigue.", min = 1.0, max = 20.0)
	public int pursuitRequiredSamples = 3;
	@Setting(category = "Combate", label = "Usar curación", description = "Usar objetos de curación del hotbar al huir o recuperarse con poca vida.")
	public boolean useHealingItems = true;
	/** Vida (fracción) por debajo de la que se usa un objeto de curación. */
	@Setting(category = "Combate", label = "Vida para curarse", description = "Fracción de vida por debajo de la que se usa un objeto de curación.", min = 0, max = 1)
	public double healItemHealthRatio = 0.5;
	/** Prefijos de item_model de los objetos de curación, por orden de preferencia. */
	@Setting(category = "Combate", label = "Objetos de curación", description = "Prefijos de item_model, separados por comas, por orden de preferencia.")
	public String[] healItemPrefixes = {"consommables:crystal/crystal_red"};
	/** Huida: segundos sin recibir daño para considerar perdido el agro del mob. */
	@Setting(category = "Combate", label = "Segundos para perder agro", description = "Huida: segundos sin recibir daño para dar por perdido el agro.", min = 1, max = 120)
	public int aggroLossSeconds = 8;
	/** Huida: distancia mínima al mob para considerar perdido el agro. */
	@Setting(category = "Combate", label = "Distancia para perder agro", description = "Huida: distancia mínima al mob para dar por perdido el agro.", min = 2, max = 128)
	public double aggroSafeDistance = 16;
	/** Persecución: segundos sin golpear ni acercarse al mob para darlo por inalcanzable. */
	@Setting(category = "Combate", label = "Mob inalcanzable (s)", description = "Segundos sin golpear ni acercarse para dar un mob por inalcanzable.", min = 1, max = 600)
	public int unreachableTargetSeconds = 20;
	/** Segundos que se ignora un mob inalcanzable. */
	@Setting(category = "Combate", label = "Ignorar inalcanzable (s)", description = "Segundos que se ignora un mob inalcanzable.", min = 0, max = 3600)
	public int unreachableIgnoreSeconds = 120;
	/** Lanzar skills (teclas 1-9 en modo combate). */
	@Setting(category = "Skills", label = "Usar skills", description = "Lanzar skills (teclas 1-9 en modo combate).")
	public boolean useSkills = true;
	/** Ticks mínimos entre dos pulsaciones de teclas de skill (sólo para no pulsar dos en el mismo instante). */
	@Setting(category = "Skills", label = "Separación entre skills (ticks)", description = "Ticks mínimos entre dos pulsaciones de teclas de skill.", min = 1, max = 100, appliesOnRejoin = true)
	public int skillCastIntervalTicks = 4;
	/**
	 * Grupo de la recarga global del arma que envía el servidor tras cada golpe o skill (SAOWorld:
	 * saoworld:weapon_attack). Golpes y skills esperan a que acabe; sirve también para confirmar skills lanzadas.
	 */
	@Setting(category = "Skills", label = "Grupo de recarga del arma", description = "Grupo de la recarga global del arma que envía el servidor.")
	public String weaponCooldownGroup = "saoworld:weapon_attack";
	/** Ticks tras una pulsación rechazada (skill aún en recarga) antes de volver a probar. */
	@Setting(category = "Skills", label = "Reintento de skill (ticks)", description = "Ticks tras una pulsación rechazada antes de volver a probar.", min = 1, max = 200, appliesOnRejoin = true)
	public int skillRetryTicks = 4;
	/**
	 * Recarga fija de cada tecla en ticks (posición 0 = tecla 1). 0 = aprenderla sola observando los efectos de las
	 * skills; si una tecla no muestra efectos se usa {@link #skillDefaultCooldownTicks}.
	 */
	@Setting(category = "Skills", label = "Recarga fija por tecla", description = "9 valores en ticks separados por comas (tecla 1 a 9); 0 = aprenderla.", min = 0, max = 100000, listSize = 9, appliesOnRejoin = true)
	public int[] skillCooldownTicks = {0, 0, 0, 0, 0, 0, 0, 0, 0};
	/** Recarga supuesta de una tecla de la que no se puede confirmar el lanzamiento (y punto de partida al aprender). */
	@Setting(category = "Skills", label = "Recarga supuesta (ticks)", description = "Recarga de una tecla cuyo lanzamiento no se puede confirmar.", min = 1, max = 100000, appliesOnRejoin = true)
	public int skillDefaultCooldownTicks = 80;
	/** Slots del hotbar (0-8) que se pueden usar como skills en modo combate. */
	@Setting(category = "Skills", label = "Teclas de skill", description = "Slots del hotbar (1-9 en pantalla = 0-8 aquí) que se usan como skills, separados por comas.", min = 0, max = 8)
	public int[] skillSlots = {0, 1, 2, 3, 4, 5, 6, 7, 8};
	@Setting(category = "Combate", label = "Ataque básico", description = "Golpear con el arma además de usar skills.")
	public boolean basicAttack = true;
	/** Defenderse también cuando el bot está parado. */
	@Setting(category = "Combate", label = "Defenderse parado", description = "Defenderse también cuando el bot está parado.")
	public boolean autoDefendWhenIdle = false;
	/** Segundos sin recibir daño ni ver al atacante para dar la amenaza por terminada. */
	@Setting(category = "Combate", label = "Fin de amenaza (s)", description = "Segundos sin daño ni ver al atacante para dar la amenaza por terminada.", min = 1, max = 300)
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
