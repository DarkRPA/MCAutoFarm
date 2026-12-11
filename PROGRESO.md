# Progreso del desarrollo — SAO AutoFarm

Documento de traspaso entre sesiones. Léelo antes de tocar código; el uso del mod está en `README.md`.

## Objetivo
Mod Fabric **solo cliente** para Minecraft 26.3 (servidor SAOWorld) que detecta mobs/recursos (modelos
ModelEngine), los muestra en JourneyMap como *spots* y automatiza farmeo, rutas, planes por recursos y combate.

## Entorno y compilación
- JDK 25 en `~/Descargas/jdk-25.0.5.0.3`. Compilación oficial: `JAVA_HOME=~/Descargas/jdk-25.0.5.0.3 ./gradlew build`
  → `build/libs/sao-autofarm-0.1.0.jar`.
- En el sandbox del agente Loom no arranca (sockets Unix bloqueados): el agente compila con `javac` contra los jars
  de MC/Fabric copiados en el scratchpad y ejecuta los tests con el JUnit standalone; el usuario lanza Gradle.
- `tools/extract_pack.py <resourcepack.zip>` regenera `src/main/resources/assets/saoautofarm/catalog.json`
  (tipos de modelo, herramienta, iconos, drops estimados). Traducciones al español en
  `src/main/resources/assets/saoautofarm/names_es.json` (compartidas con el mod; antes en `tools/`).
- Compilación manual del agente: los jars están en la caché de Gradle del usuario (`~/.gradle/caches/modules-2` +
  `~/.gradle/caches/fabric-loom/minecraftMaven/.../minecraft-merged-deobf-26.3.jar`); `javac` con todos ellos y
  tests con el launcher de JUnit (`-Djava.io.tmpdir=$TMPDIR` porque /tmp es de sólo lectura en el sandbox).

## Mecánicas de SAOWorld confirmadas
- Bones del modelo = `item_display` (`item_model = modelengine:<modelo>/<hueso>`) montados en un `area_effect_cloud`.
  **La hitbox real es una entidad `interaction`** en la misma posición (se apunta y se golpea a esa).
- Combate: espada equipada → clic derecho entra en modo combate → teclas 1-9 lanzan skills → clic derecho sale.
- Recolección: herramienta por tipo (pico minerales, hacha árboles, tijeras hierbas) y golpear.
- El árbol talado **no desaparece**: cambia de aspecto (tocón). Los nombres de item del servidor vienen en
  versalitas con glifos privados (`util/Text.clean`).

## Estado (2026-12-10)
Hecho y con tests (39): catálogo, escáner, spots por rejilla, JourneyMap, A*, combate con retirada, farmeo,
3 planes, aprendizaje de drops, menú y HUD.

Últimos cambios:
1. Plan por recursos lista **todos** los recursos (aprendidos → estimados por catálogo → sin fuente).
2. Hitbox = entidad `interaction`; recolección termina al ganar inventario; el aspecto del recurso agotado se aprende
   (`DropStats.depleted`) y se ignoran recursos con ese aspecto.
3. Golpes manuales detectados por gesto + rayo de la mirada contra el modelo (aprende drops sin el bot).
4. **Rotación entre spots** (`farm/plan/SpotRotation`): al agotarse un spot (6 s sin objetivos) se va al más cercano
   no visitado con el mismo tipo; *Farmear ∞* y el plan por recursos rotan; la Ruta mantiene su orden.
5. Items y modelos traducidos al español; prevalece el nombre real del servidor en cuanto se ve en el inventario.
6. **Sin esperas y movimiento humano** (config v5):
   - Spot agotado = no queda ningún objetivo en todo el spot → se cambia al instante (`zoneExhaustedSeconds` = 0).
     Al viajar, si ya se ve un objetivo del spot se empieza a farmear sin ir al centro.
   - A* ponderado (`pathHeuristicWeight` 1.6) y cancelable, calculado en hilos aparte (`path/AsyncPathfinder`).
     Mientras se farmea se precalcula el camino al siguiente spot (`Plan.peekNextZoneId` + `PathExecutor.prefetch`).
     Los caminos parciales se continúan antes de llegar al final.
   - Recorrido suavizado (`path/PathSmoothing`: apunta al nodo más lejano en línea recta) y giro de cámara con
     inercia, frenada y temblor (`control/HumanLook`); el apuntado a objetivos también es suavizado.
   - Correr saltando en tramos rectos, planos y con techo libre (`sprintJump`).
   - Nota: el A* en segundo plano lee el `ClientLevel` desde otro hilo; si un chunk cambia durante la lectura se
     captura la excepción y se reintenta.
7. **Caminos rectos y vallas:**
   - El A* penaliza cambios de dirección y su resultado se simplifica en el hilo de cálculo a tramos rectos largos
     (`PathSmoothing.simplify`); un tramo vale si se recorre en línea recta siguiendo el relieve (sube 1, baja ≤2,
     el ancho del cuerpo no toca paredes ni precipicios). El ejecutor sigue puntos de paso, redondea las curvas y
     salta escalones antes de chocar.
   - `WorldGrid`: bloques con colisión de más de 1 de alto (vallas, muros) no se pisan y bloquean el bloque superior.
   - Atasco: a los 10 ticks salta y se mueve de lado; a los 30 marca el bloque de delante como obstáculo (solo para
     ese viaje) y recalcula.

8. **Combate en farmeo:**
   - Bucle activar/desactivar modo combate: el hotbar NO muestra iconos `saoworld:skills/` (al menos en el dump),
     así que la detección siempre decía "fuera" y se repetía el clic. Ahora `combat/CombatModeTracker` recuerda el
     estado según sus propios clics (los iconos de skills, si aparecen, lo confirman). Se camina hasta el mob y el
     modo se activa a < 7 bloques.
   - Mobs: el spot sólo indica dónde suelen estar; se cazan mobs del tipo del spot a ≤ `mobHuntRadius` (48) del
     jugador aunque estén fuera del spot, también durante el viaje.
   - `/saf dump` añade `modoCombateSegunBot`, componentes del item en mano, mano secundaria y efectos para
     descubrir cómo detectar el modo combate.

9. **Saltos imposibles (+2 / losas):** `BlockGrid.collisionTop` + `AStarPathfinder.floorY/riseReachable`: el A* y
   el suavizado sólo admiten subidas reales ≤ 1,15 (desde una losa a un bloque un nivel arriba hay 1,5). El
   ejecutor usa el último nivel pisado mientras está en el aire, sigue la línea del tramo con "persecución pura"
   (vuelve a la línea si se desvía), no salta contra paredes ≥ 2 y detecta atascos por avance horizontal.

10. **Huida, muerte y mobs inalcanzables** (`combat/CombatController` reescrito):
   - Huida hasta perder el agro: sin daño `aggroLossSeconds` (8) y mob a > `aggroSafeDistance` (16); si llega al
     punto y aún hay agro sigue huyendo desde la posición actual del mob; si el camino falla prueba otros ángulos.
   - Recuperación: si nos atacan con vida ≥ umbral de huida, se pelea (antes volvía a huir en bucle). Si la vida no
     sube en 15 s (servidor sin regeneración) se continúa con vida ≥ 1,6 × umbral.
   - Muerte/reaparición: se reinicia el combate y el modo combate; el farmeo espera en la pantalla de muerte y
     sigue con el plan al reaparecer.
   - Persecución sin golpes ni acercamiento en `unreachableTargetSeconds` (20) → mob ignorado
     `unreachableIgnoreSeconds` (120) y cambio de objetivo.

11. **`/saf pathdebug`** (`debug/PathDebugExporter`, `debug/PathDebugCommand`): JSON con jugador, estado del
    ejecutor (destino, fallos, bloques marcados, historial de ~60 eventos), último camino (puntos de paso y nodos
    A* — `Path.rawNodes`), proyección 3D de bloques (paleta + filas de índices + mapa "de pie") y mapa ASCII
    cenital. El ejecutor conserva el último destino/camino aunque se pare.

12. **Huida inteligente** (`combat/FleePlanner`): 16 direcciones a `fleeHopDistance` (12) bloques; puntúa distancia
    a todos los mobs (≤48 m), alejarse del agresor, no cambiar de rumbo bruscamente y penaliza fuerte los tramos que
    pasan a < 6 bloques de un mob. Tramos cortos recalculados cada segundo con `PathExecutor.retarget` (sigue el
    camino viejo mientras calcula el nuevo). Durante la huida el A* encarece pasar a < 8 bloques de un mob
    (`BlockGrid.extraCost`, `PathExecutor.setAvoidPoints`). Eliminado `retreatDistance` de la config.

13. **Bug del índice congelado** (detectado con `/saf pathdebug`): al ir en línea recta a puntos lejanos el jugador
    no pasaba cerca del punto actual y el índice no avanzaba; al no ver más de 3 puntos por delante, daba vueltas
    en el último visible sin pedir la continuación. Ahora `PathSmoothing.nextWaypointIndex` revisa toda la ventana,
    el índice salta al punto al que se apunta en línea recta y un vigilante recalcula si en 10 s no se acerca 2
    bloques al destino. Test de regresión con los datos reales.

14. **Supervivencia primero** (`combat/MobProfile`, `MobKnowledge`, `ThreatAssessor`, `FightEstimator`):
    - Perfil por modelo de mob, persistido en `<servidor>/mobs.json`: daño por golpe (bajada de vida ≤10 ticks tras
      el evento de daño), cadencia, alcance, velocidad (desplazamiento entre escaneos) y tiempo en matarlo.
    - Estimación: el objetivo primero y luego los demás por orden de llegada (distancia/velocidad); cada uno hace
      daño desde que llega hasta que muere; × `fightSafetyFactor`. Si la vida prevista < reserva (25 %): huida
      preventiva. El farmeo no empieza peleas que se prevén perdidas (mob ignorado 30 s).
    - Zona segura: ningún mob a `safeZoneRadius` acercándose; si durante la recuperación alguno se acerca o nos
      golpean, se vuelve a huir. Si huyendo nos golpean 3 veces en 5 s y la pelea contra el agresor es ganable, se
      pelea. Cristal curativo del hotbar por debajo de `healItemHealthRatio` fuera del modo combate.
    - Valores por defecto de un mob desconocido: se pelea con uno solo (para aprender), con varios se huye.
    - Cambio (petición del usuario): la estimación sólo cuenta el objetivo y los mobs que nos han golpeado al menos
      una vez en los últimos 30 s (`ThreatAssessor.hasAggro`). Contar los cercanos/que se acercan impedía pelear en
      zonas con varios mobs sin agro. La zona segura (huida y recuperación) también sólo considera mobs con agro
      que se acercan (`ThreatAssessor.approachingAggressors`).

15. **Dos atascos de `/saf pathdebug`:**
    - "Bloqueado en la nada": el A* medía la llegada desde la esquina del nodo destino y el ejecutor desde la
      posición exacta → camino "completo" sin llegar, recalculado cada 2 ticks. Ahora el A* mide desde el centro
      del nodo al destino exacto (`Request.goalX/goalZ`) con margen 0,7, y al acabar el camino sin llegar se camina
      directo al destino 2 s (`finalApproach`); si no, fallo y recálculo.
    - "+2": el bot se giraba para encarar el camino y el detector de atascos contaba el choque como pared alta,
      marcando el bloque al que miraba. Ahora no cuenta atasco con error de rumbo > 40º, gira sin avanzar con
      error > 75º (giro más rápido al darse la vuelta) y marca el bloque hacia el camino. Las escaleras empinadas
      (subidas sin 2 columnas llanas entre medias) no se unen en un tramo recto.

16. **Escaleras (pathdebug 21:04):** al pie de una escalera el índice saltaba 5 puntos de paso porque el tramo
    "ya se había pasado" en horizontal (los escalones están a 1 bloque en XZ). El bot apuntaba al punto de arriba
    y chocaba con una pared de 2. `nextWaypointIndex` ahora sólo cuenta puntos a la altura del jugador (pies
    ≥ altura del punto − 0,45; bajando hasta +1,5). Test de regresión con las coordenadas reales.

17. **Skills** (`combat/SkillCaster`, `debug/ServerFeedbackLog`): confirmado por el usuario que en modo combate
    pulsar 1-9 lanza la skill sin cambiar la selección y que el juego muestra la recarga. Antes sólo se lanzaban si
    el hotbar mostraba iconos `saoworld:skills/*` (nunca ocurre) → sólo ataques básicos. Ahora se "pulsa" la tecla
    (seleccionar slot → el cliente envía el cambio), rotando por `skillSlots`, cada `skillCastIntervalTicks`, sólo
    con el modo combate activo; si el servidor no devuelve la selección en 3 ticks se devuelve a mano. Recargas:
    se respeta la recarga vanilla del item del slot y se aprende la duración de paquetes de recarga que llegan
    ≤10 ticks tras pulsar; si no, `skillDefaultCooldownTicks`. La tecla del slot ya seleccionado (espada) no envía
    nada (limitación de vanilla). Mixins registran barra de acción, títulos, slot forzado y recargas → `/saf dump`
    ("Respuestas del servidor") para averiguar cómo muestra SAOWorld la recarga.

18. **Drops de mobs no se aprendían** (datos reales: `lutin_givre` 2 muertes sin drops, aunque el usuario tenía
    "Fragmento de escarcha" `noel:ressources/eclat_givre`): la hitbox `interaction` de ModelEngine desaparece al
    acabar la animación de muerte; para entonces el drop ya estaba en el inventario y la referencia (inventario
    al detectar la muerte) ya lo incluía. Ahora la referencia es el inventario del último golpe y la ventana dura
    6 s tras desaparecer. Nuevo `/saf olvidardrops <modelo>` para borrar datos mal medidos.

19. **Nieve por capas** (vanilla: colisión de (capas − 1) × 2/16; 1 capa no tiene colisión):
    - Con 2-4 capas (o una alfombra) los pies quedan por debajo de media altura y `floor(y + 0,5)` situaba al
      jugador DENTRO del bloque de nieve: nodo inicial roto, puntos de paso nunca alcanzados y saltos mal decididos.
      Ahora `AStarPathfinder.groundedNodeY` (bloque encima del que se pisa) en `PathExecutor.playerNode`/`groundFeetY`.
    - Las subidas se deciden con la altura real del suelo (`AStarPathfinder.rise/requiresJump`), no con el nivel
      del nodo: ≤ 0,6 andando (sin exigir espacio para saltar), ≤ 1,15 saltando (1 bloque + 2 capas = 1,125), más
      es imposible → otra ruta. Mismo nivel de nodo puede exigir salto (de 2 a 8 capas = 0,75).
    - Un bloque con nieve encima deja el nodo DOS niveles más arriba (`standableLevelAbove`); lo usan el A*, el
      suavizado (`groundNear`) y el ejecutor (`stepUpAhead`, `wallTooHighAhead`).
    - `PathSmoothing.lineWalkable`: sólo los saltos cuentan como subida (campos de nieve irregulares van en recto).
    - `nextWaypointIndex(grid, …)` mide la altura del punto de paso desde su suelo real.
    - Tests: `SnowPathfindingTest`.

20. **`/saf verpath`** (`debug/PathVisualizer`, `debug/PathDebugHud`, `path/SearchMonitor`): dibuja en el mundo
    con los *gizmos* de vanilla (`Gizmos.line/point/cuboid/circle/arrow/billboardText` dentro de
    `mc.collectPerTickGizmos()`, se emiten cada tick al final de `Bot.endTick`): camino seguido (gris recorrido,
    amarillo tramo actual, verde resto, índice de cada punto), nodos A* (azul) con los saltos marcados en naranja y
    su subida, destino y radio (rojo), bloques marcados como obstáculo, flecha hacia el punto de giro (magenta), la
    búsqueda en curso (nodos explorados recientes + mejor camino parcial, publicado por el A* cada 128
    expansiones vía `SearchMonitor`) y el precálculo (azul oscuro). Panel a la derecha: estado, destino, punto de
    paso, cálculo/precálculo (nodos, ms), pies (y, nodo, suelo real), decisión de movimiento
    (`PathExecutor.movementDecision`: andar / subir andando / saltar escalón / subida imposible...), teclas y
    último evento.

21. **Skills y ataque básico sin tiempos muertos** (config v6). El usuario confirmó: la recarga se ve en un HUD propio
    del servidor (no hay paquetes de recarga) y las 8 teclas salvo la del arma tienen skill. Causas del retraso:
    con 8 teclas y 12 ticks entre pulsaciones cada tecla se pulsaba cada ~96 ticks, y una pulsación antes de tiempo
    (recarga supuesta de 80 ticks) se perdía y se esperaba otra recarga entera; además cambiar el slot localmente
    reiniciaba la carga del ataque básico del cliente en cada skill.
    - `combat/SkillScheduler` (lógica pura, `SkillSchedulerTest`): por tecla aprende la recarga por búsqueda binaria
      entre cota inferior (pulsación rechazada) y superior (pulsación confirmada); pulsa en la cota superior cuando
      están a ≤ `skillRetryTicks`; una pulsación sin confirmar se reintenta pronto. Teclas nunca confirmadas: cada
      `skillDefaultCooldownTicks`; `skillCooldownTicks[i]` > 0 la fija a mano. Separación mínima
      `skillCastIntervalTicks` = 4; entre las listas, la que lleva más esperando.
    - `combat/SkillCaster`: envía `ServerboundSetCarriedItemPacket` sin tocar la selección local; si el servidor no
      devuelve el arma (`handleSetHeldSlot` → `onServerSelectedSlot`) reenvía el slot del arma tras ping + 2 ticks.
      Confirmación: un `item_display` de ModelEngine NUEVO (id de entidad mayor que el máximo al pulsar) a ≤ 10
      bloques cuyo modelo es IGNORE o desconocido (los efectos de skills: `crazy_cutting`, `slice_n_dice`...), o un
      paquete de recarga. Atribución a la pulsación cuya llegada prevista (pulsación + ping) está más cerca. Al
      cambiar de arma se olvida lo aprendido. **Sin verificar en juego** que los efectos aparezcan como modelos.
    - `combat/AttackTiming` (`AttackTimingTest`): golpe básico en el tick que maximiza daño/tick sin bajar de 0,9 de
      carga (crítico/barrido); con hitbox seleccionable se golpea en cuanto está bajo la mira (antes se exigía
      además ≤ 12º de error); skills con ≤ 20º.

22. **Catálogo desde el paquete del servidor** (`catalog/PackCatalogBuilder`, `catalog/ServerPackCatalogUpdater`,
    `mixin/DownloadedPackSourceMixin`): `DownloadedPackSource.loadRequestedPacks` (HEAD) da las rutas de los
    paquetes del servidor ya descargados; en un hilo aparte se genera el catálogo (port de `extract_pack.py`,
    ~300 ms, mismo resultado salvo desempates que en Python dependían del orden de un `set`), se guarda en
    `config/saoautofarm/server_pack_catalog.json` con `sourcePacks` (nombres = sha1; si no cambian no se
    regenera) y se recarga en el hilo del juego (`Bot.reloadCatalog` → `EntityCatalog.replaceContentsWith`,
    redibuja el mapa, mensaje en el chat). Capas: catálogo incluido → del servidor → `catalog_overrides.json`.
    - Descubierto: el servidor regenera el paquete en cada sesión y los nombres de las texturas están ofuscados y
      cambian entre versiones (`p8.png` → `re.png`): los iconos del catálogo incluido quedaban obsoletos.
    - Paquete del 10-12: 78 modelos nuevos (arañas, tarántulas, golem de estaño, mobs "nommé"...) y 28 recursos;
      traducidos en `names_es.json` y `catalog.json` regenerado. Nombres de items: diccionario → `es_es` del
      paquete (sólo trae `saoworld_flora`) → id; en el juego prevalece el nombre real visto en el inventario.
    - Tests: `PackCatalogBuilderTest` (zip sintético).

23. **Recarga global del arma** (dump real 11-12, `combat/WeaponCooldownGate`, `WeaponCooldownGateTest`): el
    servidor SÍ envía recargas: tras cada golpe o skill lanzada llega `saoworld:weapon_attack 6 ticks` (≈ ping
    después) y al acabar `… 0 ticks`. El arma trae en `custom_data` `saoitems:abilities = ATTACK_EPEE_LONGUE,
    LEFT_CLICK, 0.33, 0.4` (golpe cada 0,33 s, 0,4 de stamina). Errores de la versión anterior:
    - Cualquier paquete de recarga confirmaba la skill pendiente (también el de 0 ticks y los de golpes básicos) →
      recargas aprendidas absurdas (`101-707t`). Ahora sólo confirma una recarga del grupo
      `weaponCooldownGroup` con duración > 0 cuya causa sea una pulsación de skill.
    - Se pulsaban skills cada 4 ticks dentro de la recarga del arma → el servidor las ignoraba.
    - El golpe básico esperaba la carga vanilla (~12,5 ticks) en vez de los ~6 del servidor.
    La puerta: tras cada acción espera la respuesta (ping + 2 ticks); con recarga, lista en
    llegada + duración − ping + 1 (la acción llega al servidor justo al acabar). Skills y golpes esperan a la
    puerta; si el servidor nunca envía la recarga (otro servidor), no limita y el golpe usa `AttackTiming`.
    - `/saf dump` ya no recorta `itemEnMano` (para ver todos los datos `saoitems:` del arma).
    - Sin verificar: si la carga vanilla afecta al daño en SAOWorld (si los golpes cada 6 ticks hicieran menos daño,
      habría que volver a `AttackTiming`). La stamina (0,4 por golpe) no se controla.

24. **Bucle de "llegada" bajo un saliente** (pathdebug 11-12 12:57): mob (`lutin_givre`) a y=70,7 sobre un
    saliente, bot al pie a y=68. `hasArrived` admitía 3,5 bloques de diferencia vertical y el A* ±3 niveles →
    "destino"/"llegada" cada tick sin moverse, y el combate (distancia 3D 3,3 > alcance) volvía a pedirlo. No era
    el salto. Ahora `PathExecutor.goTo(destino, radio, niveles)`: entidades (combate, recolección) con
    `ENTITY_MAX_LEVEL_DIFFERENCE` = 1, lugares (spots, `/saf ir`) con 3; la llegada se mide por niveles de bloque
    (`playerNode` vs `floor(goal.y)`) y el A* usa el mismo margen (`setGoalMaxLevelDifference`, vía `Request`).
    Test: `SnowPathfindingTest.entityOnALedgeIsOnlyReachedAtItsHeight`.

25. **Un tipo de mob nunca elegido** (dump 11-12 13:04, `bonhomme_corrompu`: 0 muertes). Dos causas:
    - El generador del catálogo lo marcaba como jefe (+1000 de penalización en `pickTarget`): sólo se elegía si
      no había otro mob. Quitado de `BOSSES` (Java y Python) y del `catalog.json`. El catálogo del servidor
      guardado lleva `rulesVersion` (`PackCatalogBuilder.RULES_VERSION` = 2): si cambian las reglas se regenera
      al entrar aunque el paquete sea el mismo.
    - `wouldWin` usaba `ticksToKill` = 100 por defecto para un mob nunca matado; con 4,2 de daño cada 24 ticks
      la pelea salía perdida → se evitaba siempre y nunca se aprendía. `MobKnowledge.profileForEstimate` supone
      el tiempo medio de los tipos ya matados (sin modificar lo aprendido). Test: `MobKnowledgeEstimateTest`.

26. **Sin golpes básicos** (dump 11-12 13:04): en `engage` la skill iba siempre primero y salía con `return`; con
    las 8 teclas "sin confirmar" venciendo a la vez (cada 80 t, una cada 4 t) ocupaban todos los huecos de la
    recarga del arma → 0 golpes. Ahora se alternan (`lastWeaponAction`): si el golpe es posible y la última acción
    fue una skill, toca golpe. Los golpes se registran en el log del dump ("golpe"; log ampliado a 120 entradas).
    - En ese dump ninguna pulsación de skill provocó la recarga del arma (8 seguidas sin respuesta) → las skills
      siguen sin señal de confirmación fiable: no se aprende su recarga y se pulsan a ciegas cada 80 t.
    - `/saf dump` incluye "== Barras de jefe" (`debug/BossBarDump`, `mixin/BossHealthOverlayAccessor`): texto,
      progreso, códigos de glifos y componente de cada barra. Objetivo: ver si BetterHud dibuja ahí las recargas
      de las skills para leerlas directamente. Pendiente de un dump con skills en recarga.

27. **`/saf estimacion`** (`ui/FightEstimationCommand`): alterna `preventiveRetreat` y lo guarda en config.json.
    Desactivada: `wouldWin` siempre true y sin huida preventiva; la huida por vida baja (`retreatHealthRatio`) sigue.

28. **Modo combate perdido sin enterarse** (dump 11-12 13:26): `CombatModeTracker` sólo recuerda sus propios
    clics; el servidor salió del modo combate y el bot siguió pulsando skills que sólo cambiaban de item (381 "no
    devolvió el arma", ningún `slotForzado`). Señal fiable: en modo combate el servidor devuelve la espada tras cada
    pulsación. `SkillCaster.consecutiveUnansweredPresses` ≥ 2 → `CombatController.detectLostCombatMode` olvida el
    modo y `prepareCombatMode` lo reactiva (log "modoCombate").
    - `MobProfile.recordKill`: con ≥ 3 muertes una medida se limita a 2× lo aprendido (cerf_noel pasó de 39 a 706
      ticks y la estimación evitaba ciervos solos). `targetFirstHitTick` se reinicia al cambiar a otro agresor.
      Los perfiles ya inflados no se corrigen solos del todo: `/saf olvidar cerf_noel`.
    - Barras de jefe: BetterHud dibuja ahí el panel del jugador (vida 128, nivel, nombre, dinero) con fuentes
      `betterhud:hud_saoworld_*`; fuera de modo combate no hay recargas de skills. Falta un dump EN modo combate.

29. **Prioridad de las fuentes de cada item** (`farm/plan/SourcePriorities`, `SourcePrioritiesTest`): por item y
    modelo, niveles 1 (primero) a 9; sin configurar = 1 (comportamiento anterior). Se guarda por servidor en
    `<servidor>/priorities.json` (sólo los ≠ 1). `Plan.targetPriority` (ResourcePlan: la del item pendiente vía
    `PlanContext.sourcePriority`, implementado en Bot) → `FarmController.pickTarget` puntúa
    `prioridad × 100000 + distancia (+1000 jefe)`: siempre el mejor nivel a la vista; el siguiente sólo si no queda
    ninguno. UI: pestaña "Plan por recursos", al seleccionar un item aparece "Prioridad al matar" con sus fuentes
    (`Bot.knownSources`: aprendidas + catálogo, máx. 6 filas) y botones ▲▼ (`FarmScreen.PriorityChange`).
    - No afecta a la elección de spot (sigue por tasa esperada / avistamientos de las fuentes).

30. **Menú de ajustes** (`ui/ConfigScreen`, `config/Setting`, `config/ConfigSettings`, `ConfigSettingsTest`):
    botón "Ajustes" en el menú principal y `/saf ajustes`. Se genera por reflexión de los campos de `ModConfig`
    con `@Setting(category, label, description, min, max, listSize, appliesOnRejoin)`: un ajuste nuevo sólo hay
    que anotarlo. Booleanos = botón Sí/No; números, texto y listas (separadas por comas) = caja de texto validada
    (etiqueta en rojo si no es válido). Guardar aplica todo y escribe config.json sólo si todo es válido; "Valores
    por defecto" rellena los controles sin guardar. `appliesOnRejoin` (marcados con *): las recargas de skills,
    que `SkillScheduler` lee al crearse en `onJoin`. `configVersion` no es editable.

31. **Huida: persecución en lugar de "se acerca"** (`combat/PursuitDetector`, `PursuitDetectorTest`). Antes un mob
    con agro "se acercaba" si la distancia bajaba > 0,03 b/t en una medida de 10 ticks: el movimiento del propio
    jugador o un tramo de la ruta de patrulla bastaba y la huida/recuperación no terminaba. Ahora cada 10 ticks se
    mide el desplazamiento DEL MOB y cuenta si apunta al jugador (fracción hacia él ≥ `pursuitMinAlignment` 0,8),
    avanza ≥ `pursuitMinSpeed` 0,03 b/t hacia él y se repite `pursuitRequiredSamples` (3) medidas seguidas. Los
    tres umbrales están en el menú de ajustes (Combate). `ThreatAssessor(MobKnowledge, ModConfig)`.

32. **Bloqueo con el mob medio bloque más alto** (dump 11-12 15:50): el combate medía el alcance hasta el ancla del
    modelo (`TrackedEntity.pos`, ~1,5 por encima del suelo del mob): 2,9 > 2,8 con la hitbox a ~1,7. El A* ya daba
    el destino por alcanzado → bucle sin golpear. Ahora `TrackedEntity.reachDistance(ojos)` (ojos → punto más
    cercano de `box()`, como vanilla) en combate y recolección; y si el camino está ARRIVED pero sigue fuera de
    alcance, `CombatController.stepTowardsTarget` camina directo hacia él (salta si choca y está más alto).
    - Probable causa de `cerf_noel tiempoMatar=2019`: el tiempo de estos bloqueos contaba como pelea.
33. **Skills en el HUD de BetterHud** (`debug/BetterHudSkillBar`): el popup de skills va en una barra de jefe con
    fuentes `betterhud:popup_skill_<clase>_<skill>_image` (icono) + `popup_skill_*_text_*` (tecla). Visto:
    `swordsman_croissant[2] swordsman_taille_ascendante[3] swordsman_percee_azur[4] swordsman_tempete_celeste[5]
    swordsman_recul_tranchant[⇧]`. Se registra cada cambio ("hudSkills" en el log) y sale en el dump. Pendiente:
    ver en un dump tras lanzar skills cómo se marca la recarga y usarlo en `SkillCaster` (confirmación/recargas).

34. **Skills guiadas por el HUD de BetterHud** (dump 11-12 15:56; el usuario confirma: sólo hay skills en 2-5 + dash
    ⇧). En recarga, sobre el icono de la skill se dibuja una capa con fuente `popup_skill_dash_image` (glifo =
    fotograma de la animación); aparece 3-14 ticks tras lanzarla y desaparece al acabar (tecla 2: ~60 ticks).
    `BetterHudSkillBar.slotStates` → ABSENT/READY/COOLDOWN por slot. `SkillCaster`: con el popup visible sólo se
    pulsan teclas READY (`chooseReadyKeyFromHud`, sin repetir una tecla en 20 ticks), un paso a COOLDOWN tras
    pulsarla confirma el lanzamiento y el paso a READY registra la recarga (`recargasHUD` en el dump). Sin popup
    (fuera de modo combate u otro servidor) sigue `SkillScheduler`. El popup sólo aparece en modo combate.

35. **Escape de cornisas** (pathdebug 11-12 16:01): el jugador acabó en un hueco de una cornisa (muro de 2 bloques
    a un lado, caída de 7 al otro). El A* sólo admite caídas de `MAX_DROP` = 3 → "sin camino" en bucle con todos
    los destinos. Ahora, si una búsqueda normal no encuentra camino, `PathExecutor.tryEscapeSearch` la repite al
    momento con `AStarPathfinder.setMaxDrop(n)` (vía `Request.maxDrop`): caídas mayores con coste
    `FALL_DAMAGE_COST_PER_BLOCK` = 25 por bloque de daño (sólo si no hay alternativa). n = 3 + daño admisible sin
    bajar de `retreatHealthRatio` (+1 de margen), tope `escapeMaxDrop` (12, en ajustes → Movimiento).
    Tests: `SnowPathfindingTest.ledgeWithOnlyALongDrop…`, `escapeModeStillPrefersAHarmlessRoute`.
    - No corregido: por qué se pasó del final del camino y cayó al hueco (2 bloques por debajo del último nodo).

36. **Elección de objetivo según el trayecto, no la línea recta** (`farm/TravelCostEstimate`,
    `TravelCostEstimateTest`): `FarmController.pickTarget` puntuaba con la distancia 3D al ancla del modelo, así que
    un mob 20 bloques más arriba parecía "al lado". Ahora: horizontal + subida × `targetClimbWeight` (3) + bajada ×
    `targetDescentWeight` (1), con la altura de los pies del objetivo (`box().minY`). Ambos en ajustes → Farmeo.
    La prioridad por item (punto 29) sigue mandando por encima.

37. **Versión 0.2.0** (puntos 19-36): `gradle.properties` version=0.2.0, `CHANGELOG.md`, descripción para la
    página del mod en `docs/DESCRIPCION.md`, portada `docs/portada.png` e icono `assets/saoautofarm/icon.png`
    (declarado en fabric.mod.json), ambos generados con `tools/generate_cover.py <versión>` (PIL + fuentes Inter
    del sistema; diseño original, sin logos de terceros). Tag git local `v0.2.0`.

38. **Mobs de decorado junto a NPC** (dump 11-12 16:40: 4 `cerf_noel` tirando del trineo de un NPC `mannequin`;
    el bot los perseguía porque sueltan el item buscado). Dos reglas:
    - `detect/DecorativeMobRule` (+test): en `EntityScanner.scan` los mobs a ≤ `decorativeNpcRadius` (8, 0 = off) en
      horizontal y ≤ 4 en vertical de una entidad `Mannequin` o de un modelo NPC quedan `TrackedEntity.decorative`.
    - `combat/NoDamageDetector` (+test): tras `attacksWithoutDamageLimit` (2) ataques (`registerHit`) sin señal de
      daño, `scanner.markDecorative` (para la sesión) y se cambia de objetivo. Señales: la vida baja (si es legible) o
      cambia `TrackedEntity.tintSignature()` (DYED_COLOR / CUSTOM_MODEL_DATA de los huesos: ModelEngine tiñe de rojo
      al recibir daño). Como los mobs de ModelEngine dan `vida=?`, sólo se aplica si la vida es legible o si ya se
      vio el tinte de daño en la sesión (si el servidor no tiñe, nunca abandona mobs reales). SIN VERIFICAR en juego
      que el servidor tiña los huesos: mirar `tinteDañoConfirmado` en el dump.
    - Los decorativos no son objetivos, no crean spots, no cuentan como amenaza ni para huir (`farmable()`,
      `isRealMob()`, `nearest`). El dump los marca `DECORATIVO`.

39. **Abeto de Navidad (`sapin_noel`) como recurso** (dump 11-12 17:32: "Cosecha de invierno 1/20" al talarlo con
    hacha). Estaba en IGNORE_PATTERNS como decorado. Ahora regla de recurso AXE/wood en `PackCatalogBuilder`,
    `extract_pack.py` y catalog.json (drops de la familia "sapin"); `RULES_VERSION=3` para regenerar el catálogo
    del servidor al entrar; nombre "Abeto de Navidad" en names_es.json. Test `catalog/ModelClassificationTest`.
    Ojo: la regla de decorado junto a NPC (punto 38) sólo aplica a mobs; un abeto decorativo en una ciudad sí
    se intentaría talar.

40. **Mobs que aparecen al recolectar** (dump 11-12 17:40: al talar un `sapin_noel` aparece un `sapin_maudit`).
    `farm/HarvestSpawnWatch` (+test) anota dónde/cuándo se recolecta; `FarmController.engageHarvestSpawn` (antes del
    harvester, en estado FARM) cancela la recolección y ataca a un mob real si: su modelo está en `harvestSpawnMobs`
    (por defecto `sapin_maudit`) y está a ≤ `harvestSpawnRadius` (10) del jugador, o apareció (firstSeenTick) en
    ±`harvestSpawnWindowSeconds` (20) de recolectar y a ≤ radio del recurso. Ignora jefe/estimación previa (la
    huida por vida sigue). Además `EntityScanner.withinHeightOf`: la Interaction se empareja si el ancla cae dentro
    de su altura ±2 (el sapin_maudit tiene el ancla 6 bloques sobre la base y antes cogía el area_effect_cloud).

41. **Corrección del punto 40** (dump 11-12 17:45: talando abetos acabó matando ciervos). La ventana contaba desde
    el último golpe al árbol hacia atrás, así que mobs que ya rondaban contaban como invocados, y los ciervos que
    reaparecían junto al árbol encadenaban peleas. Ahora `HarvestSpot` guarda `startTick`/`lastTick`: el mob debe
    aparecer tras empezar a recolectar y su tipo no puede haberse visto antes en la sesión
    (`noteModelSeen` con el `firstSeenTick` de cada mob). Los modelos de `harvestSpawnMobs` siguen sin restricción.
    Si un ciervo ataca al jugador, el combate defensivo responde (comportamiento previo, intencionado).

42. **Animación de aparición invulnerable**: el sapin_maudit no recibe daño mientras aparece y la regla de "2
    ataques sin daño" (punto 38) lo marcaba como decorado. `NoDamageDetector.onAttack(tick, edad, gracia)` no
    cuenta ataques en los primeros `spawnGraceSeconds` (8) desde `firstSeenTick`, y los modelos de
    `harvestSpawnMobs` nunca se abandonan por no recibir daño (`CombatController.isKnownHarvestSpawn`).

43. **El plan de madera perseguía ciervos** (dump 11-12 17:53; drops.json del usuario: `cerf_noel` con
    `bois_sapin_noel` 1 vez en 113 muertes, `sapin_noel` con `viande_renne` 1 en 18). Causa: ventanas de
    aprendizaje de drops mezcladas (madera talada durante la ventana de 6 s tras matar un ciervo). Arreglos:
    - `DropStats.modelsDropping` sólo devuelve fuentes fiables (`isReliableSource`: con ≥ 20 muertes, tasa ≥ 3 %).
      Test `DropSourceReliabilityTest`. Corrige ya los datos contaminados del usuario sin borrarlos.
    - `DropLearner.windowMixesSources`: se descarta la medición de un mob si se golpeó un recurso desde su último
      golpe, y la de un recurso si murió un mob hasta 6 s antes de empezar.

## Pendiente
- **Skills:** pedir un `/saf dump` tras una pelea: comprobar en "Respuestas del servidor" que aparecen líneas
  "tecla N lanzada (efecto <modelo>)" y que las recargas aprendidas tienen sentido. Si no aparecen efectos, buscar
  otra señal de lanzamiento (el HUD del servidor es BetterHud: barras de jefe con glifos).
- **Cristal curativo:** se supone que se usa con clic derecho; confirmar en juego (desactivar con useHealingItems).
- Probar en juego los cambios anteriores (talar robles con plan por recursos, rotación), la nieve,
  `/saf verpath` y el mensaje "Catálogo actualizado" al entrar al servidor.
- **Deuda técnica:** `AGENTS.md` prohíbe lambdas; el código nuevo ya no las usa, pero quedan ~120 en código
  anterior (sobre todo `ui/FarmScreen`, `drops/DropStats`, `ui/Commands`, `zones/ZoneStore`, `combat/CombatController`).
