package dev.eryos.saoautofarm.path;

import dev.eryos.saoautofarm.config.ModConfig;
import dev.eryos.saoautofarm.control.HumanLook;
import dev.eryos.saoautofarm.control.InputController;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;

/**
 * Sigue un camino A* moviendo al jugador con input simulado.
 * <ul>
 *   <li>Los caminos se calculan en segundo plano ({@link AsyncPathfinder}); mientras, el jugador ya se orienta.</li>
 *   <li>Se puede precalcular el camino al siguiente destino ({@link #prefetch}) para salir sin esperas.</li>
 *   <li>Los caminos parciales se continúan antes de llegar a su final, sin pararse.</li>
 *   <li>El camino llega simplificado en tramos rectos; las curvas se trazan redondeadas y la cámara gira de forma
 *   humana.</li>
 *   <li>Salta escalones antes de chocar; si se atasca intenta salir y, si no, evita ese bloque y recalcula.</li>
 *   <li>Corre y, en tramos rectos y despejados, corre saltando.</li>
 * </ul>
 */
public final class PathExecutor {
	public enum Status {IDLE, MOVING, ARRIVED, FAILED}

	/** Puntos de paso que faltan del camino parcial cuando se pide su continuación. */
	private static final int CONTINUATION_MARGIN = 3;
	/** Puntos de paso por delante que se consideran para ir directo desde la posición actual. */
	private static final int SMOOTHING_LOOKAHEAD = 3;
	/** Distancia a la que se da por alcanzado un punto de paso. */
	private static final double WAYPOINT_REACHED = 1.0;
	/** Distancia al punto de paso a la que se empieza a trazar la curva hacia el siguiente. */
	private static final double CORNER_BLEND_DISTANCE = 3.0;
	/** Ticks sin moverse antes de intentar saltar/moverse de lado. */
	private static final int STUCK_WIGGLE_TICKS = 10;
	/** Ticks sin moverse antes de marcar el bloque como obstáculo y recalcular. */
	private static final int STUCK_REPATH_TICKS = 30;
	/** Velocidad máxima de giro al caminar (grados/tick). */
	private static final float WALK_TURN_SPEED = 14f;
	/** Distancia a la que un camino precalculado sigue siendo aprovechable. */
	private static final double PREFETCH_REUSE_DISTANCE = 4;
	/** Si el jugador se aleja más que esto del origen del precálculo, se recalcula. */
	private static final double PREFETCH_REFRESH_DISTANCE = 6;
	/** Distancia mínima de tramo recto para correr saltando. */
	private static final double SPRINT_JUMP_MIN_RUN = 4;

	private final ModConfig cfg;
	private final InputController input;
	private final HumanLook look = new HumanLook();
	private final Random random = new Random();

	private Status status = Status.IDLE;
	private Vec3 goal;
	private double radius;
	private Path path;
	private int index;
	private int stuckTicks, failures, ticksUntilRetry;
	private Vec3 lastPos;

	private Future<Path> pending;
	private boolean pendingIsContinuation;

	private Future<Path> prefetched;
	private Vec3 prefetchGoal;
	private Vec3 prefetchOrigin;

	private boolean wasOnGround;
	private int sprintJumpDelay;
	private boolean wiggleLeft;
	/** Bloques donde se ha atascado en este viaje: el pathfinder los evita. */
	private final java.util.Set<Long> blockedPositions = new java.util.HashSet<>();

	public PathExecutor(ModConfig cfg, InputController input) {
		this.cfg = cfg;
		this.input = input;
	}

	/** Fija el destino; si es (casi) el mismo que el actual no se recalcula el camino. */
	public void goTo(Vec3 target, double radius) {
		if (goal != null && status == Status.MOVING && goal.distanceTo(target) < 2.0 && Math.abs(this.radius - radius) < 0.5) return;
		cancelPending();
		if (goal == null || goal.distanceTo(target) > 16) blockedPositions.clear();
		this.goal = target;
		this.radius = radius;
		this.path = null;
		this.failures = 0;
		this.stuckTicks = 0;
		this.ticksUntilRetry = 0;
		this.status = Status.MOVING;
		usePrefetchIfMatches(target);
	}

	/**
	 * Precalcula en segundo plano el camino desde la posición actual hasta un destino futuro (p.ej. el siguiente
	 * spot mientras se recolecta). Si el jugador se mueve mucho se vuelve a calcular.
	 */
	public void prefetch(Minecraft mc, Vec3 target, double radius) {
		if (mc.player == null || mc.level == null) return;
		Vec3 me = mc.player.position();
		boolean sameGoal = prefetchGoal != null && prefetchGoal.distanceTo(target) < 2.0;
		if (sameGoal && prefetchOrigin.distanceTo(me) < PREFETCH_REFRESH_DISTANCE) return;
		clearPrefetch();
		prefetchGoal = target;
		prefetchOrigin = me;
		prefetched = AsyncPathfinder.submit(request(mc, playerNode(mc.player), target, radius), true);
	}

	public void clearPrefetch() {
		if (prefetched != null) prefetched.cancel(true);
		prefetched = null;
		prefetchGoal = null;
		prefetchOrigin = null;
	}

	/** Para el movimiento. El camino precalculado se conserva. */
	public void stop() {
		status = Status.IDLE;
		goal = null;
		path = null;
		cancelPending();
		input.reset();
		look.resetMomentum();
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
		LocalPlayer player = mc.player;
		input.reset();

		if (hasArrived(player)) {
			status = Status.ARRIVED;
			path = null;
			cancelPending();
			return;
		}

		collectPendingResult(player);
		if (status != Status.MOVING) return;

		if (path == null) {
			if (pending == null && --ticksUntilRetry <= 0) {
				pending = AsyncPathfinder.submit(request(mc, playerNode(player), goal, radius), false);
				pendingIsContinuation = false;
			}
			look.steerTowards(player, goal.x, goal.z, WALK_TURN_SPEED); // orientarse mientras se calcula
			return;
		}
		followPath(mc, player);
	}

	// ------------------------------------------------------------------ seguir el camino

	private void followPath(Minecraft mc, LocalPlayer player) {
		List<Node> waypoints = path.nodes();
		advanceIndex(player, waypoints);

		if (index >= waypoints.size()) {
			if (path.complete()) {
				path = null; // final del camino pero fuera del radio: recalcular desde aquí
			} else {
				requestContinuation(mc);
				look.steerTowards(player, goal.x, goal.z, WALK_TURN_SPEED); // esperar la continuación
			}
			return;
		}
		if (!path.complete() && waypoints.size() - index <= CONTINUATION_MARGIN) requestContinuation(mc);

		WorldGrid grid = grid(mc);
		int feetY = (int) Math.floor(player.getY() + 0.01);
		int aimIndex = PathSmoothing.furthestDirectNode(grid, player.getX(), player.getZ(), feetY, waypoints, index, SMOOTHING_LOOKAHEAD);
		Node aim = waypoints.get(aimIndex);
		double[] steerPoint = roundedCorner(player, waypoints, aimIndex);

		float yawError = Math.abs(look.steerTowards(player, steerPoint[0], steerPoint[1], WALK_TURN_SPEED));
		input.forward = yawError < 120f;
		input.sprint = cfg.sprint && !player.isInWater() && yawError < 50f;
		boolean needsJump = player.isInWater() || stepUpAhead(grid, player, feetY)
				|| (player.horizontalCollision && player.onGround());
		input.jump = needsJump || shouldSprintJump(grid, player, aim, feetY, yawError);

		handleStuck(player, grid, feetY);
	}

	/**
	 * Avanza al siguiente punto de paso cuando se alcanza el actual o cuando ya se ha sobrepasado (el jugador corta
	 * las curvas y puede no pisar el punto exacto). Nunca deja un punto de paso por detrás del jugador.
	 */
	private void advanceIndex(LocalPlayer player, List<Node> waypoints) {
		while (index < waypoints.size()) {
			Node target = waypoints.get(index);
			double tx = target.x() + 0.5, tz = target.z() + 0.5;
			double distance = Math.hypot(tx - player.getX(), tz - player.getZ());
			boolean reached = distance < WAYPOINT_REACHED && Math.abs(player.getY() - target.y()) < 1.5;
			boolean passed = index > 0 && distance < 3 && passedSegmentEnd(player, waypoints.get(index - 1), target);
			if (!reached && !passed) return;
			index++;
		}
	}

	/** ¿La proyección del jugador sobre el tramo (desde, hasta) está ya más allá de su final? */
	private static boolean passedSegmentEnd(LocalPlayer player, Node from, Node to) {
		double sx = to.x() - from.x(), sz = to.z() - from.z();
		double lengthSquared = sx * sx + sz * sz;
		if (lengthSquared < 1e-6) return true;
		double px = player.getX() - (from.x() + 0.5), pz = player.getZ() - (from.z() + 0.5);
		return (px * sx + pz * sz) / lengthSquared >= 1.0;
	}

	/**
	 * Punto hacia el que girar: el punto de paso, pero al acercarse a él se mezcla con el siguiente para trazar la
	 * curva de forma redondeada (como haría una persona) en lugar de girar en seco al llegar.
	 */
	private static double[] roundedCorner(LocalPlayer player, List<Node> waypoints, int aimIndex) {
		Node aim = waypoints.get(aimIndex);
		double ax = aim.x() + 0.5, az = aim.z() + 0.5;
		if (aimIndex + 1 >= waypoints.size()) return new double[]{ax, az};
		double distance = Math.hypot(ax - player.getX(), az - player.getZ());
		if (distance >= CORNER_BLEND_DISTANCE) return new double[]{ax, az};
		Node after = waypoints.get(aimIndex + 1);
		double blend = (CORNER_BLEND_DISTANCE - distance) / CORNER_BLEND_DISTANCE * 0.6;
		return new double[]{ax + (after.x() + 0.5 - ax) * blend, az + (after.z() + 0.5 - az) * blend};
	}

	/** Saltar justo antes de un escalón de un bloque en la dirección de la mirada, sin esperar a chocar. */
	private static boolean stepUpAhead(WorldGrid grid, LocalPlayer player, int feetY) {
		if (!player.onGround()) return false;
		double yawRadians = Math.toRadians(player.getYRot());
		double aheadX = player.getX() - Math.sin(yawRadians) * 0.8;
		double aheadZ = player.getZ() + Math.cos(yawRadians) * 0.8;
		int bx = Mth.floor(aheadX), bz = Mth.floor(aheadZ);
		if (bx == player.getBlockX() && bz == player.getBlockZ()) return false;
		return !AStarPathfinder.standable(grid, bx, feetY, bz) && AStarPathfinder.standable(grid, bx, feetY + 1, bz);
	}

	/** Correr saltando: en suelo, corriendo, casi recto y con un tramo llano y despejado por delante. */
	private boolean shouldSprintJump(WorldGrid grid, LocalPlayer player, Node aim, int feetY, float yawError) {
		boolean landed = player.onGround() && !wasOnGround;
		wasOnGround = player.onGround();
		if (landed) sprintJumpDelay = random.nextInt(3); // no saltar exactamente al mismo tick al aterrizar
		if (!cfg.sprintJump || !input.sprint || !player.onGround() || player.isInWater()) return false;
		if (sprintJumpDelay > 0) {
			sprintJumpDelay--;
			return false;
		}
		if (yawError > 10f) return false;
		double aimX = aim.x() + 0.5, aimZ = aim.z() + 0.5;
		double runLength = Math.hypot(aimX - player.getX(), aimZ - player.getZ());
		double goalDistance = Math.hypot(goal.x - player.getX(), goal.z - player.getZ());
		if (runLength < SPRINT_JUMP_MIN_RUN || goalDistance < radius + 4) return false;
		return PathSmoothing.flatLine(grid, player.getX(), player.getZ(), aimX, aimZ, feetY)
				&& PathSmoothing.headroomForJump(grid, player.getX(), player.getZ(), aimX, aimZ, feetY);
	}

	/**
	 * Atascos: primero se intenta salir como una persona (saltar y moverse de lado); si sigue atascado se marca el
	 * bloque de delante como obstáculo y se recalcula el camino evitándolo.
	 */
	private void handleStuck(LocalPlayer player, WorldGrid grid, int feetY) {
		Vec3 pos = player.position();
		if (lastPos != null && pos.distanceTo(lastPos) < 0.05) stuckTicks++;
		else stuckTicks = Math.max(0, stuckTicks - 2);
		lastPos = pos;

		if (stuckTicks > STUCK_WIGGLE_TICKS) {
			if (stuckTicks == STUCK_WIGGLE_TICKS + 1) wiggleLeft = random.nextBoolean();
			input.jump = player.onGround();
			input.left = wiggleLeft;
			input.right = !wiggleLeft;
			input.sprint = false;
		}
		if (stuckTicks > STUCK_REPATH_TICKS) {
			stuckTicks = 0;
			double yawRadians = Math.toRadians(player.getYRot());
			int bx = Mth.floor(player.getX() - Math.sin(yawRadians) * 0.9);
			int bz = Mth.floor(player.getZ() + Math.cos(yawRadians) * 0.9);
			blockedPositions.add(net.minecraft.core.BlockPos.asLong(bx, feetY, bz));
			blockedPositions.add(net.minecraft.core.BlockPos.asLong(bx, feetY + 1, bz));
			path = null;
			cancelPending();
			if (++failures > 8) status = Status.FAILED;
		}
	}

	private boolean hasArrived(LocalPlayer player) {
		double dx = goal.x - player.getX(), dz = goal.z - player.getZ();
		return Math.sqrt(dx * dx + dz * dz) <= radius && Math.abs(goal.y - player.getY()) < 3.5;
	}

	// ------------------------------------------------------------------ cálculo asíncrono

	private void requestContinuation(Minecraft mc) {
		if (pending != null) return;
		pending = AsyncPathfinder.submit(request(mc, path.last(), goal, radius), false);
		pendingIsContinuation = true;
	}

	private void collectPendingResult(LocalPlayer player) {
		if (pending == null || !pending.isDone()) return;
		Path result = resultOf(pending);
		boolean continuation = pendingIsContinuation;
		pending = null;

		if (continuation && path != null) {
			if (result.nodes().size() >= 2) {
				path = stitch(path, index, result);
				index = 0;
			} else if (index >= path.nodes().size()) {
				path = null; // no hay continuación: recalcular desde la posición actual
			}
			return;
		}

		if (result.nodes().size() < 2) {
			if (++failures > 5) status = Status.FAILED;
			else ticksUntilRetry = 10;
			return;
		}
		int segmentEnd = nearestSegmentEnd(result.nodes(), player);
		if (segmentEnd < 0) {
			ticksUntilRetry = 0; // camino precalculado desde otro sitio: calcular uno nuevo
			return;
		}
		path = result;
		index = segmentEnd;
	}

	/** Lo que queda del camino actual seguido de la continuación (sin repetir el nodo de unión). */
	private static Path stitch(Path current, int fromIndex, Path continuation) {
		List<Node> nodes = new ArrayList<>();
		List<Node> remaining = current.nodes();
		for (int i = Math.min(fromIndex, remaining.size()); i < remaining.size(); i++) nodes.add(remaining.get(i));
		List<Node> extra = continuation.nodes();
		for (int i = 1; i < extra.size(); i++) nodes.add(extra.get(i));
		return new Path(nodes, continuation.complete());
	}

	/**
	 * Tramo del camino más cercano al jugador.
	 * @return Índice del punto final de ese tramo, o -1 si el jugador está a más de
	 * {@link #PREFETCH_REUSE_DISTANCE} de todo el camino
	 */
	private static int nearestSegmentEnd(List<Node> waypoints, LocalPlayer player) {
		int best = -1;
		double bestDistance = PREFETCH_REUSE_DISTANCE;
		for (int i = 1; i < waypoints.size(); i++) {
			Node from = waypoints.get(i - 1), to = waypoints.get(i);
			if (Math.abs(player.getY() - from.y()) > 3 && Math.abs(player.getY() - to.y()) > 3) continue;
			double distance = distanceToSegment(player.getX(), player.getZ(), from.x() + 0.5, from.z() + 0.5, to.x() + 0.5, to.z() + 0.5);
			if (distance < bestDistance) {
				bestDistance = distance;
				best = i;
			}
		}
		return best;
	}

	private static double distanceToSegment(double px, double pz, double ax, double az, double bx, double bz) {
		double sx = bx - ax, sz = bz - az;
		double lengthSquared = sx * sx + sz * sz;
		double t = lengthSquared < 1e-6 ? 0 : Mth.clamp(((px - ax) * sx + (pz - az) * sz) / lengthSquared, 0, 1);
		return Math.hypot(px - (ax + sx * t), pz - (az + sz * t));
	}

	private void usePrefetchIfMatches(Vec3 target) {
		if (prefetched == null || prefetchGoal.distanceTo(target) >= 2.0) return;
		pending = prefetched;
		pendingIsContinuation = false;
		prefetched = null;
		prefetchGoal = null;
		prefetchOrigin = null;
	}

	private void cancelPending() {
		if (pending != null) pending.cancel(true);
		pending = null;
	}

	private static Path resultOf(Future<Path> future) {
		try {
			return future.get();
		} catch (InterruptedException | ExecutionException | java.util.concurrent.CancellationException e) {
			return new Path(List.of(), false);
		}
	}

	private AsyncPathfinder.Request request(Minecraft mc, Node start, Vec3 target, double goalRadius) {
		Node goalNode = new Node(Mth.floor(target.x), Mth.floor(target.y), Mth.floor(target.z));
		return new AsyncPathfinder.Request(grid(mc), cfg.pathMaxNodes, cfg.pathHeuristicWeight,
				start, goalNode, Math.max(0.5, goalRadius - 0.5));
	}

	private WorldGrid grid(Minecraft mc) {
		return new WorldGrid(mc.level, blockedPositions);
	}

	private static Node playerNode(LocalPlayer player) {
		return new Node(player.getBlockX(), (int) Math.floor(player.getY() + 0.01), player.getBlockZ());
	}
}
