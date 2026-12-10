package dev.eryos.saoautofarm.ui;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import dev.eryos.saoautofarm.Bot;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.network.chat.Component;

/** /saf olvidardrops &lt;modelo&gt;: borra los drops aprendidos de un modelo de mob o recurso. */
public final class ForgetDropsCommand implements Command<FabricClientCommandSource> {
	@Override
	public int run(CommandContext<FabricClientCommandSource> context) {
		Bot bot = Bot.get();
		if (!bot.ready()) return 0;
		String model = StringArgumentType.getString(context, "modelo");
		boolean removed = bot.store().drops().forget(model);
		if (removed) bot.store().markDirty();
		String text = removed ? "Drops aprendidos de " + model + " borrados." : "No había drops aprendidos de " + model + ".";
		context.getSource().sendFeedback(Component.literal("§b[AutoFarm]§r " + text));
		return 1;
	}
}
