# Registro de cambios

## 0.2.0 (2026-12-11)

### Movimiento
- Nieve por capas: el pathfinding sabe cuándo se anda, cuándo se salta (+1 bloque con nieve) y cuándo hay que rodear.
- Escape de cornisas: si no hay camino, se buscan salidas saltando abajo con un daño que la vida permite.
- Llegada a mobs y recursos sólo a su altura (antes se daba por llegado desde debajo de un saliente).
- `/saf verpath`: camino y búsqueda dibujados en tiempo real, con panel de depuración.

### Combate
- Recarga global del arma del servidor (`saoworld:weapon_attack`): golpes cada 0,33 s en lugar de la carga vanilla.
- Golpes y skills alternados (las skills ya no dejan sin golpes al ataque básico).
- Skills guiadas por el HUD de BetterHud: sólo se pulsan las listas y se mide su recarga real.
- Se recupera el modo combate si el servidor lo desactiva.
- Alcance medido hasta la hitbox (antes se bloqueaba con mobs medio bloque más altos).
- Huida: sólo cuentan los mobs que persiguen al jugador, no las patrullas que pasan cerca.
- Estimación de peleas más fiable (mobs nunca matados, medidas anómalas) y `/saf estimacion` para desactivarla.

### Farmeo
- Prioridad configurable de los mobs que sueltan cada item.
- Objetivo elegido por coste estimado del trayecto (subir cuesta más que bajar).
- `bonhomme_corrompu` ya no se trata como jefe.

### General
- Catálogo y traducciones actualizados desde el paquete de recursos del servidor al entrar.
- Menú de ajustes dentro del juego (`/saf ajustes`).
- Icono y portada del mod.

## 0.1.0
- Primera versión: detección de mobs y recursos, spots en JourneyMap, pathfinding, farmeo por spot, ruta y
  recursos, combate con skills y huida.
