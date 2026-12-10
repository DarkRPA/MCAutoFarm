package dev.eryos.saoautofarm.control;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Simula el teclado del jugador (las mismas KeyMapping que usa vanilla), así el servidor ve input normal.
 * Se aplica al inicio de cada tick del cliente.
 */
public final class InputController {
	public boolean forward, back, left, right, jump, sprint, sneak;
	private boolean active;
	private boolean wasActive;

	public void reset() {
		forward = back = left = right = jump = sprint = sneak = false;
	}

	public void setActive(boolean active) {
		this.active = active;
		if (!active) reset();
	}

	public boolean isActive() {
		return active;
	}

	public void apply(Minecraft mc) {
		Options o = mc.options;
		if (active) {
			o.keyUp.setDown(forward);
			o.keyDown.setDown(back);
			o.keyLeft.setDown(left);
			o.keyRight.setDown(right);
			o.keyJump.setDown(jump);
			o.keySprint.setDown(sprint);
			o.keyShift.setDown(sneak);
			wasActive = true;
		} else if (wasActive) {
			KeyMapping.releaseAll();
			wasActive = false;
		}
	}

	// ---------------------------------------------------------------- rotación

	/** Gira la cámara hacia un punto, limitando la velocidad. Devuelve el error angular restante (grados). */
	public static float lookAt(Minecraft mc, Vec3 target, float maxStep) {
		var p = mc.player;
		Vec3 eye = p.getEyePosition();
		double dx = target.x - eye.x, dy = target.y - eye.y, dz = target.z - eye.z;
		double horiz = Math.sqrt(dx * dx + dz * dz);
		float yaw = (float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90f;
		float pitch = (float) -(Mth.atan2(dy, horiz) * Mth.RAD_TO_DEG);
		float dYaw = Mth.wrapDegrees(yaw - p.getYRot());
		float dPitch = pitch - p.getXRot();
		float sYaw = Mth.clamp(dYaw, -maxStep, maxStep);
		float sPitch = Mth.clamp(dPitch, -maxStep, maxStep);
		p.setYRot(p.getYRot() + sYaw);
		p.setXRot(Mth.clamp(p.getXRot() + sPitch, -90f, 90f));
		return Math.abs(dYaw - sYaw) + Math.abs(dPitch - sPitch);
	}

	public static void lookYaw(Minecraft mc, double tx, double tz, float maxStep) {
		var p = mc.player;
		float yaw = (float) (Mth.atan2(tz - p.getZ(), tx - p.getX()) * Mth.RAD_TO_DEG) - 90f;
		float d = Mth.clamp(Mth.wrapDegrees(yaw - p.getYRot()), -maxStep, maxStep);
		p.setYRot(p.getYRot() + d);
		float dp = Mth.clamp(5f - p.getXRot(), -maxStep, maxStep);
		p.setXRot(p.getXRot() + dp);
	}
}
