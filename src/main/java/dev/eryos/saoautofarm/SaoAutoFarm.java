package dev.eryos.saoautofarm;

import com.mojang.blaze3d.platform.InputConstants;
import dev.eryos.saoautofarm.debug.PathDebugHud;
import dev.eryos.saoautofarm.ui.Commands;
import dev.eryos.saoautofarm.ui.FarmScreen;
import dev.eryos.saoautofarm.ui.Hud;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionResult;

public class SaoAutoFarm implements ClientModInitializer {
	public static final String MOD_ID = "saoautofarm";

	public static KeyMapping openMenu;
	public static KeyMapping stopAll;

	@Override
	public void onInitializeClient() {
		Bot bot = Bot.get();
		KeyMapping.Category cat = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "main"));
		openMenu = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.saoautofarm.menu",
				InputConstants.Type.KEYBOARD, InputConstants.KEY_K, cat));
		stopAll = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.saoautofarm.stop",
				InputConstants.Type.KEYBOARD, InputConstants.KEY_END, cat));

		ClientTickEvents.START_CLIENT_TICK.register(bot::startTick);
		ClientTickEvents.END_CLIENT_TICK.register(mc -> {
			while (openMenu.consumeClick()) FarmScreen.open(mc);
			if (bot.openMenuNextTick && mc.gui.screen() == null) {
				bot.openMenuNextTick = false;
				FarmScreen.open(mc);
			}
			if (bot.openSettingsNextTick && mc.gui.screen() == null) {
				bot.openSettingsNextTick = false;
				mc.gui.setScreen(new dev.eryos.saoautofarm.ui.ConfigScreen(null));
			}
			while (stopAll.consumeClick()) bot.stopAll(mc);
			bot.endTick(mc);
		});
		ClientPlayConnectionEvents.JOIN.register((handler, sender, mc) -> bot.onJoin(mc));
		ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> bot.onLeave());
		ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> bot.onLeave());

		AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
			if (level.isClientSide() && player == Minecraft.getInstance().player) bot.onManualAttack(entity);
			return InteractionResult.PASS;
		});

		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(MOD_ID, "status"), Hud::render);
		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(MOD_ID, "path_debug"), PathDebugHud::render);
		ClientCommandRegistrationCallback.EVENT.register((d, ctx) -> Commands.register(d));
	}
}
