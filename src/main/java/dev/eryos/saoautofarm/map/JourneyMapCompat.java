package dev.eryos.saoautofarm.map;

import dev.eryos.saoautofarm.Bot;
import dev.eryos.saoautofarm.SaoAutoFarm;
import journeymap.api.v2.client.IClientAPI;
import journeymap.api.v2.client.IClientPlugin;
import journeymap.api.v2.client.event.PopupMenuEvent;
import journeymap.api.v2.common.JourneyMapPlugin;
import journeymap.api.v2.common.event.FullscreenEventRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

/** Plugin de JourneyMap (entrypoint "journeymap" en fabric.mod.json). Sólo se carga si JourneyMap está instalado. */
@JourneyMapPlugin(apiVersion = "2.0.0")
public final class JourneyMapCompat implements IClientPlugin {
	@Override
	public void initialize(IClientAPI api) {
		Bot.get().setMap(new JourneyMapOverlays(api));
		FullscreenEventRegistry.FULLSCREEN_POPUP_MENU_EVENT.subscribe(SaoAutoFarm.MOD_ID, this::onPopup);
	}

	private void onPopup(PopupMenuEvent.FullscreenPopupMenuEvent event) {
		var menu = event.getPopupMenu().createSubItemList("SAO AutoFarm");
		menu.addMenuItem("Crear spot aquí (radio 16)", pos -> {
			Bot bot = Bot.get();
			if (!bot.ready()) return;
			String name = "Spot " + pos.getX() + "," + pos.getZ();
			bot.store().addManual(bot.dimension(), name, pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 16);
			bot.refreshMap();
			msg("Spot '" + name + "' creado (renómbralo/bórralo desde el menú K).");
		});
		menu.addMenuItem("Ir aquí (pathfinding)", pos -> {
			Minecraft mc = Minecraft.getInstance();
			if (Bot.get().ready()) Bot.get().farm().goTo(new Vec3(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5), mc);
		});
	}

	private static void msg(String s) {
		var p = Minecraft.getInstance().player;
		if (p != null) p.sendSystemMessage(Component.literal("§b[AutoFarm]§r " + s));
	}

	@Override
	public String getModId() {
		return SaoAutoFarm.MOD_ID;
	}
}
