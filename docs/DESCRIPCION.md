# SAO AutoFarm

![Portada](portada.png)

**Farmeo y combate automáticos para el servidor SAOWorld.** Mod de cliente para Minecraft 26.3 (Fabric) que
detecta mobs y recursos, los agrupa en spots sobre el mapa, se desplaza solo con un pathfinding propio y pelea
usando el ataque básico y las skills de tu clase, siempre con la supervivencia como prioridad.

## Qué hace

### Detección y mapa
- Reconoce los modelos de mobs y recursos del servidor (ModelEngine) y los agrupa en **spots** con sus drops.
- Al entrar al servidor lee su paquete de recursos y **actualiza el catálogo y las traducciones** solo.
- Muestra los spots y las entidades en vivo en **JourneyMap** (opcional).

### Movimiento
- **Pathfinding A\*** que entiende escalones, vallas, agua y **nieve por capas** (sabe cuándo andar, cuándo
  saltar y cuándo rodear).
- Sale de **cornisas y huecos** saltando abajo cuando no hay otra salida, sin arriesgar la vida.
- `/saf verpath` dibuja en tiempo real el camino en uso y la búsqueda en curso.

### Farmeo
- **Farmeo infinito** en un spot, **rutas** de spots y **plan por recursos** ("consígueme 64 de esto").
- **Prioridad por item:** si varios mobs sueltan lo que buscas, decides a cuál ir primero.
- Elige el objetivo por lo que **cuesta llegar**, no por la línea recta (un mob en lo alto de una montaña no está
  "al lado").

### Combate
- Ataque básico al ritmo de la **recarga del arma del servidor**, compensando la latencia.
- **Skills guiadas por el HUD del servidor:** sólo pulsa las skills listas y aprende cuánto dura cada recarga.
- Recupera el **modo combate** si el servidor lo desactiva.
- **Estimación de peleas** y **huida inteligente**: evita peleas que se prevé perder y sólo huye de los mobs que de
  verdad te persiguen. Usa objetos de curación con poca vida.

### Configuración
- **Menú de ajustes dentro del juego** (`/saf ajustes` o botón "Ajustes") con ayuda en cada opción.
- Menú principal con la tecla **K**; **Fin** detiene todo.

## Comandos
| Comando | Qué hace |
|---|---|
| `/saf menu` | Abre el menú principal |
| `/saf ajustes` | Abre el menú de ajustes |
| `/saf estimacion` | Activa o desactiva la estimación de peleas |
| `/saf verpath` | Muestra el camino en tiempo real |
| `/saf stop` | Detiene todo |
| `/saf dump`, `/saf pathdebug` | Información de depuración para informar de fallos |

## Requisitos
- Minecraft **26.3**, Fabric Loader **0.20.1+**, Fabric API, Java **25**.
- Sólo cliente. JourneyMap es opcional.

## Aviso
Este mod automatiza el juego. Úsalo sólo donde las normas del servidor lo permitan; la responsabilidad es tuya.
