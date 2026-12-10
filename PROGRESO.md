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
  (tipos de modelo, herramienta, iconos, drops estimados). Traducciones al español en `tools/names_es.json`.

## Mecánicas de SAOWorld confirmadas
- Bones del modelo = `item_display` (`item_model = modelengine:<modelo>/<hueso>`) montados en un `area_effect_cloud`.
  **La hitbox real es una entidad `interaction`** en la misma posición (se apunta y se golpea a esa).
- Combate: espada equipada → clic derecho entra en modo combate → teclas 1-9 lanzan skills → clic derecho sale.
- Recolección: herramienta por tipo (pico minerales, hacha árboles, tijeras hierbas) y golpear.
- El árbol talado **no desaparece**: cambia de aspecto (tocón). Los nombres de item del servidor vienen en
  versalitas con glifos privados (`util/Text.clean`).

## Estado (2026-12-10)
Hecho y con tests (17): catálogo, escáner, spots por rejilla, JourneyMap, A*, combate con retirada, farmeo,
3 planes, aprendizaje de drops, menú y HUD.

Últimos cambios:
1. Plan por recursos lista **todos** los recursos (aprendidos → estimados por catálogo → sin fuente).
2. Hitbox = entidad `interaction`; recolección termina al ganar inventario; el aspecto del recurso agotado se aprende
   (`DropStats.depleted`) y se ignoran recursos con ese aspecto.
3. Golpes manuales detectados por gesto + rayo de la mirada contra el modelo (aprende drops sin el bot).
4. **Rotación entre spots** (`farm/plan/SpotRotation`): al agotarse un spot (6 s sin objetivos) se va al más cercano
   no visitado con el mismo tipo; *Farmear ∞* y el plan por recursos rotan; la Ruta mantiene su orden.
5. Items y modelos traducidos al español; prevalece el nombre real del servidor en cuanto se ve en el inventario.

## Pendiente
- Probar en juego los cambios anteriores (talar robles con plan por recursos, rotación).
- `/saf dump` en modo combate para confirmar el lanzamiento de skills.
- **Deuda técnica:** `AGENTS.md` prohíbe lambdas; el código nuevo ya no las usa, pero quedan ~120 en código
  anterior (sobre todo `ui/FarmScreen`, `drops/DropStats`, `ui/Commands`, `zones/ZoneStore`, `combat/CombatController`).
