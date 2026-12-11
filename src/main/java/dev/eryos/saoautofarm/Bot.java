package dev.eryos.saoautofarm;

import dev.eryos.saoautofarm.catalog.EntityCatalog;
import dev.eryos.saoautofarm.catalog.EntityKind;
import dev.eryos.saoautofarm.combat.CombatController;
import dev.eryos.saoautofarm.config.ModConfig;
import dev.eryos.saoautofarm.control.InputController;
import dev.eryos.saoautofarm.detect.EntityScanner;
import dev.eryos.saoautofarm.detect.TrackedEntity;
import dev.eryos.saoautofarm.drops.DropLearner;
import dev.eryos.saoautofarm.drops.DropStats;
import dev.eryos.saoautofarm.farm.FarmController;
import dev.eryos.saoautofarm.farm.Harvester;
import dev.eryos.saoautofarm.farm.plan.PlanContext;
import dev.eryos.saoautofarm.map.MapBridge;
import dev.eryos.saoautofarm.path.PathExecutor;
import dev.eryos.saoautofarm.util.Items2;
import dev.eryos.saoautofarm.zones.Zone;
import dev.eryos.saoautofarm.zones.ZoneStore;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.world.entity.Entity;

import java.nio.file.Path;
import java.util.List;

/** Núcleo del mod: conecta escáner, zonas, mapa, movimiento, combate y farmeo. */
public final class Bot implements PlanContext {
	private static Bot instance;

	public final Path configDir = FabricLoader.getInstance().getConfigDir().resolve("saoautofarm");
	public final ModConfig cfg = ModConfig.load(configDir.resolve("config.json"));
	public final EntityCatalog catalog = EntityCatalog.load(serverPackCatalogFile(), configDir.resolve("catalog_overrides.json"));
	public final EntityScanner scanner = new EntityScanner(catalog);
	public final InputController input = new InputController();
	public final PathExecutor path = new PathExecutor(cfg, input);

	private ZoneStore store;
	private DropLearner learner;
	private CombatController combat;
	private Harvester harvester;
	private FarmController farm;
	private MapBridge map = MapBridge.NONE;

	private long tick;
	private String dimension = "";
	private int lastZonesVersion = -1;
	private String lastMapDim = "";
	public boolean openMenuNextTick;
	/** Abrir el menú de ajustes en el próximo tick (desde un comando: el chat se cierra después). */
	public boolean openSettingsNextTick;

	public static Bot get() {
		if (instance == null) instance = new Bot();
		return instance;
	}

	public void setMap(MapBridge map) {
		this.map = map;
		lastZonesVersion = -1;
	}

	/** Se llama al entrar a un servidor: cada servidor tiene sus propios datos. */
	/** Perfiles de combate aprendidos de cada tipo de mob (por servidor). */
	private dev.eryos.saoautofarm.combat.MobKnowledge mobs;
	/** Prioridad de las fuentes de cada item (por servidor). */
	private dev.eryos.saoautofarm.farm.plan.SourcePriorities priorities;

	public void onJoin(Minecraft mc) {
		ServerData sd = mc.getCurrentServer();
		String server = sd != null ? sd.ip : "singleplayer";
		server = server.toLowerCase().replaceAll("[^a-z0-9._-]", "_");
		store = new ZoneStore(configDir.resolve(server), cfg, catalog::displayName);
		learner = new DropLearner(store.drops(), store::markDirty);
		mobs = dev.eryos.saoautofarm.combat.MobKnowledge.load(configDir.resolve(server).resolve("mobs.json"));
		priorities = dev.eryos.saoautofarm.farm.plan.SourcePriorities.load(configDir.resolve(server).resolve("priorities.json"));
		combat = new CombatController(cfg, path, input, scanner, learner, new dev.eryos.saoautofarm.combat.ThreatAssessor(mobs, cfg));
		harvester = new Harvester(cfg, path, input, combat, learner);
		farm = new FarmController(cfg, scanner, path, combat, harvester);
		lastZonesVersion = -1;
	}

	public void onLeave() {
		if (store != null) store.saveIfNeeded();
		if (mobs != null) mobs.saveIfNeeded();
		stopAll(null);
		store = null;
	}

	public boolean ready() {
		return store != null;
	}

	// ------------------------------------------------------------------ tick

	public void startTick(Minecraft mc) {
		input.setActive(ready() && (farm.active() || combat.active()));
		input.apply(mc);
	}

	public void endTick(Minecraft mc) {
		if (!ready() || mc.player == null || mc.level == null) return;
		tick++;
		dev.eryos.saoautofarm.debug.ServerFeedbackLog.setTick(tick);
		dev.eryos.saoautofarm.debug.BetterHudSkillBar.logChanges(mc); // averiguar cómo muestra el HUD las recargas
		String dim = mc.level.dimension().identifier().toString();
		if (!dim.equals(dimension)) {
			// cambio de dimensión: los spots son otros
			if (!dimension.isEmpty() && farm.active()) {
				farm.stop(mc);
				combat.stop(mc);
				mc.player.sendSystemMessage(net.minecraft.network.chat.Component.literal(
						"§b[AutoFarm]§r Cambio de dimensión: plan detenido."));
			}
			dimension = dim;
			lastZonesVersion = -1;
		}

		if (tick % Math.max(1, cfg.scanIntervalTicks) == 0) {
			scanner.scan(mc.level, tick, cfg.decorativeNpcRadius);
			long now = System.currentTimeMillis();
			for (TrackedEntity t : scanner.all()) {
				if (t.farmable()) {
					store.sight(dim, t.model(), t.entry.kind().name(), t.pos.x, t.pos.y, t.pos.z, now);
				}
			}
			if (cfg.showLiveEntitiesOnMap) map.updateLive(dim, scanner.all());
		}

		// el jugador golpea (gesto de ataque) mirando un modelo: cuenta para aprender drops, aunque no haya entidad
		// seleccionable bajo la mira
		if (mc.player.isSwinging()) {
			TrackedEntity looked = scanner.lookedAt(mc.player.getEyePosition(), mc.player.getViewVector(1f), 5.5);
			if (looked != null) learner.onHit(looked, tick);
		}
		learner.tick(mc.player, tick);
		combat.tick(mc, tick);
		farm.tick(mc, tick, this);
		if (!farm.active() && !combat.active() && path.status() == PathExecutor.Status.MOVING) path.stop();
		dev.eryos.saoautofarm.debug.PathVisualizer.tick(mc, path);

		if (tick % 100 == 0) {
			List<Zone> zones = store.zones(dim);
			if (store.version() != lastZonesVersion || !dim.equals(lastMapDim)) {
				lastZonesVersion = store.version();
				lastMapDim = dim;
				map.updateZones(dim, zones);
			}
		}
		if (tick % 1200 == 0) {
			store.saveIfNeeded();
			mobs.saveIfNeeded();
		}
	}

	public void onPlayerDamaged(Entity cause) {
		Minecraft mc = Minecraft.getInstance();
		if (!ready() || mc.player == null) return;
		if (!farm.active() && !combat.active() && !cfg.autoDefendWhenIdle) return;
		if (cause != null && cause.getType() == mc.player.getType()) return; // PvP: ignorar
		combat.onDamaged(mc, cause);
	}

	/**
	 * Recarga de item recibida del servidor (la del arma limita golpes y skills y confirma las skills lanzadas).
	 * @param group Grupo de recarga
	 * @param durationTicks Duración en ticks (0 = fin de la recarga)
	 */
	public void onCooldownPacket(String group, int durationTicks) {
		if (ready()) combat.onCooldownPacket(Minecraft.getInstance(), group, durationTicks);
	}

	/** El servidor ha fijado el slot seleccionado del hotbar. */
	public void onServerSelectedSlot(int slot) {
		if (ready()) combat.onServerSelectedSlot(slot);
	}

	/** Golpe manual del jugador a una entidad: alimenta el aprendizaje de drops. */
	public void onManualAttack(Entity e) {
		if (!ready()) return;
		TrackedEntity t = scanner.byHitbox(e);
		if (t == null && e != null) t = scanner.nearest(e.position(), EntityKind.MOB, 2.5);
		if (t == null && e != null) t = scanner.nearest(e.position(), EntityKind.RESOURCE, 2.5);
		learner.onHit(t, tick);
	}

	public void stopAll(Minecraft mc) {
		if (farm != null) farm.stop(mc);
		if (combat != null) combat.stop(mc);
		path.stop();
		input.setActive(false);
	}

	// ------------------------------------------------------------------ PlanContext

	@Override
	public int inventoryCount(String itemKey) {
		var p = Minecraft.getInstance().player;
		return p == null ? 0 : Items2.counts(p).getOrDefault(itemKey, 0);
	}

	@Override
	public double[] playerPos() {
		var p = Minecraft.getInstance().player;
		return p == null ? null : new double[]{p.getX(), p.getZ()};
	}

	@Override
	public int sourcePriority(String itemKey, String model) {
		return priorities == null ? dev.eryos.saoautofarm.farm.plan.SourcePriorities.DEFAULT : priorities.priority(itemKey, model);
	}

	/** Prioridades de las fuentes de cada item (null si no se está en un servidor). */
	public dev.eryos.saoautofarm.farm.plan.SourcePriorities sourcePriorities() {
		return priorities;
	}

	/**
	 * Todas las fuentes conocidas de un item: las aprendidas (drops vistos) y las estimadas por el catálogo.
	 * @param itemKey Item
	 */
	public java.util.Set<String> knownSources(String itemKey) {
		java.util.Set<String> sources = new java.util.TreeSet<>(drops().modelsDropping(itemKey));
		sources.addAll(expectedSources(itemKey));
		return sources;
	}

	@Override
	public java.util.Set<String> expectedSources(String itemKey) {
		return catalog.expectedSources(itemKey);
	}

	@Override
	public DropStats drops() {
		return store.drops();
	}

	@Override
	public List<Zone> zones() {
		return store == null ? List.of() : store.zones(dimension);
	}

	// ------------------------------------------------------------------ accesores

	public ZoneStore store() {
		return store;
	}

	public FarmController farm() {
		return farm;
	}

	public CombatController combat() {
		return combat;
	}

	public String dimension() {
		return dimension;
	}

	public long tick() {
		return tick;
	}

	/** Catálogo generado del resource pack del servidor (config/saoautofarm/server_pack_catalog.json). */
	public Path serverPackCatalogFile() {
		return configDir.resolve("server_pack_catalog.json");
	}

	/**
	 * Vuelve a cargar el catálogo (tras regenerarlo del paquete del servidor) y redibuja el mapa.
	 * @return Modelos que no estaban en el catálogo anterior
	 */
	public int reloadCatalog() {
		EntityCatalog fresh = EntityCatalog.load(serverPackCatalogFile(), configDir.resolve("catalog_overrides.json"));
		int newModels = 0;
		for (dev.eryos.saoautofarm.catalog.CatalogEntry entry : fresh.all()) {
			if (catalog.get(entry.model()) == null) newModels++;
		}
		catalog.replaceContentsWith(fresh);
		if (ready()) refreshMap();
		return newModels;
	}

	public void refreshMap() {
		lastZonesVersion = -1;
	}

	public String status() {
		if (!ready()) return "";
		if (combat.active()) return combat.status();
		if (farm.active()) return farm.status();
		return "";
	}
}
