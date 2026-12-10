package dev.eryos.saoautofarm.path;

import dev.eryos.saoautofarm.config.ModConfig;
import dev.eryos.saoautofarm.control.InputController;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;

/** Sigue un camino A* moviendo al jugador con input simulado. Re-calcula si se atasca o el camino es parcial. */
public final class PathExecutor {
	public enum Status {IDLE, MOVING, ARRIVED, FAILED}

	private final ModConfig cfg;
	private final InputController input;
	private Status status = Status.IDLE;
	private Vec3 goal;
	private double radius;
	private Path path;
	private int index;
	private int stuckTicks, failures;
	private Vec3 lastPos;

	public PathExecutor(ModConfig cfg, InputController input) {
		this.cfg = cfg;
		this.input = input;
	}

	/** Fija el destino; si es (casi) el mismo que el actual no se recalcula el camino. */
	public void goTo(Vec3 target, double radius) {
		if (goal != null && status == Status.MOVING && goal.distanceTo(target) < 2.0 && Math.abs(this.radius - radius) < 0.5) return;
		this.goal = target;
		this.radius = radius;
		this.path = null;
		this.failures = 0;
		this.status = Status.MOVING;
	}

	public void stop() {
		status = Status.IDLE;
		goal = null;
		path = null;
		input.reset();
	}

	public Status status() {
		return status;
	}

	public Vec3 goal() {
		return goal;
	}

	public Path path() {
		return path;
	}

	public void tick(Minecraft mc) {
		if (status != Status.MOVING || mc.player == null || mc.level == null) return;
		var p = mc.player;
		input.reset();

		double gdx = goal.x - p.getX(), gdz = goal.z - p.getZ();
		if (Math.sqrt(gdx * gdx + gdz * gdz) <= radius && Math.abs(goal.y - p.getY()) < 3.5) {
			status = Status.ARRIVED;
			path = null;
			return;
		}

		if (path == null || index >= path.nodes().size()) {
			Node start = new Node(p.getBlockX(), (int) Math.floor(p.getY() + 0.01), p.getBlockZ());
			Node g = new Node((int) Math.floor(goal.x), (int) Math.floor(goal.y), (int) Math.floor(goal.z));
			path = new AStarPathfinder(new WorldGrid(mc.level), cfg.pathMaxNodes).find(start, g, Math.max(0.5, radius - 0.5));
			index = 1;
			if (path.isEmpty() || path.nodes().size() < 2) {
				if (++failures > 5) {
					status = Status.FAILED;
					return;
				}
				// sin camino: intentar avanzar en línea recta un poco
				InputController.lookYaw(mc, goal.x, goal.z, 30f);
				input.forward = true;
				input.jump = p.horizontalCollision;
				return;
			}
		}

		Node n = path.nodes().get(Math.min(index, path.nodes().size() - 1));
		double cx = n.x() + 0.5, cz = n.z() + 0.5;
		double dx = cx - p.getX(), dz = cz - p.getZ();
		double hd = Math.sqrt(dx * dx + dz * dz);
		if (hd < 0.35 && Math.abs(p.getY() - n.y()) < 1.2) {
			index++;
			if (index >= path.nodes().size()) {
				if (!path.complete()) path = null; // camino parcial: recalcular desde aquí
				return;
			}
			n = path.nodes().get(index);
			cx = n.x() + 0.5;
			cz = n.z() + 0.5;
		}

		InputController.lookYaw(mc, cx, cz, 35f);
		input.forward = true;
		input.sprint = cfg.sprint && !p.isInWater();
		boolean higher = n.y() > Math.floor(p.getY() + 0.01);
		input.jump = p.isInWater() || (higher && p.onGround()) || (p.horizontalCollision && p.onGround());

		// atascos
		Vec3 pos = p.position();
		if (lastPos != null && pos.distanceTo(lastPos) < 0.03) stuckTicks++;
		else stuckTicks = 0;
		lastPos = pos;
		if (stuckTicks > 30) {
			stuckTicks = 0;
			path = null;
			if (++failures > 8) status = Status.FAILED;
		}
	}
}
