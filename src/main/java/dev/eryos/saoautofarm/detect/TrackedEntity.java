package dev.eryos.saoautofarm.detect;

import dev.eryos.saoautofarm.catalog.CatalogEntry;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** Un mob/recurso/NPC de ModelEngine: un grupo de item_display (huesos) + su entidad de hitbox si existe. */
public final class TrackedEntity {
	public final String key;
	public final CatalogEntry entry;
	public final List<Display.ItemDisplay> bones = new ArrayList<>();
	/** Entidad atacable (base del modelo o Interaction). Puede ser null. */
	public Entity hitbox;
	public Vec3 pos;
	/** Centro visual del modelo (media de los huesos). */
	public Vec3 center;
	/** Caja que envuelve los huesos. */
	public AABB bonesBox;
	/**
	 * Huella visual: huesos visibles del modelo. Cambia cuando el recurso se agota (p.ej. árbol talado → tocón),
	 * lo que permite aprender qué aspecto tiene un recurso agotado.
	 */
	public String fingerprint = "";
	public long firstSeenTick;
	public long lastSeenTick;

	public TrackedEntity(String key, CatalogEntry entry) {
		this.key = key;
		this.entry = entry;
	}

	public String model() {
		return entry.model();
	}

	public boolean alive() {
		if (hitbox != null) {
			if (hitbox.isRemoved()) return false;
			return !(hitbox instanceof LivingEntity le) || !le.isDeadOrDying();
		}
		for (Display.ItemDisplay b : bones) if (!b.isRemoved()) return true;
		return false;
	}

	/**
	 * ¿La hitbox es seleccionable con la mira? En SAOWorld los modelos van montados en un area_effect_cloud
	 * (no seleccionable): ModelEngine calcula el golpe en el servidor al hacer el gesto de atacar mirando al modelo.
	 */
	public boolean pickableHitbox() {
		return hitbox != null && hitbox.isPickable();
	}

	/** Punto al que apuntar para golpear. */
	public Vec3 aimPoint() {
		if (pickableHitbox() && !hitbox.isRemoved()) return hitbox.getBoundingBox().getCenter();
		if (center != null) return new Vec3(center.x, Math.max(center.y, pos.y + 0.6), center.z);
		return pos.add(0, 0.8, 0);
	}

	/** Caja con la que se comprueba si el jugador está mirando a la entidad. */
	public AABB box() {
		if (pickableHitbox()) return hitbox.getBoundingBox();
		if (bonesBox != null) return bonesBox.inflate(0.6);
		return new AABB(pos.x - 0.5, pos.y, pos.z - 0.5, pos.x + 0.5, pos.y + 1.5, pos.z + 0.5);
	}

	/** ¿El rayo de la mirada (desde, hasta) cruza la entidad? */
	public boolean hitByRay(Vec3 from, Vec3 to) {
		return box().contains(from) || box().clip(from, to).isPresent();
	}

	/** Vida 0..1 si la base es LivingEntity, si no -1. */
	public float health() {
		if (hitbox instanceof LivingEntity le && le.getMaxHealth() > 0) return le.getHealth() / le.getMaxHealth();
		return -1;
	}

	public double distanceTo(Vec3 p) {
		return pos.distanceTo(p);
	}

	/**
	 * Distancia de alcance, como la mide vanilla: desde los ojos del jugador hasta el punto más cercano de la caja de
	 * la entidad. {@link #distanceTo} mide hasta el ancla del modelo, que puede estar 1,5 bloques por encima del suelo
	 * del mob: con el mob medio bloque más alto (sobre nieve) daba 2,9 &gt; alcance aunque la hitbox estuviera a 1,7
	 * y el bot se quedaba pidiendo acercarse sin golpear (dump 11-12 15:50).
	 * @param eye Posición de los ojos del jugador
	 */
	public double reachDistance(Vec3 eye) {
		AABB bounds = box();
		double closestX = Math.max(bounds.minX, Math.min(eye.x, bounds.maxX));
		double closestY = Math.max(bounds.minY, Math.min(eye.y, bounds.maxY));
		double closestZ = Math.max(bounds.minZ, Math.min(eye.z, bounds.maxZ));
		return eye.distanceTo(new Vec3(closestX, closestY, closestZ));
	}
}
