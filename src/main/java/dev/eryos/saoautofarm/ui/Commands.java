package dev.eryos.saoautofarm.ui;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import dev.eryos.saoautofarm.Bot;
import dev.eryos.saoautofarm.detect.EntityScanner;
import dev.eryos.saoautofarm.detect.TrackedEntity;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.TreeMap;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal;

/**
 * /saf dump | pathdebug | verpath | stop | menu | spot crear "&lt;nombre&gt;" [radio] | ir &lt;x&gt; &lt;z&gt; | olvidar [modelo]
 * | olvidardrops &lt;modelo&gt;
 */
public final class Commands {
	private Commands() {
	}

	public static void register(CommandDispatcher<FabricClientCommandSource> d) {
		d.register(literal("saf")
				.then(literal("dump").executes(c -> dump(c.getSource())))
				.then(literal("pathdebug").executes(new dev.eryos.saoautofarm.debug.PathDebugCommand()))
				.then(literal("verpath").executes(new dev.eryos.saoautofarm.debug.PathViewCommand()))
				.then(literal("estimacion").executes(new FightEstimationCommand()))
				.then(literal("ajustes").executes(new OpenSettingsCommand()))
				.then(literal("stop").executes(c -> {
					Bot.get().stopAll(Minecraft.getInstance());
					return msg(c.getSource(), "Detenido.");
				}))
				.then(literal("menu").executes(c -> {
					Bot.get().openMenuNextTick = true; // el chat se cierra tras el comando
					return 1;
				}))
				.then(literal("spot").then(literal("crear")
						.then(argument("nombre", StringArgumentType.string())
								.executes(c -> createZone(c.getSource(), StringArgumentType.getString(c, "nombre"), 16))
								.then(argument("radio", IntegerArgumentType.integer(2, 256))
										.executes(c -> createZone(c.getSource(), StringArgumentType.getString(c, "nombre"),
												IntegerArgumentType.getInteger(c, "radio")))))))
				.then(literal("ir").then(argument("x", IntegerArgumentType.integer()).then(argument("z", IntegerArgumentType.integer())
						.executes(c -> {
							Bot bot = Bot.get();
							if (!bot.ready()) return 0;
							var p = c.getSource().getPlayer();
							bot.farm().goTo(new Vec3(IntegerArgumentType.getInteger(c, "x") + 0.5, p.getY(),
									IntegerArgumentType.getInteger(c, "z") + 0.5), Minecraft.getInstance());
							return msg(c.getSource(), "En camino.");
						}))))
				.then(literal("olvidardrops")
						.then(argument("modelo", StringArgumentType.word()).executes(new ForgetDropsCommand())))
				.then(literal("olvidar")
						.executes(c -> forget(c.getSource(), null))
						.then(argument("modelo", StringArgumentType.word()).executes(c ->
								forget(c.getSource(), StringArgumentType.getString(c, "modelo"))))));
	}

	private static int msg(FabricClientCommandSource src, String s) {
		src.sendFeedback(Component.literal("§b[AutoFarm]§r " + s));
		return 1;
	}

	private static int createZone(FabricClientCommandSource src, String name, int radius) {
		Bot bot = Bot.get();
		if (!bot.ready()) return 0;
		var p = src.getPlayer();
		bot.store().addManual(bot.dimension(), name, p.getX(), p.getY(), p.getZ(), radius);
		bot.refreshMap();
		return msg(src, "Spot manual '" + name + "' creado aquí (radio " + radius + ").");
	}

	private static int forget(FabricClientCommandSource src, String model) {
		Bot bot = Bot.get();
		if (!bot.ready()) return 0;
		bot.store().clearSightings(bot.dimension(), model);
		bot.refreshMap();
		return msg(src, "Avistamientos borrados" + (model != null ? " de " + model : "") + " en " + bot.dimension());
	}

	/**
	 * Diagnóstico: modelos ModelEngine cercanos, cómo se agrupan, qué hitbox se ha asociado, todas las entidades
	 * no-display cercanas y el hotbar. Se muestra un resumen en el chat y el informe completo se guarda en
	 * config/saoautofarm/dump.txt y se copia al portapapeles.
	 */
	private static int dump(FabricClientCommandSource src) {
		Minecraft mc = Minecraft.getInstance();
		var p = src.getPlayer();
		Bot bot = Bot.get();
		StringBuilder out = new StringBuilder();
		out.append("SAO AutoFarm dump ").append(java.time.LocalDateTime.now()).append('\n');
		out.append("dim=").append(mc.level.dimension().identifier()).append(" pos=")
				.append(String.format("%.1f %.1f %.1f", p.getX(), p.getY(), p.getZ())).append('\n');

		TreeMap<String, Integer> raw = new TreeMap<>();
		TreeMap<String, Integer> unknown = new TreeMap<>();
		for (Entity e : mc.level.entitiesForRendering()) {
			if (e instanceof Display.ItemDisplay d && e.distanceTo(p) < 48) {
				String m = EntityScanner.modelOf(d);
				if (m == null) continue;
				raw.merge(m, 1, Integer::sum);
				if (bot.catalog.get(m) == null) unknown.merge(m, 1, Integer::sum);
			}
		}
		out.append("\n== Huesos ModelEngine (<48m): ").append(raw).append('\n');
		if (!unknown.isEmpty()) out.append("Modelos que NO están en el catálogo: ").append(unknown).append('\n');
		msg(src, "Huesos ModelEngine (<48m): " + raw.size() + " modelos distintos");

		out.append("\n== Entidades agrupadas\n");
		int n = 0;
		for (TrackedEntity t : bot.scanner.all()) {
			if (t.distanceTo(p.position()) > 48) continue;
			n++;
			Display.ItemDisplay b0 = t.bones.isEmpty() ? null : t.bones.getFirst();
			String hb = t.hitbox == null ? "SIN HITBOX" : describe(t.hitbox, mc);
			out.append(String.format("%s [%s%s] pos=%.1f,%.1f,%.1f dist=%.1f huesos=%d vehiculoHueso=%s hitbox=%s vida=%s%n",
					t.model(), t.entry.kind(), t.decorative ? " DECORATIVO" : "", t.pos.x, t.pos.y, t.pos.z, t.distanceTo(p.position()), t.bones.size(),
					b0 == null || b0.getVehicle() == null ? "-" : describe(b0.getVehicle(), mc), hb,
					t.health() < 0 ? "?" : Math.round(t.health() * 100) + "%"));
		}
		msg(src, n + " entidades agrupadas (<48m)");

		out.append("\n== Otras entidades (no display) <16m\n");
		for (Entity e : mc.level.entitiesForRendering()) {
			if (e instanceof Display || e == p || e.distanceTo(p) > 16) continue;
			out.append(describe(e, mc)).append(String.format(" pos=%.1f,%.1f,%.1f bbox=%.2fx%.2f pasajeros=%d%n",
					e.getX(), e.getY(), e.getZ(), e.getBbWidth(), e.getBbHeight(), e.getPassengers().size()));
		}

		out.append("\n== Hotbar (seleccionado=").append(p.getInventory().getSelectedSlot()).append(")\n");
		for (int i = 0; i < 9; i++) {
			var st = p.getInventory().getItem(i);
			out.append(i).append(": ").append(st.isEmpty() ? "-" : dev.eryos.saoautofarm.util.Items2.key(st) + " \"" + st.getHoverName().getString() + "\""
					+ (p.getCooldowns().isOnCooldown(st) ? " (cooldown)" : "")).append('\n');
		}
		if (bot.ready()) {
			out.append("\n== Perfiles de mobs aprendidos\n");
			for (var entry : bot.combat().threats().knowledge().all().entrySet()) {
				var profile = entry.getValue();
				out.append(String.format(java.util.Locale.ROOT,
						"%s: daño/golpe=%.1f (%d golpes) cadencia=%.0f ticks alcance=%.1f velocidad=%.2f b/t tiempoMatar=%.0f ticks (%d muertes)%n",
						entry.getKey(), profile.damagePerHit, profile.hitsReceived, profile.attackIntervalTicks, profile.attackRange,
						profile.moveSpeed, profile.ticksToKill, profile.kills));
			}
			var estimate = bot.combat().lastEstimate();
			if (estimate != null) out.append("estimacionPelea=").append(estimate).append('\n');
		}
		if (bot.ready()) out.append(bot.combat().skills().describe()).append(' ')
				.append(bot.combat().describeNoDamage()).append('\n');
		out.append("\n== Respuestas del servidor (barra de acción, títulos, slots, recargas)\n");
		for (String entry : dev.eryos.saoautofarm.debug.ServerFeedbackLog.entries()) out.append(entry).append('\n');
		java.util.List<String> cooldownLines = new java.util.ArrayList<>();
		for (int slot = 0; slot < 9; slot++) {
			var stack = mc.player.getInventory().getItem(slot);
			if (!stack.isEmpty() && mc.player.getCooldowns().isOnCooldown(stack)) {
				cooldownLines.add((slot + 1) + "=" + Math.round(mc.player.getCooldowns().getCooldownPercent(stack, 0f) * 100) + "%");
			}
		}
		out.append("\n== Skills en el HUD (BetterHud)\n").append(dev.eryos.saoautofarm.debug.BetterHudSkillBar.describe(
				dev.eryos.saoautofarm.debug.BetterHudSkillBar.read(mc))).append('\n');
		out.append("\n== Barras de jefe (HUD del servidor)\n").append(dev.eryos.saoautofarm.debug.BossBarDump.describe(mc));
		out.append("recargasHotbar=").append(cooldownLines).append('\n');
		out.append("skillsEnHotbar=").append(dev.eryos.saoautofarm.control.Actions.hotbarShowsSkills(mc)).append('\n');
		if (bot.ready()) out.append("modoCombateSegunBot=").append(bot.combat().inCombatMode(mc)).append('\n');
		// pistas para detectar el modo combate: componentes del item en mano, mano secundaria y efectos
		String held = p.getMainHandItem().getComponents().toString();
		out.append("itemEnMano=").append(held).append('\n'); // completo: los datos del plugin de items están al final
		out.append("manoSecundaria=").append(p.getOffhandItem().isEmpty() ? "-" : dev.eryos.saoautofarm.util.Items2.key(p.getOffhandItem())).append('\n');
		StringBuilder effects = new StringBuilder();
		for (var effect : p.getActiveEffects()) effects.append(effect.getEffect().getRegisteredName()).append(' ');
		out.append("efectos=").append(effects.isEmpty() ? "-" : effects.toString().trim()).append('\n');
		out.append("apuntando=").append(mc.crosshairPickEntity == null ? "-" : describe(mc.crosshairPickEntity, mc)).append('\n');
		if (bot.ready()) {
			out.append("avistamientos=").append(bot.store().sightingCount(bot.dimension())).append(" zonas=").append(bot.zones().size()).append('\n');
		}

		java.nio.file.Path file = bot.configDir.resolve("dump.txt");
		try {
			java.nio.file.Files.createDirectories(file.getParent());
			java.nio.file.Files.writeString(file, out.toString());
		} catch (java.io.IOException ignored) {
		}
		mc.keyboardHandler.setClipboard(out.toString());
		return msg(src, "Informe completo copiado al portapapeles y guardado en " + file.toAbsolutePath());
	}

	private static String describe(Entity e, Minecraft mc) {
		return e.getType().toShortString() + "#" + e.getId() + (e.isInvisible() ? " invisible" : "")
				+ (e.hasCustomName() ? " nombre=\"" + e.getCustomName().getString() + "\"" : "")
				+ (e == mc.crosshairPickEntity ? " (APUNTADO)" : "");
	}
}
