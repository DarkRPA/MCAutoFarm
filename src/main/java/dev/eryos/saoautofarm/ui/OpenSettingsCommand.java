package dev.eryos.saoautofarm.ui;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.context.CommandContext;
import dev.eryos.saoautofarm.Bot;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;

/** /saf ajustes: abre el menú de ajustes (en el próximo tick, cuando el chat ya se ha cerrado). */
public final class OpenSettingsCommand implements Command<FabricClientCommandSource> {
	@Override
	public int run(CommandContext<FabricClientCommandSource> context) {
		Bot.get().openSettingsNextTick = true;
		return 1;
	}
}
