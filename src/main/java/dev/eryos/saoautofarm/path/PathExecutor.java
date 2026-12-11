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

	/** Niveles de diferencia con los que se llega a un lugar (spot, coordenadas cuya altura es aproximada). */
	public static final int PLACE_MAX_LEVEL_DIFFERENCE = 3;
	/** Niveles de diferencia con los que se llega a una entidad: hay que estar a su altura para alcanzarla. */
	public static final int ENTITY_MAX_LEVEL_DIFFERENCE = 1;

	/** Puntos de paso que faltan del camino parcial cuando se pide su continuación. */
	private static final int CONTINUATION_MARGIN = 3;
	/** Puntos de paso por delante que se consideran para ir directo desde la posición actual. */
	private static final int SMOOTHING_LOOKAHEAD = 3;
	/** Distancia a la que se da por alcanzado un punto de paso. */
	private static final double WAYPOINT_REACHED = 1.5;
	/** Si en este tiempo no se reduce la distancia al destino al menos {@link #PROGRESS_MIN_GAIN}, se recalcula. */
	private static final int PROGRESS_TIMEOUT_TICKS = 200;
	private static final double PROGRESS_MIN_GAIN = 2.0;
	/** Distancia por delante, sobre la línea del tramo, a la que se apunta. */
	private static final double PURSUIT_LOOKAHEAD = 2.5;
	/** Distancia al punto de paso a la que se empieza a trazar la curva hacia el siguiente. */
	private static final double CORNER_BLEND_DISTANCE = 3.0;
	/** Ticks sin moverse antes de intentar saltar/moverse de lado. */
	private static final int STUCK_WIGGLE_TICKS = 10;
	/** Ticks sin moverse antes de marcar el bloque como obstáculo y recalcular. */
	private static final int STUCK_REPATH_TICKS = 30;
	/** Velocidad máxima de giro al caminar (grados/tick). */
	private static final float WALK_TURN_SPEED = 14f;
	/** Velocidad máxima de giro (grados/tick) al tener que darse la vuelta. */
	private static final float MAX_TURN_SPEED = 32f;
	/** Con más error de rumbo que esto se gira sin avanzar. */
	private static final float TURN_IN_PLACE_ANGLE = 75f;
	/** Con más error de rumbo que esto no se cuentan ticks de atasco (se está girando). */
	private static final float STUCK_MAX_YAW_ERROR = 40f;
	/** Ticks andando directo al destino tras acabar el camino antes de recalcular. */
	private static final int FINAL_APPROACH_TICKS = 40;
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
	private int maxLevelDifference = PLACE_MAX_LEVEL_DIFFERENCE;
	private Path path;
	private int index;
	private int stuckTicks, failures, ticksUntilRetry;
	/** ¿La búsqueda pendiente es de escape (admite caídas con daño)? */
	private boolean pendingIsEscape;
	/** Vida de margen sobre la de huida que se deja al calcular el daño admisible de una caída de escape. */
	private static final double ESCAPE_HEALTH_MARGIN = 1;
	private Vec3 lastPos;

	private Future<Path> pending;
	private boolean pendingIsContinuation;

	private Future<Path> prefetched;
	private Vec3 prefetchGoal;
	private Vec3 prefetchOrigin;

	private boolean wasOnGround;
	private int sprintJumpDelay;
	private boolean wiggleLeft;
	private boolean repathRequested;
	private int finalApproachTicks;
	/** Vigilante de progreso: mejor distancia al destino y cuándo se consiguió. */
	private double bestGoalDistance = Double.MAX_VALUE;
	private long bestGoalDistanceTick;
	private List<Vec3> avoidPoints = List.of();
	private double avoidRadius;
	private int lastGroundFeetY;

	// ---- depuración (se conserva aunque el movimiento se pare, para /saf pathdebug)
	private static final int MAX_DEBUG_EVENTS = 60;
	private final java.util.ArrayDeque<String> debugEvents = new java.util.ArrayDeque<>();
	private Vec3 lastDebugGoal;
	private Path lastDebugPath;
	private long debugTicks;
	private long pendingSubmittedAtMs;
	/** Última búsqueda lanzada para moverse ya y último precálculo (para dibujarlos con /saf verpath). */
	private SearchMonitor currentSearch, prefetchSearch;
	/** Decisión de movimiento del último tick (andar, saltar, pared...), para la depuración en pantalla. */
	private String movementDecision = "-";
	/** Punto hacia el que se gira en el último tick (x, z), o null. */
	private double[] lastSteerPoint;
	/** Bloques donde se ha atascado en este viaje: el pathfinder los evita. */
	private final java.util.Set<Long> blockedPositions = new java.util.HashSet<>();

	public PathExecutor(ModConfig cfg, InputController input) {
		this.cfg = cfg;
		this.input = input;
	}

	/**
	 * Fija el destino (un lugar: spot, coordenadas); se da por alcanzado a {@link #PLACE_MAX_LEVEL_DIFFERENCE}
	 * niveles de altura. Si es (casi) el mismo que el actual no se recalcula el camino.
	 */
	public void goTo(Vec3 target, double radius) {
		goTo(target, radius, PLACE_MAX_LEVEL_DIFFERENCE);
	}

	/**
	 * Fija el destino indicando cuántos niveles de bloque por encima o por debajo cuenta como llegada. Para ir a
	 * una entidad (mob, recurso) hay que usar {@link #ENTITY_MAX_LEVEL_DIFFERENCE}: con margen amplio, un mob en un
	 * saliente 3 bloques más arriba se daba por alcanzado desde abajo y el combate volvía a pedir el mismo destino
	 * cada tick sin moverse (pathdebug 11-12 12:57).
	 * @param maxLevelDifference Diferencia máxima entre el nivel de los pies y el del destino
	 */
	public void goTo(Vec3 target, double radius, int maxLevelDifference) {
		if (goal != null && status == Status.MOVING && goal.distanceTo(target) < 2.0 && Math.abs(this.radius - radius) < 0.5
				&& this.maxLevelDifference == maxLevelDifference) return;
		this.maxLevelDifference = maxLevelDifference;
		cancelPending();
		if (goal == null || goal.distanceTo(target) > 16) blockedPositions.clear();
		this.goal = target;
		this.radius = radius;
		this.path = null;
		this.repathRequested = false;
		this.failures = 0;
		this.stuckTicks = 0;
		this.ticksUntilRetry = 0;
		this.status = Status.MOVING;
		resetProgressWatch();
		lastDebugGoal = target;
		logEvent("destino " + describe(target) + " radio " + radius);
		usePrefetchIfMatches(target);
	}

	/**
	 * Cambia el destino sin dejar de moverse: se sigue el camino actual mientras se calcula el nuevo. Pensado para
	 * rutas cortas que se actualizan a menudo (huida).
	 */
	public void retarget(Vec3 target, double radius) {
		if (status != Status.MOVING || path == null) {
			goTo(target, radius);
			return;
		}
		if (goal.distanceTo(target) < 1.0) return;
		cancelPending();
		goal = target;
		this.radius = radius;
		lastDebugGoal = target;
		repathRequested = true;
		resetProgressWatch();
		logEvent("nuevo destino (sin parar) " + describe(target));
	}

	/**
	 * Puntos que el pathfinder debe rodear (mobs al huir). Lista vacía para desactivarlo.
	 * @param points Posiciones a evitar
	 * @param radius Radio de influencia de cada punto
	 */
	public void setAvoidPoints(List<Vec3> points, double radius) {
		avoidPoints = List.copyOf(points);
		avoidRadius = radius;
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
		prefetched = AsyncPathfinder.submit(request(mc, playerNode(mc.player), target, radius, true), true);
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
		movementDecision = "-";
		lastSteerPoint = null;
		goal = null;
		path = null;
		repathRequested = false;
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

	/** Último destino pedido (se conserva tras parar). */
	public Vec3 lastDebugGoal() {
		return lastDebugGoal;
	}

	/** Último camino recibido (se conserva tras parar). */
	public Path lastDebugPath() {
		return lastDebugPath;
	}

	public int waypointIndex() {
		return index;
	}

	/** Búsqueda en curso (o la última) para moverse ya; null si aún no se ha lanzado ninguna. */
	public SearchMonitor currentSearch() {
		return currentSearch;
	}

	/** Último precálculo lanzado (siguiente destino); null si no hay. */
	public SearchMonitor prefetchSearch() {
		return prefetched == null ? null : prefetchSearch;
	}

	/** ¿Hay un cálculo de camino pendiente para moverse ya? */
	public boolean isCalculating() {
		return pending != null && !pending.isDone();
	}

	/** Radio de llegada del destino actual. */
	public double goalRadius() {
		return radius;
	}

	/** Decisión de movimiento del último tick (andar, saltar escalón...). */
	public String movementDecision() {
		return movementDecision;
	}

	/** Punto (x, z) hacia el que se giraba en el último tick, o null. */
	public double[] lastSteerPoint() {
		return lastSteerPoint;
	}

	/** Ticks acumulados sin avanzar (detector de atascos). */
	public int stuckTicks() {
		return stuckTicks;
	}

	public int failures() {
		return failures;
	}

	public java.util.Set<Long> blockedPositions() {
		return java.util.Set.copyOf(blockedPositions);
	}

	/** Historial reciente de eventos del movimiento (más antiguo primero). */
	public List<String> debugEvents() {
		return new ArrayList<>(debugEvents);
	}

	private void logEvent(String event) {
		if (debugEvents.size() >= MAX_DEBUG_EVENTS) debugEvents.removeFirst();
		debugEvents.addLast("t" + debugTicks + " " + event);
	}

	private static String describe(Vec3 v) {
		return String.format(java.util.Locale.ROOT, "%.1f,%.1f,%.1f", v.x, v.y, v.z);
	}

	public void tick(Minecraft mc) {
		debugTicks++;
		if (status != Status.MOVING || mc.player == null || mc.level == null) return;
		LocalPlayer player = mc.player;
		input.reset();

		if (hasArrived(player)) {
			logEvent("llegada en " + describe(player.position()));
			status = Status.ARRIVED;
			path = null;
			cancelPending();
			return;
		}

		collectPendingResult(player);
		if (status != Status.MOVING) return;
		if (repathRequested && pending == null) {
			// nuevo destino: calcularlo desde aquí mientras se sigue el camino anterior
			repathRequested = false;
			pending = AsyncPathfinder.submit(request(mc, playerNode(player), goal, radius, false), false);
			pendingIsContinuation = false;
			pendingSubmittedAtMs = System.currentTimeMillis();
		}

		if (path == null) {
			if (pending == null && --ticksUntilRetry <= 0) {
				pending = AsyncPathfinder.submit(request(mc, playerNode(player), goal, radius, false), false);
				pendingIsContinuation = false;
				pendingSubmittedAtMs = System.currentTimeMillis();
				logEvent("calculando camino desde " + playerNode(player));
			}
			look.steerTowards(player, goal.x, goal.z, WALK_TURN_SPEED); // orientarse mientras se calcula
			return;
		}
		followPath(mc, player);
	}

	// ------------------------------------------------------------------ seguir el camino

	private void followPath(Minecraft mc, LocalPlayer player) {
		List<Node> waypoints = path.nodes();
		WorldGrid grid = grid(mc);
		advanceIndex(grid, player, waypoints);

		if (index >= waypoints.size()) {
			if (path.complete()) {
				finalApproach(mc, player); // fin del camino pero aún fuera del radio: ir directo al destino
			} else {
				requestContinuation(mc);
				look.steerTowards(player, goal.x, goal.z, WALK_TURN_SPEED); // esperar la continuación
			}
			return;
		}
		if (!path.complete() && waypoints.size() - index <= CONTINUATION_MARGIN) requestContinuation(mc);

		int feetY = groundFeetY(player);
		int aimIndex = PathSmoothing.furthestDirectNode(grid, player.getX(), player.getZ(), feetY, waypoints, index, SMOOTHING_LOOKAHEAD);
		// si se puede ir en línea recta a un punto posterior, los intermedios ya no hacen falta
		if (aimIndex > index) index = aimIndex;
		Node aim = waypoints.get(aimIndex);
		double[] steerPoint = steeringPoint(grid, player, feetY, waypoints, aimIndex);

		float yawError = Math.abs(look.steerTowards(player, steerPoint[0], steerPoint[1], turnSpeed(player, steerPoint)));
		// con un giro grande primero se encara la dirección (como una persona), sin empujar contra lo que haya delante
		input.forward = yawError < TURN_IN_PLACE_ANGLE;
		input.sprint = cfg.sprint && !player.isInWater() && yawError < 50f;
		boolean swimming = player.isInWater();
		boolean stepUp = stepUpAhead(grid, player, feetY);
		boolean jumpAfterBump = player.horizontalCollision && player.onGround() && !wallTooHighAhead(grid, player, feetY);
		boolean sprintJump = shouldSprintJump(grid, player, aim, feetY, yawError);
		input.jump = swimming || stepUp || jumpAfterBump || sprintJump;
		lastSteerPoint = steerPoint;
		movementDecision = describeMovement(grid, player, feetY, yawError, swimming, stepUp, jumpAfterBump, sprintJump);

		handleStuck(player, grid, feetY, yawError, steerPoint);
		watchProgress(player);
	}

	/**
	 * Vigilante general: si el jugador se mueve pero no se acerca al destino (da vueltas, oscila entre dos puntos...)
	 * durante {@link #PROGRESS_TIMEOUT_TICKS}, se recalcula el camino desde la posición actual.
	 */
	private void watchProgress(LocalPlayer player) {
		double distance = Math.hypot(goal.x - player.getX(), goal.z - player.getZ());
		if (distance < bestGoalDistance - PROGRESS_MIN_GAIN) {
			bestGoalDistance = distance;
			bestGoalDistanceTick = debugTicks;
			return;
		}
		if (debugTicks - bestGoalDistanceTick < PROGRESS_TIMEOUT_TICKS) return;
		logEvent("sin acercarse al destino en " + PROGRESS_TIMEOUT_TICKS / 20 + " s (a " + Math.round(distance)
				+ " m, índice " + index + "/" + path.nodes().size() + "): recalculando");
		resetProgressWatch();
		path = null;
		cancelPending();
		if (++failures > 8) {
			status = Status.FAILED;
			logEvent("FALLIDO: sin progreso");
		}
	}

	private void resetProgressWatch() {
		bestGoalDistance = Double.MAX_VALUE;
		bestGoalDistanceTick = debugTicks;
	}

	/** Avanza el índice si el jugador ha alcanzado o sobrepasado alguno de los próximos puntos de paso. */
	private void advanceIndex(BlockGrid grid, LocalPlayer player, List<Node> waypoints) {
		index = PathSmoothing.nextWaypointIndex(grid, player.getX(), player.getY(), player.getZ(), waypoints, index,
				SMOOTHING_LOOKAHEAD + 1, WAYPOINT_REACHED);
	}

	/**
	 * Punto hacia el que girar ("persecución pura"): un punto unos bloques por delante SOBRE la línea del tramo, de
	 * modo que si la cámara humana o la inercia desvían al jugador, éste vuelve a la línea comprobada en lugar de
	 * rozar paredes. Al acercarse al final del tramo la curva se redondea hacia el siguiente, sólo si ese atajo es
	 * transitable.
	 */
	private double[] steeringPoint(WorldGrid grid, LocalPlayer player, int feetY, List<Node> waypoints, int aimIndex) {
		Node aim = waypoints.get(aimIndex);
		double ax = aim.x() + 0.5, az = aim.z() + 0.5;
		double distanceToAim = Math.hypot(ax - player.getX(), az - player.getZ());

		if (distanceToAim < CORNER_BLEND_DISTANCE && aimIndex + 1 < waypoints.size()) {
			Node after = waypoints.get(aimIndex + 1);
			double blend = (CORNER_BLEND_DISTANCE - distanceToAim) / CORNER_BLEND_DISTANCE * 0.6;
			double cx = ax + (after.x() + 0.5 - ax) * blend, cz = az + (after.z() + 0.5 - az) * blend;
			if (PathSmoothing.lineWalkable(grid, player.getX(), player.getZ(), feetY, cx, cz, after.y())) return new double[]{cx, cz};
			return new double[]{ax, az};
		}
		if (aimIndex == 0) return new double[]{ax, az};

		Node from = waypoints.get(aimIndex - 1);
		double fx = from.x() + 0.5, fz = from.z() + 0.5;
		double sx = ax - fx, sz = az - fz;
		double length = Math.hypot(sx, sz);
		if (length < 1e-6) return new double[]{ax, az};
		double along = ((player.getX() - fx) * sx + (player.getZ() - fz) * sz) / length;
		double target = Math.min(length, Math.max(0, along) + PURSUIT_LOOKAHEAD);
		return new double[]{fx + sx / length * target, fz + sz / length * target};
	}

	/** Pared delante de 2 o más bloques (o de una subida mayor que un salto): saltar no sirve. */
	private static boolean wallTooHighAhead(WorldGrid grid, LocalPlayer player, int feetY) {
		int[] ahead = blockAhead(player, 0.8);
		if (ahead[0] == player.getBlockX() && ahead[1] == player.getBlockZ()) return false;
		if (AStarPathfinder.standable(grid, ahead[0], feetY, ahead[1])) return false;
		int upperLevel = AStarPathfinder.standableLevelAbove(grid, ahead[0], feetY, ahead[1]);
		if (upperLevel == AStarPathfinder.NO_LEVEL) return true;
		double rise = AStarPathfinder.floorY(grid, ahead[0], upperLevel, ahead[1]) - player.getY();
		return rise > AStarPathfinder.MAX_JUMP_RISE;
	}

	private static int[] blockAhead(LocalPlayer player, double distance) {
		double yawRadians = Math.toRadians(player.getYRot());
		return new int[]{Mth.floor(player.getX() - Math.sin(yawRadians) * distance),
				Mth.floor(player.getZ() + Math.cos(yawRadians) * distance)};
	}

	/**
	 * Nivel (Y del nodo) en el que está el jugador: en el suelo, el bloque encima del que se pisa (sobre una losa o
	 * unas capas de nieve los pies están dentro de ese bloque y cuentan como el nivel de arriba); en el aire se usa
	 * el último nivel pisado, para no creer que ya se está un bloque más arriba en mitad de un salto.
	 */
	private int groundFeetY(LocalPlayer player) {
		if (player.isInWater()) lastGroundFeetY = (int) Math.floor(player.getY() + 0.5);
		else if (player.onGround()) lastGroundFeetY = AStarPathfinder.groundedNodeY(player.getY());
		return lastGroundFeetY;
	}

	/**
	 * Saltar justo antes de un escalón en la dirección de la mirada, sin esperar a chocar. Se decide con la altura
	 * real del suelo: unas capas de nieve se suben andando, un bloque (con hasta 2 capas de nieve) saltando.
	 */
	private static boolean stepUpAhead(WorldGrid grid, LocalPlayer player, int feetY) {
		if (!player.onGround()) return false;
		double rise = riseAhead(grid, player, feetY);
		// medias alturas se suben andando; hasta un salto, saltando; más alto no se intenta
		return rise > AStarPathfinder.MAX_STEP_RISE && rise <= AStarPathfinder.MAX_JUMP_RISE;
	}

	/**
	 * Subida real del suelo del bloque de delante (en la dirección de la mirada) respecto a los pies.
	 * @return Subida en bloques (negativa si baja), o NaN si delante no hay dónde ponerse de pie o es el mismo bloque
	 */
	private static double riseAhead(WorldGrid grid, LocalPlayer player, int feetY) {
		int[] ahead = blockAhead(player, 0.8);
		int bx = ahead[0], bz = ahead[1];
		if (bx == player.getBlockX() && bz == player.getBlockZ()) return Double.NaN;
		int level = AStarPathfinder.standable(grid, bx, feetY, bz) ? feetY : AStarPathfinder.standableLevelAbove(grid, bx, feetY, bz);
		if (level == AStarPathfinder.NO_LEVEL) return Double.NaN;
		return AStarPathfinder.floorY(grid, bx, level, bz) - player.getY();
	}

	/** Texto con la decisión de movimiento de este tick (para la depuración en pantalla). */
	private static String describeMovement(WorldGrid grid, LocalPlayer player, int feetY, float yawError, boolean swimming,
										   boolean stepUp, boolean jumpAfterBump, boolean sprintJump) {
		double rise = riseAhead(grid, player, feetY);
		String riseText = Double.isNaN(rise) ? "" : String.format(java.util.Locale.ROOT, " (escalón %+.2f)", rise);
		if (swimming) return "nadar";
		if (yawError >= TURN_IN_PLACE_ANGLE) return "girando sin avanzar";
		if (stepUp) return "saltar escalón" + riseText;
		if (jumpAfterBump) return "saltar tras chocar" + riseText;
		if (sprintJump) return "correr saltando";
		if (!Double.isNaN(rise) && rise > AStarPathfinder.MAX_JUMP_RISE) return "subida imposible delante" + riseText;
		if (!Double.isNaN(rise) && rise > 0.01) return "subir andando" + riseText;
		return "andar" + riseText;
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
				&& AStarPathfinder.floorY(grid, aim.x(), aim.y(), aim.z()) <= player.getY() + 0.1
				&& PathSmoothing.headroomForJump(grid, player.getX(), player.getZ(), aimX, aimZ, feetY);
	}

	/**
	 * Atascos: se mide sólo el avance horizontal (saltando contra una pared la posición vertical cambia y antes no se
	 * detectaba) y no cuenta mientras el jugador se está girando hacia el camino. Primero se intenta salir como una
	 * persona (saltar y moverse de lado); si sigue atascado se marca como obstáculo el bloque hacia el que se
	 * intentaba ir y se recalcula el camino evitándolo. Contra una pared imposible de saltar se recalcula antes.
	 */
	private void handleStuck(LocalPlayer player, WorldGrid grid, int feetY, float yawError, double[] steerPoint) {
		double moved = lastPos == null ? 1 : Math.hypot(player.getX() - lastPos.x, player.getZ() - lastPos.z);
		lastPos = player.position();
		// mientras se gira para encarar el camino no avanzar es normal: no cuenta como atasco
		if (yawError > STUCK_MAX_YAW_ERROR) {
			stuckTicks = Math.max(0, stuckTicks - 1);
			return;
		}
		boolean blockedByWall = player.horizontalCollision && wallTooHighAhead(grid, player, feetY);
		if (moved < 0.06) stuckTicks += blockedByWall ? 2 : 1;
		else stuckTicks = Math.max(0, stuckTicks - 2);

		if (stuckTicks > STUCK_WIGGLE_TICKS && !blockedByWall) {
			if (stuckTicks <= STUCK_WIGGLE_TICKS + 3) {
				wiggleLeft = random.nextBoolean();
				logEvent("atascado en " + describe(player.position()) + ": salto + paso lateral");
			}
			input.jump = player.onGround();
			input.left = wiggleLeft;
			input.right = !wiggleLeft;
			input.sprint = false;
		}
		if (stuckTicks > STUCK_REPATH_TICKS) {
			stuckTicks = 0;
			// se marca el bloque hacia el que se intentaba ir (no el que se mira)
			int[] ahead = blockTowards(player, steerPoint, 0.9);
			blockedPositions.add(net.minecraft.core.BlockPos.asLong(ahead[0], feetY, ahead[1]));
			blockedPositions.add(net.minecraft.core.BlockPos.asLong(ahead[0], feetY + 1, ahead[1]));
			logEvent("atascado en " + describe(player.position()) + (blockedByWall ? " (pared alta)" : "")
					+ ": bloque " + ahead[0] + "," + feetY + "," + ahead[1] + " marcado como obstáculo, recalculando");
			path = null;
			cancelPending();
			if (++failures > 8) {
				status = Status.FAILED;
				logEvent("FALLIDO: demasiados atascos");
			}
		}
	}

	/** Bloque a cierta distancia del jugador en dirección al punto dado. */
	private static int[] blockTowards(LocalPlayer player, double[] point, double distance) {
		double dx = point[0] - player.getX(), dz = point[1] - player.getZ();
		double length = Math.hypot(dx, dz);
		if (length < 1e-6) return blockAhead(player, distance);
		return new int[]{Mth.floor(player.getX() + dx / length * distance), Mth.floor(player.getZ() + dz / length * distance)};
	}

	/** Velocidad de giro: tranquila en giros pequeños, más rápida al tener que darse la vuelta (como una persona). */
	private static float turnSpeed(LocalPlayer player, double[] point) {
		float error = Math.abs(Mth.wrapDegrees(HumanLook.yawTo(player, point[0], point[1]) - player.getYRot()));
		return Mth.clamp(error * 0.35f, WALK_TURN_SPEED, MAX_TURN_SPEED);
	}

	/**
	 * El camino ha terminado pero el jugador aún no está dentro del radio del destino: se camina directo hacia él
	 * un momento. Si no llega, se cuenta como fallo y se recalcula (antes se recalculaba cada 2 ticks sin moverse).
	 */
	private void finalApproach(Minecraft mc, LocalPlayer player) {
		if (++finalApproachTicks > FINAL_APPROACH_TICKS) {
			finalApproachTicks = 0;
			logEvent("fin del camino sin llegar al destino (a " + Math.round(Math.hypot(goal.x - player.getX(), goal.z - player.getZ()))
					+ " m): recalculando");
			path = null;
			if (++failures > 5) {
				status = Status.FAILED;
				logEvent("FALLIDO: el destino no es alcanzable");
			}
			return;
		}
		float yawError = Math.abs(look.steerTowards(player, goal.x, goal.z, WALK_TURN_SPEED));
		input.forward = yawError < TURN_IN_PLACE_ANGLE;
		WorldGrid grid = grid(mc);
		int feetY = groundFeetY(player);
		input.jump = stepUpAhead(grid, player, feetY) || (player.horizontalCollision && player.onGround() && !wallTooHighAhead(grid, player, feetY));
	}

	/** Llegada: dentro del radio en horizontal y a la altura (en niveles de bloque) admitida para este destino. */
	private boolean hasArrived(LocalPlayer player) {
		double dx = goal.x - player.getX(), dz = goal.z - player.getZ();
		int levelDifference = Math.abs(playerNode(player).y() - Mth.floor(goal.y));
		return Math.sqrt(dx * dx + dz * dz) <= radius && levelDifference <= maxLevelDifference;
	}

	// ------------------------------------------------------------------ cálculo asíncrono

	private void requestContinuation(Minecraft mc) {
		if (pending != null) return;
		pending = AsyncPathfinder.submit(request(mc, path.last(), goal, radius, false), false);
		pendingIsContinuation = true;
		pendingSubmittedAtMs = System.currentTimeMillis();
		logEvent("pidiendo continuación desde " + path.last());
	}

	/**
	 * Sin camino normal: puede que el jugador esté en una cornisa o un hueco del que sólo se sale saltando abajo
	 * (pathdebug 11-12 16:01: muro de 2 bloques a un lado y caída de 7 al otro → "sin camino" en bucle). Se repite la
	 * búsqueda admitiendo caídas con daño, hasta las que la vida permite sin bajar de la de huida.
	 * @return true si se ha lanzado la búsqueda de escape
	 */
	private boolean tryEscapeSearch(LocalPlayer player) {
		int escapeDrop = allowedEscapeDrop(player);
		if (escapeDrop <= AStarPathfinder.MAX_DROP) return false;
		logEvent("sin camino: se buscan salidas con caídas de hasta " + escapeDrop + " bloques");
		pending = AsyncPathfinder.submit(request(Minecraft.getInstance(), playerNode(player), goal, radius, false, escapeDrop), false);
		pendingIsEscape = true;
		pendingIsContinuation = false;
		pendingSubmittedAtMs = System.currentTimeMillis();
		return true;
	}

	/**
	 * Caída máxima en modo escape: cada bloque por encima de {@link AStarPathfinder#MAX_DROP} quita un punto de vida;
	 * se admite el daño que deja al jugador por encima de la vida de huida (con un punto de margen).
	 */
	private int allowedEscapeDrop(LocalPlayer player) {
		double reserve = cfg.retreatHealthRatio * player.getMaxHealth() + ESCAPE_HEALTH_MARGIN;
		int affordableDamage = (int) Math.floor(player.getHealth() - reserve);
		if (affordableDamage <= 0) return AStarPathfinder.MAX_DROP;
		return Math.min(cfg.escapeMaxDrop, AStarPathfinder.MAX_DROP + affordableDamage);
	}

	private void collectPendingResult(LocalPlayer player) {
		if (pending == null || !pending.isDone()) return;
		Path result = resultOf(pending);
		boolean continuation = pendingIsContinuation;
		pending = null;
		logEvent((continuation ? "continuación" : "camino") + " recibido: " + result.nodes().size() + " puntos, "
				+ result.rawNodes().size() + " nodos, completo=" + result.complete() + ", "
				+ (System.currentTimeMillis() - pendingSubmittedAtMs) + " ms");

		if (continuation && path != null) {
			if (result.nodes().size() >= 2) {
				path = stitch(path, index, result);
				lastDebugPath = path;
				index = 0;
			} else if (index >= path.nodes().size()) {
				path = null; // no hay continuación: recalcular desde la posición actual
			}
			return;
		}

		boolean wasEscapeSearch = pendingIsEscape;
		pendingIsEscape = false;
		if (result.nodes().size() < 2 && !wasEscapeSearch && tryEscapeSearch(player)) return;
		if (result.nodes().size() < 2) {
			logEvent("sin camino (fallo " + (failures + 1) + ")");
			if (++failures > 5) {
				status = Status.FAILED;
				logEvent("FALLIDO: sin camino tras varios intentos");
			}
			else ticksUntilRetry = 10;
			return;
		}
		int segmentEnd = nearestSegmentEnd(result.nodes(), player);
		if (segmentEnd < 0) {
			logEvent("camino descartado: el jugador está lejos de él");
			ticksUntilRetry = 0; // camino calculado desde otro sitio: calcular uno nuevo
			if (path != null) repathRequested = true;
			return;
		}
		path = result;
		lastDebugPath = result;
		index = segmentEnd;
		finalApproachTicks = 0;
		resetProgressWatch();
	}

	/** Lo que queda del camino actual seguido de la continuación (sin repetir el nodo de unión). */
	private static Path stitch(Path current, int fromIndex, Path continuation) {
		List<Node> nodes = new ArrayList<>();
		List<Node> remaining = current.nodes();
		for (int i = Math.min(fromIndex, remaining.size()); i < remaining.size(); i++) nodes.add(remaining.get(i));
		List<Node> extra = continuation.nodes();
		for (int i = 1; i < extra.size(); i++) nodes.add(extra.get(i));
		List<Node> raw = new ArrayList<>(current.rawNodes());
		List<Node> extraRaw = continuation.rawNodes();
		for (int i = 1; i < extraRaw.size(); i++) raw.add(extraRaw.get(i));
		return new Path(nodes, continuation.complete(), raw);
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
		pendingIsEscape = false;
	}

	private static Path resultOf(Future<Path> future) {
		try {
			return future.get();
		} catch (InterruptedException | ExecutionException | java.util.concurrent.CancellationException e) {
			return new Path(List.of(), false);
		}
	}

	/**
	 * Prepara una petición de cálculo y su monitor de depuración (se guarda para dibujar la búsqueda en vivo).
	 * @param prefetch true si es un precálculo del siguiente destino
	 */
	private AsyncPathfinder.Request request(Minecraft mc, Node start, Vec3 target, double goalRadius, boolean prefetch) {
		return request(mc, start, target, goalRadius, prefetch, AStarPathfinder.MAX_DROP);
	}

	/**
	 * @param maxDrop Caída máxima admitida (bloques); más de {@link AStarPathfinder#MAX_DROP} sólo en modo escape
	 */
	private AsyncPathfinder.Request request(Minecraft mc, Node start, Vec3 target, double goalRadius, boolean prefetch,
										   int maxDrop) {
		Node goalNode = new Node(Mth.floor(target.x), Mth.floor(target.y), Mth.floor(target.z));
		SearchMonitor monitor = new SearchMonitor(start, goalNode);
		if (prefetch) prefetchSearch = monitor;
		else currentSearch = monitor;
		// margen: el jugador da por alcanzado un punto a cierta distancia de su centro
		return new AsyncPathfinder.Request(grid(mc), cfg.pathMaxNodes, cfg.pathHeuristicWeight,
				start, goalNode, Math.max(0.5, goalRadius - 0.7), target.x, target.z, maxLevelDifference, maxDrop, monitor);
	}

	private WorldGrid grid(Minecraft mc) {
		return new WorldGrid(mc.level, blockedPositions, avoidPoints, avoidRadius);
	}

	/**
	 * Nodo que ocupa el jugador (bloque de los pies), teniendo en cuenta suelos de colisión baja como la nieve.
	 * @param player Jugador
	 * @return Nodo de los pies
	 */
	public static Node playerNode(LocalPlayer player) {
		int nodeY = player.onGround() && !player.isInWater()
				? AStarPathfinder.groundedNodeY(player.getY())
				: (int) Math.floor(player.getY() + 0.5);
		return new Node(player.getBlockX(), nodeY, player.getBlockZ());
	}
}
