package dev.eryos.saoautofarm.ui;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.context.CommandContext;
import dev.eryos.saoautofarm.Bot;
import dev.eryos.saoautofarm.config.ModConfig;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.network.chat.Component;

/**
 * /saf estimacion: activa o desactiva la estimación de peleas ({@link ModConfig#preventiveRetreat}). Desactivada, el
 * bot no evita peleas que prevé perder ni huye de forma preventiva; sólo huye al bajar de la vida de reserva
 * ({@link ModConfig#retreatHealthRatio}). El cambio se guarda en config.json.
 */
public final class FightEstimationCommand implements Command<FabricClientCommandSource> {
	private static final String CONFIG_FILE_NAME = "config.json";

	@Override
	public int run(CommandContext<FabricClientCommandSource> context) {
		Bot bot = Bot.get();
		bot.cfg.preventiveRetreat = !bot.cfg.preventiveRetreat;
		bot.cfg.save(bot.configDir.resolve(CONFIG_FILE_NAME));
		String text = bot.cfg.preventiveRetreat
				? "Estimación de peleas activada: se evitan las peleas que se prevé perder y se huye antes de tiempo."
				: "Estimación de peleas desactivada: se pelea con todo y sólo se huye al bajar del "
				+ Math.round(bot.cfg.retreatHealthRatio * 100) + "% de vida.";
		context.getSource().sendFeedback(Component.literal("§b[AutoFarm]§r " + text));
		return 1;
	}
}
