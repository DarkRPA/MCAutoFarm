package dev.eryos.saoautofarm.mixin;

import dev.eryos.saoautofarm.Bot;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket;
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
}
