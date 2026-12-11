package dev.eryos.saoautofarm.mixin;

import dev.eryos.saoautofarm.Bot;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import dev.eryos.saoautofarm.debug.ServerFeedbackLog;
import net.minecraft.network.protocol.game.ClientboundCooldownPacket;
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {
	/** TAIL: sólo se alcanza en el hilo principal (antes se re-encola desde el hilo de red). */
	@Inject(method = "handleDamageEvent", at = @At("TAIL"))
	private void saf$onDamage(ClientboundDamageEventPacket packet, CallbackInfo ci) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || mc.level == null || packet.entityId() != mc.player.getId()) return;
		Entity cause = mc.level.getEntity(packet.sourceCauseId());
		if (cause == null) cause = mc.level.getEntity(packet.sourceDirectId());
		Bot.get().onPlayerDamaged(cause);
	}

	@Inject(method = "setActionBarText", at = @At("TAIL"))
	private void saf$onActionBar(ClientboundSetActionBarTextPacket packet, CallbackInfo ci) {
		ServerFeedbackLog.add("barraAccion", packet.text().getString());
	}

	@Inject(method = "setTitleText", at = @At("TAIL"))
	private void saf$onTitle(ClientboundSetTitleTextPacket packet, CallbackInfo ci) {
		ServerFeedbackLog.add("titulo", packet.text().getString());
	}

	@Inject(method = "handleSetHeldSlot", at = @At("TAIL"))
	private void saf$onHeldSlot(ClientboundSetHeldSlotPacket packet, CallbackInfo ci) {
		ServerFeedbackLog.add("slotForzado", "el servidor selecciona el slot " + (packet.slot() + 1));
		Bot.get().onServerSelectedSlot(packet.slot());
	}

	/** Recargas de items: si el servidor las usa para las skills, se aprenden. */
	@Inject(method = "handleItemCooldown", at = @At("TAIL"))
	private void saf$onCooldown(ClientboundCooldownPacket packet, CallbackInfo ci) {
		ServerFeedbackLog.add("recarga", packet.cooldownGroup() + " " + packet.duration() + " ticks");
		Bot.get().onCooldownPacket(packet.cooldownGroup().toString(), packet.duration());
	}
}
