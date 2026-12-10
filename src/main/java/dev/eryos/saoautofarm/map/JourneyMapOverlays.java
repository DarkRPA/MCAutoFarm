package dev.eryos.saoautofarm.map;

import com.mojang.blaze3d.platform.NativeImage;
import dev.eryos.saoautofarm.Bot;
import dev.eryos.saoautofarm.SaoAutoFarm;
import dev.eryos.saoautofarm.catalog.CatalogEntry;
import dev.eryos.saoautofarm.catalog.EntityKind;
import dev.eryos.saoautofarm.detect.TrackedEntity;
import dev.eryos.saoautofarm.zones.Geo;
import dev.eryos.saoautofarm.zones.Zone;
import journeymap.api.v2.client.IClientAPI;
import journeymap.api.v2.client.display.Displayable;
import journeymap.api.v2.client.display.MarkerOverlay;
import journeymap.api.v2.client.display.PolygonOverlay;
import journeymap.api.v2.client.model.MapImage;
import journeymap.api.v2.client.model.MapPolygon;
import journeymap.api.v2.client.model.ShapeProperties;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Dibuja cada spot como un punto con los iconos de todos sus mobs/recursos (y opcionalmente su radio). */
final class JourneyMapOverlays implements MapBridge {
	private static final int ICON = 16;
	private final IClientAPI api;
	private final List<Displayable> zoneOverlays = new ArrayList<>();
	private final List<Displayable> liveOverlays = new ArrayList<>();
	private final Map<Integer, NativeImage> dots = new HashMap<>();

	JourneyMapOverlays(IClientAPI api) {
		this.api = api;
	}

	static int colorFor(String model) {
		int h = model.hashCode();
		float hue = ((h & 0xffff) / 65535f);
		return java.awt.Color.HSBtoRGB(hue, 0.75f, 0.95f) & 0xFFFFFF;
	}

	private static ResourceKey<Level> dimKey(String dim) {
		return ResourceKey.create(Registries.DIMENSION, Identifier.parse(dim));
	}

	@Override
	public void updateZones(String dimension, List<Zone> zones) {
		Minecraft.getInstance().execute(() -> {
			for (Displayable d : zoneOverlays) api.remove(d);
			zoneOverlays.clear();
			ResourceKey<Level> dim = dimKey(dimension);
			boolean radius = Bot.get().cfg.showSpotRadius;
			for (Zone z : zones) {
				int y = (int) Math.round(z.centerY);
				BlockPos center = new BlockPos((int) Math.round(z.x), y, (int) Math.round(z.z));
				int color = z.manual ? 0xFFFFFF : colorFor(z.dominantModel());

				if (radius || z.manual) {
					List<BlockPos> pts = new ArrayList<>();
					for (Geo.P p : Geo.circle(z.x, z.z, z.radius, 24)) pts.add(new BlockPos((int) Math.round(p.x()), y, (int) Math.round(p.z())));
					ShapeProperties shape = new ShapeProperties()
							.setFillColor(color).setFillOpacity(0.10f)
							.setStrokeColor(color).setStrokeOpacity(0.7f).setStrokeWidth(1.5f);
					PolygonOverlay poly = new PolygonOverlay(SaoAutoFarm.MOD_ID, dim, shape, new MapPolygon(pts));
					poly.setOverlayGroupName("Spots SAO");
					poly.setTitle(z.name + "\n" + describe(z));
					show(poly, zoneOverlays);
				}

				// punto del spot (con el color del mob dominante) + un icono por cada modelo, en fila encima
				MapImage dotImg = new MapImage(dot(color, 8));
				dotImg.centerAnchors();
				MarkerOverlay pin = new MarkerOverlay(SaoAutoFarm.MOD_ID, center, dotImg);
				pin.setDimension(dim);
				pin.setOverlayGroupName("Spots SAO");
				pin.setTitle(z.name + "\n" + describe(z));
				if (z.manual) pin.setLabel(z.name);
				show(pin, zoneOverlays);
				List<String> models = new ArrayList<>(z.models.keySet());
				int n = Math.min(models.size(), 6);
				for (int i = 0; i < n; i++) {
					MapImage img = icon(models.get(i));
					img.setDisplayWidth(ICON).setDisplayHeight(ICON);
					img.centerAnchors();
					img.setAnchorX(img.getAnchorX() + (i - (n - 1) / 2.0) * -img.getTextureWidth() * 1.1);
					img.setAnchorY(img.getAnchorY() + img.getTextureHeight() * 0.9); // encima del punto
					MarkerOverlay m = new MarkerOverlay(SaoAutoFarm.MOD_ID, center, img);
					m.setDimension(dim);
					m.setOverlayGroupName("Spots SAO");
					m.setTitle(Bot.get().catalog.displayName(models.get(i)) + " ×" + z.models.get(models.get(i)));
					show(m, zoneOverlays);
				}
			}
		});
	}

	private static String describe(Zone z) {
		StringBuilder sb = new StringBuilder();
		z.models.forEach((m, n) -> sb.append(Bot.get().catalog.displayName(m)).append(" ×").append(n).append('\n'));
		return sb.toString().trim();
	}

	private MapImage icon(String model) {
		CatalogEntry e = Bot.get().catalog.get(model);
		if (e != null && e.icon() != null) {
			Identifier tex = Identifier.tryParse(e.icon());
			if (tex != null && Minecraft.getInstance().getResourceManager().getResource(tex).isPresent()) {
				return new MapImage(tex, ICON, ICON);
			}
		}
		return new MapImage(dot(colorFor(model), 12)).setColor(0xFFFFFF);
	}

	private NativeImage dot(int rgb, int size) {
		return dots.computeIfAbsent(rgb * 31 + size, k -> {
			NativeImage img = new NativeImage(size, size, true);
			double r = size / 2.0;
			int argb = 0xFF000000 | rgb;
			for (int x = 0; x < size; x++)
				for (int y = 0; y < size; y++) {
					double d = Math.hypot(x + 0.5 - r, y + 0.5 - r);
					if (d <= r - 1) img.setPixel(x, y, argb);
					else if (d <= r) img.setPixel(x, y, 0xFF000000);
				}
			return img;
		});
	}

	@Override
	public void updateLive(String dimension, Collection<TrackedEntity> live) {
		var player = Minecraft.getInstance().player;
		if (player == null) return;
		List<TrackedEntity> copy = live.stream().filter(t -> t.distanceTo(player.position()) < 160).limit(300).toList();
		Minecraft.getInstance().execute(() -> {
			for (Displayable d : liveOverlays) api.remove(d);
			liveOverlays.clear();
			ResourceKey<Level> dim = dimKey(dimension);
			for (TrackedEntity t : copy) {
				int size = t.entry.kind() == EntityKind.NPC ? 6 : 5;
				int color = t.entry.kind() == EntityKind.NPC ? 0xFFFF55 : colorFor(t.model());
				MapImage img = new MapImage(dot(color, size));
				img.centerAnchors();
				MarkerOverlay m = new MarkerOverlay(SaoAutoFarm.MOD_ID, BlockPos.containing(t.pos), img);
				m.setDimension(dim);
				m.setOverlayGroupName("Entidades SAO");
				m.setTitle(t.entry.name());
				show(m, liveOverlays);
			}
		});
	}

	private void show(Displayable d, List<Displayable> list) {
		try {
			api.show(d);
			list.add(d);
		} catch (Throwable ignored) {
		}
	}
}
