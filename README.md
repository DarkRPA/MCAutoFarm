# SAO AutoFarm (Fabric 26.3, solo cliente)

![Portada](docs/portada.png)

Versión **0.2.0** · cambios en [CHANGELOG.md](CHANGELOG.md) · descripción para la página del mod en
[docs/DESCRIPCION.md](docs/DESCRIPCION.md) (la portada se regenera con `python3 tools/generate_cover.py <versión>`).

Mod para SAOWorld que detecta mobs, recursos y NPCs (modelos ModelEngine), los agrupa en **spots**
(un punto en JourneyMap con los iconos de lo que aparece allí), y automatiza el viaje (pathfinding A*),
el farmeo y el combate.

> Aviso: automatizar el juego en un servidor multijugador puede ir contra sus normas. Úsalo bajo tu responsabilidad.

## Instalación
1. Fabric Loader ≥ 0.20.1 para Minecraft 26.3, Fabric API y (opcional, recomendado) JourneyMap 26.3.
2. Copia `build/libs/sao-autofarm-<versión>.jar` a la carpeta `mods/`.
3. Desactiva "Pausar al perder el foco" (F3+P) si vas a dejarlo farmeando en segundo plano.

## Uso
| Tecla / comando | Acción |
|---|---|
| **K** (configurable en Controles) | Menú de farmeo |
| **Fin** (configurable) | Detener todo |
| `/saf dump` | Diagnóstico (se copia al portapapeles y se guarda en `config/saoautofarm/dump.txt`) |
| `/saf verpath` | Activa/desactiva la visualización en tiempo real del camino (verde: camino; amarillo: tramo actual; azul: nodos A*; naranja: saltos y búsqueda en curso; rojo: destino y obstáculos; magenta: dirección) y un panel de depuración a la derecha de la pantalla |
| `/saf estimacion` | Activa/desactiva la estimación de peleas (`preventiveRetreat`): desactivada, no evita peleas ni huye de forma preventiva; sólo huye al bajar de `retreatHealthRatio` |
| `/saf ajustes` | Abre el menú de ajustes (también con el botón "Ajustes" del menú principal): edita config.json desde el juego, con ayuda al pasar el ratón |
| `/saf pathdebug` | Exporta el último camino, el historial de movimiento y el mundo alrededor a `config/saoautofarm/pathdebug/pathdebug-<fecha>.json` (ruta copiada al portapapeles) |
| `/saf spot crear "<nombre>" [radio]` | Crea un spot manual en tu posición (radio por defecto 16) |
| `/saf ir <x> <z>` | Ir a unas coordenadas con pathfinding |
| `/saf olvidar [modelo]`, `/saf olvidardrops <modelo>` (borra los drops aprendidos de un modelo) | Borra avistamientos de la dimensión actual |
| `/saf menu`, `/saf stop` | Abrir menú / detener |

En el mapa a pantalla completa de JourneyMap, clic derecho → *SAO AutoFarm*: crear spot aquí, ir aquí.

### Spots
Los avistamientos se agrupan en una cuadrícula de 48×48 bloques (`spotCellSize`): cada celda con mobs (o recursos)
es un spot situado en la media de sus avistamientos, con un radio que los cubre. En el mapa se ve un punto con los
iconos de todos los tipos que aparecen allí (`showSpotRadius: true` dibuja además el círculo).
Al farmear un spot el bot va al punto, ataca/recolecta los objetivos de ese spot que aparezcan a menos de
`farmRadius` (24) bloques de él, y cuando no hay ninguno vuelve al punto y espera a que aparezcan.

### Menú (K)
- **Spots**: spots de la dimensión actual. Búsqueda por nombre, mob/recurso o drop; filtro Todas/Mobs/Recursos/Manuales.
  Al seleccionar uno se ven sus entidades y los drops aprendidos con su probabilidad y cantidad media.
  Botones: *Farmear ∞* (modo 1), *+ Ruta*, *Ir*, *Borrar manual*, *Crear aquí* (nombre + radio), *Renombrar*.
- **Ruta** (modo 2): lista ordenada de spots (doble clic en un spot para añadirlo) y minutos máximos por spot.
  Se pasa al siguiente spot en cuanto se agota (sin objetivos; `zoneExhaustedSeconds`, 0 = inmediato) o pasa el
  tiempo; en bucle. El camino al siguiente spot se precalcula mientras se farmea.
  En el modo 1 el bot no se va: se queda esperando respawns en el punto.
- **Plan por recursos** (modo 3): elige items aprendidos y cantidad. Se farmean los spots con mayor tasa esperada,
  de uno en uno, hasta conseguir la cantidad pedida (además de lo que ya tenías al empezar).
  Al seleccionar un item aparece **Prioridad al matar**: sus fuentes (mobs/recursos que lo sueltan) con ▲▼. El bot
  mata siempre las de prioridad 1 que vea; las de 2 sólo si no queda ninguna de 1, y así sucesivamente. A igual
  prioridad, la más cercana. Se guarda por servidor (`priorities.json`).

### Combate
- Si el bot está activo y recibes daño de un mob se pasa a modo combate; al acabar la amenaza se continúa el plan.
- Equipa el arma (`armes:*` en el hotbar), clic derecho para entrar en modo combate, y lanza las skills con
  las teclas 1-9 de `skillSlots` en cuanto cada una está lista. La recarga real de cada tecla se aprende sola: un
  lanzamiento se confirma al aparecer el efecto visual de la skill junto al jugador; una pulsación sin efecto se
  reintenta a los `skillRetryTicks` en lugar de esperar otra recarga. Las teclas sin efecto visible se repiten cada
  `skillDefaultCooldownTicks`; `skillCooldownTicks` (9 valores, 0 = aprender) fija la recarga a mano. Golpes y skills
  respetan la recarga global del arma que envía el servidor (`weaponCooldownGroup`, 0,33 s con la espada larga):
  se actúa justo cuando acaba, compensando la latencia, y la recarga confirma qué skills se lanzaron. `useSkills: false` desactiva
  las skills. La tecla del slot del arma no lanza nada. `/saf dump` muestra el estado de cada tecla y las
  respuestas del servidor.
- Vida < 25 % → sale del modo combate y huye; espera a tener el 100 % y vuelve al farmeo.
- Los recursos se recolectan con la herramienta del tipo en el hotbar: `outils:pioche*` (minerales),
  `outils:hache*` (árboles), `outils:cisaille*` (hierbas).

### Drops
Se aprenden solos: cuando muere/desaparece algo que has golpeado (tú o el bot), se compara el inventario antes y
4 s después. Los datos se guardan por servidor en `config/saoautofarm/<servidor>/drops.json`.

## Configuración
`config/saoautofarm/config.json` (se crea al arrancar). Lo más útil:
`retreatHealthRatio` (0.25), `resumeHealthRatio` (1.0), `skillSlots`, `skillCooldownTicks`, `skillDefaultCooldownTicks`,
`minutesPerSpot`, `zoneExhaustedSeconds`, `farmRadius`, `spotCellSize`/`spotMinSightings` (tamaño de los spots
automáticos y avistamientos mínimos), `showSpotRadius`, `autoDefendWhenIdle`, `sprint` / `sprintJump` (correr y
correr saltando), `pathHeuristicWeight` (1.6; más alto = cálculo de rutas más rápido, caminos algo menos óptimos).
Supervivencia: `preventiveRetreat` (estimar peleas y huir antes), `fightSafetyFactor` (1.3; más alto = más prudente),
`safeZoneRadius` (24; zona segura = ningún mob que te haya golpeado se acerca a esa distancia), `useHealingItems`, `healItemHealthRatio`
(0.5) y `healItemPrefixes` (cristales curativos del hotbar). Los perfiles aprendidos de cada mob se guardan en
`config/saoautofarm/<servidor>/mobs.json` y se ven en `/saf dump`.

Al entrar al servidor, cuando el juego carga su resource pack, el mod regenera el catálogo (modelos y su tipo,
iconos, drops estimados y nombres en español) en segundo plano y lo guarda en
`config/saoautofarm/server_pack_catalog.json`; un mensaje en el chat indica los modelos nuevos. Así el mod sigue al
día aunque el servidor añada mobs o items (el servidor además cambia los nombres de las texturas en cada versión del
paquete). Los nombres en español salen de `assets/saoautofarm/names_es.json`, de las traducciones `es_es` del propio
paquete o, si no hay, del id; en cuanto un item aparece en el inventario se usa su nombre real del servidor.

`config/saoautofarm/catalog_overrides.json` permite corregir el catálogo de modelos (mismo formato que
`src/main/resources/assets/saoautofarm/catalog.json`), por ejemplo para marcar un modelo como recurso:
```json
{"models": {"cadeau_noel": {"type": "RESOURCE", "tool": "AXE", "category": "event"}}}
```

## Desarrollo
- `tools/extract_pack.py <pack.zip>` regenera el `catalog.json` incluido en el mod (respaldo hasta que se carga el
  paquete del servidor; el mod hace lo mismo en el juego con `catalog/PackCatalogBuilder`). El zip tiene cabeceras
  locales corruptas a propósito; el script lee desde el directorio central (`java.util.zip.ZipFile` lo lee bien).
  Los paquetes descargados están en `.minecraft/downloads/<uuid>/<sha1>`.
- `./gradlew build` compila y pasa los tests; `./gradlew runClient` abre un cliente de pruebas con JourneyMap.
- Lógica pura con tests (sin Minecraft): `path/AStarPathfinder`, `zones/ZoneBuilder`,
  `drops/DropStats`, `farm/plan/*`.

### Arquitectura
```
detect/EntityScanner   item_display "modelengine:<modelo>/<hueso>" → TrackedEntity (+ hitbox)
zones/ZoneStore        avistamientos por servidor+dimensión → spots (cuadrícula) + spots manuales
map/JourneyMap*        punto de cada spot con los iconos de sus modelos + entidades en vivo
path/                  A* por bloques + PathExecutor (teclas simuladas)
combat/                skills por hotbar, retirada <25 %, recuperación al 100 %
farm/                  FarmController (viajar al spot / farmear alrededor / volver y esperar), Harvester, planes
ui/                    menú, HUD, comandos
```
