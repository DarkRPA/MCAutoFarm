package dev.eryos.saoautofarm.debug;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.context.CommandContext;
import dev.eryos.saoautofarm.Bot;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.io.IOException;

/**
 * /saf pathdebug: exporta el estado del pathfinding y el mundo alrededor a
 * config/saoautofarm/pathdebug/pathdebug-&lt;fecha&gt;.json y copia la ruta del fichero al portapapeles.
 */
public final class PathDebugCommand implements Command<FabricClientCommandSource> {
	@Override
	public int run(CommandContext<FabricClientCommandSource> context) {
		Minecraft mc = Minecraft.getInstance();
		Bot bot = Bot.get();
		FabricClientCommandSource source = context.getSource();
		if (mc.player == null || mc.level == null) return 0;
		try {
			java.nio.file.Path file = PathDebugExporter.export(mc, bot.path, bot.configDir.resolve("pathdebug"));
			mc.keyboardHandler.setClipboard(file.toAbsolutePath().toString());
			source.sendFeedback(Component.literal("§b[AutoFarm]§r Depuración de camino exportada (ruta copiada al portapapeles): §7"
					+ file.toAbsolutePath()));
			return 1;
		} catch (IOException | RuntimeException e) {
			source.sendError(Component.literal("[AutoFarm] No se pudo exportar: " + e));
			return 0;
		}
	}
}
