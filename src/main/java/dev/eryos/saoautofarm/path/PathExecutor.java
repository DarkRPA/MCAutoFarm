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
 *   <li>El recorrido se suaviza (se apunta al nodo más lejano visible) y la cámara gira de forma humana.</li>
 *   <li>Corre y, en tramos rectos y despejados, corre saltando.</li>
 * </ul>
 */
public final class PathExecutor {
	public enum Status {IDLE, MOVING, ARRIVED, FAILED}

	/** Nodos que faltan del camino parcial cuando se pide su continuación. */
	private static final int CONTINUATION_MARGIN = 12;
	/** Nodos por delante que se consideran para suavizar el recorrido. */
	private static final int SMOOTHING_LOOKAHEAD = 10;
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

	public PathExecutor(ModConfig cfg, InputController input) {
		this.cfg = cfg;
		this.input = input;
	}

	/** Fija el destino; si es (casi) el mismo que el actual no se recalcula el camino. */
	public void goTo(Vec3 target, double radius) {
		if (goal != null && status == Status.MOVING && goal.distanceTo(target) < 2.0 && Math.abs(this.radius - radius) < 0.5) return;
		cancelPending();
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
		List<Node> nodes = path.nodes();
		advanceIndex(player, nodes);

		if (index >= nodes.size()) {
			if (path.complete()) {
				path = null; // final del camino pero fuera del radio: recalcular desde aquí
			} else {
				requestContinuation(mc);
				look.steerTowards(player, goal.x, goal.z, WALK_TURN_SPEED); // esperar la continuación
			}
			return;
		}
		if (!path.complete() && nodes.size() - index <= CONTINUATION_MARGIN) requestContinuation(mc);

		WorldGrid grid = new WorldGrid(mc.level);
		Node next = nodes.get(index);
		int feetY = (int) Math.floor(player.getY() + 0.01);
		int aimIndex = next.y() == feetY
				? PathSmoothing.furthestDirectNode(grid, player.getX(), player.getZ(), nodes, index, SMOOTHING_LOOKAHEAD)
				: index;
		Node aim = nodes.get(aimIndex);
		double aimX = aim.x() + 0.5, aimZ = aim.z() + 0.5;

		float yawError = Math.abs(look.steerTowards(player, aimX, aimZ, WALK_TURN_SPEED));
		input.forward = yawError < 120f;
		input.sprint = cfg.sprint && !player.isInWater() && yawError < 50f;
		boolean higher = next.y() > feetY;
		boolean needsJump = player.isInWater() || (higher && player.onGround()) || (player.horizontalCollision && player.onGround());
		input.jump = needsJump || shouldSprintJump(grid, player, aimX, aimZ, aim.y(), next.y(), feetY, yawError);

		detectStuck(player);
	}

	/**
	 * Avanza el índice al nodo siguiente al más cercano de los próximos: como el recorrido se suaviza, el jugador
	 * puede "saltarse" nodos al cortar esquinas.
	 */
	private void advanceIndex(LocalPlayer player, List<Node> nodes) {
		int last = Math.min(nodes.size() - 1, index + SMOOTHING_LOOKAHEAD);
		for (int i = last; i >= index; i--) {
			Node n = nodes.get(i);
			double dx = n.x() + 0.5 - player.getX(), dz = n.z() + 0.5 - player.getZ();
			if (dx * dx + dz * dz < 0.8 * 0.8 && Math.abs(player.getY() - n.y()) < 1.2) {
				index = i + 1;
				return;
			}
		}
	}

	/** Correr saltando: en suelo, corriendo, casi recto y con un tramo plano y despejado por delante. */
	private boolean shouldSprintJump(WorldGrid grid, LocalPlayer player, double aimX, double aimZ, int aimY, int nextY,
									 int feetY, float yawError) {
		boolean landed = player.onGround() && !wasOnGround;
		wasOnGround = player.onGround();
		if (landed) sprintJumpDelay = random.nextInt(3); // no saltar exactamente al mismo tick al aterrizar
		if (!cfg.sprintJump || !input.sprint || !player.onGround() || player.isInWater()) return false;
		if (sprintJumpDelay > 0) {
			sprintJumpDelay--;
			return false;
		}
		if (yawError > 10f || aimY != feetY || nextY != feetY) return false;
		double runLength = Math.hypot(aimX - player.getX(), aimZ - player.getZ());
		double goalDistance = Math.hypot(goal.x - player.getX(), goal.z - player.getZ());
		if (runLength < SPRINT_JUMP_MIN_RUN || goalDistance < radius + 4) return false;
		return PathSmoothing.headroomForJump(grid, player.getX(), player.getZ(), aimX, aimZ, feetY);
	}

	private void detectStuck(LocalPlayer player) {
		Vec3 pos = player.position();
		if (lastPos != null && pos.distanceTo(lastPos) < 0.03) stuckTicks++;
		else stuckTicks = 0;
		lastPos = pos;
		if (stuckTicks > 30) {
			stuckTicks = 0;
			path = null;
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
		int nearest = nearestNodeIndex(result.nodes(), player);
		Node n = result.nodes().get(nearest);
		if (Math.hypot(n.x() + 0.5 - player.getX(), n.z() + 0.5 - player.getZ()) > PREFETCH_REUSE_DISTANCE) {
			ticksUntilRetry = 0; // camino precalculado desde otro sitio: calcular uno nuevo
			return;
		}
		path = result;
		index = nearest;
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

	private static int nearestNodeIndex(List<Node> nodes, LocalPlayer player) {
		int best = 0;
		double bestDistance = Double.MAX_VALUE;
		for (int i = 0; i < nodes.size(); i++) {
			Node n = nodes.get(i);
			double dx = n.x() + 0.5 - player.getX(), dz = n.z() + 0.5 - player.getZ();
			double dy = Math.abs(n.y() - player.getY());
			double distance = dx * dx + dz * dz + dy * dy * 4;
			if (distance < bestDistance) {
				bestDistance = distance;
				best = i;
			}
		}
		return best;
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
		return new AsyncPathfinder.Request(new WorldGrid(mc.level), cfg.pathMaxNodes, cfg.pathHeuristicWeight,
				start, goalNode, Math.max(0.5, goalRadius - 0.5));
	}

	private static Node playerNode(LocalPlayer player) {
		return new Node(player.getBlockX(), (int) Math.floor(player.getY() + 0.01), player.getBlockZ());
	}
}
