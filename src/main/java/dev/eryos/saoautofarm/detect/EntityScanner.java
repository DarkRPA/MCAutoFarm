package dev.eryos.saoautofarm.detect;

import dev.eryos.saoautofarm.catalog.CatalogEntry;
import dev.eryos.saoautofarm.catalog.EntityCatalog;
import dev.eryos.saoautofarm.catalog.EntityKind;
import dev.eryos.saoautofarm.mixin.ItemDisplayAccessor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.Interaction;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Agrupa los item_display de ModelEngine (item_model = "modelengine:&lt;modelo&gt;/&lt;hueso&gt;") en entidades lógicas.
 * Agrupación: por vehículo raíz si los huesos van montados; si no, por cercanía (mismo modelo, &lt; 3 bloques).
 */
public final class EntityScanner {
	public static final String NAMESPACE = "modelengine";
	private static final double GROUP_DIST = 3.0;

	private final EntityCatalog catalog;
	private final Map<String, TrackedEntity> tracked = new LinkedHashMap<>();
	/** Entidades que no recibieron daño al atacarlas: decorado aunque no haya un NPC al lado. */
	private final java.util.Set<String> confirmedDecorative = new java.util.HashSet<>();
	private long tick;

	public EntityScanner(EntityCatalog catalog) {
		this.catalog = catalog;
	}

	public EntityCatalog catalog() {
		return catalog;
	}

	public static String modelOf(Display.ItemDisplay d) {
		ItemStack st = ((ItemDisplayAccessor) d).saf$getItemStack();
		if (st == null || st.isEmpty()) return null;
		Identifier id = st.get(DataComponents.ITEM_MODEL);
		if (id == null || !NAMESPACE.equals(id.getNamespace())) return null;
		String p = id.getPath();
		int slash = p.indexOf('/');
		return slash > 0 ? p.substring(0, slash) : p;
	}

	private static boolean hitboxCandidate(Entity e) {
		return !(e instanceof Display) && !(e instanceof Player) && !(e instanceof ItemEntity) && !(e instanceof ExperienceOrb);
	}

	/**
	 * Escanea las entidades del mundo y agrupa los modelos.
	 * @param decorativeNpcRadius Radio alrededor de los NPC en el que los mobs se marcan como decorativos (0 = nunca)
	 */
	public void scan(ClientLevel level, long gameTick, double decorativeNpcRadius) {
		tick = gameTick;
		List<Entity> candidates = new ArrayList<>();
		Map<String, List<Display.ItemDisplay>> byRoot = new LinkedHashMap<>();
		List<Map.Entry<String, Display.ItemDisplay>> loose = new ArrayList<>();

		for (Entity e : level.entitiesForRendering()) {
			if (e instanceof Display.ItemDisplay d) {
				String model = modelOf(d);
				if (model == null) continue;
				CatalogEntry ce = catalog.get(model);
				if (ce == null || ce.kind() == EntityKind.IGNORE) continue;
				Entity root = d.getRootVehicle();
				if (root != d) byRoot.computeIfAbsent(model + "#" + root.getId(), k -> new ArrayList<>()).add(d);
				else loose.add(Map.entry(model, d));
			} else if (hitboxCandidate(e)) {
				candidates.add(e);
			}
		}

		Map<String, TrackedEntity> seen = new HashMap<>();
		for (Map.Entry<String, List<Display.ItemDisplay>> g : byRoot.entrySet()) {
			Display.ItemDisplay first = g.getValue().getFirst();
			Entity root = first.getRootVehicle();
			TrackedEntity t = upsert(seen, g.getKey(), modelOf(first), g.getValue());
			// SAOWorld: huesos montados en un area_effect_cloud; la hitbox real es una entidad Interaction en el mismo
			// sitio. Preferimos esa; si no hay, el vehículo raíz (si no es un display).
			Entity inter = nearestInteraction(candidates, t.pos);
			t.hitbox = inter != null ? inter : (root instanceof Display) ? nearestHitbox(candidates, t.pos) : root;
		}

		// huesos sueltos: agrupar por cercanía
		List<List<Display.ItemDisplay>> groups = new ArrayList<>();
		List<String> groupModels = new ArrayList<>();
		for (Map.Entry<String, Display.ItemDisplay> e : loose) {
			int found = -1;
			for (int i = 0; i < groups.size(); i++) {
				if (groupModels.get(i).equals(e.getKey())
						&& groups.get(i).getFirst().position().distanceTo(e.getValue().position()) < GROUP_DIST) {
					found = i;
					break;
				}
			}
			if (found < 0) {
				groups.add(new ArrayList<>());
				groupModels.add(e.getKey());
				found = groups.size() - 1;
			}
			groups.get(found).add(e.getValue());
		}
		for (int i = 0; i < groups.size(); i++) {
			List<Display.ItemDisplay> bones = groups.get(i);
			int minId = bones.stream().mapToInt(Entity::getId).min().orElse(0);
			TrackedEntity t = upsert(seen, groupModels.get(i) + "#d" + minId, groupModels.get(i), bones);
			t.hitbox = nearestHitbox(candidates, t.pos);
		}

		tracked.clear();
		tracked.putAll(seen);
		markDecorativeMobs(candidates, decorativeNpcRadius);
	}

	/** Marca los mobs que están junto a un NPC (entidad mannequin o modelo de NPC). */
	private void markDecorativeMobs(List<Entity> candidates, double decorativeNpcRadius) {
		List<DecorativeMobRule.NpcPosition> npcs = new ArrayList<>();
		for (Entity candidate : candidates) {
			if (candidate instanceof Mannequin) {
				npcs.add(new DecorativeMobRule.NpcPosition(candidate.getX(), candidate.getY(), candidate.getZ()));
			}
		}
		for (TrackedEntity entity : tracked.values()) {
			if (entity.entry.kind() == EntityKind.NPC) {
				npcs.add(new DecorativeMobRule.NpcPosition(entity.pos.x, entity.box().minY, entity.pos.z));
			}
		}
		for (TrackedEntity entity : tracked.values()) {
			boolean isMob = entity.entry.kind() == EntityKind.MOB;
			entity.decorative = isMob && confirmedDecorative.contains(entity.key);
			if (entity.decorative) continue;
			entity.decorative = isMob && DecorativeMobRule.isNextToAnNpc(entity.pos.x, entity.box().minY,
					entity.pos.z, npcs, decorativeNpcRadius);
		}
	}

	private TrackedEntity upsert(Map<String, TrackedEntity> seen, String key, String model, List<Display.ItemDisplay> bones) {
		TrackedEntity prev = tracked.get(key);
		TrackedEntity t = prev != null ? prev : new TrackedEntity(key, catalog.get(model));
		if (prev == null) t.firstSeenTick = tick;
		t.lastSeenTick = tick;
		t.bones.clear();
		t.bones.addAll(bones);
		double x = 0, y = Double.MAX_VALUE, z = 0, ySum = 0;
		for (Display.ItemDisplay b : bones) {
			x += b.getX();
			z += b.getZ();
			y = Math.min(y, b.getY());
			ySum += b.getY();
		}
		t.pos = new Vec3(x / bones.size(), y, z / bones.size());
		t.center = new Vec3(t.pos.x, ySum / bones.size(), t.pos.z);
		AABB box = null;
		java.util.TreeSet<String> fp = new java.util.TreeSet<>();
		for (Display.ItemDisplay b : bones) {
			AABB bb = new AABB(b.getX() - 0.3, b.getY(), b.getZ() - 0.3, b.getX() + 0.3, b.getY() + 0.6, b.getZ() + 0.3);
			box = box == null ? bb : box.minmax(bb);
			ItemStack st = ((ItemDisplayAccessor) b).saf$getItemStack();
			Identifier id = st.get(DataComponents.ITEM_MODEL);
			if (id != null) fp.add(id.getPath() + (st.has(DataComponents.CUSTOM_MODEL_DATA) ? "*" + st.get(DataComponents.CUSTOM_MODEL_DATA).hashCode() : ""));
		}
		t.bonesBox = box;
		t.fingerprint = String.join(",", fp);
		seen.put(key, t);
		return t;
	}

	/**
	 * ¿La altura del ancla del modelo cae dentro de la hitbox (con 2 bloques de margen)? Los modelos grandes tienen el
	 * ancla muy por encima de la base: el sapin_maudit la tiene 6 bloques más arriba de su hitbox de 12,5 de alto.
	 */
	private static boolean withinHeightOf(Entity hitbox, double anchorY) {
		double margin = 2;
		return anchorY >= hitbox.getY() - margin && anchorY <= hitbox.getY() + hitbox.getBbHeight() + margin;
	}

	private static Entity nearestInteraction(List<Entity> candidates, Vec3 pos) {
		Entity best = null;
		double bestD = 1.5 * 1.5;
		for (Entity c : candidates) {
			if (!(c instanceof Interaction) || !withinHeightOf(c, pos.y)) continue;
			double dx = c.getX() - pos.x, dz = c.getZ() - pos.z, d = dx * dx + dz * dz;
			if (d < bestD) {
				bestD = d;
				best = c;
			}
		}
		return best;
	}

	/** Entidad rastreada a la que mira el jugador (rayo de la mirada contra las cajas de los modelos). */
	public TrackedEntity lookedAt(Vec3 eye, Vec3 look, double range) {
		Vec3 to = eye.add(look.scale(range));
		TrackedEntity best = null;
		double bd = range + 2;
		for (TrackedEntity t : tracked.values()) {
			double d = t.center != null ? t.center.distanceTo(eye) : t.pos.distanceTo(eye);
			if (d < bd && t.alive() && t.hitByRay(eye, to)) {
				bd = d;
				best = t;
			}
		}
		return best;
	}

	private static Entity nearestHitbox(List<Entity> candidates, Vec3 pos) {
		Entity best = null;
		double bestD = 2.5 * 2.5;
		for (Entity c : candidates) {
			if (Math.abs(c.getY() - pos.y) > 3) continue;
			double dx = c.getX() - pos.x, dz = c.getZ() - pos.z;
			double d = dx * dx + dz * dz;
			// preferimos Interaction (hitbox explícita de ModelEngine) y entidades invisibles
			if (c instanceof Interaction) d *= 0.5;
			else if (c.isInvisible()) d *= 0.75;
			if (d < bestD) {
				bestD = d;
				best = c;
			}
		}
		return best;
	}

	/** Marca una entidad como decorado para el resto de la sesión (no recibe daño). */
	public void markDecorative(TrackedEntity entity) {
		confirmedDecorative.add(entity.key);
		entity.decorative = true;
	}

	public Collection<TrackedEntity> all() {
		return tracked.values();
	}

	public TrackedEntity byHitbox(Entity e) {
		if (e == null) return null;
		for (TrackedEntity t : tracked.values()) if (t.hitbox == e) return t;
		return null;
	}

	public TrackedEntity nearest(Vec3 p, EntityKind kind, double maxDist) {
		TrackedEntity best = null;
		double bd = maxDist;
		for (TrackedEntity t : tracked.values()) {
			if (t.entry.kind() != kind || !t.alive() || t.decorative) continue;
			double d = t.distanceTo(p);
			if (d < bd) {
				bd = d;
				best = t;
			}
		}
		return best;
	}
}
