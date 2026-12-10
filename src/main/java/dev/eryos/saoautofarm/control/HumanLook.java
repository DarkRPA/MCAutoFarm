package dev.eryos.saoautofarm.control;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;

import java.util.Random;

/**
 * Giro de cámara "humano": en lugar de saltos de ángulo fijo, la cámara acelera y frena suavemente hacia la
 * dirección deseada, con un pequeño temblor natural y una inclinación vertical que varía con el tiempo.
 */
public final class HumanLook {
	/** Fracción del error que se intenta corregir por tick (cuanto mayor, más reactivo). */
	private static final float YAW_RESPONSIVENESS = 0.28f;
	/** Cambio máximo de velocidad de giro por tick (grados/tick²): evita arranques bruscos. */
	private static final float YAW_ACCELERATION = 3.5f;
	/** Amplitud del temblor natural de la mano (grados). */
	private static final float JITTER_AMPLITUDE = 0.35f;
	private static final float PITCH_MIN_WALKING = 2f;
	private static final float PITCH_MAX_WALKING = 20f;

	private final Random random = new Random();
	private float yawVelocity;
	private float pitchVelocity;
	private float walkingPitchTarget = 8f;
	private int ticksUntilNewPitch;
	private final double jitterPhaseA = random.nextDouble() * Math.PI * 2;
	private final double jitterPhaseB = random.nextDouble() * Math.PI * 2;
	private long ticks;

	/**
	 * Gira la vista suavemente hacia un rumbo mientras se camina.
	 * @param player Jugador local
	 * @param targetX Punto X al que se dirige
	 * @param targetZ Punto Z al que se dirige
	 * @param maxSpeed Velocidad máxima de giro (grados/tick)
	 * @return Error de rumbo restante (grados, con signo)
	 */
	public float steerTowards(LocalPlayer player, double targetX, double targetZ, float maxSpeed) {
		ticks++;
		float desiredYaw = yawTo(player, targetX, targetZ);
		float yawError = Mth.wrapDegrees(desiredYaw - player.getYRot());
		yawVelocity = approach(yawVelocity, Mth.clamp(yawError * YAW_RESPONSIVENESS, -maxSpeed, maxSpeed), YAW_ACCELERATION);
		player.setYRot(player.getYRot() + yawVelocity + jitter(0.9));

		updateWalkingPitch();
		float pitchError = walkingPitchTarget - player.getXRot();
		pitchVelocity = approach(pitchVelocity, Mth.clamp(pitchError * 0.08f, -2f, 2f), 0.4f);
		player.setXRot(Mth.clamp(player.getXRot() + pitchVelocity + jitter(0.5) * 0.5f, -90f, 90f));
		return Mth.wrapDegrees(desiredYaw - player.getYRot());
	}

	/** Al dejar de caminar se pierde la inercia del giro. */
	public void resetMomentum() {
		yawVelocity = 0;
		pitchVelocity = 0;
	}

	/** Cada pocos segundos se elige otra inclinación vertical (mirar más al suelo o más al horizonte). */
	private void updateWalkingPitch() {
		if (--ticksUntilNewPitch > 0) return;
		walkingPitchTarget = PITCH_MIN_WALKING + random.nextFloat() * (PITCH_MAX_WALKING - PITCH_MIN_WALKING);
		ticksUntilNewPitch = 40 + random.nextInt(80);
	}

	/** Temblor suave: suma de dos senos de frecuencias distintas con fase aleatoria. */
	private float jitter(double frequency) {
		double t = ticks * 0.05 * frequency;
		return (float) (Math.sin(t * 1.7 + jitterPhaseA) * 0.6 + Math.sin(t * 3.1 + jitterPhaseB) * 0.4) * JITTER_AMPLITUDE;
	}

	private static float approach(float current, float target, float maxChange) {
		return current + Mth.clamp(target - current, -maxChange, maxChange);
	}

	public static float yawTo(LocalPlayer player, double targetX, double targetZ) {
		return (float) (Mth.atan2(targetZ - player.getZ(), targetX - player.getX()) * Mth.RAD_TO_DEG) - 90f;
	}
}
