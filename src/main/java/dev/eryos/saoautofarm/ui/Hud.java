package dev.eryos.saoautofarm.ui;

import dev.eryos.saoautofarm.Bot;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Línea de estado del bot en la esquina superior izquierda. */
public final class Hud {
	private Hud() {
	}

	public static void render(GuiGraphicsExtractor g, DeltaTracker delta) {
		Bot bot = Bot.get();
		if (!bot.ready()) return;
		boolean active = bot.farm().active() || bot.combat().active();
		if (!active) return;
		Minecraft mc = Minecraft.getInstance();
		String plan = bot.farm().plan() != null ? bot.farm().plan().describe() + "  " + bot.farm().plan().progress(bot) : "";
		String l1 = "§b[AutoFarm]§r " + bot.status();
		int w = Math.max(mc.font.width(l1), mc.font.width(plan)) + 6;
		g.fill(2, 2, 2 + w, plan.isEmpty() ? 14 : 25, 0x80000000);
		g.text(mc.font, l1, 5, 4, 0xFFFFFFFF);
		if (!plan.isEmpty()) g.text(mc.font, plan, 5, 15, 0xFFAAAAAA);
	}
}
