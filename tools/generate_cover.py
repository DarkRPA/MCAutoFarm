#!/usr/bin/env python3
"""
Genera la portada del mod (docs/portada.png, 1920x1080) y el icono (assets/saoautofarm/icon.png, 512x512).

Diseño original: cielo nocturno, montañas nevadas, el camino del pathfinding (verde, como /saf verpath) hasta un
objetivo marcado y una espada estilizada. Uso:
    python3 tools/generate_cover.py <versión>
"""
import math
import random
import sys
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = Path(__file__).resolve().parent.parent
COVER_PATH = ROOT / "docs" / "portada.png"
ICON_PATH = ROOT / "src" / "main" / "resources" / "assets" / "saoautofarm" / "icon.png"
FONT_DIR = Path("/usr/share/fonts/rsms-inter-fonts")

COVER_SIZE = (1920, 1080)
ICON_SIZE = 512
SKY_TOP = (8, 14, 38)
SKY_BOTTOM = (24, 62, 92)
PATH_COLOR = (90, 255, 140)
TARGET_COLOR = (255, 84, 84)
ACCENT = (110, 200, 255)
WHITE = (240, 248, 255)
RANDOM_SEED = 26
# fracción de cada ladera cubierta de nieve desde la cumbre
SNOW_CAP_FRACTION = 0.28


def font(name, size):
    """Fuente Inter del sistema."""
    return ImageFont.truetype(str(FONT_DIR / name), size)


def vertical_gradient(size, top, bottom):
    """Degradado vertical de top a bottom."""
    width, height = size
    image = Image.new("RGB", size)
    draw = ImageDraw.Draw(image)
    for y in range(height):
        t = y / max(1, height - 1)
        color = tuple(int(top[i] + (bottom[i] - top[i]) * t) for i in range(3))
        draw.line([(0, y), (width, y)], fill=color)
    return image


def draw_stars(draw, size, count, rng):
    """Estrellas pequeñas en la mitad superior."""
    width, height = size
    for _ in range(count):
        x = rng.randrange(width)
        y = rng.randrange(int(height * 0.55))
        radius = rng.choice((1, 1, 1, 2))
        brightness = rng.randrange(150, 255)
        draw.ellipse([x - radius, y - radius, x + radius, y + radius], fill=(brightness, brightness, 255))


def along(start, end, fraction):
    """Punto a una fracción del segmento de start a end."""
    return (start[0] + (end[0] - start[0]) * fraction, start[1] + (end[1] - start[1]) * fraction)


def mountain_ridge(width, base_y, amplitude, peaks, rng):
    """Puntos de una cordillera de picos irregulares, cerrada por abajo."""
    points = [(0, base_y)]
    step = width / peaks
    for index in range(peaks + 1):
        x = index * step + rng.uniform(-step * 0.2, step * 0.2)
        y = base_y - amplitude * rng.uniform(0.45, 1.0)
        points.append((x, y))
        if index < peaks:
            points.append((x + step / 2, base_y - amplitude * rng.uniform(0.05, 0.35)))
    points.append((width, base_y))
    return points


def draw_mountains(image, rng):
    """Tres capas de montañas con nieve en las cumbres, de la más lejana a la más cercana."""
    width, height = image.size
    layers = [
        (0.62, 0.30, 7, (32, 58, 92), (170, 200, 230)),
        (0.74, 0.26, 5, (24, 44, 72), (205, 225, 245)),
        (0.90, 0.22, 4, (16, 30, 52), (230, 240, 252)),
    ]
    for base_ratio, amplitude_ratio, peaks, rock, snow in layers:
        draw = ImageDraw.Draw(image)
        points = mountain_ridge(width, height * base_ratio, height * amplitude_ratio, peaks, rng)
        polygon = points + [(width, height), (0, height)]
        draw.polygon(polygon, fill=rock)
        # nieve: la parte alta de cada pico, siguiendo la pendiente de sus dos laderas
        for index in range(1, len(points) - 1):
            x, y = points[index]
            if y > height * base_ratio - height * amplitude_ratio * 0.55:
                continue
            left = along(points[index], points[index - 1], SNOW_CAP_FRACTION)
            right = along(points[index], points[index + 1], SNOW_CAP_FRACTION)
            middle_y = max(left[1], right[1]) - (abs(left[1] - right[1]) * 0.3)
            draw.polygon([(x, y), left, (x, middle_y + 6), right], fill=snow)


def snowy_ground(image):
    """Suelo nevado en primer plano."""
    width, height = image.size
    draw = ImageDraw.Draw(image)
    draw.rectangle([0, int(height * 0.86), width, height], fill=(214, 228, 244))
    draw.line([(0, int(height * 0.86)), (width, int(height * 0.86))], fill=(250, 252, 255), width=4)


def path_points(start, end, wiggle, count):
    """Puntos de un camino sinuoso entre dos posiciones."""
    points = []
    for index in range(count + 1):
        t = index / count
        x = start[0] + (end[0] - start[0]) * t
        y = start[1] + (end[1] - start[1]) * t + math.sin(t * math.pi * 2.2) * wiggle
        points.append((x, y))
    return points


def draw_glow(image, draw_function, blur_radius):
    """Dibuja una forma con halo: copia desenfocada debajo y la forma nítida encima."""
    glow = Image.new("RGBA", image.size, (0, 0, 0, 0))
    draw_function(ImageDraw.Draw(glow))
    blurred = glow.filter(ImageFilter.GaussianBlur(blur_radius))
    image.alpha_composite(blurred)
    image.alpha_composite(glow)


def draw_path_and_target(image, start, end, wiggle, dot_radius, target_size):
    """Camino de puntos verdes (el pathfinding) que termina en un objetivo marcado en rojo."""
    points = path_points(start, end, wiggle, 22)

    def draw_path(draw):
        for index in range(len(points) - 1):
            draw.line([points[index], points[index + 1]], fill=PATH_COLOR + (150,), width=max(2, dot_radius // 2))
        for point in points:
            draw.ellipse([point[0] - dot_radius, point[1] - dot_radius, point[0] + dot_radius, point[1] + dot_radius],
                         fill=PATH_COLOR + (255,))

    def draw_target(draw):
        x, y = end
        half = target_size / 2
        draw.rectangle([x - half, y - target_size * 1.6, x + half, y + target_size * 0.2],
                       outline=TARGET_COLOR + (255,), width=max(3, target_size // 10))
        draw.ellipse([x - target_size, y - target_size * 0.25, x + target_size, y + target_size * 0.45],
                     outline=TARGET_COLOR + (200,), width=max(2, target_size // 14))

    draw_glow(image, draw_path, dot_radius * 1.6)
    draw_glow(image, draw_target, target_size // 5)


def sword_polygons(center_x, center_y, length, angle_degrees):
    """Polígonos de una espada estilizada (hoja, guarda, empuñadura, pomo) rotada alrededor de su centro."""
    blade_width = length * 0.075
    blade = [(-blade_width, -length * 0.18), (0, -length * 0.62), (blade_width, -length * 0.18),
             (blade_width, length * 0.18), (-blade_width, length * 0.18)]
    guard = [(-length * 0.2, length * 0.18), (length * 0.2, length * 0.18),
             (length * 0.2, length * 0.24), (-length * 0.2, length * 0.24)]
    grip = [(-blade_width * 0.6, length * 0.24), (blade_width * 0.6, length * 0.24),
            (blade_width * 0.6, length * 0.4), (-blade_width * 0.6, length * 0.4)]
    pommel = [(-blade_width, length * 0.4), (blade_width, length * 0.4),
              (blade_width, length * 0.46), (-blade_width, length * 0.46)]
    radians = math.radians(angle_degrees)
    cos_a, sin_a = math.cos(radians), math.sin(radians)
    rotated = []
    for shape in (blade, guard, grip, pommel):
        rotated.append([(center_x + x * cos_a - y * sin_a, center_y + x * sin_a + y * cos_a) for x, y in shape])
    return rotated


def draw_sword(image, center_x, center_y, length, angle_degrees):
    """Espada con halo azul."""
    blade, guard, grip, pommel = sword_polygons(center_x, center_y, length, angle_degrees)

    def draw_shapes(draw):
        draw.polygon(blade, fill=(225, 240, 255, 255), outline=ACCENT + (255,))
        draw.polygon(guard, fill=ACCENT + (255,))
        draw.polygon(grip, fill=(120, 145, 190, 255))
        draw.polygon(pommel, fill=ACCENT + (255,))

    draw_glow(image, draw_shapes, length // 18)


def draw_chip(draw, x, y, text, chip_font):
    """Etiqueta redondeada con una característica del mod; devuelve el ancho ocupado."""
    left, top, right, bottom = draw.textbbox((0, 0), text, font=chip_font)
    padding_x, padding_y = 22, 12
    width = right - left + 2 * padding_x
    height = bottom - top + 2 * padding_y
    draw.rounded_rectangle([x, y, x + width, y + height], radius=height // 2,
                           fill=(10, 24, 44, 210), outline=ACCENT + (255,), width=2)
    draw.text((x + padding_x - left, y + padding_y - top), text, font=chip_font, fill=WHITE)
    return width


def generate_cover(version):
    """Portada 1920x1080 con título, subtítulo, características y versión."""
    rng = random.Random(RANDOM_SEED)
    image = vertical_gradient(COVER_SIZE, SKY_TOP, SKY_BOTTOM).convert("RGBA")
    draw_stars(ImageDraw.Draw(image), COVER_SIZE, 260, rng)
    draw_mountains(image, rng)
    snowy_ground(image)
    draw_path_and_target(image, start=(1000, 1010), end=(1660, 640), wiggle=60, dot_radius=9, target_size=70)
    draw_sword(image, 1500, 330, 420, 35)

    # velo oscuro detrás del texto para que se lea sobre el paisaje
    veil = Image.new("RGBA", COVER_SIZE, (0, 0, 0, 0))
    veil_draw = ImageDraw.Draw(veil)
    for x in range(1100):
        alpha = int(190 * (1 - x / 1100))
        veil_draw.line([(x, 0), (x, COVER_SIZE[1])], fill=(4, 10, 24, alpha))
    image.alpha_composite(veil)

    draw = ImageDraw.Draw(image)
    draw.text((110, 250), "SAO AutoFarm", font=font("InterDisplay-Black.ttf", 150), fill=WHITE)
    draw.text((116, 430), "Farmeo y combate automáticos para SAOWorld", font=font("InterDisplay-Medium.ttf", 48),
              fill=(190, 220, 245))
    chip_font = font("Inter-SemiBold.ttf", 30)
    chips = [["Pathfinding A* en vivo", "Skills y recargas del HUD"],
             ["Plan por recursos", "Huida inteligente", "Ajustes en el juego"]]
    y = 540
    for row in chips:
        x = 110
        for text in row:
            x += draw_chip(draw, x, y, text, chip_font) + 16
        y += 76
    draw.text((116, 760), "v" + version + "  ·  Minecraft 26.3  ·  Fabric  ·  Cliente",
              font=font("Inter-Medium.ttf", 30), fill=(160, 190, 215))

    COVER_PATH.parent.mkdir(parents=True, exist_ok=True)
    image.convert("RGB").save(COVER_PATH, optimize=True)


def generate_icon():
    """Icono 512x512: espada sobre montaña nevada con el camino hasta el objetivo."""
    rng = random.Random(RANDOM_SEED + 1)
    size = (ICON_SIZE, ICON_SIZE)
    image = vertical_gradient(size, SKY_TOP, SKY_BOTTOM).convert("RGBA")
    draw_stars(ImageDraw.Draw(image), size, 40, rng)
    draw_mountains(image, rng)
    snowy_ground(image)
    draw_path_and_target(image, start=(60, 490), end=(400, 330), wiggle=28, dot_radius=7, target_size=40)
    draw_sword(image, 250, 205, 330, 35)

    # esquinas redondeadas
    mask = Image.new("L", size, 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, ICON_SIZE - 1, ICON_SIZE - 1], radius=72, fill=255)
    rounded = Image.new("RGBA", size, (0, 0, 0, 0))
    rounded.paste(image, (0, 0), mask)
    ICON_PATH.parent.mkdir(parents=True, exist_ok=True)
    rounded.save(ICON_PATH, optimize=True)


def main():
    version = sys.argv[1] if len(sys.argv) > 1 else "dev"
    generate_cover(version)
    generate_icon()
    print("Portada:", COVER_PATH)
    print("Icono:", ICON_PATH)


if __name__ == "__main__":
    main()
